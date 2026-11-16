import { Navigate, Outlet } from 'react-router';

import { useSession } from './SessionContext';

/** Route guard for `/app/*`: only renders its children when a demo session is active. */
export function RequireSession() {
  const { state } = useSession();

  if (state.status === 'loading') {
    return (
      <p role="status" aria-busy="true" className="py-16 text-center text-sm text-slate-600">
        Restoring your demo session…
      </p>
    );
  }
  if (state.status === 'anonymous') {
    return <Navigate to="/" replace />;
  }
  return <Outlet />;
}
