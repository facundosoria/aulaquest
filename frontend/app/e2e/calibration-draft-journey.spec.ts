import { expect, type Page, test } from '@playwright/test';

import {
  closeOpenSession,
  loginAsTeacher,
  ownCourse,
  seedSessionAtSummary,
} from './calibration-copilot.fixtures';

/**
 * KB5, the whole road of a draft made by the copilot, against the calibration mock
 * (`mock:calibration`): the assistant hands the draft over, the teacher reviews it by cards,
 * calibrates, follows the run, corrects a reference score (G) and judges again. Every correction
 * opens a derived run and leaves the original one as it was. No console errors on the way.
 */

test.use({ locale: 'es-AR' });

const RUN_URL = /\/courses\/[^/]+\/ai-consumption\/calibration\/runs\/([^/?]+)/;

/** The id of the run the page follows now. */
function runIdOf(page: Page): string {
  const match = RUN_URL.exec(page.url());
  if (!match) throw new Error(`Not a run follow-up: ${page.url()}`);
  return match[1];
}

test('a draft of the copilot is reviewed, calibrated, followed, corrected and judged again', async ({
  page,
}) => {
  const own = ownCourse('journey');
  const consoleErrors: string[] = [];
  page.on('console', message => {
    const text = message.text();
    const unrelated =
      text.includes('Failed to load resource') ||
      text.includes('[HTTP]') ||
      text.includes('/api/notifications/') ||
      text.includes('Transition was skipped');
    if (message.type() === 'error' && !unrelated) consoleErrors.push(text);
  });
  // A skipped view transition on a route change is the browser's, not a failure of the page.
  page.on('pageerror', error => {
    if (!String(error).includes('Transition was skipped')) consoleErrors.push(String(error));
  });

  await loginAsTeacher(page);
  await closeOpenSession(page, own.api);
  await seedSessionAtSummary(page, null, own.api);

  // Copilot → handoff → review by cards of the draft.
  await page.goto(own.page);
  await expect(page.getByText('Aprobar resumen', { exact: true })).toBeVisible({ timeout: 60_000 });
  await page.getByRole('button', { name: 'Aprobar resumen', exact: true }).click();
  await page.getByRole('button', { name: 'Ir a la revisión final' }).click();
  await expect(page.getByRole('heading', { name: 'Revisá el borrador' })).toBeVisible({
    timeout: 60_000,
  });
  await expect(page.getByText('Casos (3)')).toBeVisible();

  // Calibrate: the run starts from the draft and the page follows it until it ends.
  await page.getByRole('button', { name: 'Calibrar', exact: true }).click();
  await expect(page).toHaveURL(RUN_URL, { timeout: 60_000 });
  const original = runIdOf(page);
  await expect(page.getByRole('heading', { name: 'Seguimiento de la calibración' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Casos y notas' })).toBeVisible({
    timeout: 60_000,
  });
  const cards = page.locator('app-run-case-card');
  await expect(cards).toHaveCount(3);
  // A run that is not derived does not say so.
  await expect(page.getByText('Corrida derivada')).toHaveCount(0);

  // G: fix a reference score. A derived run opens, calculated at once, and the original stays.
  const first = cards.first();
  const before = await first.getByRole('listitem').first().locator('dd').first().innerText();
  await first.getByRole('button', { name: 'Corregir notas' }).click();
  const field = first.getByLabel(/^Nota de referencia de /).first();
  const corrected = String(Number(before) + 5);
  await field.fill(corrected);
  // The edited scores wait on the page until the teacher applies them all in one call.
  await page.getByRole('button', { name: 'Aplicar cambios' }).click();

  await expect(page.getByText('Corrida derivada')).toBeVisible({ timeout: 60_000 });
  await expect(page.getByText('Se calculó al instante, sin llamar al modelo.')).toBeVisible();
  const derived = runIdOf(page);
  expect(derived).not.toBe(original);
  expect(page.url()).toContain(`parent=${original}`);
  // The derived run carries the corrected score.
  await expect(
    page.locator('app-run-case-card').first().getByRole('listitem').first().locator('dd').first(),
  ).toHaveText(corrected, { timeout: 60_000 });

  // The original run keeps the score it had.
  await page.getByRole('link', { name: 'Ver la corrida original' }).click();
  await expect(page).toHaveURL(new RegExp(`/runs/${original}`));
  await expect(page.getByText('Corrida derivada')).toHaveCount(0);
  await expect(
    page.locator('app-run-case-card').first().getByRole('listitem').first().locator('dd').first(),
  ).toHaveText(before, { timeout: 60_000 });

  // Judge again with what is saved: another derived run, this time of the original.
  await page.getByRole('button', { name: 'Volver a juzgar con lo guardado' }).click();
  await expect(page.getByText('Corrida derivada')).toBeVisible({ timeout: 60_000 });
  expect(runIdOf(page)).not.toBe(original);
  expect(runIdOf(page)).not.toBe(derived);
  expect(page.url()).toContain(`parent=${original}`);
  await expect(page.getByText('Se calculó al instante, sin llamar al modelo.')).toBeVisible();

  expect(consoleErrors, consoleErrors.join('\n')).toEqual([]);
  await closeOpenSession(page, own.api);
});

test('a change of more than 20 points waits for the explicit yes of the teacher', async ({
  page,
}) => {
  const own = ownCourse('journey-gate');
  await loginAsTeacher(page);
  await closeOpenSession(page, own.api);
  await seedSessionAtSummary(page, null, own.api);

  await page.goto(own.page);
  await page.getByRole('button', { name: 'Aprobar resumen', exact: true }).click({
    timeout: 60_000,
  });
  await page.getByRole('button', { name: 'Ir a la revisión final' }).click();
  await page.getByRole('button', { name: 'Calibrar', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Casos y notas' })).toBeVisible({
    timeout: 60_000,
  });
  const original = runIdOf(page);

  const first = page.locator('app-run-case-card').first();
  await first.getByRole('button', { name: 'Corregir notas' }).click();
  await first
    .getByLabel(/^Nota de referencia de /)
    .first()
    .fill('5');
  await page.getByRole('button', { name: 'Aplicar cambios' }).click();

  // Nothing changed yet: the page lists the difference and asks.
  await expect(page.getByText('Confirmá estos cambios grandes')).toBeVisible();
  expect(runIdOf(page)).toBe(original);
  await page.getByRole('button', { name: 'Cancelar' }).first().click();
  await expect(page.getByText('Confirmá estos cambios grandes')).toHaveCount(0);

  // Cancelling keeps what was typed: applying again asks again, and the yes applies it.
  await expect(first.getByLabel(/^Nota de referencia de /).first()).toHaveValue('5');
  await page.getByRole('button', { name: 'Aplicar cambios' }).click();
  await page.getByRole('button', { name: 'Confirmar y aplicar' }).click();
  await expect(page.getByText('Corrida derivada')).toBeVisible({ timeout: 60_000 });
  expect(runIdOf(page)).not.toBe(original);

  await closeOpenSession(page, own.api);
});
