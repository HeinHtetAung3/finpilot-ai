import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch } from '../test/fetchMock';
import { openProfile } from '../test/profile';
import { renderApp } from '../test/renderApp';
import { demoSession, NO_SESSION } from '../test/sessionFixtures';

afterEach(() => {
  vi.unstubAllGlobals();
  window.localStorage.clear();
  document.documentElement.classList.remove('dark');
});

/** A system setting that can change while the page is open; returns the function that changes it. */
function systemPrefersDark(dark: boolean) {
  const listeners: (() => void)[] = [];
  let current = dark;
  vi.stubGlobal('matchMedia', (query: string) => ({
    get matches() {
      return current && query.includes('dark');
    },
    media: query,
    addEventListener: (_: string, fn: () => void) => listeners.push(fn),
    removeEventListener: () => undefined,
  }));
  return (next: boolean) => {
    current = next;
    listeners.forEach((fn) => fn());
  };
}

describe('theme before a demo', () => {
  it('follows the system until the visitor chooses, then remembers the choice', async () => {
    systemPrefersDark(true);
    mockFetch({ 'GET /api/v1/demo/session': NO_SESSION });
    renderApp('/system-status');

    const toggle = await screen.findByRole('button', { name: 'Switch to light theme' });
    expect(document.documentElement).toHaveClass('dark');

    await userEvent.click(toggle);
    expect(document.documentElement).not.toHaveClass('dark');
    expect(window.localStorage.getItem('finpilot.theme')).toBe('light');
    expect(screen.getByRole('button', { name: 'Switch to dark theme' })).toBeInTheDocument();
  });

  it('starts light when the system does not ask for dark', async () => {
    systemPrefersDark(false);
    mockFetch({ 'GET /api/v1/demo/session': NO_SESSION });
    renderApp('/system-status');

    expect(await screen.findByRole('button', { name: 'Switch to dark theme' })).toBeInTheDocument();
    expect(document.documentElement).not.toHaveClass('dark');
  });
});

describe('appearance in the profile menu', () => {
  it('offers System, Dark and Light; System forgets the choice and follows the system again', async () => {
    const setSystemDark = systemPrefersDark(false);
    mockFetch({ 'GET /api/v1/demo/session': { status: 200, body: demoSession() } });
    renderApp('/app/audit');

    const appearance = within(await openProfile()).getByRole('radiogroup', { name: 'Appearance' });
    expect(within(appearance).getByRole('radio', { name: 'System' })).toBeChecked();

    await userEvent.click(within(appearance).getByRole('radio', { name: 'Dark' }));
    expect(document.documentElement).toHaveClass('dark');
    expect(window.localStorage.getItem('finpilot.theme')).toBe('dark');
    expect(within(appearance).getByRole('radio', { name: 'Dark' })).toBeChecked();

    await userEvent.click(within(appearance).getByRole('radio', { name: 'System' }));
    expect(document.documentElement).not.toHaveClass('dark');
    expect(window.localStorage.getItem('finpilot.theme')).toBeNull();

    // With System chosen, a change of the system setting shows at once.
    setSystemDark(true);
    await waitFor(() => expect(document.documentElement).toHaveClass('dark'));
  });

  it('keeps a chosen theme when the system setting changes', async () => {
    window.localStorage.setItem('finpilot.theme', 'light');
    const setSystemDark = systemPrefersDark(false);
    mockFetch({ 'GET /api/v1/demo/session': { status: 200, body: demoSession() } });
    renderApp('/app/audit');

    const appearance = within(await openProfile()).getByRole('radiogroup', { name: 'Appearance' });
    expect(within(appearance).getByRole('radio', { name: 'Light' })).toBeChecked();
    setSystemDark(true);
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(document.documentElement).not.toHaveClass('dark');
  });
});
