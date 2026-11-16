import type { DemoActor, DemoSession } from '../types/session';

export const CLERK: DemoActor = {
  id: '00000000-0000-4000-8000-000000000001',
  displayName: 'Jordan Lee',
  title: 'AP Clerk',
  roles: ['AP_CLERK'],
};

export const APPROVER: DemoActor = {
  id: '00000000-0000-4000-8000-000000000002',
  displayName: 'Sam Rivera',
  title: 'Approver',
  roles: ['APPROVER'],
};

export const MANAGER: DemoActor = {
  id: '00000000-0000-4000-8000-000000000003',
  displayName: 'Morgan Diaz',
  title: 'Finance Manager',
  roles: ['AP_CLERK', 'APPROVER'],
};

export function demoSession(actor: DemoActor = CLERK, csrfToken = 'csrf-clerk'): DemoSession {
  return {
    actor,
    availableActors: [CLERK, APPROVER, MANAGER],
    workspace: {
      seedVersion: 1,
      createdAt: '2026-01-15T10:00:00Z',
      expiresAt: '2026-01-15T14:00:00Z',
    },
    sessionExpiresAt: '2026-01-15T14:00:00Z',
    csrfToken,
  };
}

export const NO_SESSION = {
  status: 401,
  contentType: 'application/problem+json',
  body: { status: 401, code: 'SESSION_REQUIRED' },
};
