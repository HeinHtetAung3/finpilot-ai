import {
  keepPreviousData,
  useMutation,
  useQuery,
  useQueryClient,
  type QueryClient,
} from '@tanstack/react-query';

import type { ApprovalListParams, ApprovalRequest } from '../../types/approval';
import type { Invoice } from '../../types/invoice';
import { invoiceKeys } from '../invoices/invoiceQueries';
import { matchingKeys } from '../matching/matchingQueries';
import {
  approveRequest,
  getApproval,
  listApprovals,
  listInvoiceApprovals,
  markPaymentReady,
  rejectRequest,
  reviseInvoice,
  submitInvoice,
} from './approvalApi';

export const approvalKeys = {
  all: ['approvals'] as const,
  list: (params: ApprovalListParams) => ['approvals', 'list', params] as const,
  invoice: (invoiceId: string) => ['approvals', 'invoice', invoiceId] as const,
  detail: (id: string) => ['approvals', 'detail', id] as const,
};

export function useApprovals(params: ApprovalListParams) {
  return useQuery({
    queryKey: approvalKeys.list(params),
    queryFn: ({ signal }) => listApprovals(params, signal),
    placeholderData: keepPreviousData,
  });
}

/** Number of pending requests for the navigation badge; `undefined` while unknown. */
export function usePendingApprovalCount(enabled: boolean): number | undefined {
  const params: ApprovalListParams = { status: 'PENDING', page: 0 };
  const query = useQuery({
    queryKey: approvalKeys.list(params),
    queryFn: ({ signal }) => listApprovals(params, signal),
    enabled,
  });
  return enabled ? query.data?.page.totalElements : undefined;
}

export function useInvoiceApprovals(invoiceId: string, enabled: boolean) {
  return useQuery({
    queryKey: approvalKeys.invoice(invoiceId),
    queryFn: ({ signal }) => listInvoiceApprovals(invoiceId, signal),
    enabled,
  });
}

export function useApproval(id: string) {
  return useQuery({
    queryKey: approvalKeys.detail(id),
    queryFn: ({ signal }) => getApproval(id, signal),
  });
}

/** The workflow moved: every approval view and every invoice view (status, history, lists) is stale. */
function refreshWorkflow(queryClient: QueryClient) {
  return Promise.all([
    queryClient.invalidateQueries({ queryKey: approvalKeys.all }),
    queryClient.invalidateQueries({ queryKey: invoiceKeys.all }),
  ]);
}

/**
 * Submit a draft. Refreshes on failure too: a blocked submission keeps its matching run, so the run list, the match
 * status and the exceptions have changed.
 */
export function useSubmitInvoice(invoiceId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (assignedApproverId?: string) => submitInvoice(invoiceId, assignedApproverId),
    onSettled: () =>
      Promise.all([
        refreshWorkflow(queryClient),
        queryClient.invalidateQueries({ queryKey: matchingKeys.runs(invoiceId) }),
        queryClient.invalidateQueries({ queryKey: ['exceptions'] }),
      ]),
  });
}

export type DecisionInput =
  { decision: 'APPROVE'; comment?: string } | { decision: 'REJECT'; reason: string };

/** Approve or reject. Refreshes on failure too, since a 409 may mean someone else decided first. */
export function useDecide(id: string) {
  const queryClient = useQueryClient();
  return useMutation<ApprovalRequest, unknown, DecisionInput>({
    mutationFn: (input) =>
      input.decision === 'APPROVE'
        ? approveRequest(id, input.comment)
        : rejectRequest(id, input.reason),
    onSettled: () => refreshWorkflow(queryClient),
  });
}

function useInvoiceTransition(transition: () => Promise<Invoice>) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: transition,
    onSettled: () => refreshWorkflow(queryClient),
  });
}

export const useReviseInvoice = (invoiceId: string) =>
  useInvoiceTransition(() => reviseInvoice(invoiceId));

export const useMarkPaymentReady = (invoiceId: string) =>
  useInvoiceTransition(() => markPaymentReady(invoiceId));
