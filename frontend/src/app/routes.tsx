import type { RouteObject } from 'react-router';

import { DemoEntryPage } from '../features/session/DemoEntryPage';
import { RequireSession } from '../features/session/RequireSession';
import { WorkspaceHomePage } from '../features/session/WorkspaceHomePage';
import { WorkspaceSettingsPage } from '../features/session/WorkspaceSettingsPage';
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
        ],
      },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
];
