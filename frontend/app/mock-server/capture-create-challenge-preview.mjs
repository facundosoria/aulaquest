/** Headed Chrome preview; uses a temporary Playwright Core install outside the repository. */
import { mkdir } from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { pathToFileURL } from 'node:url';

const library = path.join(
  os.tmpdir(),
  'create-challenge-playwright-tools',
  'node_modules',
  'playwright-core',
  'index.mjs',
);
const { chromium } = await import(pathToFileURL(library).href);
const browser = await chromium.launch({
  executablePath: 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe',
  headless: false,
});
const context = await browser.newContext({ viewport: { width: 1440, height: 900 } });
const base = 'http://127.0.0.1:4398';
const login = await context.request.post(`${base}/api/users/public/auth/login`, {
  data: { email: 'usuario3@example.com', password: 'profesor123' },
});
if (!login.ok()) throw new Error(`Dummy login failed: ${login.status()}`);
const challenge = await login.json();
const verify = await context.request.post(`${base}/api/users/public/auth/2fa/verify`, {
  data: { challengeId: challenge.challengeId, code: '000000' },
});
if (!verify.ok()) throw new Error(`Dummy 2FA failed: ${verify.status()}`);
const page = await context.newPage();
const errors = [];
page.on('pageerror', error => errors.push(error.message));
page.on('response', response => {
  if (response.url().includes('/api/') && response.status() >= 400)
    errors.push(`${response.status()} ${response.url()}`);
});
await page.goto(`${base}/challenges/new?courseCohortId=11111111-1111-4111-8111-111111111111`, {
  waitUntil: 'domcontentloaded',
});
await page.waitForTimeout(3000);
const output = path.resolve('artifacts/create-challenge-preview');
await mkdir(output, { recursive: true });
async function capture(state) {
  await page.waitForTimeout(600);
  for (const width of [1440, 1024, 768]) {
    await page.setViewportSize({ width, height: 900 });
    await page.evaluate(() => window.scrollTo(0, 0));
    await page.waitForTimeout(100);
    await page.screenshot({ path: path.join(output, `${state}-${width}.png`), fullPage: true });
  }
}
async function reset() {
  await page.reload({ waitUntil: 'domcontentloaded' });
  await page.waitForTimeout(2000);
}
const card = name =>
  page.locator('app-technology-selector button.technology-card').filter({ hasText: name }).first();
await capture('empty');
await page.setViewportSize({ width: 1440, height: 900 });
await page.evaluate(() => window.scrollTo(0, 0));
const summaryBox = await page
  .locator('app-challenge-definition-card app-technology-composition-summary[technology-summary]')
  .boundingBox();
const actionsBox = await page.locator('.create-page .actions').boundingBox();
if (!summaryBox || !actionsBox || summaryBox.y + summaryBox.height > actionsBox.y) {
  throw new Error('The execution summary is hidden behind the action bar');
}
await page.screenshot({ path: path.join(output, 'visible-summary-1440.png') });
await card('Java').focus();
await page.keyboard.press('Space');
await page.waitForFunction(
  () =>
    document
      .querySelector('app-technology-selector button.technology-card')
      ?.getAttribute('aria-pressed') === 'true',
);
await page.keyboard.press('Space');
await page.waitForFunction(
  () =>
    document
      .querySelector('app-technology-selector button.technology-card')
      ?.getAttribute('aria-pressed') === 'false',
);
await card('Java').click();
await capture('java');
await card('Base H2 en la app').click();
await capture('java-h2');
await reset();
await card('Consultas SQL').click();
await capture('sql');
await page.getByRole('button', { name: 'Cambiar a solo SQL' }).waitFor();
await page.getByRole('button', { name: 'Cambiar a solo SQL' }).click();
await capture('sql-confirmed');
await reset();
await card('C#').focus();
await capture('unavailable');
process.stdout.write(`URL ${page.url()}\n`);
process.stdout.write(`ERRORS ${JSON.stringify(errors)}\n`);
await page.setViewportSize({ width: 1440, height: 900 });
await page.reload({ waitUntil: 'domcontentloaded' });
process.stdout.write('Chrome remains open. Stop this process when review is complete.\n');
await new Promise(() => {});
