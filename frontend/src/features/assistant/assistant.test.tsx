import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch, requestHeaders } from '../../test/fetchMock';
import { renderApp } from '../../test/renderApp';
import { APPROVER, demoSession } from '../../test/sessionFixtures';
import type { AssistantAnswer } from './assistantApi';

const PATH = 'POST /api/v1/assistant/questions';

const BLOCKED: AssistantAnswer = {
  outcome: 'ANSWERED',
  answer:
    '2 invoices are blocked by open exceptions: AP-000002 (billed more than received, line 1).',
  sources: [
    { entityType: 'INVOICE', entityId: 'inv-2', label: 'AP-000002' },
    { entityType: 'SUPPLIER', entityId: 'sup-2', label: 'Copperfield Logistics GmbH' },
  ],
  intent: 'BLOCKED_INVOICES',
  interpretedBy: 'RULES',
  model: null,
  fallback: null,
};

function setup(reply: { status: number; body?: unknown; contentType?: string }, approver = false) {
  const fetchMock = mockFetch({
    'GET /api/v1/demo/session': {
      status: 200,
      body: approver ? demoSession(APPROVER) : demoSession(),
    },
    [PATH]: reply,
  });
  renderApp('/app/assistant');
  return fetchMock;
}

const posts = (fetchMock: ReturnType<typeof mockFetch>) =>
  fetchMock.mock.calls.filter(([, init]) => init?.method === 'POST');

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

const usage = (mode: 'AI' | 'RULES', remaining: number | null) => ({
  status: 200,
  body: {
    documentReading: { mode: 'DEMO', limit: 10, remaining: 10 },
    explanations: { mode: 'RULES', limit: null, remaining: null },
    assistant: { mode, limit: mode === 'AI' ? 30 : null, remaining },
  },
});

describe('assistant usage', () => {
  it('says keyword rules answer without a limit when AI is off', async () => {
    mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession() },
      'GET /api/v1/ai/usage': usage('RULES', null),
    });
    renderApp('/app/assistant');

    expect(await screen.findByTestId('assistant-usage')).toHaveTextContent(
      'AI is switched off in this demo. Keyword rules understand every question, without a limit.',
    );
  });

  it('counts the AI questions left and reads the count again after asking', async () => {
    const fetchMock = mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession() },
      'GET /api/v1/ai/usage': usage('AI', 27),
      [PATH]: { status: 200, body: { ...BLOCKED, interpretedBy: 'AI', model: 'claude-haiku-5-5' } },
    });
    renderApp('/app/assistant');

    expect(await screen.findByTestId('assistant-usage')).toHaveTextContent(
      '27 of 30 left in this demo workspace',
    );
    const loads = () =>
      fetchMock.mock.calls.filter(([url]) => String(url) === '/api/v1/ai/usage').length;
    const before = loads();
    await userEvent.click(
      screen.getByRole('button', { name: 'Which invoices are blocked and why?' }),
    );
    await waitFor(() => expect(loads()).toBe(before + 1));
  });
});

