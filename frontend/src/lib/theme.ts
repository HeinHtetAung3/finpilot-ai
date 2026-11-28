import { useCallback, useEffect, useState } from 'react';

/**
 * Light or dark theme (ui-design §12.2). Until the visitor chooses, the system setting decides and changes with it;
 * a choice is remembered in this browser (public/theme-init.js applies it before the first paint).
 */
export type Theme = 'light' | 'dark';

const KEY = 'finpilot.theme';
const SYSTEM_DARK = '(prefers-color-scheme: dark)';

function storedChoice(): Theme | null {
  try {
    const value = window.localStorage.getItem(KEY);
    return value === 'light' || value === 'dark' ? value : null;
  } catch {
    return null;
  }
}

function systemTheme(): Theme {
  return typeof window.matchMedia === 'function' && window.matchMedia(SYSTEM_DARK).matches
    ? 'dark'
    : 'light';
}

function apply(theme: Theme) {
  document.documentElement.classList.toggle('dark', theme === 'dark');
}

export function useTheme(): { theme: Theme; toggle: () => void } {
  const [theme, setTheme] = useState<Theme>(() => storedChoice() ?? systemTheme());

  useEffect(() => apply(theme), [theme]);

  // Without a choice of their own, follow the system when it changes.
  useEffect(() => {
    if (typeof window.matchMedia !== 'function') return;
    const media = window.matchMedia(SYSTEM_DARK);
    const onChange = () => {
      if (storedChoice() === null) setTheme(media.matches ? 'dark' : 'light');
    };
    media.addEventListener('change', onChange);
    return () => media.removeEventListener('change', onChange);
  }, []);

  const toggle = useCallback(() => {
    setTheme((current) => {
      const next: Theme = current === 'dark' ? 'light' : 'dark';
      try {
        window.localStorage.setItem(KEY, next);
      } catch {
        // Not remembered; it still applies to this page view.
      }
      return next;
    });
  }, []);

  return { theme, toggle };
}
