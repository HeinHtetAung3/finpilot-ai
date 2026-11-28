import { formatMoney } from '../../lib/decimal';

/** An amount in its own currency, with tabular figures. Amounts in different currencies are never added. */
export function CurrencyDisplay({
  amount,
  currency,
  className = '',
}: {
  amount: string;
  currency: string;
  className?: string;
}) {
  return <span className={`tabular-nums ${className}`}>{formatMoney(amount, currency)}</span>;
}
