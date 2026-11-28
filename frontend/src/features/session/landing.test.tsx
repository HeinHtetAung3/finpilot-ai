import { screen, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { mockFetch } from '../../test/fetchMock';
import { renderApp } from '../../test/renderApp';
import { NO_SESSION } from '../../test/sessionFixtures';

afterEach(() => {
  vi.unstubAllGlobals();
});

async function renderLanding() {
  mockFetch({ 'GET /api/v1/demo/session': NO_SESSION });
  renderApp('/');
  await screen.findByRole('button', { name: 'Try Interactive Demo' });
}

describe('landing page', () => {
  it('leads with the headline and says plainly that AI never approves', async () => {
    await renderLanding();

    expect(
      screen.getByRole('heading', { level: 1, name: 'AI-Powered Finance Operations' }),
    ).toBeInTheDocument();
    const hero = screen.getByRole('region', { name: 'AI-Powered Finance Operations' });
    expect(hero).toHaveTextContent('Rules and people decide; AI never approves.');
    expect(hero).toHaveTextContent(
      /AI reads documents and answers questions only when it is enabled/,
    );
    expect(within(hero).getByRole('link', { name: 'How it works' })).toHaveAttribute(
      'href',
      '#workflow',
    );
  });

  it('shows the workflow as six steps in order', async () => {
    await renderLanding();

    const steps = within(screen.getByRole('list', { name: 'The invoice workflow' })).getAllByRole(
      'heading',
    );
    expect(steps.map((s) => s.textContent)).toEqual([
      'Purchase order',
      'Goods receipt',
      'Invoice',
      'Three-way matching',
      'Approval',
      'Payment-ready',
    ]);
  });

  it('marks which features are rule-based and which use AI when enabled', async () => {
    await renderLanding();

    const features = within(screen.getByRole('list', { name: 'What you can try' })).getAllByRole(
      'listitem',
    );
    const kindOf = (title: string) =>
      features.find((f) => within(f).queryByRole('heading', { name: title }))?.textContent;
    expect(kindOf('Three-way matching')).toContain('Rule-based · always on');
    expect(kindOf('Maker-checker approvals')).toContain('Rule-based · always on');
    expect(kindOf('Document reading')).toContain('Uses AI when enabled');
    expect(kindOf('Finance assistant')).toContain('Uses AI when enabled');
  });

  it('describes the technology and links the sections', async () => {
    await renderLanding();

    const tech = screen.getByRole('region', { name: 'How it is built' });
    expect(within(tech).getByText('Backend')).toBeInTheDocument();
    expect(tech).toHaveTextContent('Java 21, Spring Boot 4');
    const onPage = screen.getByRole('navigation', { name: 'On this page' });
    expect(
      within(onPage)
        .getAllByRole('link')
        .map((l) => l.getAttribute('href')),
    ).toEqual(['#workflow', '#features', '#technology', '/system-status']);
  });
});
