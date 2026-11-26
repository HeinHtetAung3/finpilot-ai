import { expect, test, type Page } from '@playwright/test';

import { matchingResult, startDemo } from './helpers';

/** No page may scroll sideways on a phone; wide tables scroll inside their own box. */
async function expectNoSidewaysScroll(page: Page) {
  const overflow = await page.evaluate(
    () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
  );
  expect(overflow, `page ${page.url()} is ${overflow}px wider than the screen`).toBeLessThanOrEqual(
    1,
  );
}

test('the main pages fit a phone screen', async ({ page }) => {
  await startDemo(page);
  await expectNoSidewaysScroll(page);

  for (const path of [
    '/app/suppliers',
    '/app/purchase-orders',
    '/app/goods-receipts',
    '/app/invoices',
    '/app/exceptions',
    '/app/approvals',
    '/app/audit',
    '/app/extractions',
    '/app/assistant',
    '/app/workspace',
  ]) {
    await page.goto(path);
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await expectNoSidewaysScroll(page);
  }

  await page.goto('/app/invoices');
  await page.getByRole('link', { name: 'AP-000002', exact: true }).click();
  await expect(matchingResult(page)).toContainText('1 discrepancy');
  await expectNoSidewaysScroll(page);
});
