import { Moon, Sun } from 'lucide-react';

import { useTheme } from '../lib/theme';

/** Switches between the light and the dark theme; the name says what a press does. */
export function ThemeToggle() {
  const { theme, toggle } = useTheme();
  const toDark = theme === 'light';
  const label = toDark ? 'Switch to dark theme' : 'Switch to light theme';
  return (
    <button
      type="button"
      onClick={toggle}
      aria-label={label}
      title={label}
      className="inline-flex h-9 w-9 items-center justify-center rounded-lg border border-line bg-card text-ink-muted hover:text-ink focus-visible:outline-2 focus-visible:outline-brand-600"
    >
      {toDark ? (
        <Moon aria-hidden="true" className="h-4 w-4" />
      ) : (
        <Sun aria-hidden="true" className="h-4 w-4" />
      )}
    </button>
  );
}
