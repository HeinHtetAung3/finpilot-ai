import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch, requestHeaders } from '../../test/fetchMock';
import { renderApp } from '../../test/renderApp';
import { demoSession, MANAGER } from '../../test/sessionFixtures';
import { answerConfirm } from '../../test/confirm';

afterEach(() => {
  vi.unstubAllGlobals();
});

const USAGE = {
  'GET /api/v1/ai/usage': {
    status: 200,
    body: {
      documentReading: { mode: 'DEMO', limit: 10, remaining: 10 },
      explanations: { mode: 'RULES', limit: null, remaining: null },
      assistant: { mode: 'RULES', limit: null, remaining: null },
    },
  },
};

const resetSection = () => screen.getByRole('region', { name: 'Reset workspace' });

describe('WorkspaceSettingsPage', () => {
  it('shows who answers each AI feature and what is left, and what the demo does not do', async () => {
    mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession() },
      'GET /api/v1/ai/usage': {
        status: 200,
        body: {
          documentReading: { mode: 'DEMO', limit: 10, remaining: 8 },
          explanations: { mode: 'RULES', limit: null, remaining: null },
          assistant: { mode: 'AI', limit: 30, remaining: 30 },
        },
      },
    });
    renderApp('/app/workspace');

    const usage = await screen.findByLabelText('AI usage');
    expect(usage).toHaveTextContent('Document readingDemo reader, not AI · 8 of 10 left');
    expect(usage).toHaveTextContent('Matching explanationsFixed rules, without AI · no limit');
    expect(usage).toHaveTextContent('Assistant questionsAI · 30 of 30 left');
    expect(screen.getByRole('region', { name: 'What this demo does not do' })).toHaveTextContent(
      'No real money moves',
    );
  });

  it('only enables reset after typing the exact confirmation word', async () => {
    mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession(MANAGER, 'csrf-1') },
    });
    renderApp('/app/workspace');

    const section = await screen.findByRole('region', { name: 'Reset workspace' });
    const button = within(section).getByRole('button', { name: 'Reset workspace' });
    const input = within(section).getByLabelText(/Type RESET to confirm/);

    expect(button).toBeDisabled();
    await userEvent.type(input, 'reset');
    expect(button).toBeDisabled();
    await userEvent.clear(input);
    await userEvent.type(input, 'RESET');
    expect(button).toBeEnabled();
  });

  it('resets with the CSRF token, adopts the rotated session and confirms success', async () => {
    const fetchMock = mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession(MANAGER, 'csrf-before') },
      'POST /api/v1/demo/workspace/reset': {
        status: 200,
        body: demoSession(MANAGER, 'csrf-after'),
      },
      'DELETE /api/v1/demo/session': { status: 204 },
    });
    renderApp('/app/workspace');

    await userEvent.type(await screen.findByLabelText(/Type RESET to confirm/), 'RESET');
    await userEvent.click(within(resetSection()).getByRole('button', { name: 'Reset workspace' }));

    expect(
      await screen.findByText(/Workspace reset\. You are working with fresh demo data/),
    ).toHaveAttribute('role', 'status');
    const resetCall = fetchMock.mock.calls.findIndex(
      ([url]) => url === '/api/v1/demo/workspace/reset',
    );
    expect(requestHeaders(fetchMock, resetCall)['X-CSRF-Token']).toBe('csrf-before');
    expect(JSON.parse(fetchMock.mock.calls[resetCall][1]?.body as string)).toEqual({
      confirmation: 'RESET',
    });

    // Later state-changing requests use the token issued by the reset.
    const endSection = screen.getByRole('region', { name: 'End demo' });
    await userEvent.click(within(endSection).getByRole('button', { name: 'End demo' }));
    await answerConfirm(true);
    await waitFor(() =>
      expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'DELETE')).toBe(true),
    );
    const endCall = fetchMock.mock.calls.findIndex(([, init]) => init?.method === 'DELETE');
    expect(requestHeaders(fetchMock, endCall)['X-CSRF-Token']).toBe('csrf-after');
  });

  it('explains a rate-limited reset and keeps the workspace', async () => {
    mockFetch({
      ...USAGE,
      'GET /api/v1/demo/session': { status: 200, body: demoSession() },
      'POST /api/v1/demo/workspace/reset': {
        status: 429,
        contentType: 'application/problem+json',
        body: { status: 429, code: 'RATE_LIMITED' },
      },
    });
    renderApp('/app/workspace');

    await userEvent.type(await screen.findByLabelText(/Type RESET to confirm/), 'RESET');
    await userEvent.click(within(resetSection()).getByRole('button', { name: 'Reset workspace' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(
      /reset this workspace several times/,
    );
    expect(screen.getByRole('region', { name: 'This workspace' })).toHaveTextContent(
      'Jordan Lee — AP Clerk',
    );
  });

  it('shows who is acting and how long the workspace has left', async () => {
    // 30 s of slack: time keeps running while the page chunk loads, and minutes are rounded down.
    vi.useFakeTimers({ shouldAdvanceTime: true, now: new Date('2026-01-15T10:17:30Z') });
    try {
      mockFetch({ 'GET /api/v1/demo/session': { status: 200, body: demoSession() } });
      renderApp('/app/workspace');

      const facts = await screen.findByRole('region', { name: 'This workspace' });
      expect(facts).toHaveTextContent('Jordan Lee — AP Clerk');
      expect(facts).toHaveTextContent('3 h 42 min');
    } finally {
      vi.useRealTimers();
    }
  });
});
