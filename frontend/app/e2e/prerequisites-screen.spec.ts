import {
  accessPanel,
  expect,
  MAP_URL,
  PAGE_LOAD_TIMEOUT,
  test,
  TEST_TIMEOUT,
  unitRequirementsUrl,
  unitRow,
} from './roadmap-teacher.fixtures';
import type { Page } from '@playwright/test';

/**
 * Opens the prerequisites screen of «Proyecto integrador» (unit s-4, no saved rule) coming from the
 * learning map, and waits for its three candidate units.
 */
async function openProjectRequirements(page: Page): Promise<void> {
  await page.goto(unitRequirementsUrl('s-4'));
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(
    'Prerrequisitos de Proyecto integrador',
    { timeout: PAGE_LOAD_TIMEOUT },
  );
  await expect(unitRow(page, 'Fundamentos')).toBeVisible();
  await expect(unitRow(page, 'Estructuras de datos')).toBeVisible();
  await expect(unitRow(page, 'Algoritmos')).toBeVisible();
}

/**
 * The unit prerequisites screen
 * (`/roadmap/teacher/course/:id/requirements?owner=section&id=…&returnUrl=…`): check units, pick
 * «Todos» / «Cualquiera», optionally ask for XP, save and go back; explore a unit with its chevron;
 * combine conditions in a modal from three picks on.
 *
 * Source: docs/roadmap/prerequisites-screen.md. The same screen edits the rule of a node (see
 * `learning-map-editor.spec.ts`). Wire bodies per rule-wire.contract.spec.ts
 * (`BackendSectionRulesRequest` flat, `BackendRuleTreeRequest` with `min_xp`).
 */
