import type { RouteObject } from 'react-router';

import { DemoEntryPage } from '../features/session/DemoEntryPage';
import { RequireSession } from '../features/session/RequireSession';
import { WorkspaceHomePage } from '../features/session/WorkspaceHomePage';
import { WorkspaceSettingsPage } from '../features/session/WorkspaceSettingsPage';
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
        ],
      },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
];
