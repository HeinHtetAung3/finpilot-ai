// Portfolio screenshots of the running demo (synthetic data only), saved to docs/images.
// Start the backend and the frontend first, then from frontend/:
//   node scripts/capture-screenshots.mjs [baseUrl] [dark|light]   (defaults: http://localhost:5173, dark)
// It starts its own demo (a fresh seeded workspace) and ends it afterwards. The theme follows the browser's colour
// scheme, as a first visit does (no stored choice).
import { mkdirSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

import { chromium } from '@playwright/test';

const base = process.argv[2] ?? 'http://localhost:5173';
const theme = process.argv[3] === 'light' ? 'light' : 'dark';
const out = resolve(dirname(fileURLToPath(import.meta.url)), '../../docs/images');
mkdirSync(out, { recursive: true });

const browser = await chromium.launch();
const page = await browser.newPage({
  viewport: { width: 1440, height: 900 },
  colorScheme: theme,
});

async function shot(name) {
  // Let late requests and fonts settle so no skeleton is captured.
  await page.waitForLoadState('networkidle');
  await page.waitForTimeout(400);
  await page.screenshot({ path: `${out}/${name}.png` });
  console.log(`saved docs/images/${name}.png`);
}

async function actAs(name) {
  await page.getByRole('button', { name: /^Acting as .*Profile and settings$/ }).click();
  const panel = page.getByRole('dialog', { name: 'Profile and settings' });
  await panel.locator('label', { has: page.getByRole('radio', { name }) }).click();
  await page.getByRole('alertdialog').getByRole('button').last().click();
  await page.getByRole('button', { name: `Acting as ${name}. Profile and settings` }).waitFor();
}

try {
  await page.goto(base);
  await shot('01-landing');

  await page.getByRole('button', { name: 'Try Interactive Demo' }).click();
  await page.waitForURL(/\/app$/);
  await page.getByRole('table', { name: 'Work waiting for you, by stage' }).waitFor();
  await shot('02-dashboard');

  await page.goto(`${base}/app/tasks`);
  await page.getByRole('table', { name: 'Tasks waiting for you' }).waitFor();
  await shot('03-task-list');

  // The seeded invoice blocked by a quantity exception, on its matching tab.
  await page.goto(`${base}/app/invoices`);
  await page.getByRole('link', { name: 'AP-000002', exact: true }).click();
  await page.getByRole('tab', { name: /^Matching/ }).click();
  await page.getByRole('status', { name: 'Matching result' }).waitFor();
  await shot('04-three-way-matching');

  // Maker-checker: the approver's review of a request someone else submitted.
  await actAs('Sam Rivera, Approver');
  await page.goto(`${base}/app/approvals`);
  await page.locator('main a[href^="/app/approvals/"]').first().click();
  await page.getByRole('button', { name: 'Approve', exact: true }).waitFor();
  await shot('05-approval-review');

  await page.goto(`${base}/app/reports`);
  await page.getByRole('list', { name: 'Headline figures' }).waitFor();
  await shot('06-reports');

  await page.goto(`${base}/app/audit`);
  await page.getByRole('heading', { level: 1 }).waitFor();
  await shot('07-audit-history');

  // End the demo so the workspace does not linger until it expires.
  await page.getByRole('button', { name: 'End demo' }).first().click();
  await page.getByRole('alertdialog').getByRole('button').last().click();
  await page.waitForURL((url) => url.pathname === '/');
} finally {
  await browser.close();
}
