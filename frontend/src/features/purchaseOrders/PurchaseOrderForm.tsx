import { zodResolver } from '@hookform/resolvers/zod';
import { useFieldArray, useForm, useWatch, type FieldPath } from 'react-hook-form';

import { Field, inputClass } from '../../components/FormField';
import { formatMoney, lineAmount, sumAmounts } from '../../lib/decimal';
import { describeApiError, fieldViolations, problemCode } from '../../lib/problems';
import { CURRENCIES } from '../../types/api';
import type { SupplierRef } from '../../types/purchaseOrder';
import { useSuppliers } from '../suppliers/supplierQueries';
import {
  EMPTY_LINE,
  purchaseOrderSchema,
  toFormPath,
  type PurchaseOrderFormValues,
} from './purchaseOrderSchema';

interface PurchaseOrderFormProps {
  defaultValues: PurchaseOrderFormValues;
  /** The draft's current supplier (edit mode), shown even if it has been deactivated since. */
  currentSupplier?: SupplierRef;
  submitLabel: string;
  onSubmit: (values: PurchaseOrderFormValues) => Promise<unknown>;
  onCancel: () => void;
  onReloadLatest?: () => void;
}

const MAX_LINES = 50;

/**
 * Draft PO form with a line editor. Line amounts and the total are an exact **preview** (BigInt decimals, HALF_UP),
 * so the visitor sees what the server will store; the server computes and stores the real values.
 */
export function PurchaseOrderForm({
  defaultValues,
  currentSupplier,
  submitLabel,
  onSubmit,
  onCancel,
  onReloadLatest,
}: PurchaseOrderFormProps) {
  const suppliers = useSuppliers({ status: 'ACTIVE', size: 100, sort: 'name' });
  const {
    control,
    register,
    handleSubmit,
    setError,
    setValue,
    formState: { errors, isSubmitting },
  } = useForm<PurchaseOrderFormValues>({
    resolver: zodResolver(purchaseOrderSchema),
    defaultValues,
  });
  const { fields, append, remove } = useFieldArray({ control, name: 'lines' });
  const lines = useWatch({ control, name: 'lines' });
  const currency = useWatch({ control, name: 'currency' });

  const amounts = lines.map((line) => lineAmount(line.quantity ?? '', line.unitPrice ?? ''));
  const complete = amounts.every((a): a is string => a !== undefined);
  const total = complete ? sumAmounts(amounts) : undefined;

  const activeSuppliers = suppliers.data?.items ?? [];
  const showCurrentSupplier =
    currentSupplier !== undefined && !activeSuppliers.some((s) => s.id === currentSupplier.id);

  const submit = handleSubmit(async (values) => {
    try {
      await onSubmit(values);
    } catch (error) {
      const code = problemCode(error);
      if (code === 'SUPPLIER_INACTIVE' || code === 'REFERENCE_NOT_FOUND') {
        setError('supplierId', { message: describeApiError(error) });
        return;
      }
      const violations = fieldViolations(error);
      if (violations.length > 0) {
        violations.forEach((v) =>
          setError(toFormPath(v.field) as FieldPath<PurchaseOrderFormValues>, {
            message: v.message,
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
              ? 'This purchase order is no longer a draft, so it cannot be edited.'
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
        <legend className="px-1 font-semibold text-slate-900">Order</legend>
        <Field
          label="Supplier"
          error={errors.supplierId?.message}
          hint="Only active suppliers can receive new orders."
        >
          {(props) => (
            <select
              {...props}
              {...register('supplierId', {
                onChange: (event: { target: { value: string } }) => {
                  const chosen = activeSuppliers.find((s) => s.id === event.target.value);
                  if (chosen) setValue('currency', chosen.defaultCurrency);
                },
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
          label="Currency"
          error={errors.currency?.message}
          hint="Defaults to the supplier's currency."
        >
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
        <Field label="Order date" error={errors.orderDate?.message}>
          {(props) => (
            <input {...props} {...register('orderDate')} type="date" className={inputClass} />
          )}
        </Field>
        <Field label="Expected delivery (optional)" error={errors.expectedDeliveryDate?.message}>
          {(props) => (
            <input
              {...props}
              {...register('expectedDeliveryDate')}
              type="date"
              className={inputClass}
            />
          )}
        </Field>
        <div className="sm:col-span-2">
          <Field label="Notes (optional)" error={errors.notes?.message}>
            {(props) => (
              <textarea {...props} {...register('notes')} rows={2} className={inputClass} />
            )}
          </Field>
        </div>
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
            return (
              <li
                key={field.id}
                aria-label={`Line ${index + 1}`}
                className="grid gap-3 border-b border-slate-100 pb-4 sm:grid-cols-12"
              >
                <div className="sm:col-span-5">
                  <Field
                    label={`Line ${index + 1} description`}
                    error={lineErrors?.description?.message}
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
                  <Field label="Item code" error={lineErrors?.itemCode?.message}>
                    {(props) => (
                      <input
                        {...props}
                        {...register(`lines.${index}.itemCode`)}
                        autoComplete="off"
                        className={inputClass}
                      />
                    )}
                  </Field>
                </div>
                <div className="sm:col-span-2">
                  <Field label="Quantity" error={lineErrors?.quantity?.message}>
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
                <div className="sm:col-span-1">
                  <Field label="Unit" error={lineErrors?.unitOfMeasure?.message}>
                    {(props) => (
                      <input
                        {...props}
                        {...register(`lines.${index}.unitOfMeasure`)}
                        className={`${inputClass} uppercase`}
                      />
                    )}
                  </Field>
                </div>
                <div className="sm:col-span-2">
                  <Field label="Unit price" error={lineErrors?.unitPrice?.message}>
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
                  </p>
                  <button
                    type="button"
                    onClick={() => remove(index)}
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
        <div className="flex flex-wrap items-center justify-between gap-3">
          <button
            type="button"
            onClick={() => append({ ...EMPTY_LINE })}
            disabled={fields.length >= MAX_LINES}
            className="rounded-lg border border-slate-300 px-3 py-1.5 text-sm font-medium text-slate-800 hover:bg-slate-50 disabled:opacity-40"
          >
            Add line
          </button>
          <p className="text-sm">
            Total (net of tax):{' '}
            <output aria-label="Order total" className="font-semibold tabular-nums">
              {total !== undefined ? formatMoney(total, currency) : '—'}
            </output>
          </p>
        </div>
        <p className="text-xs text-slate-500">
          Preview only: the server computes each amount as quantity × unit price, rounded half-up to
          2 decimals, and assigns line numbers.
        </p>
      </fieldset>

      <div className="flex gap-3">
        <button
          type="submit"
          disabled={isSubmitting}
          className="rounded-lg bg-brand-700 px-4 py-2 text-sm font-medium text-white hover:bg-brand-800 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand-700 disabled:opacity-60"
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
