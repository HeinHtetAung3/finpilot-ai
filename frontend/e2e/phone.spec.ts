import { expect, test, type Page } from '@playwright/test';

import { matchingResult, openTab, startDemo } from './helpers';

/** No page may scroll sideways on a phone; wide tables scroll inside their own box. */
async function expectNoSidewaysScroll(page: Page) {
  const overflow = await page.evaluate(
    () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
  );
  expect(overflow, `page ${page.url()} is ${overflow}px wider than the screen`).toBeLessThanOrEqual(
    1,
  );
}

const PAGES = [
  '/app/tasks',
  '/app/reports',
  '/app/suppliers',
  '/app/purchase-orders',
  '/app/goods-receipts',
  '/app/invoices',
  '/app/matching',
  '/app/exceptions',
  '/app/approvals',
  '/app/audit',
  '/app/extractions',
  '/app/assistant',
  '/app/workspace',
];

test('the main pages fit a phone screen', async ({ page }) => {
  await startDemo(page);
  await expectNoSidewaysScroll(page);

  for (const path of PAGES) {
    await page.goto(path);
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await expectNoSidewaysScroll(page);
  }

  await page.goto('/app/invoices');
  await page.getByRole('link', { name: 'AP-000002', exact: true }).click();
  await openTab(page, 'Matching');
  await expect(matchingResult(page)).toContainText('1 discrepancy');
  await expectNoSidewaysScroll(page);
});

test('the main pages fit a 320 px screen, the narrowest width WCAG reflow asks for', async ({
  page,
}) => {
  await page.setViewportSize({ width: 320, height: 700 });
  await startDemo(page);
  await expectNoSidewaysScroll(page);
  for (const path of PAGES) {
    await page.goto(path);
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await expectNoSidewaysScroll(page);
  }
});

test('on a phone the menu drawer and the assistant panel work', async ({ page }) => {
  await startDemo(page);

  await page.getByRole('button', { name: 'Menu' }).click();
  await page
    .getByRole('navigation', { name: 'Main' })
    .getByRole('link', { name: 'Invoices' })
    .click();
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Invoices');
  await expect(page.getByRole('button', { name: 'Menu' })).toHaveAttribute(
    'aria-expanded',
    'false',
  );
  await expectNoSidewaysScroll(page);

  await page.getByRole('button', { name: 'Ask the assistant' }).click();
  const panel = page.getByRole('dialog', { name: 'Finance assistant' });
  await panel.getByRole('button', { name: 'What is waiting for approval?' }).click();
  await expect(panel).toContainText('2 invoices are waiting for approval');
  await page.keyboard.press('Escape');
  await expect(panel).toBeHidden();
});
