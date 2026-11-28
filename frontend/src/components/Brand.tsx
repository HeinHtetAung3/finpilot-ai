import { NavLink } from 'react-router';

/**
 * The FinPilot AI word mark; `dark` for the navy sidebar. `compact` shows only the logo: always (collapsed sidebar)
 * or below `lg` (the icon rail on tablets). The link keeps its name either way.
 */
export function Brand({
  dark = false,
  compact = 'never',
}: {
  dark?: boolean;
  compact?: 'never' | 'below-lg' | 'always';
}) {
  const word =
    compact === 'always' ? 'sr-only' : compact === 'below-lg' ? 'sr-only lg:not-sr-only' : '';
  return (
    <NavLink to="/" className="flex items-center gap-2" aria-label="FinPilot AI home">
      <img src="/favicon.svg" alt="" className="h-8 w-8 shrink-0" />
      <span
        className={`text-lg font-bold tracking-tight ${dark ? 'text-white' : 'text-ink'} ${word}`}
      >
        FinPilot <span className={dark ? 'text-brand-300' : 'text-brand-600'}>AI</span>
      </span>
    </NavLink>
  );
}
