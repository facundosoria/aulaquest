import { expect, type Page, test } from '@playwright/test';

/**
 * The calibration hub against the calibration mock (`mock:calibration`): the course offers the
 * platform assistant and no longer the AI of the organization; the platform keeps the AI of the
 * organization and has no assistant card. See the copilot README of this folder to start the mocks.
 */

// The app opens in the browser language; the cards are checked in Spanish.
test.use({ locale: 'es-AR' });

const authMockBaseUrl = process.env['E2E_AUTH_MOCK_URL'] ?? 'http://127.0.0.1:8001';
const COURSE_HUB = '/courses/calibration-demo/ai-consumption/calibration';
const PLATFORM_HUB = '/admin/llm/golden-set';
const ASSISTANT = 'Calibrar con el asistente de la plataforma';
const ORGANIZATION_AI = 'Con IA de la organización';
const COURSE_ID = 'calibration-demo';
const COPILOT_API = `${authMockBaseUrl}/api/llm/courses/${COURSE_ID}/calibration-copilot`;

/** Signs in through the mock's 2FA flow, on the page's own cookie jar. */
async function signIn(page: Page, email: string, password: string): Promise<void> {
  const request = page.context().request;
  const login = await request.post(`${authMockBaseUrl}/api/users/public/auth/login`, {
    data: { email, password },
  });
  expect(login.ok()).toBe(true);
  const challenge = (await login.json()) as { challengeId: string };
  const verify = await request.post(`${authMockBaseUrl}/api/users/public/auth/2fa/verify`, {
    data: { challengeId: challenge.challengeId, code: '000000' },
  });
  expect(verify.ok()).toBe(true);
}

test('the course hub offers the platform assistant, and it opens the guide', async ({ page }) => {
  await signIn(page, 'usuario3@example.com', 'profesor123');
  await page.goto(COURSE_HUB);

  await expect(page.locator('.option-title', { hasText: ASSISTANT })).toBeVisible({
    timeout: 60_000,
  });
  await expect(page.locator('.option-title', { hasText: ORGANIZATION_AI })).toHaveCount(0);

  await page.getByRole('button', { name: `Empezar: ${ASSISTANT.toLowerCase()}` }).click();
  await expect(page).toHaveURL(/\/ai-consumption\/calibration\/assistant$/);
  await expect(page.getByRole('heading', { name: 'Asistente de calibración' })).toBeVisible();
});

test('an old link to the course AI flow lands on the assistant, and by hand still opens', async ({
  page,
}) => {
  await signIn(page, 'usuario3@example.com', 'profesor123');
  await page.goto(`${COURSE_HUB}/create?mode=ai&resume=1`);
  await expect(page).toHaveURL(/\/ai-consumption\/calibration\/assistant$/, { timeout: 60_000 });
  await expect(page.getByRole('heading', { name: 'Asistente de calibración' })).toBeVisible();

  await page.goto(`${COURSE_HUB}/create?mode=manual`);
  await expect(page).toHaveURL(/\/ai-consumption\/calibration\/create\?mode=manual$/, {
    timeout: 60_000,
  });
});

test('the platform hub keeps the AI of the organization and has no assistant card', async ({
  page,
}) => {
  await signIn(page, 'usuario2@example.com', 'admin123');
  await page.goto(PLATFORM_HUB);

  await expect(page.locator('.option-title', { hasText: ORGANIZATION_AI })).toBeVisible({
    timeout: 60_000,
  });
  await expect(page.locator('.option-title', { hasText: ASSISTANT })).toHaveCount(0);
  // The challenges are a course thing: the platform hub has no such section.
  await expect(page.getByRole('heading', { name: 'Desafíos del curso' })).toHaveCount(0);
});

/** Closes the open copilot session of a challenge, if any, so every run starts from nothing. */
async function closeChallengeSession(page: Page, challengeId: string): Promise<void> {
  const request = page.context().request;
  const active = await request.get(`${COPILOT_API}/sessions/active?challenge_id=${challengeId}`);
  if (active.ok()) {
    const session = (await active.json()) as { id: string };
    await request.delete(`${COPILOT_API}/sessions/${session.id}`);
  }
}

test('the course hub lists its challenges with whose calibration grades each one', async ({
  page,
}) => {
  await signIn(page, 'usuario3@example.com', 'profesor123');
  await closeChallengeSession(page, 'reto-propio');
  await page.goto(COURSE_HUB);

  await expect(page.getByRole('heading', { name: 'Desafíos del curso' })).toBeVisible({
    timeout: 60_000,
  });
  const card = (name: string) => page.locator('.challenge', { hasText: name });

  await expect(card('Calculadora de impuestos')).toContainText('Usa la calibración del curso');
  await expect(card('Parser de logs')).toContainText('Tiene calibración propia');
  await expect(card('Cajero automático')).toContainText(
    'Congelada desde el primer intento (no cambia aunque recalibres)',
  );
  await expect(card('Cajero automático')).toContainText(
    'no reemplaza a la que ya calificó a los alumnos',
  );
  await expect(card('Desafío sin nombre')).toContainText('Usa la calibración del curso');

  // KD7: only the challenge whose course rubric is newer warns, and nothing changes by itself.
  const newer = 'La rúbrica del curso es más nueva que la de este desafío';
  await expect(card('Cola de prioridad')).toContainText(newer);
  await expect(page.getByText(newer)).toHaveCount(1);
});

test('a challenge opens its own assistant session, and the hub then offers to continue it', async ({
  page,
}) => {
  const challengeId = 'reto-propio';
  await signIn(page, 'usuario3@example.com', 'profesor123');
  await closeChallengeSession(page, challengeId);
  await page.goto(COURSE_HUB);

  const card = page.locator('.challenge', { hasText: 'Parser de logs' });
  await expect(card).toBeVisible({ timeout: 60_000 });
  await card.getByRole('button', { name: 'Calibrar con el asistente' }).click();

  await expect(page).toHaveURL(
    new RegExp(`/ai-consumption/calibration/assistant\\?challengeId=${challengeId}$`),
  );
  await expect(page.getByRole('heading', { name: 'Asistente de calibración' })).toBeVisible();

  // The session that opened belongs to that challenge (the course one, if any, is another).
  await expect
    .poll(async () => {
      const active = await page
        .context()
        .request.get(`${COPILOT_API}/sessions/active?challenge_id=${challengeId}`);
      return active.ok() ? ((await active.json()) as { challenge_id: string }).challenge_id : null;
    })
    .toBe(challengeId);

  // Back at the hub, the open conversation is the one to continue.
  await page.goto(COURSE_HUB);
  const again = page.locator('.challenge', { hasText: 'Parser de logs' });
  await expect(again.getByRole('button', { name: /Continuar con el asistente/ })).toBeVisible({
    timeout: 60_000,
  });
  await expect(again).toContainText('Conversación en curso');
  await expect(
    page
      .locator('.challenge', { hasText: 'Calculadora de impuestos' })
      .getByRole('button', { name: /Calibrar con el asistente/ }),
  ).toBeVisible();

  await closeChallengeSession(page, challengeId);
});
