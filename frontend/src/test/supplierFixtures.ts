import type { PageResponse } from '../types/api';
import type { Supplier } from '../types/supplier';

export function supplier(overrides: Partial<Supplier> = {}): Supplier {
  return {
    id: '10000000-0000-4000-8000-000000000001',
    supplierCode: 'HARBOR-01',
    name: 'Harbor Lane Office Supplies Ltd.',
    contactName: 'Priya Natarajan',
    contactEmail: 'accounts@harborlane.example.com',
    defaultCurrency: 'GBP',
    paymentTermsDays: 30,
    status: 'ACTIVE',
    version: 0,
    createdAt: '2026-01-15T10:00:00Z',
    updatedAt: '2026-01-15T10:00:00Z',
    deactivatedAt: null,
    ...overrides,
  };
}

export const ORBIT = supplier({
  id: '10000000-0000-4000-8000-000000000004',
  supplierCode: 'ORBIT-04',
  name: 'Orbit Print & Packaging Co.',
  defaultCurrency: 'USD',
  paymentTermsDays: 15,
  status: 'INACTIVE',
  deactivatedAt: '2026-01-15T10:00:00Z',
});

export function page<T>(items: T[]): PageResponse<T> {
  return {
    items,
    page: { number: 0, size: 20, totalElements: items.length, totalPages: items.length ? 1 : 0 },
  };
}
