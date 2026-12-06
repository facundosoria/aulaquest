import { expect, test } from '@playwright/test';

const authMockBaseUrl = process.env['E2E_AUTH_MOCK_URL'] ?? 'http://127.0.0.1:8001';

// T10 publishes these as SYSTEM capabilities, the only ones the «Parámetros de sistema» tab offers.
// This fixture checks the UI flow, not the published Roadmap parameter contract.
const roadmapCapability = {
  param_key: 't10.rules.max_depth',
  name: 'Profundidad máxima de reglas',
  description: 'Máximo de grupos anidados al guardar una regla; no modifica reglas ya guardadas.',
  parameter_type: 'SYSTEM',
  value_type: 'INTEGER',
  default_value: 5,
  validation_rules: { min: 1, max: 20 },
  readiness: 'READY',
  status: 'OFFERED',
  drift: false,
} as const;

const roadmapBatchSizeCapability = {
  param_key: 't10.mandatory_availability.batch_size',
  name: 'Tamaño del lote de disponibilidad',
  description:
    'Matrículas por página del recálculo; los cambios se aplican en la siguiente ejecución.',
  parameter_type: 'SYSTEM',
  value_type: 'INTEGER',
  default_value: 200,
  validation_rules: { min: 1, max: 1000 },
  readiness: 'READY',
  status: 'OFFERED',
  drift: false,
} as const;

test('creates a catalog-backed parameter and keeps its canonical metadata', async ({ page }) => {
  let created: Record<string, unknown> | undefined;
  await page.route('**/api/backoffice/parameters/capabilities?owner=*', async route => {
    const owner = new URL(route.request().url()).searchParams.get('owner');
    await route.fulfill({
      json: {
        owner_microservice: owner,
        catalog_version: 1,
        parameters: owner === 'T10_ROADMAP' ? [roadmapCapability, roadmapBatchSizeCapability] : [],
        rejected: [],
      },
    });
  });
  await page.route('**/api/backoffice/parameters', async route => {
    if (route.request().method() === 'POST') {
      created = route.request().postDataJSON();
      await route.fulfill({
        status: 201,
        json: { ...created, created_at: '2026-10-25T12:00:00Z' },
      });
      return;
    }
    await route.fulfill({
      json: created
        ? [
            {
              key: created['param_key'],
              name: created['name'],
              description: created['description'],
              value: created['default_value'],
              default_value: created['default_value'],
              version: 1,
              status: 'CONFIRMED',
              value_type: created['value_type'],
              owner_microservice: created['owner_microservice'],
              dynamic: true,
            },
          ]
        : [],
    });
  });

  const login = await page.request.post(
    new URL('/api/users/public/auth/login', authMockBaseUrl).toString(),
    {
      data: { email: 'usuario2@example.com', password: 'admin123' },
    },
  );
  expect(login.ok(), await login.text()).toBeTruthy();
  const challenge = await login.json();
  expect(challenge.challengeId, JSON.stringify(challenge)).toBeTruthy();
  const verified = await page.request.post(
    new URL('/api/users/public/auth/2fa/verify', authMockBaseUrl).toString(),
    { data: { challengeId: challenge.challengeId, code: '000000' } },
  );
  expect(verified.ok(), await verified.text()).toBeTruthy();
  const sessionCookie = (await verified.headersArray()).find(
    header => header.name.toLowerCase() === 'set-cookie',
  )?.value;
  expect(sessionCookie).toBeTruthy();
  const [cookiePair] = sessionCookie!.split(';');
  const cookieSeparator = cookiePair.indexOf('=');
  await page.context().addCookies([
    {
      name: cookiePair.slice(0, cookieSeparator),
      value: cookiePair.slice(cookieSeparator + 1),
      domain: new URL(authMockBaseUrl).hostname,
      path: '/',
      httpOnly: true,
      sameSite: 'Lax',
    },
  ]);

  await page.goto('/admin/parameters');
  // Creation is only offered under system parameters; the course tab hides the button.
  await page.getByRole('tab', { name: 'Parámetros de sistema' }).click();
  await page
    .getByRole('button', { name: /Crear parámetro/i })
    .first()
    .click();

  await page.getByRole('combobox', { name: 'Área de la plataforma' }).selectOption('T02_COURSES');
  await expect(
    page.getByText(
      'El cat\u00e1logo de esta \u00e1rea no ofrece par\u00e1metros disponibles para crear',
    ),
  ).toBeVisible();

  await page.getByRole('combobox', { name: 'Área de la plataforma' }).selectOption('T10_ROADMAP');
  // The list behind the drawer has a search with the same name: the capability one is the drawer's.
  const capabilitySearch = page
    .getByRole('dialog')
    .getByRole('searchbox', { name: 'Buscar par\u00e1metro' });
  await capabilitySearch.fill('Profundidad m\u00e1xima');
  const capabilityOption = page.getByRole('radio', { name: /Profundidad m\u00e1xima de reglas/ });
  await expect(capabilityOption).toBeVisible();
  // The kit's option card draws over its native radio: pick it by its visible title, as a person does.
  await page.getByRole('dialog').getByText(roadmapCapability.name, { exact: true }).click();
  await expect(capabilityOption).toBeChecked();

  await page.getByRole('button', { name: 'Continuar' }).click();
  await expect(page.getByText(roadmapCapability.name).first()).toBeVisible();
  await expect(page.locator('generic-disclosure')).toBeVisible();
  await expect(page.locator('.rules-fieldset')).toHaveCount(0);
  await page.screenshot({ path: 'test-results/parameter-create-drawer-desktop.png' });
  await page.setViewportSize({ width: 320, height: 700 });
  const defaultValue = page.getByRole('spinbutton', { name: 'Valor inicial' });
  await expect(defaultValue).toBeVisible();
  await page.screenshot({ path: 'test-results/parameter-create-drawer-mobile.png' });
  await defaultValue.fill('7');
  await defaultValue.press('Enter');
  // A system parameter asks for a confirmation before it is created.
  const confirmation = page.getByRole('alertdialog', {
    name: '¿Crear este parámetro del sistema?',
  });
  await confirmation.getByRole('button', { name: 'Crear parámetro' }).click();
  await expect
    .poll(() => created)
    .toEqual({
      param_key: roadmapCapability.param_key,
      name: roadmapCapability.name,
      description: roadmapCapability.description,
      owner_microservice: 'T10_ROADMAP',
      parameter_type: roadmapCapability.parameter_type,
      value_type: roadmapCapability.value_type,
      default_value: 7,
      validation_rules: roadmapCapability.validation_rules,
    });
  await expect(page.getByText(roadmapCapability.name).first()).toBeVisible();
});