test.describe('prerequisites screen (unit owner)', () => {
  test.describe.configure({ timeout: TEST_TIMEOUT });
  test.use({ viewport: { width: 1440, height: 900 } });

  test.beforeEach(async ({ page, backend }) => {
    void backend;
    await openProjectRequirements(page);
  });

  /*
   * Flow: the owner is never a candidate and nothing is required until a unit is checked.
   * Given «Proyecto integrador» has no saved rule
   * When the screen opens
   * Then the three other units are listed, the owner is not, the panel reads «Sin prerrequisitos»
   *   and the footer «Guardado».
   */
  test('lists the other units and starts with no prerequisites', async ({ page }) => {
    await expect(unitRow(page, 'Proyecto integrador')).toHaveCount(0);
    const panel = accessPanel(page);
    await expect(panel).toContainText('Ningún elemento seleccionado');
    await expect(panel).toContainText('Sin prerrequisitos');
    await expect(panel).toContainText('La unidad estará disponible automáticamente.');
    await expect(panel.getByRole('group', { name: '¿Qué debe completar?' })).toHaveCount(0);
    await expect(panel.locator('.foot-status')).toHaveText('Guardado');
  });

  /*
   * Flow: two checked units bring «Todos / Cualquiera»; «Guardar y volver» saves the flat unit
   * rule and returns to the learning map with `requirementsUpdated`.
   * Given no unit is checked
   * When the teacher checks «Fundamentos» and «Algoritmos», keeps «Todos» and saves
   * Then the summary goes «Requiere Fundamentos» → «Requiere las 2 unidades seleccionadas»,
   *   PATCH /api/roadmap/sections/s-4/rules goes with { mode: AND, prerequisite_section_ids:
   *   [s-1, s-3] }, and the browser is back on the map with ?requirementsUpdated=s-4.
   */
  test('checks two units, keeps «Todos» and saves the flat rule before going back', async ({
    page,
    backend,
  }) => {
    const panel = accessPanel(page);
    await unitRow(page, 'Fundamentos').click();
    await expect(unitRow(page, 'Fundamentos')).toHaveAttribute('aria-pressed', 'true');
    await expect(panel).toContainText('1 unidad seleccionada');
    await expect(panel.locator('.summary')).toContainText('Requiere Fundamentos');
    // With one unit both modes would mean the same: no «Todos / Cualquiera» yet.
    await expect(panel.getByRole('group', { name: '¿Qué debe completar?' })).toHaveCount(0);

    await unitRow(page, 'Algoritmos').click();
    await expect(panel).toContainText('2 unidades seleccionadas');
    const match = panel.getByRole('group', { name: '¿Qué debe completar?' });
    await expect(match.getByRole('button', { name: 'Todos' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    await expect(match.getByRole('button', { name: 'Cualquiera' })).toBeVisible();
    await expect(panel.locator('.summary')).toContainText('Requiere las 2 unidades seleccionadas');
    await expect(panel.locator('.foot-status')).toContainText('Cambios sin guardar');
    // «Combinar condiciones» only from three picks on.
    await expect(
      panel.getByRole('button', { name: 'Combinar condiciones', exact: true }),
    ).toHaveCount(0);

    await panel.getByRole('button', { name: 'Guardar y volver' }).click();

    await expect
      .poll(() => backend.lastWriteTo('/api/roadmap/sections/s-4/rules'))
      .toEqual({ mode: 'AND', prerequisite_section_ids: ['s-1', 's-3'] });
    // Going back loads the course editor chunks in this fresh browser context: allow for it.
    await expect(page).toHaveURL(`${MAP_URL}?requirementsUpdated=s-4`, {
      timeout: PAGE_LOAD_TIMEOUT,
    });
    await expect(page.getByRole('tab', { name: 'Mapa de aprendizaje' })).toHaveAttribute(
      'aria-selected',
      'true',
      { timeout: PAGE_LOAD_TIMEOUT },
    );
  });

  /*
   * Flow: «Cualquiera» plus «+ XP mínimo» is a unit rule a flat body cannot say, so it is saved as
   * a tree with `min_xp` on the root.
   * Given «Fundamentos» and «Estructuras de datos» are checked
   * When the teacher picks «Cualquiera», opens «+ XP mínimo», types 150 and saves
   * Then the summary reads «Requiere cualquiera de las 2 unidades» with «150 XP», and PATCH
   *   /api/roadmap/sections/s-4/rules goes with { rule: { op: OR, operands: [s-1, s-2],
   *   min_xp: 150 } } before returning to the map.
   */
  test('saves «Cualquiera» with a minimum XP as a unit rule tree', async ({ page, backend }) => {
    const panel = accessPanel(page);
    await unitRow(page, 'Estructuras de datos').click();
    await unitRow(page, 'Fundamentos').click();
    const match = panel.getByRole('group', { name: '¿Qué debe completar?' });
    await match.getByRole('button', { name: 'Cualquiera' }).click();
    await expect(match.getByRole('button', { name: 'Cualquiera' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    await expect(panel.locator('.summary')).toContainText('Requiere cualquiera de las 2 unidades');

    await panel.getByRole('button', { name: '+ XP mínimo' }).click();
    const xp = panel.getByRole('spinbutton', { name: 'XP mínimo (opcional)' });
    // The field takes the focus as soon as it appears.
    await expect(xp).toBeFocused();
    await xp.fill('150');
    await expect(panel.locator('.summary')).toContainText('150 XP');
    await expect(panel.getByRole('button', { name: '+ XP mínimo' })).toHaveCount(0);

    await panel.getByRole('button', { name: 'Guardar y volver' }).click();

    await expect
      .poll(() => backend.lastWriteTo('/api/roadmap/sections/s-4/rules'))
      .toEqual({
        rule: {
          op: 'OR',
          operands: [{ element_id: 's-1' }, { element_id: 's-2' }],
          min_xp: 150,
        },
      });
    // Going back loads the course editor chunks in this fresh browser context: allow for it.
    await expect(page).toHaveURL(`${MAP_URL}?requirementsUpdated=s-4`, {
      timeout: PAGE_LOAD_TIMEOUT,
    });
  });

  /*
   * Flow: the chevron only explores a unit; checking stays a separate action, and one unit is
   * unfolded at a time.
   * Given no unit is checked
   * When the teacher presses the chevron of «Fundamentos», then the one of «Algoritmos»
   * Then «Fundamentos» unfolds its three nodes, «Condicionales» reading «Requiere 1», without being
   *   checked; opening «Algoritmos» folds «Fundamentos» back.
   */
  test('unfolds a unit with its chevron without checking it', async ({ page, backend }) => {
    const chevron = page.getByRole('button', { name: 'Ver el contenido de Fundamentos' });
    await expect(chevron).toHaveAttribute('aria-expanded', 'false');
    await chevron.click();

    const opened = page.getByRole('button', { name: 'Ocultar el contenido de Fundamentos' });
    await expect(opened).toHaveAttribute('aria-expanded', 'true');
    const contents = page.locator('#contents-s-1');
    await expect(contents.locator('.content-row')).toHaveCount(3);
    await expect(contents).toContainText('Variables y tipos');
    await expect(contents).toContainText('Bucles');
    await expect(contents.getByRole('button', { name: /^Condicionales\b/ })).toHaveAccessibleName(
      /Requiere 1/,
    );
    await expect(unitRow(page, 'Fundamentos')).toHaveAttribute('aria-pressed', 'false');
    await expect(accessPanel(page)).toContainText('Ningún elemento seleccionado');

    await page.getByRole('button', { name: 'Ver el contenido de Algoritmos' }).click();
    await expect(page.locator('#contents-s-3')).toContainText('Ordenamiento');
    await expect(page.locator('#contents-s-1')).toHaveCount(0);
    await expect(
      page.getByRole('button', { name: 'Ver el contenido de Fundamentos' }),
    ).toHaveAttribute('aria-expanded', 'false');
    expect(backend.ruleWrites).toEqual([]);
  });

  /*
   * Flow: from three picks on, «Combinar condiciones» opens the combination modal on a copy of the
   * rule; «Cerrar» drops the copy.
   * Given «Fundamentos», «Estructuras de datos» and «Algoritmos» are checked
   * When the teacher presses «Combinar condiciones», then closes the modal
   * Then the modal lists the three picks under «Dónde va cada elemento», previews «Debe completar
   *   TODAS:», and closing it leaves the three picks and nothing written.
   */
  test('opens «Combinar condiciones» from three picks', async ({ page, backend }) => {
    const panel = accessPanel(page);
    await unitRow(page, 'Fundamentos').click();
    await unitRow(page, 'Estructuras de datos').click();
    await expect(
      panel.getByRole('button', { name: 'Combinar condiciones', exact: true }),
    ).toHaveCount(0);
    await unitRow(page, 'Algoritmos').click();
    await expect(panel).toContainText('3 unidades seleccionadas');

    await panel.getByRole('button', { name: 'Combinar condiciones', exact: true }).click();

    const modal = page.getByRole('dialog', { name: 'Combinar condiciones' });
    await expect(modal).toBeVisible();
    await expect(modal.getByRole('heading', { name: 'Dónde va cada elemento' })).toBeVisible();
    for (const name of ['Fundamentos', 'Estructuras de datos', 'Algoritmos']) {
      await expect(modal.getByRole('combobox', { name: `Dónde va «${name}»` })).toBeVisible();
    }
    await expect(modal.getByRole('heading', { name: 'Así queda' })).toBeVisible();
    await expect(modal).toContainText('Debe completar TODAS:');

    await page.keyboard.press('Escape');

    await expect(modal).toBeHidden();
    await expect(panel).toContainText('3 unidades seleccionadas');
    await expect(panel.locator('.summary')).toContainText('Requiere las 3 unidades seleccionadas');
    expect(backend.ruleWrites).toEqual([]);
  });
});
