import type { CurrencyCode } from './api';

export type SupplierStatus = 'ACTIVE' | 'INACTIVE';

/** Mirrors backend `com.finpilot.supplier.api.SupplierResponse`. */
export interface Supplier {
  id: string;
  supplierCode: string;
  name: string;
  contactName: string | null;
  contactEmail: string | null;
  defaultCurrency: CurrencyCode;
  paymentTermsDays: number;
  status: SupplierStatus;
  version: number;
  createdAt: string;
  updatedAt: string;
  deactivatedAt: string | null;
}

export interface SupplierFields {
  name: string;
  contactName: string | null;
  contactEmail: string | null;
  defaultCurrency: CurrencyCode;
  paymentTermsDays: number;
}

export interface CreateSupplierRequest extends SupplierFields {
  supplierCode: string;
}

export interface UpdateSupplierRequest extends SupplierFields {
  version: number;
}

export interface SupplierListParams {
  q?: string;
  status?: SupplierStatus;
  /** A default currency; omitted for all. */
  currency?: CurrencyCode;
  page?: number;
  size?: number;
  sort?: string;
}
