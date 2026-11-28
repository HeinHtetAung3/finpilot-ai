import { expect, type Page, test } from '@playwright/test';

import { startDemo } from './helpers';

/**
 * A structural accessibility check of every screen (ui-design §12.7), without extra dependencies: one `h1`, a main
 * landmark, no skipped heading levels, a name for every control, alt text on images, unique ids, and no sideways
 * scrolling. It does not replace a manual check (contrast, reading order, screen reader), which is in ui-design.
 */
async function problemsOn(page: Page): Promise<string[]> {
  return page.evaluate(() => {
    const problems: string[] = [];
    const shown = (el: Element) => {
      const style = getComputedStyle(el);
      return (
        style.display !== 'none' && style.visibility !== 'hidden' && el.getClientRects().length > 0
      );
    };
    const hiddenFromAt = (el: Element) => el.closest('[aria-hidden="true"], [inert]') !== null;
    const textOf = (el: Element) => (el.textContent ?? '').replace(/\s+/g, ' ').trim();
    const nameOf = (el: Element): string => {
      const labelledBy = el.getAttribute('aria-labelledby');
      if (labelledBy) {
        return labelledBy
          .split(' ')
          .map((id) => textOf(document.getElementById(id) ?? document.createElement('i')))
          .join(' ')
          .trim();
      }
      const aria = el.getAttribute('aria-label');
      if (aria) return aria.trim();
      if (el.id) {
        const label = document.querySelector(`label[for="${CSS.escape(el.id)}"]`);
        if (label) return textOf(label);
      }
      const wrapping = el.closest('label');
      if (wrapping) return textOf(wrapping);
      const own = textOf(el);
      if (own) return own;
      const img = el.querySelector('img[alt]');
      if (img?.getAttribute('alt')) return img.getAttribute('alt')!;
      return (el.getAttribute('title') ?? el.getAttribute('placeholder') ?? '').trim();
    };

    const h1s = Array.from(document.querySelectorAll('h1')).filter(shown);
    if (h1s.length !== 1) problems.push(`${h1s.length} visible h1 elements`);
    if (!document.querySelector('main')) problems.push('no main landmark');

    let previous = 1;
    for (const heading of Array.from(
      document.querySelectorAll('main h1, main h2, main h3, main h4'),
    )) {
      if (!shown(heading) && !heading.classList.contains('sr-only')) continue;
      const level = Number(heading.tagName[1]);
      if (level > previous + 1)
        problems.push(
          `heading level skipped: "${textOf(heading)}" is h${level} after h${previous}`,
        );
      previous = level;
    }

    const controls =
      'a[href], button, input:not([type="hidden"]), select, textarea, [role="tab"], [role="button"]';
    for (const el of Array.from(document.querySelectorAll(controls))) {
      if (!shown(el) || hiddenFromAt(el)) continue;
      if (!nameOf(el))
        problems.push(`unnamed ${el.tagName.toLowerCase()}: ${el.outerHTML.slice(0, 120)}`);
    }

    for (const img of Array.from(document.querySelectorAll('img'))) {
      if (!img.hasAttribute('alt')) problems.push(`image without alt: ${img.getAttribute('src')}`);
    }

    const seen = new Map<string, number>();
    for (const el of Array.from(document.querySelectorAll('[id]'))) {
      seen.set(el.id, (seen.get(el.id) ?? 0) + 1);
    }
    for (const [id, count] of seen) if (count > 1) problems.push(`id "${id}" used ${count} times`);

    const overflow = document.documentElement.scrollWidth - document.documentElement.clientWidth;
    if (overflow > 1) problems.push(`page is ${overflow}px wider than the screen`);
    return problems;
  });
}

/** Opens the first link of a list page whose name matches, to reach a detail page of seeded data. */
async function firstDetail(page: Page, list: string, link: RegExp | string) {
  await page.goto(list);
  await page.getByRole('main').getByRole('link', { name: link }).first().click();
  // Wait for the detail page itself: the list's heading is still on screen right after the click.
  await page.waitForURL((url) => url.pathname.startsWith(`${list}/`));
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
}

