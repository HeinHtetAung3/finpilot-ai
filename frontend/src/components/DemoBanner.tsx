/** Always-visible notice that this is a demonstration with synthetic data (BR-15, ADR-005). */
export function DemoBanner() {
  return (
    <div role="note" aria-label="Demo environment" className="bg-amber-400 text-amber-950">
      <p className="mx-auto max-w-6xl px-4 py-1.5 text-center text-xs font-medium sm:text-sm">
        <span className="mr-2 rounded bg-amber-950 px-1.5 py-0.5 text-[10px] font-bold tracking-wider text-amber-300">
          DEMO
        </span>
        Portfolio demonstration using synthetic data only — no real payments, suppliers or financial
        records.
      </p>
    </div>
  );
}
