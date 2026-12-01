import { expect, type Page } from '@playwright/test';

/** Starts a fresh demo (its own seeded workspace) and waits for the workspace page. */
export async function startDemo(page: Page) {
  await page.goto('/');
  await page.getByRole('button', { name: 'Try Interactive Demo' }).click();
  await expect(page).toHaveURL(/\/app$/);
  await expect(profileButton(page)).toBeVisible();
}

/** The profile button in the top bar; its name says who the visitor is acting as. */
export function profileButton(page: Page) {
  return page.getByRole('button', { name: /^Acting as .*Profile and settings$/ });
}

export async function actAs(page: Page, who: 'Jordan Lee — AP Clerk' | 'Sam Rivera — Approver') {
  const name = who.replace(' — ', ', ');
  await profileButton(page).click();
  // The row, not the radio: the choice stays on the current identity until the confirmation is answered.
  const panel = page.getByRole('dialog', { name: 'Profile and settings' });
  await panel.locator('label', { has: page.getByRole('radio', { name }) }).click();
  await confirmAction(page);
  await expect(
    page.getByRole('button', { name: `Acting as ${name}. Profile and settings` }),
  ).toBeVisible();
}

/** Answers the app's confirmation dialog with its action button (never Cancel). */
export async function confirmAction(page: Page) {
  const dialog = page.getByRole('alertdialog');
  await expect(dialog).toBeVisible();
  await dialog.getByRole('button').last().click();
  await expect(dialog).toHaveCount(0);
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

/** The invoice detail shows one section at a time in tabs. */
export async function openTab(page: Page, name: string) {
  // A tab may carry a count after its name ("Matching, 1 open").
  const tab = page.getByRole('tab', { name: new RegExp(`^${name}`) });
  await tab.click();
  await expect(tab).toHaveAttribute('aria-selected', 'true');
}

export function matchingResult(page: Page) {
  return page.getByRole('status', { name: 'Matching result' });
}
