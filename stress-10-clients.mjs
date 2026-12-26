import WebSocket from "ws";
const DOC_ID = process.env.DOC_ID || "DOC-STRESS-15";
const TOKEN = process.env.WS_TOKEN || "";
const WS_URL = process.env.WS_URL || `ws://127.0.0.1:8080/ws/sync/${DOC_ID}`;
const CLIENTS = 10;
const sockets = [];
const snapshots = [];
const receivedUpdates = Array.from({ length: CLIENTS }, () => []);
const conflicts = [];
function send(ws, payload) {
  ws.send(JSON.stringify(payload));
}
function buildWsUrl() {
  if (!TOKEN) return WS_URL;
  const sep = WS_URL.includes("?") ? "&" : "?";
  return `${WS_URL}${sep}token=${encodeURIComponent(TOKEN)}`;
}
async function run() {
  for (let i = 0; i < CLIENTS; i++) {
    const headers = TOKEN ? { Authorization: `Bearer ${TOKEN}` } : {};
    const ws = new WebSocket(buildWsUrl(), { headers });
    sockets.push(ws);
    await new Promise((resolve, reject) => {
      ws.once("open", resolve);
      ws.once("error", reject);
    });
    ws.on("message", (raw) => {
      const msg = JSON.parse(raw.toString());
      if (msg.type === "YJS_SNAPSHOT") {
        snapshots.push({
          idx: i,
          initialized: msg.initialized,
          shouldInitialize: msg.shouldInitialize,
          len: msg.updates.length
        });
      } else if (msg.type === "YJS_UPDATE") {
        receivedUpdates[i].push(msg);
      } else if (msg.type === "LOCK_CONFLICT") {
        conflicts.push({ idx: i, code: msg.code, status: msg.status });
      }
    });
    send(ws, { action: "SUBSCRIBE_DOC", documentId: DOC_ID });
  }
  await new Promise((r) => setTimeout(r, 400));
  const initTrue = snapshots.filter((s) => s.shouldInitialize).length;
  console.log("Lease election (expect 1 true, 9 false):", { initTrue, snapshots });
  const leaseHolderIdx = snapshots.find((s) => s.shouldInitialize)?.idx ?? 0;
  sockets[leaseHolderIdx].terminate();
  await new Promise((r) => setTimeout(r, 200));
  const activeIdx = leaseHolderIdx === 1 ? 2 : 1;
  const contenderIdx = leaseHolderIdx === 3 ? 4 : 3;
  send(sockets[activeIdx], { action: "LOCK_ACQUIRE", documentId: DOC_ID, blockId: "block-1" });
  await new Promise((r) => setTimeout(r, 150));
  send(sockets[contenderIdx], { action: "LOCK_ACQUIRE", documentId: DOC_ID, blockId: "block-1" });
  send(sockets[activeIdx], {
    action: "YJS_UPDATE",
    documentId: DOC_ID,
    blockId: "block-1",
    clientId: `client-${activeIdx}`,
    updateBase64: Buffer.from("delta-day-14").toString("base64")
  });
  send(sockets[activeIdx], {
    action: "LOCK_HEARTBEAT",
    documentId: DOC_ID,
    blockId: "block-1",
    lockToken: "demo-token"
  });
  await new Promise((r) => setTimeout(r, 400));
  console.log("Conflicts:", conflicts);
  console.log("Sender self-echo count:", receivedUpdates[activeIdx].length);
  console.log("Peer fan-out counts:", receivedUpdates.map((arr, idx) => ({ idx, count: arr.length })));
  sockets.forEach((ws) => {
    if (ws.readyState === WebSocket.OPEN) ws.close();
  });
}
run().catch(console.error);
