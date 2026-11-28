import { keepPreviousData, useQuery } from '@tanstack/react-query';

import { apiGet } from '../../lib/apiClient';
import type { PageResponse } from '../../types/api';
import type { DashboardSummary } from '../../types/dashboard';
import type { InvoiceSummary } from '../../types/invoice';

/**
 * BR-12: the figures must reflect every change, so the dashboard is fetched again whenever it is shown instead of
 * trusting the cache (it is one small request). `query` is the period (`""` or `?from=…&to=…`); while another period
 * loads, the previous figures stay on screen.
 */
export function useDashboardSummary(query = '') {
  return useQuery({
    queryKey: ['dashboard', 'summary', query],
    queryFn: ({ signal }) =>
      apiGet<DashboardSummary>(`/api/v1/dashboard/summary${query}`, { signal }),
    staleTime: 0,
    refetchOnMount: 'always',
    placeholderData: keepPreviousData,
  });
}

/** The workspace's invoices, to link the scenario checklist to the seeded records and see what was done. */
export function useScenarioInvoices() {
  return useQuery({
    queryKey: ['invoices', 'dashboard-scenarios'],
    queryFn: ({ signal }) =>
      apiGet<PageResponse<InvoiceSummary>>('/api/v1/invoices?size=100', { signal }),
    staleTime: 0,
    refetchOnMount: 'always',
  });
}
