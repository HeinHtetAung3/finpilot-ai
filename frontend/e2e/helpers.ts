import { expect, type Page } from '@playwright/test';

/** Starts a fresh demo (its own seeded workspace) and waits for the workspace page. */
export async function startDemo(page: Page) {
  // Every confirmation in this app is a browser confirm dialog.
  page.on('dialog', (dialog) => void dialog.accept());
  await page.goto('/');
  await page.getByRole('button', { name: 'Try the demo' }).click();
  await expect(page).toHaveURL(/\/app$/);
  await expect(page.getByLabel('Acting as')).toBeVisible();
}

export async function actAs(page: Page, who: 'Jordan Lee — AP Clerk' | 'Sam Rivera — Approver') {
  await page.getByLabel('Acting as').selectOption({ label: who });
  await expect(page.getByLabel('Acting as').locator('option:checked')).toHaveText(who);
}

/** Opens an invoice from the invoice list, as a user would. */
export async function openInvoice(page: Page, reference: string) {
  await page
    .getByRole('navigation', { name: 'Main' })
    .getByRole('link', { name: 'Invoices' })
    .click();
  await page.getByRole('link', { name: reference, exact: true }).click();
  await expect(page.getByRole('heading', { level: 1 })).toContainText(reference);
}

export function matchingResult(page: Page) {
  return page.getByRole('status', { name: 'Matching result' });
}
