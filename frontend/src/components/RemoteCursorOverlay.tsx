import { useLayoutEffect, useState } from 'react';
import type { RemoteCursor } from '../sync/webSocketSync';

interface Props {
  blockId: string;
  textareaId: string;
  cursors: RemoteCursor[];
}

interface CursorPosition {
  userId: string;
  name: string;
  color: string;
  left: number;
  top: number;
}

function measureCaret(
  textarea: HTMLTextAreaElement,
  container: HTMLElement,
  offset: number,
) {
  const style = window.getComputedStyle(textarea);
  const mirror = document.createElement('div');

  const copiedStyles = [
    'boxSizing', 'fontFamily', 'fontSize', 'fontWeight',
    'fontStyle', 'letterSpacing', 'lineHeight', 'textAlign',
    'textTransform', 'textIndent', 'paddingTop', 'paddingRight',
    'paddingBottom', 'paddingLeft', 'borderTopWidth',
    'borderRightWidth', 'borderBottomWidth', 'borderLeftWidth',
    'whiteSpace', 'overflowWrap', 'wordBreak', 'tabSize',
  ] as const;

  copiedStyles.forEach((property) => {
    mirror.style[property] = style[property];
  });

  mirror.style.position = 'fixed';
  mirror.style.left = '-10000px';
  mirror.style.top = '0';
  mirror.style.width = `${textarea.clientWidth}px`;
  mirror.style.height = 'auto';
  mirror.style.visibility = 'hidden';
  mirror.style.overflow = 'hidden';

  const safeOffset = Math.max(
    0,
    Math.min(offset, textarea.value.length),
  );

  mirror.textContent = textarea.value.slice(0, safeOffset);

  const marker = document.createElement('span');
  marker.textContent = '\u200b';
  mirror.appendChild(marker);
  document.body.appendChild(mirror);

  const containerRect = container.getBoundingClientRect();
  const textareaRect = textarea.getBoundingClientRect();

  const left =
    textareaRect.left - containerRect.left +
    marker.offsetLeft - textarea.scrollLeft;

  const top =
    textareaRect.top - containerRect.top +
    marker.offsetTop - textarea.scrollTop;

  mirror.remove();

  return { left, top };
}

export default function RemoteCursorOverlay({
  blockId,
  textareaId,
  cursors,
}: Props) {
  const [positions, setPositions] = useState<CursorPosition[]>([]);

  useLayoutEffect(() => {
    const textarea = document.getElementById(textareaId);
    const container = document.getElementById(`editor-block-${blockId}`);

    if (!(textarea instanceof HTMLTextAreaElement) || !container) {
      setPositions([]);
      return;
    }

    const updatePositions = () => {
      const containerWidth = container.clientWidth;

      const nextPositions = cursors
        .filter((cursor) => cursor.userId !== '')
        .map((cursor, index) => {
          const point = measureCaret(
            textarea,
            container,
            cursor.focus,
          );

          const labelWidth = 120;
          const left = Math.max(
            0,
            Math.min(point.left, containerWidth - labelWidth),
          );

          return {
            userId: cursor.userId,
            name: cursor.displayName || 'Collaborator',
            color: cursor.color || '#2563EB',
            left,
            top: Math.max(0, point.top - 20) + index * 18,
          };
        });

      setPositions(nextPositions);
    };

    updatePositions();

    textarea.addEventListener('scroll', updatePositions);
    window.addEventListener('resize', updatePositions);

    return () => {
      textarea.removeEventListener('scroll', updatePositions);
      window.removeEventListener('resize', updatePositions);
    };
  }, [blockId, textareaId, cursors]);

  return (
    <div
      aria-hidden="true"
      style={{
        position: 'absolute',
        inset: 0,
        pointerEvents: 'none',
        overflow: 'hidden',
        zIndex: 10,
      }}
    >
      {positions.map((position) => (
        <div
          key={position.userId}
          style={{
            position: 'absolute',
            left: position.left,
            top: position.top,
            display: 'flex',
            alignItems: 'flex-start',
            gap: 4,
            pointerEvents: 'none',
          }}
        >
          <span
            style={{
              display: 'block',
              width: 2,
              height: 22,
              minHeight: 22,
              background: position.color,
            }}
          />
          <span
            style={{
              padding: '2px 6px',
              borderRadius: 4,
              background: position.color,
              color: '#fff',
              fontSize: 11,
              lineHeight: '16px',
              whiteSpace: 'nowrap',
              maxWidth: 110,
              overflow: 'hidden',
              textOverflow: 'ellipsis',
            }}
          >
            {position.name}
          </span>
        </div>
      ))}
    </div>
  );
}
