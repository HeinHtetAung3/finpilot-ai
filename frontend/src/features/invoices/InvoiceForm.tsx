import { zodResolver } from '@hookform/resolvers/zod';
import { useState } from 'react';
import { useFieldArray, useForm, useWatch, type FieldPath } from 'react-hook-form';

import { Field, inputClass } from '../../components/FormField';
import { compareAmounts, formatMoney, lineAmount, sumAmounts } from '../../lib/decimal';
import { describeApiError, fieldViolations, problemCode } from '../../lib/problems';
import { CURRENCIES, type CurrencyCode } from '../../types/api';
import type { InvoiceOrderRef, InvoiceSupplierRef } from '../../types/invoice';
import { BILLABLE } from '../purchaseOrders/poStatus';
import { usePurchaseOrder, usePurchaseOrders } from '../purchaseOrders/purchaseOrderQueries';
import { useSuppliers } from '../suppliers/supplierQueries';
import {
  EMPTY_INVOICE_LINE,
  invoiceSchema,
  toInvoiceFormPath,
  type InvoiceFormValues,
} from './invoiceSchema';

interface InvoiceFormProps {
  defaultValues: InvoiceFormValues;
  /** The draft's current supplier and PO (edit mode), shown even if no longer selectable. */
  currentSupplier?: InvoiceSupplierRef;
  currentOrder?: InvoiceOrderRef | null;
  submitLabel: string;
  onSubmit: (values: InvoiceFormValues) => Promise<unknown>;
  onCancel: () => void;
  onReloadLatest?: () => void;
  /** Extra hint per input (form path), e.g. what an extraction read. */
  fieldNotes?: Record<string, string>;
  /** Keeps the submit button disabled, e.g. until every unsure value was checked. */
  submitDisabled?: boolean;
}

const MAX_LINES = 50;
/** "180.0000" → "180.00" for editing; the value is unchanged. */
const editablePrice = (price: string) => price.replace(/(\.\d\d)0+$/, '$1');

/**
 * Draft invoice form (ui-design §4). Enter the invoice exactly as printed: the stated subtotal, tax and total are
 * kept even when they do not add up. The "Totals check" panel and the currency hint preview what matching will
 * report (rules M9, currency); they never block saving.
 */
