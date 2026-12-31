import { memo, type CSSProperties, type ReactNode } from 'react';
import type { DocumentBlock } from '../sync/yDocManager';

interface MemoizedEditorBlockProps {
  block: DocumentBlock;
  index: number;
  isDragged: boolean;
  isLocked: boolean;
  lockOwnerId?: string | null;
  currentUserId?: string | null;
  docId?: string;
  children: ReactNode;
}

function MemoizedEditorBlock({
  isLocked,
  lockOwnerId,
  currentUserId,
  children,
}: MemoizedEditorBlockProps) {
  const normalizedOwner = lockOwnerId?.trim() || null;
  const hasLockOwner = Boolean(normalizedOwner && normalizedOwner !== 'NULL');
  const isLockedByMe = Boolean(
    isLocked && hasLockOwner && currentUserId && normalizedOwner === currentUserId,
  );
  const isLockedByOther = Boolean(isLocked && !isLockedByMe);

  const wrapperStyle: CSSProperties = {
    position: 'relative',
    borderRadius: '6px',
    transition: 'border-color 150ms ease, box-shadow 150ms ease',
    border: isLockedByOther
      ? '2px solid #d97706'
      : isLockedByMe
        ? '2px solid #16a34a'
        : '2px solid transparent',
    boxShadow: isLockedByOther
      ? '0 0 0 2px rgba(217, 119, 6, 0.14)'
      : isLockedByMe
        ? '0 0 0 2px rgba(22, 163, 74, 0.14)'
        : 'none',
  };

  const badgeStyle: CSSProperties = {
    display: 'inline-flex',
    alignItems: 'center',
    gap: '6px',
    padding: '2px 8px',
    borderRadius: '999px',
    fontSize: '12px',
    fontWeight: 600,
    lineHeight: 1.4,
    color: '#92400e',
    backgroundColor: '#fef3c7',
    border: '1px solid #f59e0b',
    marginBottom: '6px',
  };

  return (
    <div
      style={wrapperStyle}
      data-lock-state={
        isLockedByOther ? 'locked-by-other' : isLockedByMe ? 'locked-by-me' : 'unlocked'
      }
      data-lock-owner={normalizedOwner ?? 'NULL'}
    >
      {isLockedByOther && (
        <div role="status" aria-live="polite" style={badgeStyle}>
          <span
            aria-hidden="true"
            style={{
              width: '7px',
              height: '7px',
              borderRadius: '50%',
              backgroundColor: '#d97706',
            }}
          />
          <span>
            Editing by {hasLockOwner ? normalizedOwner : 'teammate'}
          </span>
        </div>
      )}
      {children}
    </div>
  );
}

export default memo(
  MemoizedEditorBlock,
  (previous, next) =>
    previous.docId === next.docId &&
    previous.index === next.index &&
    previous.isDragged === next.isDragged &&
    previous.isLocked === next.isLocked &&
    previous.lockOwnerId === next.lockOwnerId &&
    previous.currentUserId === next.currentUserId &&
    previous.children === next.children &&
    JSON.stringify(previous.block) === JSON.stringify(next.block),
);
