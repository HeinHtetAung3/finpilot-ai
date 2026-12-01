import { expect, test } from '@playwright/test';

import { actAs, confirmAction, matchingResult, openInvoice, openTab, startDemo } from './helpers';

/**
 * The whole accounts payable story on seeded data: an invoice bills more than was received, the missing delivery is
 * received, matching clears the exception, the clerk submits, another person approves, the clerk hands it to payment.
 */
test('blocked invoice → receipt → re-match → submit → approve → payment-ready', async ({
  page,
}) => {
  await startDemo(page);

  // The clerk's work queue starts from the seed (v8): 2 invoices blocked, both approvals with someone else.
  const queue = page.getByRole('table', { name: 'Work waiting for you, by stage' });
  const blocked = queue.getByRole('row', { name: /Invoices blocked by exceptions/ });
  await expect(blocked).toContainText('€2,142.00 · $567.00');
  await expect(page.getByRole('region', { name: 'Your figures' })).toContainText(
    'With another person2£742.80',
  );

  // AP-000002 bills 10 of PO-000002, only 6 were received.
  await openInvoice(page, 'AP-000002');
  await openTab(page, 'Matching');
  await expect(matchingResult(page)).toContainText('1 discrepancy');
  await page.getByRole('button', { name: 'Explain this result' }).click();
  await expect(page.getByText(/so 4 are too many/)).toBeVisible();
  await expect(page.getByText(/without AI/)).toBeVisible();

  // Receive the missing 4 on PO-000002 (linked from the invoice information).
  await openTab(page, 'Overview');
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
  await openTab(page, 'Matching');
  await expect(page.getByText(/that result is outdated/)).toBeVisible();
  await page.getByRole('button', { name: 'Run matching' }).click();
  await expect(matchingResult(page)).toContainText('Matched');
  await expect(matchingResult(page)).toContainText('1 exception resolved by this run.');

  // Maker: the clerk submits.
  await openTab(page, 'Overview');
  await page.getByRole('button', { name: 'Submit for approval' }).click();
  await expect(page.getByRole('button', { name: 'Submit for approval' })).toHaveCount(0);

  // Checker: another identity approves.
  await actAs(page, 'Sam Rivera — Approver');
  await openInvoice(page, 'AP-000002');
  await page
    .getByRole('link', { name: /Open the approval request/ })
    .first()
    .click();
  await page.getByRole('button', { name: 'Approve', exact: true }).click();
  await expect(page.getByRole('alertdialog')).toContainText('Approve AP-000002 for €2,142.00?');
  await confirmAction(page);
  await expect(page.getByText(/Approved by Sam Rivera/)).toBeVisible();

  // The clerk hands it over for payment (a status only: the demo never pays).
  await actAs(page, 'Jordan Lee — AP Clerk');
  await openInvoice(page, 'AP-000002');
  await page.getByRole('button', { name: 'Mark payment-ready' }).click();
  await expect(page.getByRole('alertdialog')).toContainText('cannot be undone');
  await confirmAction(page);
  await expect(page.getByRole('button', { name: 'Mark payment-ready' })).toHaveCount(0);

  // The audit history tells the same story.
  await openTab(page, 'Audit trail');
  const history = page.getByRole('list', { name: 'Audit trail' });
  for (const label of [
    'Payment-ready',
    'Approved',
    'Submitted',
    'Matching run',
    'Discrepancies explained',
  ]) {
    await expect(history.getByText(label, { exact: true }).first()).toBeVisible();
  }

  // So does the dashboard, computed live from the same records.
  await page
    .getByRole('navigation', { name: 'Main' })
    .getByRole('link', { name: 'Dashboard' })
    .click();
  // AP-000002 is no longer blocked; only AP-000003 (USD) is left.
  await expect(blocked).toContainText('$567.00');
  await expect(blocked).not.toContainText('€');
  const scenarios = page.getByRole('list', { name: 'Scenarios' });
  await expect(scenarios.getByRole('listitem').nth(1)).toContainText('Done');
  await expect(page.getByRole('list', { name: 'Recent activity' })).toContainText(
    'Invoice payment-ready',
  );
});

test('the approver cannot change data and the clerk cannot decide', async ({ page }) => {
  await startDemo(page);

  await openInvoice(page, 'AP-000004'); // waiting for approval since the seed
  await expect(page.getByRole('link', { name: /Open the approval request/ }).first()).toHaveText(
    'View request',
  );

  await actAs(page, 'Sam Rivera — Approver');
  await openInvoice(page, 'AP-000003');
  await openTab(page, 'Matching');
  await expect(page.getByRole('button', { name: 'Run matching' })).toHaveCount(0);
  await expect(page.getByRole('link', { name: 'Edit' })).toHaveCount(0);
});
