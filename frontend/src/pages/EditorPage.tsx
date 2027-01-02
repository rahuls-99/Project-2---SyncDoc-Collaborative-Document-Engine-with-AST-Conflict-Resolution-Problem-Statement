import BlockLockIndicator from '../components/BlockLockIndicator';
import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import MemoizedEditorBlock from '../components/MemoizedEditorBlock';
import RemoteCursorOverlay from '../components/RemoteCursorOverlay';
import {
  connectDocumentSync,
  type SyncStatus,
  type PresenceMetadata,
  type YjsSnapshot,
  type LockActionSender,
  type LockSnapshotEntry,
  type LockBroadcastEvent,
  type LockConflictMessage,
  type CursorActionSender,
  type CursorUpdate,
  type RemoteCursor,
} from '../sync/webSocketSync';
import { useParams } from 'react-router-dom';
import hljs from 'highlight.js/lib/core';
import javascript from 'highlight.js/lib/languages/javascript';
import typescript from 'highlight.js/lib/languages/typescript';
import java from 'highlight.js/lib/languages/java';
import python from 'highlight.js/lib/languages/python';
import sql from 'highlight.js/lib/languages/sql';
import json from 'highlight.js/lib/languages/json';
import bash from 'highlight.js/lib/languages/bash';
import html from 'highlight.js/lib/languages/xml';
import css from 'highlight.js/lib/languages/css';
import 'highlight.js/styles/github-dark.css';

hljs.registerLanguage('javascript', javascript);
hljs.registerLanguage('typescript', typescript);
hljs.registerLanguage('java', java);
hljs.registerLanguage('python', python);
hljs.registerLanguage('sql', sql);
hljs.registerLanguage('json', json);
hljs.registerLanguage('bash', bash);
hljs.registerLanguage('html', html);
hljs.registerLanguage('xml', html);
hljs.registerLanguage('css', css);

import authService from '../services/authService';
import documentService, { type VersionSummaryResponse } from '../services/documentService';
import { useEditor } from '../context/EditorContext';

