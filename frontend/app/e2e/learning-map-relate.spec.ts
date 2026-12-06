import {
  accessPanel,
  arrows,
  candidates,
  card,
  dragConnection,
  expect,
  MAP_URL,
  openLearningMap,
  PAGE_LOAD_TIMEOUT,
  sidePanel,
  test,
  TEST_TIMEOUT,
} from './roadmap-teacher.fixtures';

const SAVED_ARROW = '«Condicionales» requiere «Variables y tipos»';

/**
 * Relating nodes on the learning map: a real mouse drag from the port of the selected card
 * («Conectar desde o hacia …») to another card saves «requiere» at once, a drop the rules refuse
 * writes nothing and says why, and an arrow opens its relation, whose rule is edited on the
 * prerequisites screen («Editar regla»).
 *
 * Every request is answered by the fake backend of `roadmap-teacher.fixtures.ts`.
 */
test.describe('learning map: relations', () => {
  test.describe.configure({ timeout: TEST_TIMEOUT });
  test.use({ viewport: { width: 1600, height: 1000 } });

  test.beforeEach(async ({ page, backend }) => {
    void backend;
    await openLearningMap(page);
  });

  /*
   * Given «Diccionarios» unlocks automatically
   * When the teacher drags from the port of «Bucles» and drops on «Diccionarios»
   * Then PATCH /api/roadmap/nodes/n-5/rules goes at once with «Bucles» as its one leaf, the map
   *   draws the new arrow and counts two prerequisites.
   */
  test('a drag from a card to another saves «requiere» at once', async ({ page, backend }) => {
    await dragConnection(page, 'n-3', 'n-5');

    await expect
      .poll(() => backend.lastWriteTo('/api/roadmap/nodes/n-5/rules'))
      .toEqual({ rule: { op: 'AND', operands: [{ element_id: 'n-3', element_type: 'NODE' }] } });
    expect(backend.ruleWrites).toHaveLength(1);
    await expect(page.getByText('Conexión solicitada.')).toBeVisible();
    await expect(arrows(page)).toHaveCount(2);
    await expect(
      page.getByRole('button', { name: '«Diccionarios» requiere «Bucles»' }).first(),
    ).toBeVisible();
    await expect(page.getByRole('main')).toContainText('2 prerrequisitos');
    await expect(card(page, 'n-5')).toHaveAccessibleName(/Se desbloquea con Bucles/);
  });

  /*
   * Given the map is open
   * When the teacher drops a drag on the card it started from
   * Then the map says a node cannot depend on itself and nothing is written.
   */
  test('a drop on its own card is refused', async ({ page, backend }) => {
    await dragConnection(page, 'n-3', 'n-3');

    await expect(
      page.getByText('Un elemento no puede depender de sí mismo.').first(),
    ).toBeVisible();
    await expect(arrows(page)).toHaveCount(1);
    expect(backend.ruleWrites).toEqual([]);
  });

  /*
   * Given «Condicionales» requires «Variables y tipos»
   * When the teacher drags from «Condicionales» to «Variables y tipos»
   * Then «Variables y tipos» would require its own dependant: the map says it would close a cycle
   *   and nothing is written.
   */
  test('a drop that would close a cycle is refused', async ({ page, backend }) => {
    await dragConnection(page, 'n-2', 'n-1');

    await expect(page.getByText('formaría un ciclo de prerrequisitos').first()).toBeVisible();
    await expect(arrows(page)).toHaveCount(1);
    expect(backend.ruleWrites).toEqual([]);
  });

  /*
   * Given «Condicionales» requires «Variables y tipos»
   * When the teacher opens its arrow from the keyboard, then presses «Editar regla»
   * Then the side panel names the relation with its origin and destination, and «Editar regla»
   *   opens the prerequisites of «Condicionales».
   */
  test('an arrow opens its relation and «Editar regla» opens the rule of its node', async ({
    page,
    backend,
  }) => {
    await arrows(page).focus();
    await page.keyboard.press('Enter');

    const relation = sidePanel(page, SAVED_ARROW);
    // The heading reads «Relación» and is named after the sentence of the arrow.
    await expect(relation.getByRole('heading', { level: 3 })).toHaveAccessibleName(SAVED_ARROW);
    await expect(relation).toContainText(/Origen\s*Condicionales/);
    await expect(relation).toContainText(/Destino\s*Variables y tipos/);

    await relation.getByRole('button', { name: 'Editar regla' }).click();

    await expect(page).toHaveURL(/\/requirements\?owner=node&id=n-2(&|$)/, {
      timeout: PAGE_LOAD_TIMEOUT,
    });
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      'Prerrequisitos de Condicionales',
      { timeout: PAGE_LOAD_TIMEOUT },
    );
    await expect(accessPanel(page)).toContainText('Requiere Variables y tipos');
    expect(backend.ruleWrites).toEqual([]);
  });

  /*
   * Given «Condicionales» requires «Variables y tipos»
   * When the teacher opens the relation, goes to «Editar regla», unchecks «Variables y tipos» and
   *   saves
   * Then the rule of «Condicionales» is written empty and, back on the map, the arrow is gone.
   */
  test('removing a requirement from its rule takes its arrow off the map', async ({
    page,
    backend,
  }) => {
    await arrows(page).focus();
    await page.keyboard.press('Enter');
    await sidePanel(page, SAVED_ARROW).getByRole('button', { name: 'Editar regla' }).click();
    await expect(accessPanel(page)).toContainText('Requiere Variables y tipos', {
      timeout: PAGE_LOAD_TIMEOUT,
    });

    await candidates(page)
      .getByRole('button', { name: /^Seleccionados/ })
      .click();
    await page.getByRole('button', { name: /^Variables y tipos/ }).click();
    await accessPanel(page).getByRole('button', { name: 'Guardar y volver' }).click();

    await expect
      .poll(() => backend.lastWriteTo('/api/roadmap/nodes/n-2/rules'))
      .toEqual({ rule: { op: 'AND', operands: [] } });
    await expect(page).toHaveURL(new RegExp(`^[^?]*${MAP_URL}`), { timeout: PAGE_LOAD_TIMEOUT });
    await expect(page.locator('[data-node]')).toHaveCount(7, { timeout: PAGE_LOAD_TIMEOUT });
    await expect(arrows(page)).toHaveCount(0);
  });
});
