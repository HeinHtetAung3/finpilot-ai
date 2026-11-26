import { useQuery } from '@tanstack/react-query';

import { apiGet } from '../../lib/apiClient';
import type { PageResponse } from '../../types/api';
import type { DashboardSummary } from '../../types/dashboard';
import type { InvoiceSummary } from '../../types/invoice';

/**
 * BR-12: the figures must reflect every change, so the dashboard is fetched again whenever it is shown instead of
 * trusting the cache (it is one small request).
 */
export function useDashboardSummary() {
  return useQuery({
    queryKey: ['dashboard', 'summary'],
    queryFn: ({ signal }) => apiGet<DashboardSummary>('/api/v1/dashboard/summary', { signal }),
    staleTime: 0,
    refetchOnMount: 'always',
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
