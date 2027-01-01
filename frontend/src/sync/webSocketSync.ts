
import {
  REMOTE_UPDATE_ORIGIN,
  subscribeToYDocUpdates,
  applyRemoteYDocUpdate,
} from './yDocManager';
import syncService from '../services/syncService';
import type * as Y from 'yjs';

export type SyncStatus =
  | 'connecting'
  | 'synced'
  | 'reconnecting'
  | 'disconnected'
  | 'error';

export interface PresenceMetadata {
  userId?: string;
  userName?: string;
  fullName?: string;
  email?: string;
  sessionId?: string;
  color?: string;
  cursor?: {
    blockId: string;
    position: number;
  };
}

export interface YjsSnapshot {
  type: 'YJS_SNAPSHOT';
  documentId: string;
  latestSequence: number;
  initialized: boolean;
  shouldInitialize: boolean;
  updates: Array<{
    sequence: number;
    updateBase64: string;
    blockId?: string;
    clientId?: string;
    actorUserId?: string;
  }>;
}

export type LockAction = 'LOCK_ACQUIRE' | 'LOCK_HEARTBEAT' | 'LOCK_RELEASE';

export type LockActionSender = (
  action: LockAction,
  payload?: Record<string, unknown>,
) => boolean;

export interface CursorUpdate {
  blockId: string;
  anchor: number;
  focus: number;
  color?: string;
}

export interface RemoteCursor {
  documentId: string;
  blockId: string;
  userId: string;
  displayName?: string;
  anchor: number;
  focus: number;
  color?: string;
  updatedAt?: number;
}

export interface CursorActionSender {
  update: (cursor: CursorUpdate) => boolean;
  clear: () => boolean;
}
export interface LockSnapshotEntry {
  blockId?: string;
  key?: { documentId?: string; blockId?: string };
  ownerId?: string;
  sessionId?: string;
  lockToken?: string;
  version?: number;
  expiresAt?: string;
}

export interface LockBroadcastEvent {
  type: string;
  documentId: string;
  blockId: string;
  ownerId: string;
  lockToken?: string;
  version?: number;
  expiresAt?: string;
  reason?: string;
}

export interface LockConflictMessage {
  status?: number;
  code?: string;
  message?: string;
  currentLock?: LockSnapshotEntry | null;
}
interface SyncCallbacks {
  onStatusChange?: (status: SyncStatus) => void;
  onPresence?: (presence: PresenceMetadata[]) => void;
  onError?: (message: string) => void;
  onSnapshot?: (snapshot: YjsSnapshot) => void | Promise<void>;
  onDocumentUpdated?: () => void | Promise<void>;
  onLockConnection?: (sender: LockActionSender | null) => void;
  onCursorConnection?: (sender: CursorActionSender | null) => void;
  onCursors?: (cursors: RemoteCursor[]) => void;
  onLockSnapshot?: (locks: LockSnapshotEntry[]) => void;
  onLockEvent?: (event: LockBroadcastEvent) => void;
  onLockConflict?: (conflict: LockConflictMessage) => void;
}

const MAX_RETRIES = 5;
const MAX_UPDATE_BYTES = 256 * 1024;

function createClientId(): string {
  if (typeof crypto !== 'undefined' && crypto.randomUUID) {
    return crypto.randomUUID();
  }

  return `client-${Date.now()}-${Math.random().toString(36).slice(2)}`;
}

function encodeBase64(bytes: Uint8Array): string {
  let binary = '';
  const chunkSize = 0x8000;

  for (let i = 0; i < bytes.length; i += chunkSize) {
    const chunk = bytes.subarray(i, i + chunkSize);
    binary += String.fromCharCode(...chunk);
  }

  return btoa(binary);
}

function decodeBase64(value: string): Uint8Array {
  const binary = atob(value);
  const bytes = new Uint8Array(binary.length);

  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }

  if (bytes.length > MAX_UPDATE_BYTES) {
    throw new Error('Yjs update exceeds the 256 KB limit.');
  }

  return bytes;
}

