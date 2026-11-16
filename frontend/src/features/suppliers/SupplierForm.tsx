import { zodResolver } from '@hookform/resolvers/zod';
import { useId, useMemo, type ReactNode } from 'react';
import { useForm, type FieldPath } from 'react-hook-form';
import { z } from 'zod';

import { describeApiError, fieldViolations, problemCode } from '../../lib/problems';
import { CURRENCIES } from '../../types/api';
import {
  supplierCreateSchema,
  supplierEditSchema,
  type SupplierCreateValues,
} from './supplierSchema';

/** Form values for both modes; in edit mode `supplierCode` is shown read-only and never sent. */
export type SupplierFormValues = SupplierCreateValues;

interface SupplierFormProps {
  mode: 'create' | 'edit';
  defaultValues: SupplierFormValues;
  submitLabel: string;
  onSubmit: (values: SupplierFormValues) => Promise<unknown>;
  onCancel: () => void;
  /** Shown with a VERSION_CONFLICT error so the visitor can load the latest data. */
  onReloadLatest?: () => void;
}

const FIELDS: readonly FieldPath<SupplierFormValues>[] = [
  'supplierCode',
  'name',
  'contactName',
  'contactEmail',
  'defaultCurrency',
  'paymentTermsDays',
];

const inputClass =
  'mt-1 block w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm focus-visible:outline-2 focus-visible:outline-teal-700 aria-[invalid=true]:border-rose-500';

/**
 * Create/edit form. Client validation (Zod, mirroring the server) gives instant feedback; server errors are mapped
 * back onto the same fields (field violations, duplicate code) or shown as a form-level message.
 */
export function SupplierForm({
  mode,
  defaultValues,
  submitLabel,
  onSubmit,
  onCancel,
  onReloadLatest,
}: SupplierFormProps) {
  const schema = useMemo(
    () =>
      mode === 'create'
        ? supplierCreateSchema
        : supplierEditSchema.extend({ supplierCode: z.string() }),
    [mode],
  );
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<SupplierFormValues>({ resolver: zodResolver(schema), defaultValues });

  const submit = handleSubmit(async (values) => {
    try {
      await onSubmit(values);
    } catch (error) {
      const code = problemCode(error);
      if (code === 'DUPLICATE_SUPPLIER_CODE') {
        setError('supplierCode', { message: 'This code is already used in your workspace.' });
        return;
      }
      const violations = fieldViolations(error).filter((v) =>
        FIELDS.includes(v.field as FieldPath<SupplierFormValues>),
      );
      if (violations.length > 0) {
        violations.forEach((v) =>
          setError(v.field as FieldPath<SupplierFormValues>, { message: v.message }),
        );
        return;
      }
      setError('root', {
        type: code ?? 'server',
        message:
          code === 'VERSION_CONFLICT'
            ? 'Someone changed this supplier after you opened it. Reload the latest version, then apply your changes again.'
            : describeApiError(error),
      });
    }
  });

  return (
    <form onSubmit={(event) => void submit(event)} noValidate className="space-y-5">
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

      <div className="grid gap-5 sm:grid-cols-2">
        <Field label="Supplier code" error={errors.supplierCode?.message} hint="e.g. ACME-01">
          {(props) => (
            <input
              {...props}
              {...register('supplierCode', {
                setValueAs: (value: string) => value.trim().toUpperCase(),
              })}
              readOnly={mode === 'edit'}
              autoComplete="off"
              className={`${inputClass} uppercase read-only:bg-slate-100 read-only:text-slate-500`}
            />
          )}
        </Field>
        <Field label="Name" error={errors.name?.message}>
          {(props) => <input {...props} {...register('name')} className={inputClass} />}
        </Field>
        <Field label="Contact name (optional)" error={errors.contactName?.message}>
          {(props) => <input {...props} {...register('contactName')} className={inputClass} />}
        </Field>
        <Field
          label="Contact e-mail (optional)"
          error={errors.contactEmail?.message}
          hint="Demo data only: use an example address such as ap@supplier.example.com"
        >
          {(props) => (
            <input {...props} {...register('contactEmail')} type="email" className={inputClass} />
          )}
        </Field>
        <Field label="Default currency" error={errors.defaultCurrency?.message}>
          {(props) => (
            <select {...props} {...register('defaultCurrency')} className={inputClass}>
              {CURRENCIES.map((currency) => (
                <option key={currency} value={currency}>
                  {currency}
                </option>
              ))}
            </select>
          )}
        </Field>
        <Field label="Payment terms (days)" error={errors.paymentTermsDays?.message}>
          {(props) => (
            <input
              {...props}
              {...register('paymentTermsDays', { valueAsNumber: true })}
              type="number"
              min={0}
              max={180}
              className={inputClass}
            />
          )}
        </Field>
      </div>

      <div className="flex gap-3">
        <button
          type="submit"
          disabled={isSubmitting}
          className="rounded-lg bg-teal-700 px-4 py-2 text-sm font-medium text-white hover:bg-teal-800 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-teal-700 disabled:opacity-60"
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

interface FieldProps {
  label: string;
  error?: string;
  hint?: string;
  children: (props: {
    id: string;
    'aria-invalid': boolean;
    'aria-describedby'?: string;
  }) => ReactNode;
}

/** Label + control + hint + error, wired together with ids for screen readers. */
function Field({ label, error, hint, children }: FieldProps) {
  const id = useId();
  const describedBy = [hint ? `${id}-hint` : '', error ? `${id}-error` : '']
    .filter(Boolean)
    .join(' ');
  return (
    <div>
      <label htmlFor={id} className="block text-sm font-medium text-slate-800">
        {label}
      </label>
      {children({
        id,
        'aria-invalid': Boolean(error),
        'aria-describedby': describedBy || undefined,
      })}
      {hint && (
        <p id={`${id}-hint`} className="mt-1 text-xs text-slate-500">
          {hint}
        </p>
      )}
      {error && (
        <p id={`${id}-error`} className="mt-1 text-xs font-medium text-rose-700">
          {error}
        </p>
      )}
    </div>
  );
}