export function InvoiceForm({
  defaultValues,
  currentSupplier,
  currentOrder,
  submitLabel,
  onSubmit,
  onCancel,
  onReloadLatest,
  fieldNotes = {},
  submitDisabled = false,
}: InvoiceFormProps) {
  const suppliers = useSuppliers({ status: 'ACTIVE', size: 100, sort: 'name' });
  const {
    control,
    register,
    handleSubmit,
    setError,
    setValue,
    getValues,
    formState: { errors, isSubmitting },
  } = useForm<InvoiceFormValues>({ resolver: zodResolver(invoiceSchema), defaultValues });
  const { fields, append, remove } = useFieldArray({ control, name: 'lines' });
  // Line notes belong to a position, so they would be wrong after a line was removed.
  const [lineRemoved, setLineRemoved] = useState(false);
  const lineNote = (path: string) => (lineRemoved ? undefined : fieldNotes[path]);
  const [supplierId, purchaseOrderId, currency, subtotal, tax, total, lines] = useWatch({
    control,
    name: [
      'supplierId',
      'purchaseOrderId',
      'currency',
      'subtotalAmount',
      'taxAmount',
      'totalAmount',
      'lines',
    ],
  });

  const orders = usePurchaseOrders({ supplierId: supplierId || undefined });
  const order = usePurchaseOrder(purchaseOrderId, purchaseOrderId !== '');
  const activeSuppliers = suppliers.data?.items ?? [];
  const billableOrders = (supplierId ? (orders.data?.items ?? []) : []).filter((o) =>
    BILLABLE.has(o.status),
  );
  const showCurrentSupplier =
    currentSupplier !== undefined && !activeSuppliers.some((s) => s.id === currentSupplier.id);
  const showCurrentOrder =
    currentOrder != null && !billableOrders.some((o) => o.id === currentOrder.id);
  const poLines = order.data?.lines ?? [];

  const amounts = lines.map((l) => lineAmount(l.quantity ?? '', l.unitPrice ?? ''));
  const linesTotal = amounts.every((a): a is string => a !== undefined)
    ? sumAmounts(amounts)
    : undefined;
  const statedSum =
    compareAmounts(subtotal, '0') !== undefined && compareAmounts(tax, '0') !== undefined
      ? sumAmounts([subtotal.trim(), tax.trim()])
      : undefined;
  const orderCurrency = order.data?.currency;

  const onSupplierChange = (id: string) => {
    const chosen = activeSuppliers.find((s) => s.id === id);
    if (chosen) setValue('currency', chosen.defaultCurrency);
    // A PO and its lines belong to one supplier: start over when the supplier changes.
    setValue('purchaseOrderId', '');
    getValues('lines').forEach((_, i) => setValue(`lines.${i}.purchaseOrderItemId`, ''));
  };

  const onOrderChange = (id: string) => {
    const chosen = billableOrders.find((o) => o.id === id);
    if (chosen) setValue('currency', chosen.currency as CurrencyCode);
    getValues('lines').forEach((_, i) => setValue(`lines.${i}.purchaseOrderItemId`, ''));
  };

  const onLineOrderItemChange = (index: number, itemId: string) => {
    const poLine = poLines.find((l) => l.id === itemId);
    if (!poLine) return;
    // Prefill from the PO line only where the clerk has not typed anything yet.
    if (getValues(`lines.${index}.description`).trim() === '') {
      setValue(`lines.${index}.description`, poLine.description);
    }
    if (getValues(`lines.${index}.unitPrice`).trim() === '') {
      setValue(`lines.${index}.unitPrice`, editablePrice(poLine.unitPrice));
    }
  };

  const submit = handleSubmit(async (values) => {
    try {
      await onSubmit(values);
    } catch (error) {
      const code = problemCode(error);
      const violations = fieldViolations(error);
      if (violations.length > 0) {
        violations.forEach((v) =>
          setError(toInvoiceFormPath(v.field) as FieldPath<InvoiceFormValues>, {
            message:
              code === 'SUPPLIER_INACTIVE'
                ? 'This supplier is inactive; reactivate it or choose another.'
                : code === 'REFERENCE_NOT_FOUND'
                  ? 'This record does not exist in your workspace any more.'
                  : v.message,
          }),
        );
        return;
      }
      setError('root', {
        type: code ?? 'server',
        message:
          code === 'VERSION_CONFLICT'
            ? 'Someone changed this draft after you opened it. Reload the latest version, then apply your changes again.'
            : code === 'INVALID_STATE'
              ? 'This invoice is no longer a draft, so it cannot be edited.'
              : describeApiError(error),
      });
    }
  });

  return (
    <form onSubmit={(event) => void submit(event)} noValidate className="space-y-6">
      {errors.root && (
        <div
          role="alert"
          className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800"
        >
          <p>{errors.root.message}</p>
          {errors.root.type === 'VERSION_CONFLICT' && onReloadLatest && (
            <button
              type="button"
              onClick={onReloadLatest}
              className="mt-2 font-medium underline hover:no-underline"
            >
              Reload latest version
            </button>
          )}
        </div>
      )}

      <fieldset className="grid gap-5 rounded-2xl border border-slate-200 bg-white shadow-sm p-5 sm:grid-cols-2">
        <legend className="px-1 font-semibold text-slate-900">Invoice as printed</legend>
        <Field label="Supplier" error={errors.supplierId?.message} hint={fieldNotes.supplierId}>
          {(props) => (
            <select
              {...props}
              {...register('supplierId', {
                onChange: (event: { target: { value: string } }) =>
                  onSupplierChange(event.target.value),
              })}
              className={inputClass}
            >
              <option value="">Choose a supplier…</option>
              {currentSupplier && showCurrentSupplier && (
                <option value={currentSupplier.id}>{currentSupplier.name} (inactive)</option>
              )}
              {activeSuppliers.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.name} ({s.supplierCode})
                </option>
              ))}
            </select>
          )}
        </Field>
        <Field
          label="Purchase order (optional)"
          error={errors.purchaseOrderId?.message}
          hint={
            fieldNotes.purchaseOrderId ??
            'Without a PO the draft can be saved, but matching will report it.'
          }
        >
          {(props) => (
            <select
              {...props}
              {...register('purchaseOrderId', {
                onChange: (event: { target: { value: string } }) =>
                  onOrderChange(event.target.value),
              })}
              disabled={!supplierId}
              className={`${inputClass} disabled:bg-slate-100`}
            >
              <option value="">No purchase order</option>
              {currentOrder && showCurrentOrder && (
                <option value={currentOrder.id}>{currentOrder.poNumber}</option>
              )}
              {billableOrders.map((o) => (
                <option key={o.id} value={o.id}>
                  {o.poNumber} · {o.currency} · {o.orderDate}
                </option>
              ))}
            </select>
          )}
        </Field>
        <Field
          label="Supplier invoice number"
          error={errors.invoiceNumber?.message}
          hint={
            fieldNotes.invoiceNumber ??
            'Exactly as printed; duplicates are found regardless of spaces and dashes.'
          }
        >
          {(props) => (
            <input
              {...props}
              {...register('invoiceNumber')}
              autoComplete="off"
              className={inputClass}
            />
          )}
        </Field>
        <Field label="Currency" error={errors.currency?.message} hint={fieldNotes.currency}>
          {(props) => (
            <select {...props} {...register('currency')} className={inputClass}>
              {CURRENCIES.map((c) => (
                <option key={c} value={c}>
                  {c}
                </option>
              ))}
            </select>
          )}
        </Field>
        <Field
          label="Invoice date"
          error={errors.invoiceDate?.message}
          hint={fieldNotes.invoiceDate}
        >
          {(props) => (
            <input {...props} {...register('invoiceDate')} type="date" className={inputClass} />
          )}
        </Field>
        <Field
          label="Due date (optional)"
          error={errors.dueDate?.message}
          hint={fieldNotes.dueDate}
        >
          {(props) => (
            <input {...props} {...register('dueDate')} type="date" className={inputClass} />
          )}
        </Field>
        {orderCurrency && orderCurrency !== currency && (
          <p
            role="status"
            className="rounded-lg bg-amber-50 px-3 py-2 text-sm text-amber-900 sm:col-span-2"
          >
            The purchase order is in {orderCurrency}; matching will report a currency mismatch.
          </p>
        )}
      </fieldset>

      <fieldset className="space-y-4 rounded-2xl border border-slate-200 bg-white shadow-sm p-5">
        <legend className="px-1 font-semibold text-slate-900">Lines</legend>
        {errors.lines?.root?.message && (
          <p role="alert" className="text-sm font-medium text-rose-700">
            {errors.lines.root.message}
          </p>
        )}
        <ol className="space-y-4">
          {fields.map((field, index) => {
            const lineErrors = errors.lines?.[index];
            const amount = amounts[index];
            const selectedItem = lines[index]?.purchaseOrderItemId ?? '';
            const unknownItem = selectedItem !== '' && !poLines.some((l) => l.id === selectedItem);
            return (
              <li
                key={field.id}
                aria-label={`Line ${index + 1}`}
                className="grid gap-3 border-b border-slate-100 pb-4 sm:grid-cols-12"
              >
                <div className="sm:col-span-4">
                  <Field label="PO line" error={lineErrors?.purchaseOrderItemId?.message}>
                    {(props) => (
                      <select
                        {...props}
                        {...register(`lines.${index}.purchaseOrderItemId`, {
                          onChange: (event: { target: { value: string } }) =>
                            onLineOrderItemChange(index, event.target.value),
                        })}
                        disabled={!purchaseOrderId}
                        className={`${inputClass} disabled:bg-slate-100`}
                      >
                        <option value="">Not linked</option>
                        {unknownItem && <option value={selectedItem}>Line of another order</option>}
                        {poLines.map((l) => (
                          <option key={l.id} value={l.id}>
                            {l.lineNumber}. {l.description}
                          </option>
                        ))}
                      </select>
                    )}
                  </Field>
                </div>
                <div className="sm:col-span-4">
                  <Field
                    label={`Line ${index + 1} description`}
                    error={lineErrors?.description?.message}
                    hint={lineNote(`lines.${index}.description`)}
                  >
                    {(props) => (
                      <input
                        {...props}
                        {...register(`lines.${index}.description`)}
                        className={inputClass}
                      />
                    )}
                  </Field>
                </div>
                <div className="sm:col-span-2">
                  <Field
                    label="Quantity"
                    error={lineErrors?.quantity?.message}
                    hint={lineNote(`lines.${index}.quantity`)}
                  >
                    {(props) => (
                      <input
                        {...props}
                        {...register(`lines.${index}.quantity`)}
                        inputMode="decimal"
                        className={`${inputClass} text-right tabular-nums`}
                      />
                    )}
                  </Field>
                </div>
                <div className="sm:col-span-2">
                  <Field
                    label="Unit price"
                    error={lineErrors?.unitPrice?.message}
                    hint={lineNote(`lines.${index}.unitPrice`)}
                  >
                    {(props) => (
                      <input
                        {...props}
                        {...register(`lines.${index}.unitPrice`)}
                        inputMode="decimal"
                        className={`${inputClass} text-right tabular-nums`}
                      />
                    )}
                  </Field>
                </div>
                <div className="flex items-center justify-between gap-3 sm:col-span-12">
                  <p className="text-sm text-slate-600">
                    Line amount:{' '}
                    <output className="font-medium text-slate-900 tabular-nums">
                      {amount !== undefined ? formatMoney(amount, currency) : '—'}
                    </output>
                    {unknownItem && (
                      <span className="ml-2 text-amber-800">
                        · billed against a line of another order
                      </span>
                    )}
                  </p>
                  <button
                    type="button"
                    onClick={() => {
                      setLineRemoved(true);
                      remove(index);
                    }}
                    disabled={fields.length === 1}
                    className="text-sm font-medium text-rose-700 hover:underline disabled:opacity-40"
                  >
                    Remove line {index + 1}
                  </button>
                </div>
              </li>
            );
          })}
        </ol>
        <button
          type="button"
          onClick={() => append({ ...EMPTY_INVOICE_LINE })}
          disabled={fields.length >= MAX_LINES}
          className="rounded-lg border border-slate-300 px-3 py-1.5 text-sm font-medium text-slate-800 hover:bg-slate-50 disabled:opacity-40"
        >
          Add line
        </button>
      </fieldset>

      <fieldset className="grid gap-5 rounded-2xl border border-slate-200 bg-white shadow-sm p-5 sm:grid-cols-3">
        <legend className="px-1 font-semibold text-slate-900">Totals as printed</legend>
        <Field
          label="Subtotal (net)"
          error={errors.subtotalAmount?.message}
          hint={fieldNotes.subtotalAmount}
        >
          {(props) => (
            <input
              {...props}
              {...register('subtotalAmount')}
              inputMode="decimal"
              className={`${inputClass} text-right tabular-nums`}
            />
          )}
        </Field>
        <Field label="Tax" error={errors.taxAmount?.message} hint={fieldNotes.taxAmount}>
          {(props) => (
            <input
              {...props}
              {...register('taxAmount')}
              inputMode="decimal"
              className={`${inputClass} text-right tabular-nums`}
            />
          )}
        </Field>
        <Field label="Total" error={errors.totalAmount?.message} hint={fieldNotes.totalAmount}>
          {(props) => (
            <input
              {...props}
              {...register('totalAmount')}
              inputMode="decimal"
              className={`${inputClass} text-right tabular-nums`}
            />
          )}
        </Field>
        <TotalsCheck
          currency={currency}
          linesTotal={linesTotal}
          subtotal={subtotal}
          statedSum={statedSum}
          total={total}
        />
        <div className="sm:col-span-3">
          <Field label="Notes (optional)" error={errors.notes?.message}>
            {(props) => (
              <textarea {...props} {...register('notes')} rows={2} className={inputClass} />
            )}
          </Field>
        </div>
      </fieldset>

      <div className="flex gap-3">
        <button
          type="submit"
          disabled={isSubmitting || submitDisabled}
          className="rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white hover:bg-brand-800 disabled:opacity-60"
        >
          {isSubmitting ? 'Saving…' : submitLabel}
        </button>
        <button
          type="button"
          onClick={onCancel}
          className="rounded-lg border border-slate-300 px-4 py-2 text-sm font-medium text-slate-800 hover:bg-slate-50"
        >
          Cancel
        </button>
      </div>
    </form>
  );
}

