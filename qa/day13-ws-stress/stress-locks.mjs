import fs from "node:fs";
import path from "node:path";
import WebSocket from "ws";
const HOST = process.env.SYNCDOC_HOST || "100.107.61.66:8080";
const WS_PATH = process.env.SYNCDOC_WS_PATH || "/ws/sync/{docId}";
const DOC_ID = process.env.SYNCDOC_DOC_ID || "DOC-7147E897B6";
const TOKEN = process.env.SYNCDOC_TOKEN || "";
const CLIENTS = Number(process.env.SYNCDOC_CLIENTS || 10);
const DURATION_MS = Number(process.env.SYNCDOC_DURATION_MS || 45_000);
const BLOCK_COUNT = Number(process.env.SYNCDOC_BLOCKS || 4);
const ORIGIN = process.env.SYNCDOC_ORIGIN || "http://100.107.61.66:5173";
const BLOCKS = Array.from({ length: BLOCK_COUNT }, (_, i) => `block-${i + 1}`);
function percentile(values, p) {
  if (!values.length) return 0;
  const sorted = [...values].sort((a, b) => a - b);
  const idx = Math.min(sorted.length - 1, Math.ceil((p / 100) * sorted.length) - 1);
  return Number(sorted[Math.max(0, idx)].toFixed(2));
}
const metrics = {
  startedAt: new Date().toISOString(),
  target: `ws://${HOST}${WS_PATH}`,
  docId: DOC_ID,
  clients: CLIENTS,
  durationMs: DURATION_MS,
  connected: 0,
  unexpectedErrors: 0,
  forcedDisconnects: 0,
  broadcastsReceived: 0,
  handshakeRejections: {},
  counts: {
    subscribeOk: 0,
    acquireOk: 0,
    heartbeatOk: 0,
    releaseOk: 0,
    conflict409: 0,
    unknownAction: 0,
    otherErrors: 0,
  },
  rttMs: {
    acquire: [],
    heartbeat: [],
    all: [],
  },
};
function recordRtt(bucket, ms) {
  metrics.rttMs[bucket].push(ms);
  metrics.rttMs.all.push(ms);
}
function buildWsUrl(clientIndex) {
  const mappedPath = WS_PATH.includes("{docId}")
    ? WS_PATH.replace("{docId}", encodeURIComponent(DOC_ID))
    : `${WS_PATH.replace(/\/$/, "")}/${encodeURIComponent(DOC_ID)}`;
  const params = new URLSearchParams({ clientId: `stress-user-${clientIndex}` });
  if (TOKEN) params.set("token", TOKEN);
  return `ws://${HOST}${mappedPath}?${params.toString()}`;
}
function createClient(index) {
  return new Promise((resolve) => {
    const state = {
      ownedLocks: new Map(), // blockId -> { lockToken, version }
      inflight: new Map(),   // action -> startedAt
      closedIntentionally: false,
      ws: null,
    };
    let loopTimer = null;
    let disconnectTimer = null;
    let stopped = false;
    const sendAction = (action, payload = {}) => {
      if (!state.ws || state.ws.readyState !== WebSocket.OPEN) return;
      state.inflight.set(action, performance.now());
      state.ws.send(JSON.stringify({ action, documentId: DOC_ID, ...payload }));
    };
    const connect = () => {
      if (stopped) return;
      state.ownedLocks.clear();
      const ws = new WebSocket(buildWsUrl(index), {
        headers: {
          Origin: ORIGIN,
          ...(TOKEN ? { Authorization: `Bearer ${TOKEN}` } : {}),
        },
      });
      state.ws = ws;
      ws.on("unexpected-response", (_req, res) => {
        const code = res.statusCode || 0;
        metrics.handshakeRejections[code] = (metrics.handshakeRejections[code] || 0) + 1;
        metrics.unexpectedErrors++;
      });
      ws.on("open", () => {
        metrics.connected++;
        sendAction("SUBSCRIBE_DOC");
      });
      ws.on("message", (raw) => {
        let msg;
        try {
          msg = JSON.parse(raw.toString());
        } catch {
          metrics.counts.otherErrors++;
          return;
        }
        const type = msg.type || msg.event || "";
        if (type === "LOCK_SNAPSHOT" || type === "SNAPSHOT") {
          metrics.counts.subscribeOk++;
          metrics.broadcastsReceived++;
          return;
        }
        if (type === "LOCK_EVENT") {
          metrics.broadcastsReceived++;
          const eventType = msg.eventType || msg.status || "";
          const blockId = msg.blockId;
          if (eventType === "RELEASED" || eventType === "EXPIRED") {
            if (blockId) state.ownedLocks.delete(blockId);
          }
          const t0 = state.inflight.get("LOCK_ACQUIRE");
          if (t0 !== undefined) {
            state.inflight.delete("LOCK_ACQUIRE");
            metrics.counts.acquireOk++;
            recordRtt("acquire", performance.now() - t0);
            if (blockId && msg.lockToken) {
              state.ownedLocks.set(blockId, {
                lockToken: msg.lockToken,
                version: msg.version ?? 1,
              });
            }
          }
          return;
        }
        if (type === "LOCK_CONFLICT" || type === "CONFLICT" || msg.code === "UNKNOWN_ACTION") {
          if (msg.code === "UNKNOWN_ACTION") {
            metrics.counts.unknownAction++;
          } else {
            metrics.counts.conflict409++;
          }
          if (msg.blockId) state.ownedLocks.delete(msg.blockId);
          state.inflight.delete("LOCK_ACQUIRE");
          state.inflight.delete("LOCK_HEARTBEAT");
          return;
        }
        if (type === "HEARTBEAT_ACK" || type === "LOCK_HEARTBEAT_ACK") {
          metrics.counts.heartbeatOk++;
          const t0 = state.inflight.get("LOCK_HEARTBEAT");
          if (t0 !== undefined) {
            state.inflight.delete("LOCK_HEARTBEAT");
            recordRtt("heartbeat", performance.now() - t0);
          }
        }
      });
      ws.on("error", () => {
        if (!state.closedIntentionally) metrics.unexpectedErrors++;
      });
      ws.on("close", () => {
        clearInterval(loopTimer);
        state.ownedLocks.clear();
        if (!stopped && state.closedIntentionally) {
          setTimeout(() => {
            state.closedIntentionally = false;
            connect();
          }, 400);
        }
      });
      loopTimer = setInterval(() => {
        if (stopped || ws.readyState !== WebSocket.OPEN) return;
        const blockId = BLOCKS[(index + Math.floor(Math.random() * BLOCKS.length)) % BLOCKS.length];
        const held = state.ownedLocks.get(blockId);
        if (!held) {
          sendAction("LOCK_ACQUIRE", {
            blockId,
            allowSameUserTabTakeover: false,
          });
        } else {
          const roll = Math.random();
          if (roll < 0.65) {
            sendAction("LOCK_HEARTBEAT", {
              blockId,
              lockToken: held.lockToken,
              expectedVersion: held.version,
            });
          } else if (roll < 0.85) {
            sendAction("LOCK_RELEASE", {
              blockId,
              lockToken: held.lockToken,
            });
            state.ownedLocks.delete(blockId);
            metrics.counts.releaseOk++;
          } else {
            // Intentional stale token check to trigger LockConflictException
            sendAction("LOCK_HEARTBEAT", {
              blockId,
              lockToken: "stale-token-check",
              expectedVersion: held.version,
            });
          }
        }
      }, 350 + index * 35);
      if (index % 5 === 0 && !disconnectTimer) {
        disconnectTimer = setTimeout(() => {
          if (stopped || !state.ws) return;
          state.closedIntentionally = true;
          metrics.forcedDisconnects++;
          state.ws.terminate();
        }, Math.floor(DURATION_MS * 0.45));
      }
    };
    connect();
    setTimeout(() => {
      stopped = true;
      clearInterval(loopTimer);
      clearTimeout(disconnectTimer);
      if (state.ws && state.ws.readyState === WebSocket.OPEN) {
        sendAction("LOCK_RELEASE");
        state.ws.close(1000, "stress-complete");
      }
      resolve();
    }, DURATION_MS);
  });
}
async function run() {
  await Promise.all(Array.from({ length: CLIENTS }, (_, i) => createClient(i + 1)));
  await new Promise((r) => setTimeout(r, 1000));
  const summary = {
    ...metrics,
    endedAt: new Date().toISOString(),
    latencyMs: {
      all: {
        p50: percentile(metrics.rttMs.all, 50),
        p95: percentile(metrics.rttMs.all, 95),
        p99: percentile(metrics.rttMs.all, 99),
      },
      acquire: {
        p50: percentile(metrics.rttMs.acquire, 50),
        p95: percentile(metrics.rttMs.acquire, 95),
        p99: percentile(metrics.rttMs.acquire, 99),
      },
      heartbeat: {
        p50: percentile(metrics.rttMs.heartbeat, 50),
        p95: percentile(metrics.rttMs.heartbeat, 95),
        p99: percentile(metrics.rttMs.heartbeat, 99),
      },
    },
    rttMs: undefined,
  };
  const outDir = path.resolve("reports");
  fs.mkdirSync(outDir, { recursive: true });
  const stamp = new Date().toISOString().replace(/[:.]/g, "-");
  const jsonPath = path.join(outDir, `day13-ws-stress-${stamp}.json`);
  const mdPath = path.join(outDir, `day13-ws-stress-${stamp}.md`);
  fs.writeFileSync(jsonPath, JSON.stringify(summary, null, 2));
  const md = [
    `# SyncDoc Day 13 — WebSocket Stress Report`,
    `- Target: \`${summary.target}\` (doc \`${summary.docId}\`)`,
    `- Clients: ${summary.clients} | Connected: ${summary.connected} | Duration: ${summary.durationMs}ms | Forced disconnects: ${summary.forcedDisconnects}`,
    `- Broadcasts observed: ${summary.broadcastsReceived}`,
    `- Counts: subscribeOk=${summary.counts.subscribeOk}, acquireOk=${summary.counts.acquireOk}, heartbeatOk=${summary.counts.heartbeatOk}, releaseOk=${summary.counts.releaseOk}, conflict409=${summary.counts.conflict409}, unknownAction=${summary.counts.unknownAction}, unexpectedErrors=${summary.unexpectedErrors}`,
    `- Latency (ms): all p50=${summary.latencyMs.all.p50} / p95=${summary.latencyMs.all.p95} / p99=${summary.latencyMs.all.p99}`,
  ].join("\n");
  fs.writeFileSync(mdPath, md);
  console.log(md);
  console.log(`\nSaved: ${jsonPath}`);
}
run().catch((err) => {
  console.error(err);
  process.exit(1);
});