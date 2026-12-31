interface BlockLockIndicatorProps {
  lockedBy: string;
}

export default function BlockLockIndicator({
  lockedBy,
}: BlockLockIndicatorProps) {
  return (
    <span
      role="status"
      style={{
        display: 'inline-flex',
        alignItems: 'center',
        gap: '6px',
        padding: '4px 10px',
        borderRadius: '6px',
        backgroundColor: '#fff1f0',
        color: '#b42318',
        border: '1px solid #fecdca',
        fontSize: '12px',
        fontWeight: 600,
      }}
    >
      <span aria-hidden="true">&#128274;</span>
      <span>{lockedBy} is editing</span>
    </span>
  );
}