import { expect, test } from '@playwright/test';

import { confirmAction, openInvoice, startDemo } from './helpers';

test('reset brings back the seeded data', async ({ page }) => {
  await startDemo(page);
  await openInvoice(page, 'AP-000001');
  await page.getByRole('button', { name: 'Discard draft' }).click();
  await confirmAction(page);
  await expect(page).toHaveURL(/\/app\/invoices$/);
  await expect(page.getByRole('link', { name: 'AP-000001', exact: true })).toHaveCount(0);

  await page
    .getByRole('navigation', { name: 'Main' })
    .getByRole('link', { name: 'Settings' })
    .click();
  await page.getByLabel(/to confirm/).fill('RESET');
  await page.getByRole('button', { name: 'Reset workspace' }).click();
  await expect(
    page.getByText('Workspace reset. You are working with fresh demo data.'),
  ).toBeVisible();

  await openInvoice(page, 'AP-000001');
});

test('one visitor never sees another visitor’s workspace', async ({ browser }) => {
  const alice = await browser.newPage();
  const bob = await (await browser.newContext()).newPage();
  await startDemo(alice);
  await startDemo(bob);

  await openInvoice(alice, 'AP-000002');
  const aliceInvoiceUrl = new URL(alice.url()).pathname;

  // Bob has his own AP-000002, a different record.
  await openInvoice(bob, 'AP-000002');
  expect(new URL(bob.url()).pathname).not.toBe(aliceInvoiceUrl);

  // Alice's record does not exist for Bob.
  await bob.goto(aliceInvoiceUrl);
  await expect(bob.getByText('Invoice not found')).toBeVisible();

  // What Bob changes stays in Bob's workspace.
  await bob
    .getByRole('navigation', { name: 'Main' })
    .getByRole('link', { name: 'Invoices' })
    .click();
  await bob.getByRole('link', { name: 'AP-000001', exact: true }).click();
  await bob.getByRole('button', { name: 'Discard draft' }).click();
  await confirmAction(bob);
  await expect(bob).toHaveURL(/\/app\/invoices$/);
  await alice.reload();
  await openInvoice(alice, 'AP-000001');
});

test('the assistant answers from the visitor’s own data and declines actions', async ({ page }) => {
  await startDemo(page);
  await page
    .getByRole('navigation', { name: 'Main' })
    .getByRole('link', { name: 'Assistant' })
    .click();

  await page.getByRole('button', { name: 'Which invoices are blocked and why?' }).click();
  const conversation = page.getByRole('list', { name: 'Conversation' });
  await expect(conversation).toContainText('2 invoices are blocked by open exceptions');
  await conversation.getByRole('link', { name: 'AP-000003' }).click();
  await expect(page.getByRole('heading', { level: 1 })).toContainText('AP-000003');

  await page.goBack();
  await page.getByLabel('Your question').fill('Approve AP-000004');
  await page.getByLabel('Your question').press('Enter');
  await expect(page.getByText(/Not answered\./)).toBeVisible();
});

test('a demo that ends while it is used returns the visitor to the start', async ({ page }) => {
  await startDemo(page);
  await openInvoice(page, 'AP-000002');

  // The session is gone on the server side as far as the browser can tell (expired, cleaned up, ended elsewhere).
  await page.context().clearCookies();
  // Whichever request comes first ends the demo: a background refresh such as the sidebar counts, or this click.
  // The dashboard always fetches fresh figures, so it is sure to make a request; a page whose data is still cached
  // would not (no request, nothing to notice).
  await page
    .getByRole('navigation', { name: 'Main' })
    .getByRole('link', { name: 'Dashboard' })
    .click({ timeout: 3_000 })
    .catch(() => undefined);

  await expect(
    page.getByText('Your demo session has ended. Start a new one to continue.'),
  ).toBeVisible();
  await expect(page.getByRole('button', { name: 'Try Interactive Demo' })).toBeVisible();
  await expect(page.getByRole('navigation', { name: 'Main' })).toHaveCount(0);
});

test('the report period changes the invoice-date figures and the weekly volume', async ({
  page,
}) => {
  await startDemo(page);
  await page.goto('/app/reports');
  // The seed dates its 7 invoices within the last 8 weeks (the default period).
  await expect(page.getByText('7 invoices by invoice date, any status')).toBeVisible();
  const weeks = page.getByRole('table', { name: 'Invoices per week' }).getByRole('row');
  await expect(weeks).toHaveCount(1 + 8); // header and one row per week

  await page.getByRole('button', { name: '26 weeks' }).click();
  await expect(page).toHaveURL(/\?period=26w$/);
  await expect(page.getByRole('button', { name: '26 weeks' })).toHaveAttribute(
    'aria-pressed',
    'true',
  );
  await expect(weeks).toHaveCount(1 + 26);
  await expect(page.getByText('7 invoices by invoice date, any status')).toBeVisible();
  await expect(
    page.getByRole('table', { name: 'Totals per currency' }).getByRole('row'),
  ).toHaveCount(1 + 3);
});

test('reports show the seeded figures per currency, from the main navigation', async ({ page }) => {
  await startDemo(page);
  await page
    .getByRole('navigation', { name: 'Main' })
    .getByRole('link', { name: 'Reports' })
    .click();

  const totals = page.getByRole('table', { name: 'Totals per currency' });
  await expect(totals.getByRole('row')).toHaveCount(1 + 3); // EUR, GBP, USD: never added together
  await expect(
    page.getByRole('table', { name: 'Invoice status' }).getByRole('row', { name: /^Rejected 1 / }),
  ).toBeVisible();
  await expect(
    page.getByRole('table', { name: 'Approval time' }).getByRole('row', { name: 'Decided 2' }),
  ).toBeVisible();
});
