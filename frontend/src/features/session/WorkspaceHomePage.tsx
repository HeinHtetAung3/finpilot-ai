import { Link } from 'react-router';

import { useSession } from './SessionContext';

/**
 * `/app` landing inside the demo. Deliberately honest: the finance dashboard does not exist yet, so this page
 * shows the session facts and says what is coming instead of displaying mock numbers.
 */
export function WorkspaceHomePage() {
  const { state } = useSession();
  if (state.status !== 'active') return null;
  const { actor, workspace } = state.session;

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900">
          Welcome, {actor.displayName}
        </h1>
        <p className="mt-1 text-sm text-slate-600">
          You are acting as <strong>{actor.title}</strong>. Use the identity switcher in the header
          to act as another person in this workspace.
        </p>
      </div>

      <section
        aria-labelledby="workspace-heading"
        className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm"
      >
        <h2 id="workspace-heading" className="font-semibold text-slate-900">
          Your private demo workspace
        </h2>
        <dl className="mt-3 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm">
          <dt className="text-slate-500">Expires</dt>
          <dd>{new Date(workspace.expiresAt).toLocaleString()}</dd>
          <dt className="text-slate-500">Seed data version</dt>
          <dd>{workspace.seedVersion}</dd>
        </dl>
        <Link
          to="/app/workspace"
          className="mt-3 inline-block text-sm font-medium text-teal-700 hover:underline"
        >
          Reset or end this demo
        </Link>
      </section>

      <section className="rounded-xl border border-dashed border-slate-300 p-5 text-sm text-slate-600">
        <h2 className="font-semibold text-slate-800">Available now</h2>
        <p className="mt-1">
          <Link to="/app/suppliers" className="font-medium text-teal-700 hover:underline">
            Suppliers
          </Link>{' '}
          — four fictional vendors are seeded; try creating, editing or deactivating one.
        </p>
        <p className="mt-1">
          <Link to="/app/purchase-orders" className="font-medium text-teal-700 hover:underline">
            Purchase orders
          </Link>{' '}
          — four issued orders and one draft (PO-000005) are seeded; try editing and issuing the
          draft.
        </p>
        <p className="mt-1">
          <Link to="/app/invoices" className="font-medium text-teal-700 hover:underline">
            Invoices
          </Link>{' '}
          — three drafts are seeded for the matching scenarios (clean, quantity above receipts,
          price mismatch); submit the clean one (AP-000001) or enter one as printed.
        </p>
        <p className="mt-1">
          <Link to="/app/extractions" className="font-medium text-teal-700 hover:underline">
            Read a document
          </Link>{' '}
          — let a reader suggest the fields of a sample invoice, correct what it got wrong, and
          confirm it as a draft (demo reader with fixed results, not AI).
        </p>
        <p className="mt-1">
          <Link to="/app/exceptions" className="font-medium text-teal-700 hover:underline">
            Exceptions
          </Link>{' '}
          — matching already found two issues (quantity above receipts, price mismatch); fix the
          data and run matching again to clear them.
        </p>
        <p className="mt-1">
          <Link to="/app/approvals" className="font-medium text-teal-700 hover:underline">
            Approvals
          </Link>{' '}
          — two invoices wait for a decision. Morgan (Finance Manager) submitted one of them, so
          only Sam (Approver) can decide it.
        </p>
        <p className="mt-1">
          <Link to="/app/audit" className="font-medium text-teal-700 hover:underline">
            Audit history
          </Link>{' '}
          — every action in this workspace with who did it, when, and what changed.
        </p>
        <h2 className="mt-4 font-semibold text-slate-800">Coming next</h2>
        <p className="mt-1">
          Plain-language explanations of discrepancies and a finance assistant. This page will
          become the finance dashboard.
        </p>
      </section>
    </div>
  );
}
