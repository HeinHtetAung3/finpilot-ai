import { useCallback, useEffect, useState } from 'react';

/**
 * Light or dark theme (ui-design §12.2). The visitor chooses System, Light or Dark; System follows the operating
 * system and changes with it. A choice of Light or Dark is remembered in this browser (public/theme-init.js applies it
 * before the first paint); System is the absence of a remembered choice.
 */
export type Theme = 'light' | 'dark';
export type ThemeChoice = Theme | 'system';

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

function remember(choice: ThemeChoice) {
  try {
    if (choice === 'system') window.localStorage.removeItem(KEY);
    else window.localStorage.setItem(KEY, choice);
  } catch {
    // Not remembered; it still applies to this page view.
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

export function useTheme(): {
  /** The theme shown now. */
  theme: Theme;
  /** What the visitor chose. */
  choice: ThemeChoice;
  setChoice: (choice: ThemeChoice) => void;
  /** Light to dark and back, remembered as a choice. */
  toggle: () => void;
} {
  const [choice, setChoiceState] = useState<ThemeChoice>(() => storedChoice() ?? 'system');
  const [system, setSystem] = useState<Theme>(systemTheme);
  const theme = choice === 'system' ? system : choice;

  useEffect(() => apply(theme), [theme]);

  // Follow the system when it changes (it only shows while the choice is System).
  useEffect(() => {
    if (typeof window.matchMedia !== 'function') return;
    const media = window.matchMedia(SYSTEM_DARK);
    const onChange = () => setSystem(media.matches ? 'dark' : 'light');
    media.addEventListener('change', onChange);
    return () => media.removeEventListener('change', onChange);
  }, []);

  const setChoice = useCallback((next: ThemeChoice) => {
    remember(next);
    setChoiceState(next);
  }, []);

  const toggle = useCallback(() => {
    setChoice(theme === 'dark' ? 'light' : 'dark');
  }, [setChoice, theme]);

  return { theme, choice, setChoice, toggle };
}
