import type { RouteObject } from 'react-router';

import { DemoEntryPage } from '../features/session/DemoEntryPage';
import { RequireSession } from '../features/session/RequireSession';
import { AppLayout } from './AppLayout';
import { NotFoundPage } from './NotFoundPage';

/**
 * Route table, shared by the browser router and by tests (memory router). See docs/ui-design.md §2.
 *
 * The shell, the landing page and the not-found page are in the main bundle; every workspace page is loaded on first
 * use, one chunk per feature, so a visitor downloads only what they open. Several routes of one feature share a
 * chunk because they import the same module.
 */
const page =
  <M,>(load: () => Promise<M>, pick: (module: M) => React.ComponentType) =>
  async () => ({ Component: pick(await load()) });

const suppliers = () => import('../features/suppliers/routes');
const purchaseOrders = () => import('../features/purchaseOrders/routes');
const goodsReceipts = () => import('../features/goodsReceipts/routes');
const invoices = () => import('../features/invoices/routes');
const extractions = () => import('../features/extractions/routes');
const exceptions = () => import('../features/exceptions/routes');
const approvals = () => import('../features/approvals/routes');

export const routes: RouteObject[] = [
  {
    path: '/',
    element: <AppLayout />,
    // Shown only while the first page's chunk loads on a fresh visit.
    hydrateFallbackElement: (
      <p role="status" className="p-8 text-sm text-slate-500">
        Loading FinPilot AI…
      </p>
    ),
    children: [
      { index: true, element: <DemoEntryPage />, handle: { title: 'Try the demo' } },
      {
        path: 'system-status',
        handle: { title: 'System status' },
        lazy: page(
          () => import('../features/system/SystemStatusPage'),
          (m) => m.SystemStatusPage,
        ),
      },
      {
        path: 'app',
        element: <RequireSession />,
        children: [
          {
            index: true,
            handle: { title: 'Dashboard' },
            lazy: page(
              () => import('../features/dashboard/DashboardPage'),
              (m) => m.DashboardPage,
            ),
          },
          {
            path: 'workspace',
            handle: { title: 'Workspace settings' },
            lazy: page(
              () => import('../features/session/WorkspaceSettingsPage'),
              (m) => m.WorkspaceSettingsPage,
            ),
          },
          {
            path: 'suppliers',
            handle: { title: 'Suppliers' },
            lazy: page(suppliers, (m) => m.SuppliersListPage),
          },
          {
            path: 'suppliers/new',
            handle: { title: 'New supplier' },
            lazy: page(suppliers, (m) => m.SupplierCreatePage),
          },
          {
            path: 'suppliers/:id',
            handle: { title: 'Supplier' },
            lazy: page(suppliers, (m) => m.SupplierDetailPage),
          },
          {
            path: 'suppliers/:id/edit',
            handle: { title: 'Edit supplier' },
            lazy: page(suppliers, (m) => m.SupplierEditPage),
          },
          {
            path: 'purchase-orders',
            handle: { title: 'Purchase orders' },
            lazy: page(purchaseOrders, (m) => m.PurchaseOrdersListPage),
          },
          {
            path: 'purchase-orders/new',
            handle: { title: 'New purchase order' },
            lazy: page(purchaseOrders, (m) => m.PurchaseOrderCreatePage),
          },
          {
            path: 'purchase-orders/:id',
            handle: { title: 'Purchase order' },
            lazy: page(purchaseOrders, (m) => m.PurchaseOrderDetailPage),
          },
          {
            path: 'purchase-orders/:id/edit',
            handle: { title: 'Edit purchase order' },
            lazy: page(purchaseOrders, (m) => m.PurchaseOrderEditPage),
          },
          {
            path: 'purchase-orders/:id/receive',
            handle: { title: 'Receive goods' },
            lazy: page(goodsReceipts, (m) => m.ReceiveGoodsPage),
          },
          {
            path: 'goods-receipts',
            handle: { title: 'Goods receipts' },
            lazy: page(goodsReceipts, (m) => m.GoodsReceiptsListPage),
          },
          {
            path: 'goods-receipts/:id',
            handle: { title: 'Goods receipt' },
            lazy: page(goodsReceipts, (m) => m.GoodsReceiptDetailPage),
          },
          {
            path: 'invoices',
            handle: { title: 'Invoices' },
            lazy: page(invoices, (m) => m.InvoicesListPage),
          },
          {
            path: 'invoices/new',
            handle: { title: 'New invoice' },
            lazy: page(invoices, (m) => m.InvoiceCreatePage),
          },
          {
            path: 'invoices/:id',
            handle: { title: 'Invoice' },
            lazy: page(invoices, (m) => m.InvoiceDetailPage),
          },
          {
            path: 'invoices/:id/edit',
            handle: { title: 'Edit invoice' },
            lazy: page(invoices, (m) => m.InvoiceEditPage),
          },
          {
            path: 'extractions',
            handle: { title: 'Document readings' },
            lazy: page(extractions, (m) => m.ExtractionsPage),
          },
          {
            path: 'extractions/:id',
            handle: { title: 'Document reading' },
            lazy: page(extractions, (m) => m.ExtractionDetailPage),
          },
          {
            path: 'exceptions',
            handle: { title: 'Exceptions' },
            lazy: page(exceptions, (m) => m.ExceptionsListPage),
          },
          {
            path: 'exceptions/:id',
            handle: { title: 'Exception' },
            lazy: page(exceptions, (m) => m.ExceptionDetailPage),
          },
          {
            path: 'approvals',
            handle: { title: 'Approvals' },
            lazy: page(approvals, (m) => m.ApprovalsListPage),
          },
          {
            path: 'approvals/:id',
            handle: { title: 'Approval request' },
            lazy: page(approvals, (m) => m.ApprovalDetailPage),
          },
          {
            path: 'tasks',
            handle: { title: 'Task list' },
            lazy: page(
              () => import('../features/tasks/TaskListPage'),
              (m) => m.TaskListPage,
            ),
          },
          {
            path: 'reports',
            handle: { title: 'Reports' },
            lazy: page(
              () => import('../features/reports/ReportsPage'),
              (m) => m.ReportsPage,
            ),
          },
          {
            path: 'matching',
            handle: { title: 'Three-way matching' },
            lazy: page(
              () => import('../features/matching/MatchingOverviewPage'),
              (m) => m.MatchingOverviewPage,
            ),
          },
          {
            path: 'audit',
            handle: { title: 'Audit history' },
            lazy: page(
              () => import('../features/audit/AuditPage'),
              (m) => m.AuditPage,
            ),
          },
          {
            path: 'assistant',
            handle: { title: 'Finance assistant' },
            lazy: page(
              () => import('../features/assistant/AssistantPage'),
              (m) => m.AssistantPage,
            ),
          },
        ],
      },
      { path: '*', element: <NotFoundPage />, handle: { title: 'Page not found' } },
    ],
  },
];
