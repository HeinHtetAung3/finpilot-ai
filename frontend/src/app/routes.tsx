import type { RouteObject } from 'react-router';

import { ApprovalDetailPage } from '../features/approvals/ApprovalDetailPage';
import { ApprovalsListPage } from '../features/approvals/ApprovalsListPage';
import { AuditPage } from '../features/audit/AuditPage';
import { DemoEntryPage } from '../features/session/DemoEntryPage';
import { RequireSession } from '../features/session/RequireSession';
import { WorkspaceHomePage } from '../features/session/WorkspaceHomePage';
import { WorkspaceSettingsPage } from '../features/session/WorkspaceSettingsPage';
import { ExceptionDetailPage } from '../features/exceptions/ExceptionDetailPage';
import { ExceptionsListPage } from '../features/exceptions/ExceptionsListPage';
import { AssistantPage } from '../features/assistant/AssistantPage';
import { ExtractionDetailPage } from '../features/extractions/ExtractionDetailPage';
import { ExtractionsPage } from '../features/extractions/ExtractionsPage';
import { GoodsReceiptDetailPage } from '../features/goodsReceipts/GoodsReceiptDetailPage';
import { GoodsReceiptsListPage } from '../features/goodsReceipts/GoodsReceiptsListPage';
import { ReceiveGoodsPage } from '../features/goodsReceipts/ReceiveGoodsPage';
import { InvoiceDetailPage } from '../features/invoices/InvoiceDetailPage';
import { InvoiceCreatePage, InvoiceEditPage } from '../features/invoices/InvoiceFormPages';
import { InvoicesListPage } from '../features/invoices/InvoicesListPage';
import { PurchaseOrderDetailPage } from '../features/purchaseOrders/PurchaseOrderDetailPage';
import {
  PurchaseOrderCreatePage,
  PurchaseOrderEditPage,
} from '../features/purchaseOrders/PurchaseOrderFormPages';
import { PurchaseOrdersListPage } from '../features/purchaseOrders/PurchaseOrdersListPage';
import { SupplierDetailPage } from '../features/suppliers/SupplierDetailPage';
import { SupplierCreatePage, SupplierEditPage } from '../features/suppliers/SupplierFormPages';
import { SuppliersListPage } from '../features/suppliers/SuppliersListPage';
import { SystemStatusPage } from '../features/system/SystemStatusPage';
import { AppLayout } from './AppLayout';
import { NotFoundPage } from './NotFoundPage';

/** Route table, shared by the browser router and by tests (memory router). See docs/ui-design.md §2. */
export const routes: RouteObject[] = [
  {
    path: '/',
    element: <AppLayout />,
    children: [
      { index: true, element: <DemoEntryPage /> },
      { path: 'system-status', element: <SystemStatusPage /> },
      {
        path: 'app',
        element: <RequireSession />,
        children: [
          { index: true, element: <WorkspaceHomePage /> },
          { path: 'workspace', element: <WorkspaceSettingsPage /> },
          { path: 'suppliers', element: <SuppliersListPage /> },
          { path: 'suppliers/new', element: <SupplierCreatePage /> },
          { path: 'suppliers/:id', element: <SupplierDetailPage /> },
          { path: 'suppliers/:id/edit', element: <SupplierEditPage /> },
          { path: 'purchase-orders', element: <PurchaseOrdersListPage /> },
          { path: 'purchase-orders/new', element: <PurchaseOrderCreatePage /> },
          { path: 'purchase-orders/:id', element: <PurchaseOrderDetailPage /> },
          { path: 'purchase-orders/:id/edit', element: <PurchaseOrderEditPage /> },
          { path: 'purchase-orders/:id/receive', element: <ReceiveGoodsPage /> },
          { path: 'goods-receipts', element: <GoodsReceiptsListPage /> },
          { path: 'goods-receipts/:id', element: <GoodsReceiptDetailPage /> },
          { path: 'invoices', element: <InvoicesListPage /> },
          { path: 'invoices/new', element: <InvoiceCreatePage /> },
          { path: 'invoices/:id', element: <InvoiceDetailPage /> },
          { path: 'invoices/:id/edit', element: <InvoiceEditPage /> },
          { path: 'extractions', element: <ExtractionsPage /> },
          { path: 'extractions/:id', element: <ExtractionDetailPage /> },
          { path: 'exceptions', element: <ExceptionsListPage /> },
          { path: 'exceptions/:id', element: <ExceptionDetailPage /> },
          { path: 'approvals', element: <ApprovalsListPage /> },
          { path: 'approvals/:id', element: <ApprovalDetailPage /> },
          { path: 'audit', element: <AuditPage /> },
          { path: 'assistant', element: <AssistantPage /> },
        ],
      },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
];