interface TotalsCheckProps {
  currency: CurrencyCode;
  linesTotal: string | undefined;
  subtotal: string;
  statedSum: string | undefined;
  total: string;
}

/** Live preview of matching rule M9 (Σ lines = subtotal; subtotal + tax = total). Informational only. */
function TotalsCheck({ currency, linesTotal, subtotal, statedSum, total }: TotalsCheckProps) {
  const subtotalCheck = linesTotal !== undefined ? compareAmounts(linesTotal, subtotal) : undefined;
  const totalCheck = statedSum !== undefined ? compareAmounts(statedSum, total) : undefined;
  const row = (ok: boolean | undefined, text: string) => (
    <li className={ok === false ? 'text-amber-900' : 'text-slate-700'}>
      <span aria-hidden="true">{ok === undefined ? '·' : ok ? '✓' : '⚠'}</span> {text}
    </li>
  );
  return (
    <div
      role="status"
      aria-label="Totals check"
      className="rounded-lg bg-slate-50 p-3 text-sm sm:col-span-3"
    >
      <p className="font-medium text-slate-900">Totals check</p>
      <ul className="mt-1 space-y-1 tabular-nums">
        {row(
          subtotalCheck === undefined ? undefined : subtotalCheck === 0,
          linesTotal === undefined
            ? 'Lines total appears once every line has a quantity and price.'
            : subtotalCheck === 0
              ? `Lines add up to the subtotal (${formatMoney(linesTotal, currency)}).`
              : `Lines add up to ${formatMoney(linesTotal, currency)}, but the stated subtotal differs.`,
        )}
        {row(
          totalCheck === undefined ? undefined : totalCheck === 0,
          statedSum === undefined
            ? 'Subtotal + tax is checked against the total once both are entered.'
            : totalCheck === 0
              ? `Subtotal + tax = total (${formatMoney(statedSum, currency)}).`
              : `Subtotal + tax is ${formatMoney(statedSum, currency)}, but the stated total differs.`,
        )}
      </ul>
      <p className="mt-2 text-xs text-slate-500">
        Differences do not block saving: enter the invoice as printed. Matching reports them as a
        total mismatch.
      </p>
    </div>
  );
}