async function checkEveryScreen(page: Page) {
  await startDemo(page);
  const found: string[] = [];
  const check = async (where: string) => {
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    // Let lazy sections (counts, usage, charts) settle before reading the page.
    await page.waitForLoadState('networkidle');
    for (const p of await problemsOn(page)) found.push(`${where}: ${p}`);
  };

  await check('/app');
  for (const path of [
    '/app/reports',
    '/app/suppliers',
    '/app/purchase-orders',
    '/app/goods-receipts',
    '/app/invoices',
    '/app/matching',
    '/app/exceptions',
    '/app/approvals',
    '/app/audit',
    '/app/audit?view=table',
    '/app/extractions',
    '/app/assistant',
    '/app/workspace',
    '/system-status',
    '/app/invoices/new',
    '/app/purchase-orders/new',
    '/app/suppliers/new',
  ]) {
    await page.goto(path);
    await check(path);
  }

  await firstDetail(page, '/app/suppliers', 'HARBOR-01');
  await check('supplier detail');
  await firstDetail(page, '/app/purchase-orders', 'PO-000002');
  await check('purchase order detail');
  await firstDetail(page, '/app/goods-receipts', /^GR-/);
  await check('goods receipt detail');
  await firstDetail(page, '/app/exceptions', 'Billed more than received');
  await check('exception detail');
  await firstDetail(page, '/app/approvals', /^Request for AP-000004/);
  await check('approval request');
  await firstDetail(page, '/app/invoices', 'AP-000002');
  for (const tab of [
    'Overview',
    'Line items',
    'Matching',
    'Exceptions',
    'Documents',
    'Audit trail',
  ]) {
    await page.getByRole('tab', { name: new RegExp(`^${tab}`) }).click();
    await check(`invoice detail, ${tab}`);
  }

  // The landing page, in a demo and before one.
  await page.goto('/');
  await check('landing');
  return found;
}

test('every screen passes the structural accessibility check on a desktop', async ({ page }) => {
  expect(await checkEveryScreen(page)).toEqual([]);
});

test('every screen fits a tablet with the sidebar as an icon rail', async ({ page }) => {
  await page.setViewportSize({ width: 820, height: 1100 });
  expect(await checkEveryScreen(page)).toEqual([]);
  await page.goto('/app/invoices');
  const nav = page.getByRole('navigation', { name: 'Main' });
  // Icons only, but every link keeps its name.
  await expect(nav.getByRole('link', { name: 'Invoices' })).toBeVisible();
  await expect(nav.getByText('Invoices', { exact: true })).toHaveClass(/sr-only/);
});

test('works from the keyboard alone, with a visible focus on every stop', async ({ page }) => {
  await page.goto('/');
  // Reach and press the start button with Tab and Enter only.
  for (let i = 0; i < 20; i++) {
    await page.keyboard.press('Tab');
    const name = await page.evaluate(() => document.activeElement?.textContent?.trim());
    if (name === 'Try Interactive Demo') break;
  }
  await page.keyboard.press('Enter');
  await expect(page).toHaveURL(/\/app$/);

  // The skip link is the first stop and moves focus to the page content.
  await page.goto('/app/invoices');
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
  await page.keyboard.press('Tab');
  await expect(page.getByRole('link', { name: 'Skip to main content' })).toBeFocused();
  await page.keyboard.press('Enter');
  await expect(page.locator('#main')).toBeFocused();

  // Every following stop shows where focus is.
  const unmarked: string[] = [];
  for (let i = 0; i < 25; i++) {
    await page.keyboard.press('Tab');
    const stop = await page.evaluate(() => {
      const el = document.activeElement as HTMLElement | null;
      if (!el || el === document.body) return null;
      const style = getComputedStyle(el);
      const marked =
        (style.outlineStyle !== 'none' && parseFloat(style.outlineWidth) > 0) ||
        style.boxShadow !== 'none';
      return marked
        ? null
        : `${el.tagName.toLowerCase()} "${(el.textContent ?? '').trim().slice(0, 40)}"`;
    });
    if (stop) unmarked.push(stop);
  }
  expect(unmarked, 'focused elements without a visible focus indicator').toEqual([]);

  // A confirmation can be answered from the keyboard: Escape cancels and nothing changes.
  await page.getByRole('link', { name: 'AP-000001', exact: true }).focus();
  await page.keyboard.press('Enter');
  await page.getByRole('button', { name: 'Discard draft' }).focus();
  await page.keyboard.press('Enter');
  await expect(page.getByRole('alertdialog')).toBeVisible();
  await expect(page.getByRole('alertdialog').getByRole('button', { name: 'Cancel' })).toBeFocused();
  await page.keyboard.press('Escape');
  await expect(page.getByRole('alertdialog')).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Discard draft' })).toBeFocused();
});
