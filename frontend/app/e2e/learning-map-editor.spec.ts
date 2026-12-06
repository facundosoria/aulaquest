import {
  accessPanel,
  arrows,
  candidates,
  card,
  expect,
  map,
  MAP_URL,
  nodePopover,
  nodeRequirementsUrl,
  nodeRow,
  openLearningMap,
  PAGE_LOAD_TIMEOUT,
  sidePanel,
  test,
  TEST_TIMEOUT,
  unitRow,
} from './roadmap-teacher.fixtures';
import type { Page } from '@playwright/test';

/** Opens the prerequisites of a node directly, as «Regla de nodo» does, and waits for its list. */
async function openNodeRule(page: Page, nodeId: string, name: string): Promise<void> {
  await page.goto(nodeRequirementsUrl(nodeId));
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(`Prerrequisitos de ${name}`, {
    timeout: PAGE_LOAD_TIMEOUT,
  });
  await expect(unitRow(page, 'Fundamentos')).toBeVisible();
}

/**
 * The teacher's learning map (`/roadmap/teacher/course/:id/map`, «Mapa de aprendizaje» tab):
 * regions and cards, the course summary beside them, the popover and read-only inspector of a
 * selected node, and the node rule that «Regla de nodo» (⋮ menu) edits on the prerequisites screen.
 *
 * Every request is answered by the fake backend of `roadmap-teacher.fixtures.ts`; rule writes are
 * asserted with their exact wire body.
 */
