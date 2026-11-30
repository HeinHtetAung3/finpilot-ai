import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch, requestHeaders } from '../../test/fetchMock';
import { renderApp } from '../../test/renderApp';
import { APPROVER, demoSession, NO_SESSION } from '../../test/sessionFixtures';
import { answerConfirm } from '../../test/confirm';

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('demo session flow', () => {
  it('starts a demo from the landing page and lands in the workspace', async () => {
    const fetchMock = mockFetch({
      'GET /api/v1/demo/session': NO_SESSION,
      'POST /api/v1/demo/sessions': { status: 201, body: demoSession() },
    });
    renderApp('/');

    await userEvent.click(await screen.findByRole('button', { name: 'Try Interactive Demo' }));

    expect(await screen.findByText(/What is waiting for Jordan Lee /)).toBeInTheDocument();
    expect(screen.getByLabelText('Acting as')).toHaveDisplayValue('Jordan Lee — AP Clerk');
    // Starting a demo needs no CSRF token (there is no session yet).
    const startCall = fetchMock.mock.calls.findIndex(([, init]) => init?.method === 'POST');
    expect(requestHeaders(fetchMock, startCall)['X-CSRF-Token']).toBeUndefined();
  });

  it('restores an existing session on reload and offers to continue', async () => {
    mockFetch({ 'GET /api/v1/demo/session': { status: 200, body: demoSession() } });
    renderApp('/');

    expect(
      await screen.findByRole('link', { name: 'Continue demo as Jordan Lee' }),
    ).toBeInTheDocument();
  });

  it('redirects /app to the landing page when there is no session', async () => {
    mockFetch({ 'GET /api/v1/demo/session': NO_SESSION });
    const { router } = renderApp('/app');

    expect(await screen.findByRole('button', { name: 'Try Interactive Demo' })).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/');
  });

  it('switches identity with the CSRF token and adopts the rotated token', async () => {
    const fetchMock = mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession() },
      'PUT /api/v1/demo/session/actor': {
        status: 200,
        body: demoSession(APPROVER, 'csrf-approver'),
      },
      'DELETE /api/v1/demo/session': { status: 204 },
    });
    renderApp('/app');

    const select = await screen.findByLabelText('Acting as');
    await userEvent.selectOptions(select, APPROVER.id);
    expect(await answerConfirm(true)).toContain(
      "Switch to Sam Rivera (Approver)?You'll see approval actions instead of clerk actions.",
    );

    expect(await screen.findByText(/What is waiting for Sam Rivera /)).toBeInTheDocument();
    const putCall = fetchMock.mock.calls.findIndex(([, init]) => init?.method === 'PUT');
    expect(requestHeaders(fetchMock, putCall)['X-CSRF-Token']).toBe('csrf-clerk');
    expect(JSON.parse(fetchMock.mock.calls[putCall][1]?.body as string)).toEqual({
      actorId: APPROVER.id,
    });

    // The next state-changing request uses the NEW token returned by the switch.
    await userEvent.click(screen.getByRole('button', { name: 'End demo' }));
    await answerConfirm(true);
    await waitFor(() =>
      expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'DELETE')).toBe(true),
    );
    const deleteCall = fetchMock.mock.calls.findIndex(([, init]) => init?.method === 'DELETE');
    expect(requestHeaders(fetchMock, deleteCall)['X-CSRF-Token']).toBe('csrf-approver');
  });

  it('ends the demo and returns to the landing page with a notice', async () => {
    mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession() },
      'DELETE /api/v1/demo/session': { status: 204 },
    });
    const { router } = renderApp('/app');

    await userEvent.click(await screen.findByRole('button', { name: 'End demo' }));
    await answerConfirm(true);

    expect(await screen.findByText(/Demo ended/)).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/');
  });

  it('shows a clear message when the demo is at capacity', async () => {
    mockFetch({
      'GET /api/v1/demo/session': NO_SESSION,
      'POST /api/v1/demo/sessions': {
        status: 503,
        contentType: 'application/problem+json',
        body: { status: 503, code: 'DEMO_CAPACITY_REACHED' },
      },
    });
    renderApp('/');

    await userEvent.click(await screen.findByRole('button', { name: 'Try Interactive Demo' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/demo is busy/i);
  });
});

describe('a demo that ends while it is used', () => {
  it('returns to the start page with a notice when any request is answered with 401', async () => {
    mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession() },
      'GET /api/v1/dashboard/summary': {
        status: 401,
        contentType: 'application/problem+json',
        body: { status: 401, code: 'SESSION_REQUIRED' },
      },
    });
    renderApp('/app');

    expect(
      await screen.findByText('Your demo session has ended. Start a new one to continue.'),
    ).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Try Interactive Demo' })).toBeInTheDocument();
    expect(screen.queryByRole('navigation', { name: 'Main' })).not.toBeInTheDocument();
  });

  it('keeps the demo open when a request fails for another reason', async () => {
    mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession() },
      'GET /api/v1/dashboard/summary': {
        status: 500,
        contentType: 'application/problem+json',
        body: { status: 500, code: 'INTERNAL_ERROR' },
      },
    });
    renderApp('/app');

    // Every failing panel shows its own alert (here the summary, and the queue the mock does not know).
    expect((await screen.findAllByRole('alert')).length).toBeGreaterThan(0);
    expect(screen.getByRole('navigation', { name: 'Main' })).toBeInTheDocument();
    expect(screen.queryByText(/Your demo session has ended/)).not.toBeInTheDocument();
  });
});

describe('identity switcher', () => {
  it('shows the identity colour next to the title and switches nothing when the confirmation is cancelled', async () => {
    const fetchMock = mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession() },
      'PUT /api/v1/demo/session/actor': {
        status: 200,
        body: demoSession(APPROVER, 'csrf-approver'),
      },
    });
    renderApp('/app');
    const select = await screen.findByLabelText('Acting as');
    expect(screen.getByTestId('identity-colour')).toHaveClass('bg-teal-500');
    expect(screen.getByTestId('identity-colour')).toHaveAttribute('title', 'clerk');

    await userEvent.selectOptions(select, APPROVER.id);
    await answerConfirm(false);

    expect(select).toHaveDisplayValue('Jordan Lee — AP Clerk');
    expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'PUT')).toBe(false);
  });

  it('turns violet for the approver', async () => {
    mockFetch({ 'GET /api/v1/demo/session': { status: 200, body: demoSession(APPROVER) } });
    renderApp('/app');

    await screen.findByLabelText('Acting as');
    expect(screen.getByTestId('identity-colour')).toHaveClass('bg-violet-600');
  });
});
