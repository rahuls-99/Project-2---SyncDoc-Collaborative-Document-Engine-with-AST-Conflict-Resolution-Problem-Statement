import { memo, type ReactNode } from 'react';
import type { DocumentBlock } from '../sync/yDocManager';

interface MemoizedEditorBlockProps {
  block: DocumentBlock;
  index: number;
  isDragged: boolean;
  isLocked: boolean;
  lockOwnerId?: string | null;
  docId?: string;
  children: ReactNode;
}

function MemoizedEditorBlock({
  children,
}: MemoizedEditorBlockProps) {
  return <>{children}</>;
}

export default memo(
  MemoizedEditorBlock,
  (previous, next) =>
    previous.docId === next.docId &&
    previous.index === next.index &&
    previous.isDragged === next.isDragged &&
    previous.isLocked === next.isLocked &&
    previous.lockOwnerId === next.lockOwnerId &&
    previous.children === next.children &&
    JSON.stringify(previous.block) === JSON.stringify(next.block),
);