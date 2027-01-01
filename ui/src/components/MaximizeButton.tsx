interface MaximizeButtonProps {
  /** Name of the panel, for the label. */
  name: string;
  maximized: boolean;
  onToggle: () => void;
}

/** Makes a panel fill the page, and brings it back to the size it had. */
export function MaximizeButton({ name, maximized, onToggle }: MaximizeButtonProps) {
  const label = `${maximized ? 'Restore' : 'Maximize'} ${name}`;
  return (
    <button
      type="button"
      onClick={onToggle}
      aria-label={label}
      title={label}
      className="text-gray-500 hover:text-gray-800 dark:text-gray-400 dark:hover:text-gray-200"
    >
      <svg viewBox="0 0 12 12" className="h-3 w-3" fill="none" stroke="currentColor" strokeWidth="1.3" aria-hidden="true">
        {maximized ? (
          <>
            <rect x="1" y="3.5" width="7.5" height="7.5" />
            <path d="M3.5 3.5V1H11v7.5H8.5" />
          </>
        ) : (
          <rect x="1" y="1" width="10" height="10" />
        )}
      </svg>
    </button>
  );
}
