import { expect, test } from '@playwright/test';

import { actAs, matchingResult, openInvoice, startDemo } from './helpers';

/**
 * The whole accounts payable story on seeded data: an invoice bills more than was received, the missing delivery is
 * received, matching clears the exception, the clerk submits, another person approves, the clerk hands it to payment.
 */
test('blocked invoice → receipt → re-match → submit → approve → payment-ready', async ({
  page,
}) => {
  await startDemo(page);

  // AP-000002 bills 10 of PO-000002, only 6 were received.
  await openInvoice(page, 'AP-000002');
  await expect(matchingResult(page)).toContainText('1 discrepancy');
  await page.getByRole('button', { name: 'Explain this result' }).click();
  await expect(page.getByText(/so 4 are too many/)).toBeVisible();
  await expect(page.getByText(/without AI/)).toBeVisible();

  // Receive the missing 4 on PO-000002.
  await page.getByRole('link', { name: 'PO-000002' }).first().click();
  await page.getByRole('link', { name: 'Receive goods' }).first().click();
  await page
    .getByLabel(/Receive now/)
    .first()
    .fill('4');
  await page.getByRole('button', { name: 'Post receipt' }).click();
  await expect(page).toHaveURL(/\/app\/goods-receipts\//);

  // The receipt makes the old result outdated; matching again clears the exception.
  await openInvoice(page, 'AP-000002');
  await expect(page.getByText(/that result is outdated/)).toBeVisible();
  await page.getByRole('button', { name: 'Run matching' }).click();
  await expect(matchingResult(page)).toContainText('Matched');
  await expect(matchingResult(page)).toContainText('1 exception resolved by this run.');

  // Maker: the clerk submits.
  await page.getByRole('button', { name: 'Submit for approval' }).click();
  await expect(page.getByRole('button', { name: 'Submit for approval' })).toHaveCount(0);

  // Checker: another identity approves.
  await actAs(page, 'Sam Rivera — Approver');
  await openInvoice(page, 'AP-000002');
  await page
    .getByRole('link', { name: /Open the approval request/ })
    .first()
    .click();
  await page.getByRole('button', { name: 'Approve' }).click();
  await expect(page.getByText(/Decisions are final/)).toHaveCount(0);

  // The clerk hands it over for payment (a status only: the demo never pays).
  await actAs(page, 'Jordan Lee — AP Clerk');
  await openInvoice(page, 'AP-000002');
  await page.getByRole('button', { name: 'Mark payment-ready' }).click();
  await expect(page.getByRole('button', { name: 'Mark payment-ready' })).toHaveCount(0);

  // The audit history tells the same story.
  const history = page.locator('section[aria-labelledby="invoice-history"]');
  for (const label of [
    'Payment-ready',
    'Approved',
    'Submitted',
    'Matching run',
    'Discrepancies explained',
  ]) {
    await expect(history.getByText(label, { exact: true }).first()).toBeVisible();
  }
});

test('the approver cannot change data and the clerk cannot decide', async ({ page }) => {
  await startDemo(page);

  await openInvoice(page, 'AP-000004'); // waiting for approval since the seed
  await expect(page.getByRole('link', { name: /Open the approval request/ }).first()).toHaveText(
    'View request',
  );

  await actAs(page, 'Sam Rivera — Approver');
  await openInvoice(page, 'AP-000003');
  await expect(page.getByRole('button', { name: 'Run matching' })).toHaveCount(0);
  await expect(page.getByRole('link', { name: 'Edit' })).toHaveCount(0);
});
