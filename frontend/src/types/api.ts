/** Mirrors backend `com.finpilot.common.web.PageResponse` (docs/api-design.md §2.3). */
export interface PageResponse<T> {
  items: T[];
  page: { number: number; size: number; totalElements: number; totalPages: number };
}

/** Mirrors backend `com.finpilot.common.money.CurrencyCode`. */
export const CURRENCIES = ['USD', 'EUR', 'GBP'] as const;

export type CurrencyCode = (typeof CURRENCIES)[number];