test.describe('learning map editor', () => {
  test.describe.configure({ timeout: TEST_TIMEOUT });
  test.use({ viewport: { width: 1600, height: 1000 } });

  /*
   * Given a course of four units and seven nodes where «Condicionales» requires «Variables y tipos»
   * When the teacher opens «Mapa de aprendizaje»
   * Then every unit is a region with its cards, the only saved rule is one arrow and the card says
   *   what unlocks it, and the side panel sums up the course while nothing is selected.
   */
  test('draws regions, cards and the saved arrow beside the course summary', async ({
    page,
    backend,
  }) => {
    void backend;
    await openLearningMap(page);

    await expect(page.getByRole('main')).toContainText('4 unidades');
    await expect(page.getByRole('main')).toContainText('7 nodos');
    await expect(page.getByRole('main')).toContainText('1 prerrequisito');
    for (const [name, count] of [
      ['Fundamentos', 3],
      ['Estructuras de datos', 2],
      ['Algoritmos', 1],
      ['Proyecto integrador', 1],
    ] as const) {
      const region = map(page).getByRole('region', { name });
      await expect(region).toBeVisible();
      await expect(region.getByRole('listitem')).toHaveCount(count);
    }
    await expect(card(page, 'n-2')).toContainText('Condicionales');
    await expect(card(page, 'n-2')).toContainText('Desafío práctico');
    await expect(card(page, 'n-2')).toHaveAccessibleName(/Se desbloquea con Variables y tipos/);
    await expect(card(page, 'n-3')).toHaveAccessibleName(/Sin prerrequisitos/);
    await expect(arrows(page)).toHaveCount(1);
    await expect(arrows(page)).toHaveAccessibleName('«Condicionales» requiere «Variables y tipos»');

    const summary = sidePanel(page, 'Programación I');
    await expect(summary.getByRole('heading', { name: 'Programación I' })).toBeVisible();
    // Nodos, Relaciones and Secciones come first; the keyboard shortcuts follow.
    await expect(summary.getByRole('definition').nth(0)).toHaveText('7');
    await expect(summary.getByRole('definition').nth(1)).toHaveText('1');
    await expect(summary.getByRole('definition').nth(2)).toHaveText('4');
    await expect(page.getByRole('status').filter({ hasText: 'Todo guardado' })).toBeVisible();
  });

  /*
   * Given the map is open
   * When the teacher presses «Bucles», then «Variables y tipos»
   * Then the card is pressed and its popover offers «Editar», «Cambiar» and its ⋮ menu; the side
   *   panel reads the node (type, unit) with «Conexiones»: «Bucles» has none, «Variables y tipos»
   *   unlocks «Condicionales». Nothing is written.
   */
  test('selecting a node opens its popover and its read-only connections', async ({
    page,
    backend,
  }) => {
    await openLearningMap(page);

    await card(page, 'n-3').click();
    await expect(card(page, 'n-3')).toHaveAttribute('aria-pressed', 'true');
    const popover = nodePopover(page);
    await expect(popover).toContainText('Bucles');
    await expect(popover).toContainText('Desafío teórico');
    await expect(popover.getByRole('button', { name: 'Editar' })).toBeVisible();
    await expect(popover.getByRole('button', { name: 'Cambiar' })).toBeVisible();
    await expect(popover.getByRole('button', { name: 'Acciones de Bucles' })).toBeVisible();

    const loops = sidePanel(page, 'Bucles');
    await expect(loops.getByRole('heading', { level: 3, name: 'Bucles' })).toBeVisible();
    await expect(loops).toContainText('Desafío teórico');
    await expect(loops).toContainText('Fundamentos');
    await expect(loops.getByRole('region', { name: 'Necesita' })).toContainText(
      'Todavía no hay conexiones aquí.',
    );

    await card(page, 'n-1').click();
    const variables = sidePanel(page, 'Variables y tipos');
    await expect(
      variables.getByRole('heading', { level: 3, name: 'Variables y tipos' }),
    ).toBeVisible();
    await expect(variables.getByRole('region', { name: 'Desbloquea' })).toContainText(
      'Condicionales',
    );
    expect(backend.ruleWrites).toEqual([]);
  });

  /*
   * Given «Bucles» unlocks automatically
   * When the teacher opens «Regla de nodo» from its ⋮ menu, unfolds «Fundamentos» (its own unit,
   *   which cannot be picked whole), checks «Variables y tipos» and presses «Guardar y volver»
   * Then nothing is written until the save, PATCH /api/roadmap/nodes/n-3/rules goes as a one-leaf
   *   tree, and back on the map «Bucles» says what unlocks it and a second arrow is drawn.
   */
  test('«Regla de nodo» in the ⋮ menu saves the first requirement of a node', async ({
    page,
    backend,
  }) => {
    await openLearningMap(page);
    await card(page, 'n-3').click();
    await nodePopover(page).getByRole('button', { name: 'Acciones de Bucles' }).click();
    await page.getByRole('menuitem', { name: 'Regla de nodo' }).click();

    await expect(page).toHaveURL(/\/requirements\?owner=node&id=n-3&/, {
      timeout: PAGE_LOAD_TIMEOUT,
    });
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Prerrequisitos de Bucles', {
      timeout: PAGE_LOAD_TIMEOUT,
    });
    // Its own unit holds the node: it cannot be required whole, only its other nodes.
    await expect(unitRow(page, 'Fundamentos')).toBeDisabled();
    const panel = accessPanel(page);
    await expect(panel).toContainText('Ningún elemento seleccionado');
    await expect(panel).toContainText('El nodo estará disponible automáticamente.');

    await page.getByRole('button', { name: 'Ver el contenido de Fundamentos' }).click();
    await nodeRow(page, 's-1', 'Variables y tipos').click();
    await expect(nodeRow(page, 's-1', 'Variables y tipos')).toHaveAttribute('aria-pressed', 'true');
    await expect(panel).toContainText('1 nodo seleccionado');
    await expect(panel).toContainText('Requiere Variables y tipos');
    await expect(panel.locator('.foot-status')).toContainText('Cambios sin guardar');
    expect(backend.ruleWrites).toEqual([]);

    await panel.getByRole('button', { name: 'Guardar y volver' }).click();

    await expect
      .poll(() => backend.lastWriteTo('/api/roadmap/nodes/n-3/rules'))
      .toEqual({ rule: { op: 'AND', operands: [{ element_id: 'n-1' }] } });
    expect(backend.ruleWrites).toHaveLength(1);
    await expect(page).toHaveURL(`${MAP_URL}?requirementsUpdated=n-3`, {
      timeout: PAGE_LOAD_TIMEOUT,
    });
    await expect(card(page, 'n-3')).toHaveAccessibleName(/Se desbloquea con Variables y tipos/, {
      timeout: PAGE_LOAD_TIMEOUT,
    });
    await expect(arrows(page)).toHaveCount(2);
  });

  /*
   * Given «Condicionales» requires «Variables y tipos»
   * When the teacher adds «Bucles», switches «¿Qué debe completar?» to «Cualquiera», adds «+ XP
   *   mínimo» with 120 and saves
   * Then PATCH /api/roadmap/nodes/n-2/rules goes as a tree with `min_xp` on its root.
   */
  test('«Cualquiera» with a minimum XP saves the node rule as a tree', async ({
    page,
    backend,
  }) => {
    await openNodeRule(page, 'n-2', 'Condicionales');
    const panel = accessPanel(page);
    await expect(panel).toContainText('1 nodo seleccionado');

    await page.getByRole('button', { name: 'Ver el contenido de Fundamentos' }).click();
    await nodeRow(page, 's-1', 'Bucles').click();
    await expect(panel).toContainText('2 nodos seleccionados');
    const match = panel.getByRole('group', { name: '¿Qué debe completar?' });
    await match.getByRole('button', { name: 'Cualquiera' }).click();
    await expect(match.getByRole('button', { name: 'Cualquiera' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    await panel.getByRole('button', { name: '+ XP mínimo' }).click();
    await panel.getByRole('spinbutton', { name: 'XP mínimo (opcional)' }).fill('120');

    await panel.getByRole('button', { name: 'Guardar y volver' }).click();

    await expect
      .poll(() => backend.lastWriteTo('/api/roadmap/nodes/n-2/rules'))
      .toEqual({
        rule: {
          op: 'OR',
          operands: [{ element_id: 'n-1' }, { element_id: 'n-3' }],
          min_xp: 120,
        },
      });
  });

  /*
   * Given «Condicionales» requires «Variables y tipos» (saved)
   * When the teacher unchecks it, then presses «Descartar»
   * Then the rule empties with «Cambios sin guardar», and discarding brings the saved requirement
   *   back with «Guardado» and nothing written.
   */
  test('«Descartar» restores the saved rule without writing', async ({ page, backend }) => {
    await openNodeRule(page, 'n-2', 'Condicionales');
    const panel = accessPanel(page);
    await candidates(page)
      .getByRole('button', { name: /^Seleccionados/ })
      .click();
    await page.getByRole('button', { name: /^Variables y tipos/ }).click();

    await expect(panel).toContainText('Ningún elemento seleccionado');
    await expect(panel).toContainText('Sin prerrequisitos');
    await expect(panel.locator('.foot-status')).toContainText('Cambios sin guardar');

    await panel.getByRole('button', { name: 'Descartar' }).click();

    await expect(panel).toContainText('1 nodo seleccionado');
    await expect(panel).toContainText('Requiere Variables y tipos');
    await expect(panel.locator('.foot-status')).toHaveText('Guardado');
    await expect(panel.getByRole('button', { name: 'Descartar' })).toHaveCount(0);
    expect(backend.ruleWrites).toEqual([]);
  });

  /*
   * Given «Condicionales» requires only «Variables y tipos»
   * When the teacher unchecks it and saves
   * Then PATCH /api/roadmap/nodes/n-2/rules goes with an empty tree and, back on the map, the node
   *   opens on entering and its arrow is gone.
   */
  test('unchecking the last requirement saves an empty rule and opens the node', async ({
    page,
    backend,
  }) => {
    await openNodeRule(page, 'n-2', 'Condicionales');
    const panel = accessPanel(page);
    await candidates(page)
      .getByRole('button', { name: /^Seleccionados/ })
      .click();
    await page.getByRole('button', { name: /^Variables y tipos/ }).click();
    await expect(panel).toContainText('El nodo estará disponible automáticamente.');

    await panel.getByRole('button', { name: 'Guardar y volver' }).click();

    await expect
      .poll(() => backend.lastWriteTo('/api/roadmap/nodes/n-2/rules'))
      .toEqual({ rule: { op: 'AND', operands: [] } });
    await expect(page).toHaveURL(`${MAP_URL}?requirementsUpdated=n-2`, {
      timeout: PAGE_LOAD_TIMEOUT,
    });
    await expect(card(page, 'n-2')).toHaveAccessibleName(/Sin prerrequisitos/, {
      timeout: PAGE_LOAD_TIMEOUT,
    });
    await expect(arrows(page)).toHaveCount(0);
  });
});
