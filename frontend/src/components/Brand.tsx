import { NavLink } from 'react-router';

/** The FinPilot AI word mark; {@code dark} for the navy sidebar. */
export function Brand({ dark = false }: { dark?: boolean }) {
  return (
    <NavLink to="/" className="flex items-center gap-2" aria-label="FinPilot AI home">
      <img src="/favicon.svg" alt="" className="h-8 w-8" />
      <span
        className={`text-lg font-bold tracking-tight ${dark ? 'text-white' : 'text-slate-900'}`}
      >
        FinPilot <span className={dark ? 'text-brand-300' : 'text-brand-700'}>AI</span>
      </span>
    </NavLink>
  );
}