export function connectDocumentSync(
  docId: string,
  doc: Y.Doc,
  revision: number,
  callbacks: SyncCallbacks = {},
): () => void {
  void revision;

  const clientId = createClientId();

  let socket: WebSocket | null = null;
  let retryCount = 0;
  let reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  const remoteCursors = new Map<string, RemoteCursor>();

  let manuallyClosed = false;

  const setStatus = (status: SyncStatus) => {
    if (!manuallyClosed) {
      callbacks.onStatusChange?.(status);
    }
  };

  setStatus('connecting');

  const pendingLocalUpdates: Uint8Array[] = [];
  let snapshotReadySocket: WebSocket | null = null;

  function sendPendingUpdates(targetSocket: WebSocket): void {
    if (
      manuallyClosed ||
      socket !== targetSocket ||
      targetSocket.readyState !== WebSocket.OPEN ||
      snapshotReadySocket !== targetSocket
    ) {
      return;
    }

    while (pendingLocalUpdates.length > 0) {
      const update = pendingLocalUpdates[0];

      if (update.length > MAX_UPDATE_BYTES) {
        callbacks.onError?.(
          'A queued Yjs update exceeds the backend 256 KB limit and needs recovery.',
        );
        return;
      }

      try {
        targetSocket.send(
          JSON.stringify({
            action: 'YJS_UPDATE',
            documentId: docId,
            updateBase64: encodeBase64(update),
            clientId,
          }),
        );

        pendingLocalUpdates.shift();
        console.log('[SyncDoc WS] Queued YJS_UPDATE sent');
      } catch (error) {
        console.error('[SyncDoc WS] Unable to send queued update:', error);
        callbacks.onError?.('Unable to send a queued document update.');
        return;
      }
    }
  }

  const unsubscribe = subscribeToYDocUpdates(
    doc,
    (update, origin) => {
      if (origin === REMOTE_UPDATE_ORIGIN) {
        return;
      }

      pendingLocalUpdates.push(new Uint8Array(update));

      if (socket?.readyState === WebSocket.OPEN) {
        sendPendingUpdates(socket);
      }
    },
  );

  function createSocket() {
    if (manuallyClosed) return;

    const currentSocket = new WebSocket(
      syncService.getWebSocketUrl(docId),
    );

    socket = currentSocket;

    currentSocket.onopen = () => {

      if (manuallyClosed || socket !== currentSocket) return;

      console.log('[SyncDoc WS] Connected successfully');

      currentSocket.send(
        JSON.stringify({
          action: 'SUBSCRIBE_DOC',
          documentId: docId,
          clientId,
        }),
      );

      console.log('[SyncDoc WS] SUBSCRIBE_DOC sent');

      const sendLockAction: LockActionSender = (action, payload = {}) => {
        if (currentSocket.readyState !== WebSocket.OPEN) return false;

        currentSocket.send(JSON.stringify({
          action,
          documentId: docId,
          ...payload,
        }));

        return true;
      };

      callbacks.onLockConnection?.(sendLockAction);

      const sendCursorActions: CursorActionSender = {
        update: (cursor) => {
          if (
            currentSocket.readyState !== WebSocket.OPEN ||
            socket !== currentSocket
          ) return false;

          currentSocket.send(JSON.stringify({
            action: 'cursor-update',
            documentId: docId,
            blockId: cursor.blockId,
            anchor: cursor.anchor,
            focus: cursor.focus,
            color: cursor.color || '#2563EB',
          }));

          return true;
        },
        clear: () => {
          if (
            currentSocket.readyState !== WebSocket.OPEN ||
            socket !== currentSocket
          ) return false;

          currentSocket.send(JSON.stringify({
            action: 'cursor-clear',
            documentId: docId,
          }));

          return true;
        },
      };

      callbacks.onCursorConnection?.(sendCursorActions);
    };

    currentSocket.onmessage = async (event: MessageEvent) => {

      if (manuallyClosed || socket !== currentSocket) return;

      try {
        if (typeof event.data !== 'string') {
          console.warn(
            '[SyncDoc WS] Unexpected non-text WebSocket message.',
          );
          return;
        }

        console.log('[SyncDoc WS] Received message:', event.data);

        const message = JSON.parse(event.data);

        if (
          message.documentId &&
          message.documentId !== docId
        ) {
          return;
        }

        if (message.type === 'YJS_SNAPSHOT') {
          const snapshot = message as YjsSnapshot;

          if (
            !Array.isArray(snapshot.updates) ||
            typeof snapshot.initialized !== 'boolean' ||
            typeof snapshot.shouldInitialize !== 'boolean' ||
            typeof snapshot.latestSequence !== 'number'
          ) {
            throw new Error('Invalid YJS_SNAPSHOT payload.');
          }

          const orderedUpdates = [...snapshot.updates].sort(
            (a, b) => a.sequence - b.sequence,
          );

          for (const item of orderedUpdates) {
            if (
              typeof item.sequence !== 'number' ||
              typeof item.updateBase64 !== 'string'
            ) {
              throw new Error('Invalid update in YJS_SNAPSHOT.');
            }

            const update = decodeBase64(item.updateBase64);
            applyRemoteYDocUpdate(doc, update);
          }

          console.log(
            '[SyncDoc WS] YJS_SNAPSHOT replayed:',
            orderedUpdates.length,
            'updates; latest sequence:',
            snapshot.latestSequence,
          );

          await callbacks.onSnapshot?.(snapshot);


          if (manuallyClosed || socket !== currentSocket) return;

          snapshotReadySocket = currentSocket;
          sendPendingUpdates(currentSocket);

          retryCount = 0;
          setStatus('synced');
          return;
        }

        if (message.type === 'CURSOR_SNAPSHOT') {
          remoteCursors.clear();

          const incoming = Array.isArray(message.cursors)
            ? message.cursors as RemoteCursor[]
            : [];

          incoming.forEach((cursor) => {
            if (
              cursor &&
              typeof cursor.userId === 'string' &&
              typeof cursor.blockId === 'string'
            ) {
              remoteCursors.set(cursor.userId, cursor);
            }
          });

          callbacks.onCursors?.(Array.from(remoteCursors.values()));
          return;
        }

        if (message.type === 'CURSOR_UPDATE') {
          const cursor = message as RemoteCursor;

          if (
            typeof cursor.userId === 'string' &&
            typeof cursor.blockId === 'string' &&
            typeof cursor.anchor === 'number' &&
            typeof cursor.focus === 'number'
          ) {
            remoteCursors.set(cursor.userId, cursor);
            callbacks.onCursors?.(Array.from(remoteCursors.values()));
          }

          return;
        }

        if (message.type === 'CURSOR_CLEAR') {
          if (typeof message.userId === 'string') {
            remoteCursors.delete(message.userId);
            callbacks.onCursors?.(Array.from(remoteCursors.values()));
          }

          return;
        }
        if (message.type === 'LOCK_SNAPSHOT') {
          retryCount = 0;

          const locks = Array.isArray(message.locks)
            ? message.locks as LockSnapshotEntry[]
            : [];

          callbacks.onLockSnapshot?.(locks);
          return;
        }

        if (message.type === 'LOCK_EVENT') {
          const rawEvent = message.event && typeof message.event === 'object' ? message.event : {};
          const nestedLock = (rawEvent as Record<string, unknown>).lock && typeof (rawEvent as Record<string, unknown>).lock === 'object' ? (rawEvent as Record<string, unknown>).lock as Record<string, unknown> : {};
          const keyObj = (rawEvent as Record<string, unknown>).key && typeof (rawEvent as Record<string, unknown>).key === 'object' ? (rawEvent as Record<string, unknown>).key as Record<string, unknown> : {};
          const resolvedDocId = (rawEvent as Record<string, unknown>).documentId ?? message.documentId ?? docId;
          const resolvedBlockId = (rawEvent as Record<string, unknown>).blockId ?? nestedLock.blockId ?? keyObj.blockId ?? (message as Record<string, unknown>).blockId;
          const resolvedType = (rawEvent as Record<string, unknown>).type ?? (rawEvent as Record<string, unknown>).eventType ?? (message as Record<string, unknown>).eventType ?? (message as Record<string, unknown>).action;
          const lockEvent = { ...message, ...rawEvent, documentId: resolvedDocId, blockId: resolvedBlockId, type: resolvedType } as LockBroadcastEvent;
          if (resolvedDocId === docId && typeof resolvedBlockId === 'string' && typeof resolvedType === 'string') {
            console.log('[SyncDoc WS] Normalized lock event:', lockEvent);
            callbacks.onLockEvent?.(lockEvent);
          } else {
            console.warn('[SyncDoc WS] Invalid lock event:', message);
          }
          return;
        }
        if (message.type === 'LOCK_CONFLICT') {
          const conflict = message as LockConflictMessage;

          callbacks.onLockConflict?.(conflict);
          callbacks.onError?.(
            conflict.message || conflict.code || 'Lock conflict',
          );
          return;
        }

        if (message.type === 'sync-ready') {
          retryCount = 0;
          setStatus('synced');
          return;
        }


        if (message.type === 'YJS_UPDATE') {
          if (
            message.clientId === clientId ||
            typeof message.updateBase64 !== 'string'
          ) {
            return;
          }

          const update = decodeBase64(message.updateBase64);
          applyRemoteYDocUpdate(doc, update);

          console.log('[SyncDoc WS] Remote YJS_UPDATE applied');
          return;
        }

        if (message.type === 'DOC_UPDATED' || message.type === 'DOC_RESTORED') {
          await callbacks.onDocumentUpdated?.();
          console.log('[SyncDoc WS] ' + message.type + ' received');
          return;
        }

        if (message.type === 'presence') {
          const rawPresence = message.presence;

          const incomingUsers: PresenceMetadata[] =
            Array.isArray(rawPresence)
              ? rawPresence
              : Array.isArray(rawPresence?.users)
                ? rawPresence.users
                : rawPresence
                  ? [rawPresence]
                  : [];

          const uniqueUsers = new Map<string, PresenceMetadata>();

          incomingUsers.forEach((user) => {
            const key =
              user.sessionId ||
              user.userId ||
              user.email ||
              user.fullName ||
              user.userName;

            if (key) {
              uniqueUsers.set(key, user);
            }
          });

          callbacks.onPresence?.(
            Array.from(uniqueUsers.values()),
          );

          return;
        }

        if (
          message.type === 'error' ||
          message.type === 'LOCK_CONFLICT'
        ) {
          callbacks.onError?.(
            message.message ||
            message.code ||
            'Synchronization error',
          );
        }
      } catch (error) {
        console.error(
          '[SyncDoc WS] Message processing failed:',
          error,
        );

        callbacks.onError?.(
          error instanceof Error
            ? error.message
            : 'Unable to process a synchronization message.',
        );
      }
    };

    currentSocket.onerror = (event) => {
      console.error('[SyncDoc WS] Connection error:', event);

      if (
        !manuallyClosed &&
        currentSocket.readyState !== WebSocket.CLOSING &&
        currentSocket.readyState !== WebSocket.CLOSED
      ) {
        currentSocket.close();
      }
    };

    currentSocket.onclose = (event) => {
      console.error(
        '[SyncDoc WS] Closed:',
        event.code,
        event.reason,
        'Clean:',
        event.wasClean,
      );



      if (manuallyClosed || socket !== currentSocket) return;

      snapshotReadySocket = null;
      callbacks.onLockConnection?.(null);
      callbacks.onCursorConnection?.(null);
      remoteCursors.clear();
      callbacks.onCursors?.([]);
      if (event.code === 1003) {
        setStatus('error');

        callbacks.onError?.(
          'Backend rejected the WebSocket message format. Reconnection stopped.',
        );

        return;
      }

      if (retryCount < MAX_RETRIES) {
        setStatus('reconnecting');

        const delay = Math.min(
          1000 * 2 ** retryCount,
          10000,
        );

        retryCount += 1;

        reconnectTimer = setTimeout(() => {
          reconnectTimer = null;
          createSocket();
        }, delay);
      } else {
        setStatus('error');

        callbacks.onError?.(
          'Unable to reconnect after 5 attempts. Please refresh the document.',
        );
      }
    };
  }

  createSocket();

  return () => {
    manuallyClosed = true;

    if (reconnectTimer !== null) {
      clearTimeout(reconnectTimer);
      reconnectTimer = null;
    }

    unsubscribe();

    if (
      socket &&
      socket.readyState !== WebSocket.CLOSED
    ) {
      socket.close();
    }

    callbacks.onStatusChange?.('disconnected');
  };
}





