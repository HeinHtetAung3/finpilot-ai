import { expect, test } from '@playwright/test';

import { openInvoice, startDemo } from './helpers';

test('reset brings back the seeded data', async ({ page }) => {
  await startDemo(page);
  await openInvoice(page, 'AP-000001');
  await page.getByRole('button', { name: 'Discard draft' }).click();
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