import {
  getYDoc,
  getUndoManager,
  undoDocument,
  redoDocument,
  canUndoDocument,
  canRedoDocument,
  hydrateYDocFromAST,
  type ASTNode as YjsASTNode,
  REMOTE_UPDATE_ORIGIN,
  getDocumentBlocks,
  getASTFromYDoc,
  updateBlockText,
  updateBlockMarks,
  addParagraph,
  addHeading,
  addBlockAfter,
  splitBlockAt,
  mergeWithPreviousParagraph,
  deleteBlock,
  moveBlock,
  updateBlockType,
  updateBlockLevel,
  addCodeBlock,
  updateBlockLanguage,
  addBulletList,
  addListItem,
  updateListItem,
  deleteListItem,
  type ListItem,
} from '../sync/yDocManager';
function getDocumentAST(
  document: Awaited<ReturnType<typeof documentService.getDocument>>,
): YjsASTNode {
  const ast = document.ast;

  if (ast && Array.isArray(ast.children) && ast.children.length > 0) {
    return ast as YjsASTNode;
  }

  const rawContent =
    typeof document.rawContent === 'string'
      ? document.rawContent.trim()
      : '';

  if (rawContent) {
    const parsed = documentService.parseDocumentContent(rawContent);

    if (Array.isArray(parsed.children)) {
      return parsed as YjsASTNode;
    }
  }

  if (ast && Array.isArray(ast.children)) {
    return ast as YjsASTNode;
  }

  throw new Error('Document has neither a valid AST nor usable rawContent.');
}
function EditorPage() {
  const { docId } = useParams<{ docId: string }>();
const [isLocalDemo, setIsLocalDemo] = useState(false);
const [documentRevision, setDocumentRevision] = useState<number | null>(null);
const [canUndo, setCanUndo] = useState(false);
const [canRedo, setCanRedo] = useState(false);
const [isHistoryOpen, setIsHistoryOpen] = useState(false);
const [historyVersions, setHistoryVersions] = useState<VersionSummaryResponse[]>([]);
const [historyLoading, setHistoryLoading] = useState(false);
const [historyError, setHistoryError] = useState('');
const [restoringVersionId, setRestoringVersionId] = useState<string | null>(null);

const loadHistoryVersions = useCallback(async () => {
  if (!docId || isLocalDemo) return;

  setHistoryLoading(true);
  setHistoryError('');

  try {
    const result = await documentService.getDocumentVersions(docId);
    setHistoryVersions(result.content ?? []);
  } catch (error) {
    setHistoryError(
      error instanceof Error ? error.message : 'Unable to load version history.'
    );
  } finally {
    setHistoryLoading(false);
  }
}, [docId, isLocalDemo]);
const handleRestoreVersion = useCallback(async (version: VersionSummaryResponse) => {
  if (!docId || isLocalDemo || restoringVersionId) return;

  const confirmed = window.confirm(
    `Restore version ${version.versionNumber}? The current document will be preserved as a newer version if supported by the backend.`
  );

  if (!confirmed) return;

  setRestoringVersionId(version.versionId);
  setError('');
  setMessage('');

  try {
    await documentService.restoreDocumentVersion(docId, version.versionId);

    const document = await documentService.getDocument(docId);
    const ydoc = getYDoc(docId);

    hydrateYDocFromAST(ydoc, getDocumentAST(document), true);
    setTitle(document.title);
    setDocumentRevision(document.revision);
    setBlocks(getDocumentBlocks(ydoc));

    await loadHistoryVersions();

    setMessage(`Version ${version.versionNumber} restored successfully.`);
    setError('');
  } catch (error) {
    setError(
      error instanceof Error ? error.message : 'Unable to restore this version.'
    );
  } finally {
    setRestoringVersionId(null);
  }
}, [docId, isLocalDemo, restoringVersionId, loadHistoryVersions]);

const [exportFormat, setExportFormat] = useState<'pdf' | 'html'>('pdf');
const [exporting, setExporting] = useState(false);
const [pdfPreviewUrl, setPdfPreviewUrl] = useState<string | null>(null);
const [previewLoading, setPreviewLoading] = useState(false);
const [previewError, setPreviewError] = useState('');

useEffect(() => {
  return () => {
    if (pdfPreviewUrl) URL.revokeObjectURL(pdfPreviewUrl);
  };
}, [pdfPreviewUrl]);

const exportCacheRef = useRef<
  Record<string, { blob: Blob; etag?: string }>
>({});

  const {
    setActiveDocId,
    title,
    setTitle,
    blocks,
    setBlocks,
    loading,
    setLoading,
    saving,
    setSaving,
    error,
    setError,
    message,
    setMessage,
  } = useEditor();
  const handleExport = useCallback(async () => {
    if (!docId || isLocalDemo || exporting) return;

    const cacheKey = `${docId}:${exportFormat}`;

    setExporting(true);
    setError('');
    setMessage('');

    try {
      const cached = exportCacheRef.current[cacheKey];

      const result = await documentService.exportDocument(
        docId,
        exportFormat,
        cached?.etag,
      );

      const blob = result.blob ?? cached?.blob;

      if (!blob) {
        throw new Error('The server returned no export file.');
      }

      exportCacheRef.current[cacheKey] = {
        blob,
        etag: result.etag,
      };

      const downloadUrl = URL.createObjectURL(blob);
      const link = document.createElement('a');

      const safeTitle = (title || 'SyncDoc Document')
        .replace(/[<>:"/\\|?*]/g, '-')
        .trim();

      link.href = downloadUrl;
      link.download = `${safeTitle}.${exportFormat}`;

      document.body.appendChild(link);
      link.click();
      link.remove();

      window.setTimeout(() => {
        URL.revokeObjectURL(downloadUrl);
      }, 1000);

      setMessage(
        `${exportFormat.toUpperCase()} export downloaded successfully.`,
      );
    } catch (exportError) {
      console.error('Document export failed:', exportError);

      setError(
        exportError instanceof Error
          ? exportError.message
          : 'Unable to export this document.',
      );
    } finally {
      setExporting(false);
    }
  }, [
    docId,
    isLocalDemo,
    exporting,
    exportFormat,
    title,
    setError,
    setMessage,
  ]);


  const handlePreviewPdf = useCallback(async () => {
    if (!docId || isLocalDemo || previewLoading) return;

    setPreviewLoading(true);
    setPreviewError('');
    setError('');

    try {
      const cacheKey = `${docId}:pdf`;
      const cached = exportCacheRef.current[cacheKey];

      const result = await documentService.exportDocument(
        docId,
        'pdf',
        cached?.etag,
      );

      const blob = result.blob ?? cached?.blob;

      if (!blob) {
        throw new Error('The server returned no PDF file.');
      }

      exportCacheRef.current[cacheKey] = {
        blob,
        etag: result.etag,
      };

      const previewUrl = URL.createObjectURL(blob);
      setPdfPreviewUrl(previewUrl);
    } catch (previewFailure) {
      console.error('PDF preview failed:', previewFailure);
      setPreviewError(
        previewFailure instanceof Error
          ? previewFailure.message
          : 'Unable to preview this PDF.'
      );
    } finally {
      setPreviewLoading(false);
    }
  }, [docId, isLocalDemo, previewLoading, setError]);
  const [draggedBlockId, setDraggedBlockId] = useState<string | null>(null);
  const draggedBlockIdRef = useRef(draggedBlockId);
  draggedBlockIdRef.current = draggedBlockId;
  const [syncStatus, setSyncStatus] = useState<SyncStatus>('disconnected');
  const [isBrowserOnline, setIsBrowserOnline] = useState(navigator.onLine);

  useEffect(() => {
    const handleOnline = () => setIsBrowserOnline(true);
    const handleOffline = () => setIsBrowserOnline(false);

    window.addEventListener('online', handleOnline);
    window.addEventListener('offline', handleOffline);

    return () => {
      window.removeEventListener('online', handleOnline);
      window.removeEventListener('offline', handleOffline);
    };
  }, []);
  const [presence, setPresence] = useState<PresenceMetadata[]>([]);
  const [currentUserId, setCurrentUserId] = useState<string | null>(null);
  const currentUserIdRef = useRef<string | null>(null);
  currentUserIdRef.current = currentUserId;
  const [currentUserName, setCurrentUserName] = useState('You');
  const [documentLocks, setDocumentLocks] = useState<Map<string, LockSnapshotEntry>>(new Map());
  const [lockConflict, setLockConflict] = useState<string>('');
  const pendingLockRequestsRef = useRef<Set<string>>(new Set());
  const pendingParagraphLockRef = useRef<string | null>(null);
  const toolbarActionRef = useRef(false);
  const [serverConfirmedParagraphId, setServerConfirmedParagraphId] = useState<string | null>(null);

  const [formatSelection, setFormatSelection] = useState<{
    blockId: string;
    start: number;
    end: number;
    direction: 'forward' | 'backward' | 'none';
  } | null>(null);

  const lockSenderRef = useRef<LockActionSender | null>(null);
  const cursorSenderRef = useRef<CursorActionSender | null>(null);
  const [remoteCursors, setRemoteCursors] = useState<RemoteCursor[]>([]);
  const pendingCursorRef = useRef<CursorUpdate | null>(null);
  const cursorTimerRef = useRef<number | null>(null);
  const documentLocksRef = useRef(documentLocks);
  documentLocksRef.current = documentLocks;

  const handleEditorSelection = useCallback((
    blockId: string,
    element: HTMLTextAreaElement,
  ) => {
    const backward = element.selectionDirection === 'backward';
    setFormatSelection({
      blockId,
      start: element.selectionStart,
      end: element.selectionEnd,
      direction: element.selectionDirection,
    });

    pendingCursorRef.current = {
      blockId,
      anchor: backward ? element.selectionEnd : element.selectionStart,
      focus: backward ? element.selectionStart : element.selectionEnd,
      color: '#2563EB',
    };

    if (cursorTimerRef.current !== null) {
      window.clearTimeout(cursorTimerRef.current);
    }

    cursorTimerRef.current = window.setTimeout(() => {
      cursorTimerRef.current = null;
      const sender = cursorSenderRef.current;
      const cursor = pendingCursorRef.current;
      if (sender && cursor) sender.update(cursor);
    }, 75);
  }, []);

  const applyFormattingMark = useCallback((
    type: 'bold' | 'italic' | 'code',
    selectionOverride?: { blockId: string; start: number; end: number }
  ) => {
    const selection = selectionOverride ?? formatSelection;

    if (
      !docId ||
      !selection ||
      selection.start >= selection.end
    ) return;

    const lock = documentLocks.get(selection.blockId);
    if (lock?.ownerId && lock.ownerId !== currentUserId) return;

    const ydoc = getYDoc(docId);
    const block = getDocumentBlocks(ydoc).find(
      (item) => item.id === selection.blockId
    );

    if (!block) return;

    const marks = block.marks ?? [];
    const alreadyMarked = marks.some(
      (mark) =>
        mark.type === type &&
        mark.start <= selection.start &&
        mark.end >= selection.end
    );

    const updatedMarks = alreadyMarked
      ? marks.flatMap((mark) => {
          if (
            mark.type !== type ||
            mark.end <= selection.start ||
            mark.start >= selection.end
          ) return [mark];

          const pieces = [];
          if (mark.start < selection.start) {
            pieces.push({ ...mark, end: selection.start });
          }
          if (mark.end > selection.end) {
            pieces.push({ ...mark, start: selection.end });
          }
          return pieces;
        })
      : [...marks, {
          type,
          start: selection.start,
          end: selection.end,
        }];

    updateBlockMarks(ydoc, selection.blockId, updatedMarks);
    setBlocks(getDocumentBlocks(ydoc));
    setMessage('');
  }, [docId, formatSelection, documentLocks, currentUserId, setBlocks]);

  const handleEditorBlur = useCallback(() => {
    if (cursorTimerRef.current !== null) {
      window.clearTimeout(cursorTimerRef.current);
    }
    cursorTimerRef.current = null;
    pendingCursorRef.current = null;
    cursorSenderRef.current?.clear();
  }, []);

  useEffect(() => {
    let active = true;

    if (docId === 'local-preview') {
      setActiveDocId(docId);
      setIsLocalDemo(true);
      setDocumentRevision(null);
      setTitle('SyncDoc Local Preview');
      setError('');
      setMessage('Local preview is ready. Changes are temporary.');
      setSyncStatus('disconnected');

      const previewDoc = getYDoc(docId);

      if (getDocumentBlocks(previewDoc).length === 0) {
        addHeading(previewDoc, 1);
        addParagraph(previewDoc);
        addCodeBlock(previewDoc, 'javascript');
        addBulletList(previewDoc);

        const initialBlocks = getDocumentBlocks(previewDoc);

        updateBlockText(previewDoc, initialBlocks[0].id, 'Welcome to SyncDoc');
        updateBlockText(previewDoc, initialBlocks[1].id, 'This is a local preview. You can edit blocks without a backend connection.');
        updateBlockText(previewDoc, initialBlocks[2].id, 'const message = "Hello, SyncDoc!";');
      }

      setBlocks(getDocumentBlocks(previewDoc));
      setLoading(false);

      return () => {
        active = false;
      };
    }

    authService.getCurrentUser()
      .then((user: {
        userId?: string;
        email?: string;
        fullName?: string;
        name?: string;
      }) => {
        if (!active) return;
        setCurrentUserId(user.userId || user.email || null);
        setCurrentUserName(user.fullName || user.name || user.email || 'You');
      })
      .catch((error) => {
        console.error('[SyncDoc] Unable to identify current lock owner:', error);
      });

    return () => {
      active = false;
    };
  }, []);

  useEffect(() => {
    if (!currentUserId || !isBrowserOnline) return;

    const heartbeatTimer = window.setInterval(() => {
      const sender = lockSenderRef.current;
      if (!sender) return;

      documentLocksRef.current.forEach((lock, blockId) => {
        if (
          lock.ownerId === currentUserId &&
          typeof lock.lockToken === 'string' &&
          lock.lockToken.length > 0
        ) {
          sender('LOCK_HEARTBEAT', {
            blockId,
            lockToken: lock.lockToken,
          });
        }
      });
    }, 10000);

    return () => {
      window.clearInterval(heartbeatTimer);
    };
  }, [currentUserId, isBrowserOnline]);
const pendingEditorSelectionRef = useRef<{ id: string; start: number; end: number; direction: 'forward' | 'backward' | 'none' } | null>(null);

  useEffect(() => {
    if (!docId) {
      setError('Document ID is missing.');
      setLoading(false);
      return;
    }

    let active = true;

    if (docId === 'local-preview') {
      return () => {
        active = false;
      };
    }

    setActiveDocId(docId);
    setLoading(true);
    setError('');
    setMessage('');
    setIsLocalDemo(false);
    setDocumentRevision(null);

    const ydoc = getYDoc(docId);

    const cleanup = connectDocumentSync(docId, ydoc, 0, {
      onLockConnection: (sender) => {
        if (active) lockSenderRef.current = sender;
      },

      onCursorConnection: (sender) => {
        if (active) cursorSenderRef.current = sender;
      },

      onCursors: (cursors) => {
        if (active) setRemoteCursors(cursors);
      },

      onLockSnapshot: (locks) => {
        if (!active) return;

        setDocumentLocks((previous) => {
          const next = new Map(previous);
          const now = Date.now();

          locks.forEach((lock) => {
            const blockId = lock.blockId || lock.key?.blockId;
            if (!blockId) return;

            if (
              lock.expiresAt &&
              Date.parse(lock.expiresAt) <= now
            ) {
              next.delete(blockId);
              return;
            }

            next.set(blockId, { ...lock, blockId });
          });

          for (const [blockId, lock] of next) {
            if (
              lock.expiresAt &&
              Date.parse(lock.expiresAt) <= now
            ) {
              next.delete(blockId);
            }
          }

          documentLocksRef.current = next;
          return next;
        });
      },
      onLockEvent: (event: LockBroadcastEvent) => {
        if (!active || !event.blockId) return;
        pendingLockRequestsRef.current.delete(event.blockId);

        setDocumentLocks((previous) => {
          const next = new Map(previous);

          if (event.type === 'RELEASED' || event.type === 'EXPIRED') {
            next.delete(event.blockId);
          } else if (event.type === 'LOCKED' || event.type === 'RENEWED') {
            if (event.ownerId === currentUserIdRef.current) { setLockConflict(''); setMessage(''); }
            next.set(event.blockId, {
              blockId: event.blockId,
              ownerId: event.ownerId,
              lockToken: event.lockToken,
              version: event.version,
              expiresAt: event.expiresAt,
            });
          }

          documentLocksRef.current = next;
          return next;
        });
      },

      onLockConflict: (conflict: LockConflictMessage) => {
        if (!active) return;

        const message = conflict.message || 'This block is locked by another user.';
        setLockConflict(message);
        setMessage(message);

        const currentLock = conflict.currentLock;
        const blockId = currentLock?.blockId || currentLock?.key?.blockId;
        if (blockId) pendingLockRequestsRef.current.delete(blockId);

        if (blockId && currentLock) {
          const isExpired = Boolean(currentLock.expiresAt && Date.parse(currentLock.expiresAt) <= Date.now());
          setDocumentLocks((previous) => {
            const next = new Map(previous);
            if (isExpired) { next.delete(blockId); } else { next.set(blockId, { ...currentLock, blockId }); }
            documentLocksRef.current = next;
            return next;
          });
        }
      },

      onStatusChange: (status) => {
        if (!active) return;

        setSyncStatus(status);

        if (status !== 'synced') {
          setPresence([]);
          setRemoteCursors([]);
        }

        if (status === 'error') {
          setLoading(false);
        }
      },

      onPresence: (users) => {
        if (active) setPresence(users);
      },

      onError: (errorMessage) => {
        if (!active) return;

        setError(errorMessage);
        setLoading(false);
      },

      onDocumentUpdated: async () => {
        if (!active) return;

        try {
          const document = await documentService.getDocument(docId);

          if (!active) return;

          const documentAST = getDocumentAST(document);

          hydrateYDocFromAST(ydoc, documentAST, true);

          const pendingBlockId = pendingParagraphLockRef.current;
          if (pendingBlockId) {
            pendingParagraphLockRef.current = null;
            setMessage('Paragraph confirmed.');
          }

          setTitle(document.title);
          setDocumentRevision(document.revision);
          setBlocks(getDocumentBlocks(ydoc));
          setMessage('Document updated from another tab.');
          setError('');
        } catch (error) {
          if (!active) return;

          setError(
            error instanceof Error
              ? error.message
              : 'Unable to refresh the updated document.',
          );
        }
      },
      onSnapshot: async (snapshot: YjsSnapshot) => {
        if (!active) return;

        try {
          const document = await documentService.getDocument(docId);

          if (!active) return;

          const documentAST = getDocumentAST(document);

          setTitle(document.title);
          setDocumentRevision(document.revision);

          const currentBlocks = getDocumentBlocks(ydoc);

          if (
            currentBlocks.length === 0 &&
            Array.isArray(documentAST.children) &&
            documentAST.children.length > 0
          ) {
            hydrateYDocFromAST(
              ydoc,
              documentAST,
              true,
            );
          }

          const loadedBlocks = getDocumentBlocks(ydoc);
          setBlocks(loadedBlocks);

          if (loadedBlocks.length > 0) {
            setMessage('Document synchronized successfully.');
          } else if (!snapshot.initialized && !snapshot.shouldInitialize) {
            setMessage('Waiting for the elected tab to initialize the document.');
          } else {
            setMessage('Document is empty and ready for editing.');
          }

          setLoading(false);

          console.log('[SyncDoc] Snapshot initialization decision:', {
            initialized: snapshot.initialized,
            shouldInitialize: snapshot.shouldInitialize,
            latestSequence: snapshot.latestSequence,
          });
        } catch (error) {
          if (!active) return;

          setError(
            error instanceof Error
              ? error.message
              : 'Unable to load the document after synchronization.',
          );

          setLoading(false);
        }
      },
    });

    return () => {
      active = false;
      if (cursorTimerRef.current !== null) {
        window.clearTimeout(cursorTimerRef.current);
      }
      cursorTimerRef.current = null;
      pendingCursorRef.current = null;
      documentLocksRef.current.forEach((lock, blockId) => {
        if (
          lock.ownerId === currentUserIdRef.current &&
          typeof lock.lockToken === 'string' &&
          lock.lockToken.length > 0
        ) {
          lockSenderRef.current?.('LOCK_RELEASE', {
            blockId,
            lockToken: lock.lockToken,
          });
        }
      });
      lockSenderRef.current = null;
      cursorSenderRef.current = null;
      setRemoteCursors([]);
      cleanup();
    };
  }, [
    docId,
    setActiveDocId,
    setTitle,
    setBlocks,
    setLoading,
    setError,
    setMessage,
  ]);
  useEffect(() => {
    if (!docId) {
      setCanUndo(false);
      setCanRedo(false);
      return;
    }

    const ydoc = getYDoc(docId);
    const undoManager = getUndoManager(ydoc);

    const updateUndoState = () => {
      setCanUndo(canUndoDocument(ydoc));
      setCanRedo(canRedoDocument(ydoc));
    };

    undoManager.on('stack-item-added', updateUndoState);
    undoManager.on('stack-item-popped', updateUndoState);
    undoManager.on('stack-cleared', updateUndoState);
    updateUndoState();

    return () => {
      undoManager.off('stack-item-added', updateUndoState);
      undoManager.off('stack-item-popped', updateUndoState);
      undoManager.off('stack-cleared', updateUndoState);
    };
  }, [docId]);
  useEffect(() => {
    if (!docId || isLocalDemo) return;

    const ydoc = getYDoc(docId);

    const handleRemoteUpdate = (_update: Uint8Array, origin: unknown) => {
      if (origin !== REMOTE_UPDATE_ORIGIN) return;

      const activeElement = document.activeElement;

      if (activeElement instanceof HTMLTextAreaElement && activeElement.id) {
        pendingEditorSelectionRef.current = {
          id: activeElement.id,
          start: activeElement.selectionStart,
          end: activeElement.selectionEnd,
          direction: activeElement.selectionDirection,
        };
      }

      setBlocks(getDocumentBlocks(ydoc));
    };

    ydoc.on('update', handleRemoteUpdate);

    return () => {
      ydoc.off('update', handleRemoteUpdate);
    };
  }, [docId, isLocalDemo, setBlocks]);

  useLayoutEffect(() => {
    const selection = pendingEditorSelectionRef.current;
    if (!selection) return;

    const editor = document.getElementById(selection.id);

    if (!(editor instanceof HTMLTextAreaElement)) {
      pendingEditorSelectionRef.current = null;
      return;
    }

    if (document.activeElement !== editor) {
      pendingEditorSelectionRef.current = null;
      return;
    }

    const length = editor.value.length;
    const start = Math.min(selection.start, length);
    const end = Math.min(selection.end, length);

    editor.setSelectionRange(
      Math.min(start, end),
      Math.max(start, end),
      selection.direction,
    );

    pendingEditorSelectionRef.current = null;
  }, [blocks]);

  const refreshBlocks = useCallback(() => {
    if (!docId) return;

    setBlocks(getDocumentBlocks(getYDoc(docId)));
    setMessage('');
    setError('');
  }, [docId]);

  const handleAcquireBlockLock = useCallback((blockId: string) => {
    if (!isBrowserOnline) {
      setLockConflict('Cannot acquire a block lock while offline.');
      return;
    }

    const existingLock = documentLocksRef.current.get(blockId);

    if (
      existingLock?.ownerId === currentUserIdRef.current ||
      (existingLock?.ownerId && existingLock.ownerId !== currentUserIdRef.current) ||
      pendingLockRequestsRef.current.has(blockId)
    ) {
      return;
    }

    const sender = lockSenderRef.current;

    if (!sender) {
      setLockConflict('Lock connection is not ready. Please try again.');
      return;
    }

    pendingLockRequestsRef.current.add(blockId);
    const sent = sender('LOCK_ACQUIRE', { blockId });

    if (sent) {
      setLockConflict('');
      setMessage('Lock request sent. Waiting for confirmation...');
    } else {
      pendingLockRequestsRef.current.delete(blockId);
      setLockConflict('Unable to send lock request. Check the connection.');
    }
  }, [isBrowserOnline]);

  useEffect(() => {
    if (!serverConfirmedParagraphId) return;

    handleAcquireBlockLock(serverConfirmedParagraphId);
    setServerConfirmedParagraphId(null);
  }, [serverConfirmedParagraphId, handleAcquireBlockLock]);

  const handleReleaseBlockLock = useCallback((blockId: string) => {
    pendingLockRequestsRef.current.delete(blockId);
    const lock = documentLocksRef.current.get(blockId);

    if (
      lock?.ownerId !== currentUserIdRef.current ||
      typeof lock.lockToken !== 'string' ||
      !lock.lockToken
    ) {
      return;
    }

    lockSenderRef.current?.('LOCK_RELEASE', {
      blockId,
      lockToken: lock.lockToken,
    });
  }, []);
  const handleBlockChange = useCallback((blockId: string, text: string) => {
    if (!docId) return;

    updateBlockText(getYDoc(docId), blockId, text);
    setBlocks(getDocumentBlocks(getYDoc(docId)));
    setMessage('');
  }, [docId]);

function handleAddParagraph() {
  if (!docId) return;

  try {
    const ydoc = getYDoc(docId);
    const previousIds = new Set(getDocumentBlocks(ydoc).map((block) => block.id));

    addParagraph(ydoc);

    const updatedBlocks = getDocumentBlocks(ydoc);
    const newBlock = updatedBlocks.find((block) => !previousIds.has(block.id));

    setBlocks(updatedBlocks);
    setMessage(`Paragraph added. Total blocks: ${updatedBlocks.length}`);
    setError('');

    if (newBlock) {
      pendingParagraphLockRef.current = newBlock.id;
      setMessage('Paragraph added. Waiting for server confirmation...');
    }
  } catch (error) {
    console.error('Failed to add paragraph:', error);
    setError('Could not add paragraph.');
  }
}

  const handleAddHeading = useCallback(() => {
    if (!docId) return;
    addHeading(getYDoc(docId), 2);
    refreshBlocks();
  }, [docId, refreshBlocks]);

  const handleAddCodeBlock = useCallback(() => {
    if (!docId) return;
    addCodeBlock(getYDoc(docId), 'javascript');
    refreshBlocks();
  }, [docId, refreshBlocks]);

  const handleAddBulletList = useCallback(() => {
    if (!docId) return;
    addBulletList(getYDoc(docId));
    refreshBlocks();
  }, [docId, refreshBlocks]);

  const handleAddBlockAfter = useCallback((blockId: string) => {
    if (!docId) return;
    addBlockAfter(getYDoc(docId), blockId, 'paragraph');
    refreshBlocks();
  }, [docId, refreshBlocks]);

  const handleHeadingLevelChange = useCallback((blockId: string, level: number) => {
    if (!docId) return;
    updateBlockLevel(getYDoc(docId), blockId, level);
    refreshBlocks();
  }, [docId, refreshBlocks]);

  const handleLanguageChange = useCallback((blockId: string, language: string) => {
    if (!docId) return;
    updateBlockLanguage(getYDoc(docId), blockId, language);
    refreshBlocks();
  }, [docId, refreshBlocks]);

  const handleAddListItem = useCallback((blockId: string) => {
    if (!docId) return;
    addListItem(getYDoc(docId), blockId);
    refreshBlocks();
  }, [docId, refreshBlocks]);

  const handleListItemChange = useCallback((blockId: string, itemId: string, text: string) => {
    if (!docId) return;
    updateListItem(getYDoc(docId), blockId, itemId, text);
    setBlocks(getDocumentBlocks(getYDoc(docId)));
    setMessage('');
  }, [docId]);

  const handleListItemBackspace = useCallback((blockId: string, itemId: string, items: ListItem[]) => {
    if (!docId) return;
    const ydoc = getYDoc(docId);

    if (items.length > 1) {
      deleteListItem(ydoc, blockId, itemId);
    } else {
      updateBlockType(ydoc, blockId, 'paragraph');
      updateBlockText(ydoc, blockId, '');
    }

    refreshBlocks();
  }, [docId, refreshBlocks]);

  const handleDeleteBlock = useCallback((blockId: string) => {
    if (!docId) return;
    deleteBlock(getYDoc(docId), blockId);
    refreshBlocks();
  }, [docId, refreshBlocks]);

  const handleMoveBlock = useCallback((blockId: string, direction: -1 | 1) => {
    if (!docId) return;
    moveBlock(getYDoc(docId), blockId, direction);
    refreshBlocks();
  }, [docId, refreshBlocks]);

  const handleDragStart = useCallback((blockId: string) => {
    setDraggedBlockId(blockId);
  }, []);

  const handleDragOver = useCallback((event: React.DragEvent<HTMLDivElement>) => {
    event.preventDefault();
  }, []);

  const handleDrop = useCallback((targetBlockId: string) => {
    const currentDraggedBlockId = draggedBlockIdRef.current;

    if (!docId || !currentDraggedBlockId || currentDraggedBlockId === targetBlockId) {
      setDraggedBlockId(null);
      return;
    }

    const ydoc = getYDoc(docId);
    const currentBlocks = getDocumentBlocks(ydoc);
    const fromIndex = currentBlocks.findIndex(
      (block) => block.id === currentDraggedBlockId,
    );
    const toIndex = currentBlocks.findIndex(
      (block) => block.id === targetBlockId,
    );

    if (fromIndex !== -1 && toIndex !== -1) {
      const direction: -1 | 1 = fromIndex < toIndex ? 1 : -1;

      for (let step = 0; step < Math.abs(toIndex - fromIndex); step += 1) {
        moveBlock(ydoc, currentDraggedBlockId, direction);
      }

      refreshBlocks();
    }

    setDraggedBlockId(null);
  }, [docId, refreshBlocks]);
  const handleBlockTypeChange = useCallback((blockId: string, type: string) => {
    if (!docId) return;
    updateBlockType(getYDoc(docId), blockId, type, 2);
    refreshBlocks();
  }, [docId, refreshBlocks]);

  const getHighlightedCode = useCallback((code: string, language: string) => {
    if (!code) return '';

    if (hljs.getLanguage(language)) {
      return hljs.highlight(code, { language }).value;
    }

    return hljs.highlightAuto(code).value;
  }, []);

  async function handleSave() {
    if (!docId) return;

    try {
      setSaving(true);
      setError('');
      setMessage('');

      const ast = getASTFromYDoc(getYDoc(docId));
      const savedDocument = await documentService.updateDocument(docId, title, ast);
      setDocumentRevision(savedDocument.revision);

      setMessage('Document saved successfully.');
    } catch (err) {
      const status = (err as { response?: { status?: number } })?.response?.status;

      if (status === 409) {
        setError(
          'This document has changed since you opened it. Your local edits are preserved. Please refresh and retry.',
        );
      } else {
        setError(
          err instanceof Error
            ? err.message
            : 'Unable to save the document.',
        );
      }
    } finally {
      setSaving(false);
    }
  }

   function renderNestedBlocks(children: unknown[]) {
    const nestedBlocks = (Array.isArray(children) ? children : [])
      .filter((child) => child && typeof child === 'object')
      .map((child) => {
        const candidate = child as Record<string, unknown>;

        return {
          id:
            typeof candidate.id === 'string'
              ? candidate.id
              : `nested-${Math.random().toString(36).slice(2)}`,
          type:
            typeof candidate.type === 'string'
              ? candidate.type
              : 'paragraph',
          text:
            typeof candidate.text === 'string'
              ? candidate.text
              : typeof candidate.content === 'string'
                ? candidate.content
                : typeof candidate.code === 'string'
                  ? candidate.code
                  : '',
          language:
            typeof candidate.language === 'string'
              ? candidate.language
              : 'javascript',
          level:
            typeof candidate.level === 'number'
              ? candidate.level
              : 1,
          children: Array.isArray(candidate.children)
            ? candidate.children
            : [],
        };
      });

    return nestedBlocks.map((nested, index) => {
      const isList =
        nested.type === 'list' || nested.type === 'bullet_list';

      const content = (
        <textarea
          id={`block-${nested.id}`}
          value={nested.text}
          onChange={(event) =>
            handleBlockChange(nested.id, event.target.value)
          }
          rows={nested.type === 'code_block' ? 5 : 2}
          aria-label={`${nested.type} content`}
          style={{
            width: '100%',
            fontFamily:
              nested.type === 'code_block' ? 'monospace' : 'inherit',
          }}
        />
      );

      return (
        <div
          key={nested.id}
          style={{
            marginLeft: '24px',
            marginTop: '12px',
            padding: '12px',
            borderLeft: '3px solid #888',
          }}
        >
          {isList ? (
            <>
              <h4>List</h4>
              <ul>
                {renderNestedBlocks(nested.children)}
              </ul>
            </>
          ) : nested.type === 'list_item' ? (
            <li>
              {content}
              {renderNestedBlocks(nested.children)}
            </li>
          ) : nested.type === 'heading' ? (
            <>
              <h3>Heading</h3>
              {content}
            </>
          ) : nested.type === 'code_block' ? (
            <>
              <h4>Code Block ({nested.language})</h4>
              {content}
            </>
          ) : nested.type === 'quote' ? (
            <blockquote>
              {content}
              {renderNestedBlocks(nested.children)}
            </blockquote>
          ) : (
            <>
              <h4>{nested.type}</h4>
              {content}
              {renderNestedBlocks(nested.children)}
            </>
          )}

          {!isList && (
            <div>
              <button
                type="button"
                onClick={() => handleMoveBlock(nested.id, -1)}
                disabled={index === 0}
              >
                Move Up
              </button>

              <button
                type="button"
                onClick={() => handleMoveBlock(nested.id, 1)}
                disabled={index === nestedBlocks.length - 1}
              >
                Move Down
              </button>

              <button
                type="button"
                onClick={() => handleDeleteBlock(nested.id)}
              >
                Delete Block
              </button>

              <button
                type="button"
                onClick={() => handleAddBlockAfter(nested.id)}
              >
                Add Paragraph Below
              </button>
            </div>
          )}
        </div>
      );
    });
  }
  return (
    <main style={{ width: '100%', maxWidth: '100%', minWidth: 0, boxSizing: 'border-box', overflowX: 'hidden', padding: 'clamp(10px, 2vw, 24px)' }}>
      <h1>Document Editor</h1>
      {(!isBrowserOnline || syncStatus === 'reconnecting') && (
        <div
          role="alert"
          style={{
            padding: '10px 14px',
            margin: '12px 0',
            borderRadius: '6px',
            backgroundColor: '#fff4e5',
            color: '#8a4b08',
            border: '1px solid #f5c26b',
          }}
        >
          Connection lost - blocks are read-only while reconnecting.
        </div>
      )}
      {isBrowserOnline && syncStatus === 'synced' && (
        <p role="status">Connection restored. Document is synced.</p>
      )}
      <p role="status">Synchronization: {isLocalDemo ? 'Local only' : syncStatus}</p>
      {presence.length > 0 && (
        <div
          role="status"
          aria-label="Online users"
          style={{ display: 'flex', alignItems: 'center', gap: '8px', flexWrap: 'wrap' }}
        >
          <span>Online:</span>
          {presence.slice(0, 4).map((user, index) => {
            const name = user.fullName || user.userName || user.email || user.userId || 'User';
            const initials = name
              .split(/[\s@._-]+/)
              .filter(Boolean)
              .slice(0, 2)
              .map((part) => part[0].toUpperCase())
              .join('');

            return (
              <span
                key={user.sessionId || user.userId || user.email || `${name}-${index}`}
                title={name}
                style={{
                  display: 'inline-flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  width: '30px',
                  height: '30px',
                  borderRadius: '50%',
                  background: user.color || '#52647a',
                  color: '#fff',
                  fontSize: '12px',
                  fontWeight: 600,
                }}
              >
                {initials}
              </span>
            );
          })}
          {presence.length > 4 && <span>+{presence.length - 4}</span>}
        </div>
      )}
{isLocalDemo && (
  <p role="status">Local Demo Mode - changes are temporary and will not be saved.</p>
)}
      <p>Document ID: {docId}</p>

      {loading && <p>Loading document...</p>}
      {error && <p role="alert">{error}</p>}
      {lockConflict && <p role="alert" style={{ maxWidth: '100%', minWidth: 0, overflowWrap: 'anywhere', boxSizing: 'border-box' }}>{lockConflict}</p>}
      {message && <p role="status">{message}</p>}

      {!loading && (
        <section>
          <label htmlFor="document-title">Document title</label>
          <p>Revision: {documentRevision ?? "Not available"}</p>
          <input
            id="document-title"
            value={title}
            onChange={(event) => {
              setTitle(event.target.value);
              setMessage('');
            }}
          />

          <h2>Document Content</h2>

          <div style={{ display: 'flex', flexWrap: 'wrap', gap: '8px', minWidth: 0 }}>
            <button
              type="button"
              onClick={() => {
                if (!docId) return;
                undoDocument(getYDoc(docId));
                setBlocks(getDocumentBlocks(getYDoc(docId)));
              }}
              disabled={!canUndo}
            >
              Undo
            </button>

            <button
              type="button"
              onClick={() => {
                if (!docId) return;
                redoDocument(getYDoc(docId));
                setBlocks(getDocumentBlocks(getYDoc(docId)));
              }}
              disabled={!canRedo}
            >
              Redo
            </button>
            <button
              type="button"
              onClick={() => setIsHistoryOpen(true)}
              aria-expanded={isHistoryOpen}
              aria-controls="syncdoc-history-drawer"
            >
              History
            </button>
            <button type="button" onClick={handleAddHeading}>
              Add Heading
            </button>

           <button
  type="button"
  onMouseDown={() => { toolbarActionRef.current = true; }}
  onClick={() => {
    console.log('Toolbar Add Paragraph clicked');
    handleAddParagraph();
  }}
>
  Add Paragraph
</button>

            <button type="button" onClick={handleAddCodeBlock}>
              Insert Code Block
            </button>

            <button type="button" onClick={handleAddBulletList}>
              Insert Bullet List
            </button>
          </div>

          {blocks.length === 0 ? (
            <p>This document has no content blocks yet.</p>
          ) : (
            blocks.map((block, index) => {
              const listItems = (block.children ?? []) as ListItem[];
              const language = block.language ?? 'javascript';
              const blockLock = documentLocks.get(block.id);
              const isLockedByOther = Boolean(
                blockLock?.ownerId &&
                blockLock.ownerId !== currentUserId
              );
              const isLockedByMe = Boolean(
                blockLock?.ownerId &&
                blockLock.ownerId === currentUserId
              );
              const lockOwnerName = isLockedByMe
                ? currentUserName
                : blockLock?.ownerId || 'Another user';

              return (
                <MemoizedEditorBlock
                  key={block.id}
                  block={block}
                  index={index}
                  isDragged={draggedBlockId === block.id}
                  isLocked={isLockedByOther}
                  lockOwnerId={blockLock?.ownerId ?? null}
                  currentUserId={currentUserId}
                  docId={docId}
                >
                <div
                  key={block.id}
                  id={`editor-block-${block.id}`}
                  onFocusCapture={() => handleAcquireBlockLock(block.id)}
                  onBlurCapture={(event) => {
                    const blockElement = event.currentTarget;
                    window.setTimeout(() => { const isToolbarClick = toolbarActionRef.current; toolbarActionRef.current = false; if (isToolbarClick) return; if (!blockElement.contains(document.activeElement)) { handleReleaseBlockLock(block.id); } }, 0);
                  }}
                  draggable={isLockedByMe}
                  onDragStart={() => isLockedByMe && handleDragStart(block.id)}
                  onDragOver={isLockedByMe ? handleDragOver : undefined}
                  onDrop={() => isLockedByMe && handleDrop(block.id)}
                  onDragEnd={() => setDraggedBlockId(null)}
                  style={{
                    opacity: draggedBlockId === block.id ? 0.5 : 1,
                    position: 'relative',
                    border: draggedBlockId === block.id
                      ? '2px dashed #888'
                      : isLockedByOther
                        ? '2px solid #e09a35'
                        : isLockedByMe
                          ? '2px solid #299d68'
                          : '1px solid transparent',
                    borderRadius: '8px',
                    padding: '8px',
                  }}
                >
                  <h3>Block {index + 1}</h3>
                  <small style={{ display: 'block', padding: '6px', background: '#fff3cd', color: '#333' }}>
                    Debug - My ID: {currentUserId ?? 'NULL'} | Lock Owner: {blockLock?.ownerId ?? 'NULL'} | Mine: {String(isLockedByMe)}
                  </small>
            <button
              type="button"
              onClick={() => handleAcquireBlockLock(block.id)}
              disabled={Boolean(blockLock?.ownerId && !isLockedByMe)}
            >
              {isLockedByMe
                ? 'Lock acquired'
                : blockLock
                  ? 'Locked by another user'
                  : 'Lock to edit'}
            </button>
            {isLockedByOther && (
              <BlockLockIndicator lockedBy={lockOwnerName} />
            )}
            {(block.type === 'paragraph' || block.type === 'heading') && (
              <div
                role="toolbar"
                aria-label="Text formatting"
                style={{ display: 'flex', gap: '6px', margin: '10px 0' }}
              >
                {(['bold', 'italic', 'code'] as const).map((format) => {
                  const active = Boolean(
                    formatSelection?.blockId === block.id &&
                    formatSelection.start < formatSelection.end &&
                    (block.marks ?? []).some(
                      (mark) =>
                        mark.type === format &&
                        mark.start <= formatSelection.start &&
                        mark.end >= formatSelection.end
                    )
                  );

                  return (
                    <button
                      key={format}
                      type="button"
                      disabled={
                        isLockedByOther ||
                        formatSelection?.blockId !== block.id ||
                        !formatSelection ||
                        formatSelection.start >= formatSelection.end
                      }
                      aria-pressed={active}
                      onMouseDown={(event) => event.preventDefault()}
                      onClick={() => applyFormattingMark(format)}
                      style={{
                        fontWeight: active ? 'bold' : 'normal',
                        background: active ? '#dbeafe' : undefined,
                      }}
                    >
                      {format === 'bold' ? 'Bold' :
                       format === 'italic' ? 'Italic' : 'Inline Code'}
                    </button>
                  );
                })}
              </div>
            )}

            <fieldset style={{ border: 0, padding: 0, margin: 0, minWidth: 0 }}>

                  {(block.type === 'paragraph' ||
                    block.type === 'heading') && (
                    <>
                      <label htmlFor={`type-${block.id}`}>
                        Block type
                      </label>

                      <select
                        id={`type-${block.id}`}
                        value={block.type}
                        onChange={(event) =>
                          handleBlockTypeChange(
                            block.id,
                            event.target.value,
                          )
                        }
                      >
                        <option value="paragraph">Paragraph</option>
                        <option value="heading">Heading</option>
                      </select>
                    </>
                  )}

                  {block.type === 'heading' && (
                    <>
                      <label htmlFor={`level-${block.id}`}>
                        Heading level
                      </label>

                      <select
                        id={`level-${block.id}`}
                        value={block.level ?? 2}
                        onChange={(event) =>
                          handleHeadingLevelChange(
                            block.id,
                            Number(event.target.value),
                          )
                        }
                      >
                        <option value={1}>H1</option>
                        <option value={2}>H2</option>
                        <option value={3}>H3</option>
                      </select>
                    </>
                  )}

                  {(block.type === 'paragraph' ||
                    block.type === 'heading') && (
                    <>
                      <label htmlFor={`block-${block.id}`}>
                        {block.type === 'heading'
                          ? `Heading (Level ${block.level ?? 2})`
                          : 'Paragraph content'}
                      </label>

                      <textarea
                        id={`block-${block.id}`}
                        value={block.text}
                        placeholder={block.type === 'heading' ? 'Enter a heading...' : "Type '/' or start writing..."}
                        style={{
                          minHeight: '72px',
                          width: '100%',
                          boxSizing: 'border-box',
                          resize: 'vertical',
                        }}
                        readOnly={!isLockedByMe}
                        onSelect={(event) => handleEditorSelection(block.id, event.currentTarget)}
                        onKeyUp={(event) => handleEditorSelection(block.id, event.currentTarget)}
                        onMouseUp={(event) => handleEditorSelection(block.id, event.currentTarget)}
                        onBlur={handleEditorBlur}
                        onChange={(event) =>
                          handleBlockChange(
                            block.id,
                            event.target.value,
                          )
                        }
                        onKeyDown={(event) => {
                          if (!docId) return;

                          const key = event.key.toLowerCase();
                          const modifier = event.ctrlKey || event.metaKey;

                          if (!isLockedByOther && modifier && key === 'z') {
                            event.preventDefault();
                            if (event.shiftKey) {
                              redoDocument(getYDoc(docId));
                            } else {
                              undoDocument(getYDoc(docId));
                            }
                            setBlocks(getDocumentBlocks(getYDoc(docId)));
                            return;
                          }

                          if (!isLockedByOther && modifier && key === 'y') {
                            event.preventDefault();
                            redoDocument(getYDoc(docId));
                            setBlocks(getDocumentBlocks(getYDoc(docId)));
                            return;
                          }
                          if (
                            !isLockedByOther &&
                            (event.ctrlKey || event.metaKey) &&
                            ['b', 'i', 'x'].includes(event.key.toLowerCase()) &&
                            (event.key.toLowerCase() !== 'x' || event.shiftKey)
                          ) {
                            event.preventDefault();

                            const key = event.key.toLowerCase();
                            const format = key === 'b' ? 'bold' : key === 'i' ? 'italic' : 'code';
                            const editor = event.currentTarget;

                            applyFormattingMark(format, {
                              blockId: block.id,
                              start: editor.selectionStart,
                              end: editor.selectionEnd,
                            });
                          }

                                                    if (
                            event.currentTarget.selectionStart === event.currentTarget.selectionEnd &&
                            (
                              (event.key === 'ArrowUp' &&
                                !event.currentTarget.value.slice(0, event.currentTarget.selectionStart).includes('\n')) ||
                              (event.key === 'ArrowDown' &&
                                !event.currentTarget.value.slice(event.currentTarget.selectionEnd).includes('\n'))
                            )
                          ) {
                            const movingUp = event.key === 'ArrowUp';
                            const targetBlock = blocks[index + (movingUp ? -1 : 1)];

                            if (targetBlock) {
                              event.preventDefault();
                              const targetId = targetBlock.type === 'code_block'
                                ? `code-${targetBlock.id}`
                                : `block-${targetBlock.id}`;

                              window.requestAnimationFrame(() => {
                                const targetEditor = document.getElementById(targetId) as HTMLTextAreaElement | null;
                                if (targetEditor) {
                                  targetEditor.focus();
                                  const position = movingUp ? targetEditor.value.length : 0;
                                  targetEditor.setSelectionRange(position, position);
                                }
                              });
                            }
                          }
if (!isLockedByOther && event.key === 'Enter' && !event.shiftKey) {
                            event.preventDefault();
                            const newBlockId = splitBlockAt(
                              getYDoc(docId),
                              block.id,
                              event.currentTarget.selectionStart
                            );
                            if (!newBlockId) return;

                            setBlocks(getDocumentBlocks(getYDoc(docId)));
                            window.requestAnimationFrame(() => {
                              const editor = document.getElementById(
                                `block-${newBlockId}`
                              ) as HTMLTextAreaElement | null;
                              editor?.focus();
                              editor?.setSelectionRange(0, 0);
                            });
                          }

                          if (
                            !isLockedByOther && event.key === 'Backspace' &&
                            block.type === 'paragraph' &&
                            event.currentTarget.selectionStart === 0 &&
                            event.currentTarget.selectionEnd === 0
                          ) {
                            const merged = mergeWithPreviousParagraph(
                              getYDoc(docId),
                              block.id
                            );
                            if (!merged) return;

                            event.preventDefault();
                            setBlocks(getDocumentBlocks(getYDoc(docId)));
                            window.requestAnimationFrame(() => {
                              const editor = document.getElementById(
                                `block-${merged.blockId}`
                              ) as HTMLTextAreaElement | null;
                              editor?.focus();
                              editor?.setSelectionRange(
                                merged.cursorOffset,
                                merged.cursorOffset
                              );
                            });
                          }
                        }}
                        rows={block.type === 'heading' ? 2 : 4}
                      />
                      <RemoteCursorOverlay
                        blockId={block.id}
                        textareaId={`block-${block.id}`}
                        cursors={[...remoteCursors.filter((cursor) => cursor.blockId === block.id && cursor.userId !== currentUserId)]}
                      />
                    </>
                  )}

                  {block.type === 'code_block' && (
                    <div>
                      <label htmlFor={`language-${block.id}`}>
                        Programming language
                      </label>

                      <select
                        id={`language-${block.id}`}
                        value={language}
                        onChange={(event) =>
                          handleLanguageChange(
                            block.id,
                            event.target.value,
                          )
                        }
                      >
                        <option value="javascript">JavaScript</option>
                        <option value="typescript">TypeScript</option>
                        <option value="java">Java</option>
                        <option value="python">Python</option>
                        <option value="sql">SQL</option>
                        <option value="json">JSON</option>
                        <option value="bash">Bash</option>
                        <option value="html">HTML</option>
                        <option value="css">CSS</option>
                        <option value="xml">XML</option>
                      </select>

                      <label htmlFor={`code-${block.id}`}>
                        Code editor
                      </label>

                      <textarea
                        id={`code-${block.id}`} readOnly={!isLockedByMe}
                        value={block.text}
                        onSelect={(event) => handleEditorSelection(block.id, event.currentTarget)}
                        onKeyUp={(event) => handleEditorSelection(block.id, event.currentTarget)}
                        onMouseUp={(event) => handleEditorSelection(block.id, event.currentTarget)}
                        onBlur={handleEditorBlur}
                        onChange={(event) =>
                          handleBlockChange(
                            block.id,
                            event.target.value,
                          )
                        }
                                                onKeyDown={(event) => {
                          if (!docId) return;
                          if (
                            event.currentTarget.selectionStart === event.currentTarget.selectionEnd &&
                            (
                              (event.key === 'ArrowUp' &&
                                !event.currentTarget.value.slice(0, event.currentTarget.selectionStart).includes('\n')) ||
                              (event.key === 'ArrowDown' &&
                                !event.currentTarget.value.slice(event.currentTarget.selectionEnd).includes('\n'))
                            )
                          ) {
                            const movingUp = event.key === 'ArrowUp';
                            const targetBlock = blocks[index + (movingUp ? -1 : 1)];

                            if (targetBlock) {
                              event.preventDefault();
                              const targetId = targetBlock.type === 'code_block'
                                ? `code-${targetBlock.id}`
                                : `block-${targetBlock.id}`;

                              window.requestAnimationFrame(() => {
                                const targetEditor = document.getElementById(targetId) as HTMLTextAreaElement | null;
                                if (targetEditor) {
                                  targetEditor.focus();
                                  const position = movingUp ? targetEditor.value.length : 0;
                                  targetEditor.setSelectionRange(position, position);
                                }
                              });
                            }
                          }
                        }}rows={8}
                        spellCheck={false}
                        placeholder="Write your code here..."
                        style={{
                          width: '100%',
                          maxWidth: '100%',
                          minWidth: 0,
                          boxSizing: 'border-box',
                          overflowX: 'auto',
                          fontFamily: 'monospace',
                          whiteSpace: 'pre',
                        }}
                      />

                      <p>Syntax highlighted preview:</p>
                      <RemoteCursorOverlay
                        blockId={block.id}
                        textareaId={`code-${block.id}`}
                        cursors={[...remoteCursors.filter((cursor) => cursor.blockId === block.id && cursor.userId !== currentUserId)]}
                      />


                      <pre style={{ maxWidth: '100%', minWidth: 0, overflowX: 'auto', whiteSpace: 'pre', boxSizing: 'border-box' }}>
                        <code
                          className={`language-${language}`}
                          dangerouslySetInnerHTML={{
                            __html: getHighlightedCode(
                              block.text,
                              language,
                            ),
                          }}
                        />
                      </pre>
                    </div>
                  )}

                  {block.type === 'bullet_list' && (
                    <div>
                      <h4>Bullet List</h4>

                      {listItems.map((item, itemIndex) => (
                        <div key={item.id}>
                          <label htmlFor={`item-${item.id}`}>
                            List item {itemIndex + 1}
                          </label>

                          <input
                            id={`item-${item.id}`} readOnly={!isLockedByMe}
                            value={item.text}
                            onChange={(event) =>
                              handleListItemChange(
                                block.id,
                                item.id,
                                event.target.value,
                              )
                            }
                            onKeyDown={(event) => {
                              if (!isLockedByOther && event.key === 'Enter') {
                                event.preventDefault();
                                handleAddListItem(block.id);
                              }

                              if (
                                !isLockedByOther && event.key === 'Backspace' &&
                                item.text.length === 0
                              ) {
                                event.preventDefault();
                                handleListItemBackspace(
                                  block.id,
                                  item.id,
                                  listItems,
                                );
                              }
                            }}
                            placeholder="Enter list item..."
                          />

                          <button
                            type="button"
                            disabled={!isLockedByMe}
                            onClick={() => {
                              if (listItems.length > 1) {
                                handleListItemBackspace(
                                  block.id,
                                  item.id,
                                  listItems,
                                );
                              } else {
                                handleDeleteBlock(block.id);
                              }
                            }}
                          >
                            Remove Item
                          </button>
                        </div>
                      ))}

                      <button
                        type="button"
                        disabled={!isLockedByMe}
                        onClick={() => handleAddListItem(block.id)}
                      >
                        Add List Item
                      </button>
                    </div>
                  )}

                  {block.type !== 'bullet_list' &&
                    Array.isArray(block.children) &&
                    renderNestedBlocks(block.children)}
                  <button
                    type="button"
                    onClick={() => handleMoveBlock(block.id, -1)}
                    disabled={index === 0}
                  >
                    Move Up
                  </button>

                  <button
                    type="button"
                    onClick={() => handleMoveBlock(block.id, 1)}
                    disabled={isLockedByOther || index === blocks.length - 1}
                  >
                    Move Down
                  </button>

                  <button
                    type="button"
                    onClick={() => handleDeleteBlock(block.id)}
                    disabled={!isLockedByMe}
                  >
                    Delete Block
                  </button>

                  <button
                    type="button"
                    onClick={() => handleAddBlockAfter(block.id)}
                    disabled={!isLockedByMe}
                  >
                    Add Paragraph Below
                  </button>

                  </fieldset>
                  <hr />
                </div>
                </MemoizedEditorBlock>
              );
            })
          )}

                   <div style={{ marginTop: '20px', display: 'flex', gap: '10px', alignItems: 'center', flexWrap: 'wrap' }}>
            <label htmlFor="export-format">Export format:</label>

            <select
              id="export-format"
              value={exportFormat}
              onChange={(event) =>
                setExportFormat(event.target.value as 'pdf' | 'html')
              }
              disabled={exporting || isLocalDemo}
            >
              <option value="pdf">PDF</option>
              <option value="html">HTML</option>
            </select>

            <button
              type="button"
              onClick={handleExport}
              disabled={exporting || isLocalDemo || loading || !docId}
            >
              {exporting ? 'Exporting...' : 'Export Document'}
            </button>
            <button type="button" onClick={handlePreviewPdf} disabled={previewLoading || exporting || isLocalDemo || loading || !docId}>
              {previewLoading ? 'Loading preview...' : 'Preview PDF'}
            </button>

            <button
              type="button"
              onClick={handleSave}
              disabled={saving || isLocalDemo}
            >
              {saving ? 'Saving...' : 'Save Document'}
            </button>
          </div>
        </section>
      )}
      {previewError && (
        <div role="alert" style={{ color: '#b91c1c', margin: '12px 0' }}>
          PDF preview failed: {previewError}
        </div>
      )}      {pdfPreviewUrl && (
        <div
          role="presentation"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget) {
              setPdfPreviewUrl(null);
            }
          }}
          onKeyDown={(event) => {
            if (event.key === 'Escape') setPdfPreviewUrl(null);
          }}
          style={{
            position: 'fixed',
            inset: 0,
            zIndex: 1100,
            background: 'rgba(0,0,0,0.65)',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            padding: 'clamp(6px, 2vw, 20px)',
          }}
        >
          <div
            role="dialog"
            aria-modal="true"
            aria-labelledby="pdf-preview-title"
            style={{
              width: 'min(1000px, 96vw)',
              maxWidth: '100%',
              height: 'min(850px, 92vh)',
              maxHeight: '100%',
              minWidth: 0,
              boxSizing: 'border-box',
              overflow: 'hidden',
              background: 'var(--panel-bg, #fff)',
              color: 'var(--panel-text, #171717)',
              borderRadius: '10px',
              padding: '16px',
              display: 'flex',
              flexDirection: 'column',
              gap: '12px',
            }}
          >
            <div style={{
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'space-between',
              gap: '12px',
            }}>
              <h2 id="pdf-preview-title">PDF Preview</h2>
              <div style={{ display: 'flex', gap: '8px' }}>
                <a
                  href={pdfPreviewUrl}
                  download={`${(title || 'SyncDoc Document').replace(/[<>:"/\\|?*]/g, '-')}.pdf`}
                >
                  <button type="button">Download PDF</button>
                </a>
                <button
                  type="button"
                  onClick={() => setPdfPreviewUrl(null)}
                >
                  Close
                </button>
              </div>
            </div>
            <iframe
              title="PDF document preview"
              src={pdfPreviewUrl}
              style={{
                width: '100%',
                flex: 1,
                border: '1px solid #ccc',
                borderRadius: '6px',
              }}
            />
          </div>
        </div>
      )}
      {isHistoryOpen && (
        <div
          tabIndex={-1}
          autoFocus
          onKeyDown={(event) => {
            if (event.key === 'Escape') {
              setIsHistoryOpen(false);
            }
          }}
          style={{
            position: 'fixed',
            inset: 0,
            zIndex: 1000,
            background: 'rgba(0, 0, 0, 0.45)',
            display: 'flex',
            justifyContent: 'flex-end',
          }}
          onMouseDown={(event) => {
            if (event.target === event.currentTarget) {
              setIsHistoryOpen(false);
            }
          }}
        >
          <aside
            id="syncdoc-history-drawer"
            role="dialog"
            aria-modal="true"
            aria-labelledby="syncdoc-history-title"
            style={{
              width: 'min(420px, 92vw)',
              height: '100%',
              overflowY: 'auto',
              padding: '24px',
              boxSizing: 'border-box',
              background: 'var(--panel-bg, #ffffff)',
              color: 'var(--panel-text, #171717)',
              boxShadow: '-8px 0 24px rgba(0,0,0,0.2)',
            }}
          >
            <div
              style={{
                display: 'flex',
                justifyContent: 'space-between',
                alignItems: 'center',
                gap: '12px',
              }}
            >
              <h2 id="syncdoc-history-title">Version History</h2>
              <button
                type="button"
                onClick={() => setIsHistoryOpen(false)}
                aria-label="Close version history"
              >
                Close
              </button>
            </div>

            <p>Document ID: {docId}</p>

            <button
              type="button"
              onClick={loadHistoryVersions}
              disabled={historyLoading}
            >
              {historyLoading ? 'Loading versions...' : 'Load Versions'}
            </button>

            {historyError && <p role="alert">{historyError}</p>}

            {historyVersions.length === 0 && !historyLoading && !historyError && (
              <p>No saved versions are available yet.</p>
            )}

            {historyVersions.map((version) => (
              <div
                key={version.versionId}
                style={{
                  border: '1px solid #d1d5db',
                  borderRadius: '8px',
                  padding: '12px',
                  marginTop: '12px',
                }}
              >
                <strong>Version {version.versionNumber}</strong>
                <p>{version.label || 'Saved version'}</p>
                <p>Created by: {version.createdBy}</p>
                <p>{new Date(version.createdAt).toLocaleString()}</p>
                <button
                  type="button"
                  onClick={() => handleRestoreVersion(version)}
                  disabled={restoringVersionId !== null}
                >
                  {restoringVersionId === version.versionId ? 'Restoring...' : 'Restore this version'}
                </button>
              </div>
            ))}

            <p>
              Your local Undo and Redo controls remain available in the
              editor toolbar.
            </p>
          </aside>
        </div>
      )}
    </main>
  );
}

export default EditorPage;
