/** Mirrors backend `com.finpilot.demo.api.SessionResponse`. */
export type DemoRole = 'AP_CLERK' | 'APPROVER';

export interface DemoActor {
  id: string;
  displayName: string;
  title: string;
  roles: DemoRole[];
}

export interface DemoSession {
  actor: DemoActor;
  availableActors: DemoActor[];
  workspace: { seedVersion: number; createdAt: string; expiresAt: string };
  /** ISO-8601 UTC instant. */
  sessionExpiresAt: string;
  /** Kept in memory only and sent as X-CSRF-Token on state-changing requests. */
  csrfToken: string;
}
