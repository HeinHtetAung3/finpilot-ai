import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch } from '../test/fetchMock';
import { renderApp } from '../test/renderApp';
import { demoSession } from '../test/sessionFixtures';

afterEach(() => {
  vi.unstubAllGlobals();
  window.localStorage.clear();
  document.documentElement.classList.remove('dark');
});

function systemPrefersDark(dark: boolean) {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: dark && query.includes('dark'),
    media: query,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
  }));
}

describe('theme', () => {
  it('follows the system until the visitor chooses, then remembers the choice', async () => {
    systemPrefersDark(true);
    mockFetch({ 'GET /api/v1/demo/session': { status: 200, body: demoSession() } });
    renderApp('/app/audit');

    const toggle = await screen.findByRole('button', { name: 'Switch to light theme' });
    expect(document.documentElement).toHaveClass('dark');

    await userEvent.click(toggle);
    expect(document.documentElement).not.toHaveClass('dark');
    expect(window.localStorage.getItem('finpilot.theme')).toBe('light');
    expect(screen.getByRole('button', { name: 'Switch to dark theme' })).toBeInTheDocument();
  });

  it('starts light when the system does not ask for dark', async () => {
    systemPrefersDark(false);
    mockFetch({ 'GET /api/v1/demo/session': { status: 200, body: demoSession() } });
    renderApp('/app/audit');

    expect(await screen.findByRole('button', { name: 'Switch to dark theme' })).toBeInTheDocument();
    expect(document.documentElement).not.toHaveClass('dark');
  });
});