describe('finance assistant', () => {
  it('answers a typed question with links to its sources and says how it was understood', async () => {
    const fetchMock = setup({ status: 200, body: BLOCKED });

    await userEvent.type(
      await screen.findByLabelText('Your question'),
      'Which invoices are blocked?',
    );
    await userEvent.click(screen.getByRole('button', { name: 'Ask' }));

    const conversation = await screen.findByRole('list', { name: 'Conversation' });
    await waitFor(() => expect(conversation).toHaveTextContent('2 invoices are blocked'));
    expect(conversation).toHaveTextContent('You asked: Which invoices are blocked?');
    const sources = within(conversation).getByRole('list', { name: 'Sources' });
    expect(within(sources).getByRole('link', { name: 'AP-000002' })).toHaveAttribute(
      'href',
      '/app/invoices/inv-2',
    );
    expect(
      within(sources).getByRole('link', { name: 'Copperfield Logistics GmbH' }),
    ).toHaveAttribute('href', '/app/suppliers/sup-2');
    expect(conversation).toHaveTextContent(
      'Computed from the workspace data. Question understood by keyword rules, without AI.',
    );
    const [[, init]] = posts(fetchMock);
    expect(JSON.parse(String(init?.body))).toEqual({ question: 'Which invoices are blocked?' });
    expect(
      requestHeaders(fetchMock, fetchMock.mock.calls.indexOf(posts(fetchMock)[0]))['X-CSRF-Token'],
    ).toBe('csrf-clerk');
    expect(screen.getByLabelText('Your question')).toHaveValue('');
  });

  it('asks an example question with one click, also for an approver', async () => {
    const fetchMock = setup({ status: 200, body: BLOCKED }, true);

    await userEvent.click(
      await screen.findByRole('button', { name: 'Which invoices are blocked and why?' }),
    );

    await screen.findByText(/2 invoices are blocked/);
    expect(posts(fetchMock)).toHaveLength(1);
  });

  it('labels AI understanding and the reason for falling back to the rules', async () => {
    setup({ status: 200, body: { ...BLOCKED, interpretedBy: 'AI', model: 'claude-haiku-5-5' } });
    await userEvent.click(await screen.findByRole('button', { name: 'What is due soon?' }));
    expect(
      await screen.findByText(
        /Question understood by AI \(claude-haiku-5-5\); it does not see your data\./,
      ),
    ).toBeInTheDocument();
  });

  it.each([
    ['QUOTA', 'the AI limit of the demo is used up'],
    ['UNAVAILABLE', 'the AI did not answer'],
    ['NOT_UNDERSTOOD', 'the AI gave no usable reading'],
  ])('names the fallback %s', async (fallback, text) => {
    setup({ status: 200, body: { ...BLOCKED, fallback } });
    await userEvent.click(await screen.findByRole('button', { name: 'What is due soon?' }));
    expect(await screen.findByText(new RegExp(`without AI because ${text}`))).toBeInTheDocument();
  });

  it('shows a declined request as not answered', async () => {
    setup({
      status: 200,
      body: {
        ...BLOCKED,
        outcome: 'DECLINED',
        answer: 'I cannot take actions or recommend decisions.',
        sources: [],
        intent: 'UNSUPPORTED_REQUEST',
      },
    });
    await userEvent.type(await screen.findByLabelText('Your question'), 'Approve AP-000004{Enter}');

    expect(await screen.findByText(/Not answered\./)).toBeInTheDocument();
    expect(screen.queryByRole('list', { name: 'Sources' })).not.toBeInTheDocument();
  });

  it('shows answers as text, never as markup', async () => {
    setup({ status: 200, body: { ...BLOCKED, answer: '<img src=x alt=evil>' } });
    await userEvent.click(await screen.findByRole('button', { name: 'What is due soon?' }));

    expect(await screen.findByText('<img src=x alt=evil>')).toBeInTheDocument();
    expect(screen.queryByAltText('evil')).not.toBeInTheDocument();
  });

  it('limits the question to 500 characters and sends nothing empty', async () => {
    const fetchMock = setup({ status: 200, body: BLOCKED });
    const input = await screen.findByLabelText('Your question');

    expect(input).toHaveAttribute('maxLength', '500');
    expect(screen.getByRole('button', { name: 'Ask' })).toBeDisabled();
    await userEvent.type(input, '   {Enter}');
    expect(posts(fetchMock)).toHaveLength(0);
    await userEvent.type(input, 'abc');
    expect(screen.getByText('6 / 500 characters')).toBeInTheDocument();
  });

  it('reports a failed request in the conversation and keeps the page usable', async () => {
    setup({
      status: 429,
      contentType: 'application/problem+json',
      body: { status: 429, code: 'RATE_LIMITED' },
    });
    await userEvent.click(await screen.findByRole('button', { name: 'What is due soon?' }));

    expect(await screen.findByRole('alert')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Clear' }));
    expect(screen.queryByRole('list', { name: 'Conversation' })).not.toBeInTheDocument();
  });

  it('is in the main navigation', async () => {
    setup({ status: 200, body: BLOCKED });
    expect(await screen.findByRole('link', { name: 'Assistant' })).toHaveAttribute(
      'href',
      '/app/assistant',
    );
  });
});

describe('assistant panel on every page', () => {
  function setupPanel() {
    const fetchMock = mockFetch({
      'GET /api/v1/demo/session': { status: 200, body: demoSession() },
      [PATH]: { status: 200, body: BLOCKED },
    });
    renderApp('/app/audit');
    return fetchMock;
  }

  it('opens as a dialog with the question box focused and answers there', async () => {
    setupPanel();

    await userEvent.click(await screen.findByRole('button', { name: 'Ask the assistant' }));

    const dialog = screen.getByRole('dialog', { name: 'Finance assistant' });
    expect(within(dialog).getByLabelText('Your question')).toHaveFocus();
    await userEvent.type(within(dialog).getByLabelText('Your question'), 'Blocked?{Enter}');
    expect(await within(dialog).findByText(/2 invoices are blocked/)).toBeInTheDocument();
  });

  it('closes on Escape, gives focus back and keeps the conversation when reopened', async () => {
    setupPanel();
    await userEvent.click(await screen.findByRole('button', { name: 'Ask the assistant' }));
    await userEvent.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: 'What is due soon?' }),
    );
    await screen.findByText(/2 invoices are blocked/);

    await userEvent.keyboard('{Escape}');
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Ask the assistant' })).toHaveFocus();

    await userEvent.click(screen.getByRole('button', { name: 'Ask the assistant' }));
    expect(
      within(screen.getByRole('dialog')).getByText(/2 invoices are blocked/),
    ).toBeInTheDocument();
  });

  it('follows a source link and closes itself', async () => {
    setupPanel();
    await userEvent.click(await screen.findByRole('button', { name: 'Ask the assistant' }));
    await userEvent.click(
      within(screen.getByRole('dialog')).getByRole('button', { name: 'What is due soon?' }),
    );

    await userEvent.click(await screen.findByRole('link', { name: 'Copperfield Logistics GmbH' }));

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('is not offered on the assistant page itself', async () => {
    setup({ status: 200, body: BLOCKED });
    await screen.findByLabelText('Your question');
    expect(screen.queryByRole('button', { name: 'Ask the assistant' })).not.toBeInTheDocument();
  });
});
