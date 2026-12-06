/**
 * Shared fixtures and helpers of the teacher roadmap browser checks
 * (`learning-map-*.spec.ts`, `prerequisites-screen.spec.ts`).
 *
 * The specs log in as the auth mock's PROFESSOR and intercept every other `/api/**` request with
 * `page.route`, so no roadmap, Courses or notifications backend is ever called. The roadmap fake is
 * stateful: a rule PATCH changes what the next `GET /api/roadmap/courses/{id}` answers, as the real
 * service does, and every rule write is recorded with its exact wire body (snake_case, the shape
 * `caseConverterInterceptor` puts on the network) for the specs to assert.
 *
 * Wire shapes follow `src/app/features/roadmap/data-access/roadmap-http/backend-roadmap.dto.ts`
 * (`BackendRoadmapResponse`, `BackendRulesRequest`, `BackendSectionRulesRequest`,
 * `BackendRuleTreeRequest`) and `roadmap-wire.testing.ts` (`envelope`).
 */
import { expect, test as base, type Locator, type Page, type Route } from '@playwright/test';

/**
 * How long the first render of a screen may take. Every test opens a fresh browser context, so the
 * dev server (`ng serve`, compiled on demand) sends the whole app and its lazy chunks again; on a
 * busy machine that alone took over 20 s.
 */
export const PAGE_LOAD_TIMEOUT = 60_000;

/** Timeout of each test of these specs: login, one or two first renders and the flow itself. */
export const TEST_TIMEOUT = 150_000;

/** Course-cohort id of every route the specs open. */
export const COURSE_ID = 'c-e2e';

/** Id of the sections sync job the fake answers (`POST .../sections/sync`). */
const SYNC_JOB_ID = 'sync-e2e';

/** Learning map tab of the course editor (`graph` is an old alias that redirects here). */
export const MAP_URL = `/roadmap/teacher/course/${COURSE_ID}/map`;

/** Prerequisites screen of a unit or a node, coming back to the learning map. */
function requirementsUrl(owner: 'section' | 'node', id: string): string {
  const query = new URLSearchParams({ owner, id, returnUrl: MAP_URL });
  return `/roadmap/teacher/course/${COURSE_ID}/requirements?${query.toString()}`;
}

/** Prerequisites screen of a unit. */
export function unitRequirementsUrl(sectionId: string): string {
  return requirementsUrl('section', sectionId);
}

/** Prerequisites screen of a node, the one «Regla de nodo» opens. */
export function nodeRequirementsUrl(nodeId: string): string {
  return requirementsUrl('node', nodeId);
}

/** A rule tree as it travels on the wire (`BackendRuleNode`). */
export type WireRule =
  | { element_id: string; element_type?: 'NODE' | 'SECTION' }
  | { op: 'AND' | 'OR'; operands: WireRule[]; min_xp?: number };

/** One node of `GET /courses/{courseId}` (`BackendNodeResponse`, only the fields used here). */
export interface WireNode {
  id: string;
  type: 'CONTENT' | 'THEORETICAL_CHALLENGE' | 'PRACTICAL_CHALLENGE' | 'EXAM';
  name: string;
  sort_order: number;
  mandatory: boolean;
  prerequisite_mode?: 'AND' | 'OR';
  prerequisite_node_ids?: string[];
  rule?: WireRule | null;
}

/** One unit of `GET /courses/{courseId}` (`BackendSectionResponse`, only the fields used here). */
export interface WireSection {
  id: string;
  name: string;
  sort_order: number;
  biome?: string | null;
  prerequisite_mode?: 'AND' | 'OR' | null;
  prerequisite_section_ids?: string[] | null;
  rule?: WireRule | null;
  nodes: WireNode[];
}

/** `GET /courses/{courseId}` (`BackendRoadmapResponse`). */
export interface WireRoadmap {
  id: string;
  course_id: string;
  archived: boolean;
  sections: WireSection[];
}

/**
 * The course every spec opens, four units with no saved unit rule:
 * - «Fundamentos»: «Variables y tipos» (content), «Condicionales» (requires «Variables y tipos»,
 *   flat AND, also as a one-level tree like the backend sends it) and «Bucles» (no rule).
 * - «Estructuras de datos»: «Listas» and «Diccionarios», no rules.
 * - «Algoritmos»: «Ordenamiento». «Proyecto integrador»: «Entrega final».
 * Every node is mandatory, so the prerequisite policy only refuses cycles and the owner itself.
 */
export function seedRoadmap(): WireRoadmap {
  return {
    id: 'r-e2e',
    course_id: COURSE_ID,
    archived: false,
    sections: [
      {
        id: 's-1',
        name: 'Fundamentos',
        sort_order: 1,
        biome: 'MEADOW',
        nodes: [
          { id: 'n-1', type: 'CONTENT', name: 'Variables y tipos', sort_order: 1, mandatory: true },
          {
            id: 'n-2',
            type: 'PRACTICAL_CHALLENGE',
            name: 'Condicionales',
            sort_order: 2,
            mandatory: true,
            prerequisite_mode: 'AND',
            prerequisite_node_ids: ['n-1'],
            rule: { op: 'AND', operands: [{ element_id: 'n-1' }] },
          },
          {
            id: 'n-3',
            type: 'THEORETICAL_CHALLENGE',
            name: 'Bucles',
            sort_order: 3,
            mandatory: true,
          },
        ],
      },
      {
        id: 's-2',
        name: 'Estructuras de datos',
        sort_order: 2,
        biome: 'DESERT',
        nodes: [
          { id: 'n-4', type: 'CONTENT', name: 'Listas', sort_order: 1, mandatory: true },
          {
            id: 'n-5',
            type: 'PRACTICAL_CHALLENGE',
            name: 'Diccionarios',
            sort_order: 2,
            mandatory: true,
          },
        ],
      },
      {
        id: 's-3',
        name: 'Algoritmos',
        sort_order: 3,
        biome: 'SNOW',
        nodes: [
          {
            id: 'n-6',
            type: 'PRACTICAL_CHALLENGE',
            name: 'Ordenamiento',
            sort_order: 1,
            mandatory: true,
          },
        ],
      },
      {
        id: 's-4',
        name: 'Proyecto integrador',
        sort_order: 4,
        biome: 'LAVA',
        nodes: [{ id: 'n-7', type: 'EXAM', name: 'Entrega final', sort_order: 1, mandatory: true }],
      },
    ],
  };
}

/** A rule write the fake backend received: which endpoint and the exact JSON body. */
export interface RuleWrite {
  method: string;
  path: string;
  body: unknown;
}

/** The standard `ApiResponse` envelope of the roadmap service (`envelope` in roadmap-wire.testing). */
function envelope<T>(data: T): { data: T; success: true; timestamp: string } {
  return { data, success: true, timestamp: '2026-10-26T12:00:00Z' };
}

/** Problem+json of a refused request, as the roadmap service sends it. */
function problem(status: number, code: string): Record<string, unknown> {
  return {
    type: 'about:blank',
    title: 'Request rejected',
    status,
    detail: 'Respuesta simulada del entorno e2e',
    code,
    params: {},
    errors: [],
    trace_id: '00000000000000000000000000000e2e',
  };
}

/**
 * What the app shell (navbar, notification bell, community chat, system settings) reads on every
 * page, answered empty: none of it is under test, and a 404 there shows error toasts over the
 * inspector footer.
 */
const SHELL_ANSWERS: ReadonlyMap<string, { status?: number; json?: unknown; body?: string }> =
  new Map([
    ['GET /api/backoffice/system-settings', { json: [] }],
    ['GET /api/notifications/unread-count', { json: { count: 0 } }],
    ['GET /api/notifications/chat/channels', { json: [] }],
    ['GET /api/notifications/chat/conversations', { json: [] }],
    ['GET /api/notifications/chat/unread', { json: { total: 0, channels: [] } }],
    // 204 tells the event stream there is nothing to listen to, so it stops reconnecting.
    ['GET /api/notifications/stream', { status: 204, body: '' }],
  ]);

/** Leaf ids of a wire rule, depth first. */
function leavesOf(rule: WireRule): string[] {
  return 'element_id' in rule ? [rule.element_id] : rule.operands.flatMap(leavesOf);
}

/**
 * Stateful fake of the services the teacher screens read: roadmap (`/api/roadmap/**`), Courses
 * (`/api/course/**`) and notifications. Anything else under `/api/` except the auth mock's
 * `/api/users/**` is answered 404 and listed in `unexpected`, so a new call never reaches a real
 * backend silently.
 */
export class FakeBackend {
  readonly roadmap: WireRoadmap = seedRoadmap();
  /** Every `PATCH /nodes/{id}/rules` and `PATCH /sections/{id}/rules`, in order. */
  readonly ruleWrites: RuleWrite[] = [];
  /** Requests no handler knew, as `METHOD /path?query`. */
  readonly unexpected: string[] = [];

  /** Body of the last rule write to `path`, or undefined. */
  lastWriteTo(path: string): unknown {
    return [...this.ruleWrites].reverse().find(write => write.path === path)?.body;
  }

  async install(page: Page): Promise<void> {
    // The chat socket has no server in this environment: an accepted, silent socket instead of a
    // failed handshake on every page.
    await page.routeWebSocket(/\/api\/notifications\/chat\/ws/, () => undefined);
    await page.route('**/api/**', async route => {
      const request = route.request();
      const url = new URL(request.url());
      const path = url.pathname;
      const method = request.method();
      // The auth mock (npm run mock:auth) owns the session: login, 2FA, /me and logout.
      if (path.startsWith('/api/users')) {
        await route.fallback();
        return;
      }
      if (path.startsWith('/api/roadmap/')) {
        await this.roadmapRoute(route, method, path, url.search);
        return;
      }
      if (path.startsWith('/api/course/')) {
        await this.coursesRoute(route, method, path, url.search);
        return;
      }
      // The node rewards read the course's market catalog: an empty Spring page.
      if (method === 'GET' && path === `/api/market/courses/${COURSE_ID}/catalog/manage`) {
        await route.fulfill({
          json: { content: [], page: { size: 100, number: 0, total_elements: 0, total_pages: 0 } },
        });
        return;
      }
      const shell = SHELL_ANSWERS.get(`${method} ${path}`);
      if (shell) {
        await route.fulfill(shell);
        return;
      }
      this.unexpected.push(`${method} ${path}${url.search}`);
      await route.fulfill({ status: 404, json: problem(404, 'E2E_NOT_MOCKED') });
    });
  }

  private async roadmapRoute(
    route: Route,
    method: string,
    path: string,
    search: string,
  ): Promise<void> {
    const base = '/api/roadmap';
    const body = (): unknown => route.request().postDataJSON();
    if (method === 'GET' && path === `${base}/courses/${COURSE_ID}`) {
      await route.fulfill({ json: envelope(this.roadmap) });
      return;
    }
    // The editor mirrors Courses on entering. The sync is a queued job (`BackendSyncJobResponse`);
    // nothing changed in Courses, so it is already DONE and the roadmap is read again as it was.
    if (method === 'POST' && path === `${base}/courses/${COURSE_ID}/sections/sync`) {
      await route.fulfill({ status: 202, json: envelope(this.syncJob()) });
      return;
    }
    if (method === 'GET' && path === `${base}/courses/${COURSE_ID}/sections/sync/${SYNC_JOB_ID}`) {
      await route.fulfill({ json: envelope(this.syncJob()) });
      return;
    }
    // The one live roadmap of the course, the primary one (HU-57).
    if (method === 'GET' && path === `${base}/courses/${COURSE_ID}/roadmaps`) {
      await route.fulfill({
        json: envelope([
          {
            roadmap_id: this.roadmap.id,
            course_id: COURSE_ID,
            name: 'Programación I',
            is_primary: true,
            progress_scope: 'COURSE',
            section_source: 'COURSE',
            archived: false,
            created_at: '2026-03-01T12:00:00Z',
            visible_to_all: true,
            group_ids: [],
            is_hidden: false,
          },
        ]),
      });
      return;
    }
    // No saved card layout: the map lays the cards out itself (`loadLayout` reads 404 as none).
    if (method === 'GET' && path === `${base}/roadmaps/${this.roadmap.id}/layout`) {
      await route.fulfill({ status: 404, json: problem(404, 'LAYOUT_NOT_FOUND') });
      return;
    }
    // No course overrides: the editor falls back to the platform base difficulties.
    if (method === 'GET' && path === `${base}/courses/${COURSE_ID}/effective-parameters`) {
      await route.fulfill({ json: envelope(null) });
      return;
    }
    // A teacher has no level nor progress of their own: the service refuses them.
    if (method === 'GET' && path === `${base}/courses/${COURSE_ID}/students/me/level`) {
      await route.fulfill({ status: 403, json: problem(403, 'ACCESS_DENIED') });
      return;
    }
    if (method === 'GET' && /\/students\/[^/]+\/progress$/.test(path)) {
      await route.fulfill({ status: 403, json: problem(403, 'STUDENT_NOT_ENROLLED') });
      return;
    }
    const nodeRules = /^\/api\/roadmap\/nodes\/([^/]+)\/rules$/.exec(path);
    if (method === 'PATCH' && nodeRules) {
      const sent = body();
      this.ruleWrites.push({ method, path, body: sent });
      const saved = this.applyNodeRule(nodeRules[1], sent);
      await route.fulfill({ json: envelope(saved) });
      return;
    }
    const sectionRules = /^\/api\/roadmap\/sections\/([^/]+)\/rules$/.exec(path);
    if (method === 'PATCH' && sectionRules) {
      const sent = body();
      this.ruleWrites.push({ method, path, body: sent });
      this.applySectionRule(sectionRules[1], sent);
      await route.fulfill({ json: envelope(null) });
      return;
    }
    this.unexpected.push(`${method} ${path}${search}`);
    await route.fulfill({ status: 404, json: problem(404, 'E2E_NOT_MOCKED') });
  }

  private async coursesRoute(
    route: Route,
    method: string,
    path: string,
    search: string,
  ): Promise<void> {
    const cohort = `/api/course/course-cohorts/${COURSE_ID}`;
    const emptyPage = { content: [], total_elements: 0, total_pages: 0, number: 0, size: 50 };
    if (method === 'GET' && path === cohort) {
      // Bare Courses payload (no envelope), as `CoursesService.getCohortById` reads it.
      await route.fulfill({
        json: {
          id: COURSE_ID,
          course_base_id: 'cb-e2e',
          course_base_name: 'Programación I',
          status: 'ACTIVE',
          start_date: '2026-03-01',
          end_date: '2026-12-15',
        },
      });
      return;
    }
    if (method === 'GET' && path === `${cohort}/participants`) {
      await route.fulfill({ json: emptyPage });
      return;
    }
    if (method === 'GET' && path === `${cohort}/contents`) {
      await route.fulfill({ json: [] });
      return;
    }
    if (method === 'GET' && path === '/api/course/course-cohorts/me') {
      await route.fulfill({ json: emptyPage });
      return;
    }
    // The course has no groups: every roadmap is for everyone.
    if (method === 'GET' && path === `${cohort}/groups`) {
      await route.fulfill({ json: [] });
      return;
    }
    this.unexpected.push(`${method} ${path}${search}`);
    await route.fulfill({ status: 404, json: problem(404, 'E2E_NOT_MOCKED') });
  }

  /** A finished sync job with nothing to change. */
  private syncJob(): Record<string, unknown> {
    return {
      id: SYNC_JOB_ID,
      course_cohort_id: COURSE_ID,
      status: 'DONE',
      requested_at: '2026-10-26T12:00:00Z',
      started_at: '2026-10-26T12:00:00Z',
      finished_at: '2026-10-26T12:00:01Z',
      attempts: 1,
      last_error_code: null,
      last_error_status: null,
      summary: { created: 0, renamed: 0, reordered: 0, removed: 0, remote: 0 },
    };
  }

  /** Stores a node rule body (flat or tree) and answers it like `BackendRulesResponse`. */
  private applyNodeRule(nodeId: string, sent: unknown): unknown {
    const node = this.roadmap.sections.flatMap(s => s.nodes).find(n => n.id === nodeId);
    const { mode, ids, rule } = readRuleBody(sent, 'prerequisite_node_ids');
    if (node) {
      node.prerequisite_mode = mode;
      node.prerequisite_node_ids = ids;
      node.rule = rule;
    }
    return { mode, prerequisite_node_ids: ids, rule };
  }

  /** Stores a unit rule body (flat or tree). */
  private applySectionRule(sectionId: string, sent: unknown): void {
    const section = this.roadmap.sections.find(s => s.id === sectionId);
    const { mode, ids, rule } = readRuleBody(sent, 'prerequisite_section_ids');
    if (section) {
      section.prerequisite_mode = mode;
      section.prerequisite_section_ids = ids;
      section.rule = rule;
    }
  }
}

/** Mode, flat ids and tree of a rule body, whichever of the two shapes it has. */
function readRuleBody(
  sent: unknown,
  idsKey: 'prerequisite_node_ids' | 'prerequisite_section_ids',
): { mode: 'AND' | 'OR'; ids: string[]; rule: WireRule | null } {
  const body = (sent ?? {}) as Record<string, unknown>;
  const tree = body['rule'] as WireRule | undefined;
  if (tree && 'op' in tree) return { mode: tree.op, ids: leavesOf(tree), rule: tree };
  const mode = body['mode'] === 'OR' ? 'OR' : 'AND';
  const ids = Array.isArray(body[idsKey]) ? (body[idsKey] as string[]) : [];
  return {
    mode,
    ids,
    rule: ids.length > 0 ? { op: mode, operands: ids.map(id => ({ element_id: id })) } : null,
  };
}

/**
 * Logs in through the auth mock as its PROFESSOR (`usuario3@example.com`, 2FA bypass `000000`), the
 * same two calls as `parameter-creation.spec.ts`. The session cookie lands in the page's context.
 */
export async function loginAsTeacher(page: Page): Promise<void> {
  const login = await page.request.post('/api/users/public/auth/login', {
    data: { email: 'usuario3@example.com', password: 'profesor123' },
  });
  expect(login.ok(), await login.text()).toBeTruthy();
  const challenge = (await login.json()) as { challengeId?: string };
  expect(challenge.challengeId, JSON.stringify(challenge)).toBeTruthy();
  const verified = await page.request.post('/api/users/public/auth/2fa/verify', {
    data: { challengeId: challenge.challengeId, code: '000000' },
  });
  expect(verified.ok(), await verified.text()).toBeTruthy();
}

/**
 * Test with a logged-in teacher and the fake backend installed. After each test it checks that the
 * screens asked for nothing the fake does not know, so a new backend call is noticed here first.
 */
export const test = base.extend<{ backend: FakeBackend }>({
  backend: async ({ page }, use) => {
    const backend = new FakeBackend();
    await backend.install(page);
    await loginAsTeacher(page);
    await use(backend);
    expect(backend.unexpected, 'requests without a fake answer').toEqual([]);
  },
});

export { expect };

// -------------------------------------------------------------------------------------------------
// Learning map helpers
// -------------------------------------------------------------------------------------------------

/** The card of a node on the map. */
export function card(page: Page, nodeId: string): Locator {
  return page.locator(`[data-node="${nodeId}"]`);
}

/** The map itself, with a region per unit. */
export function map(page: Page): Locator {
  return page.getByRole('group', { name: 'Mapa de aprendizaje del curso' }).first();
}

/** The drawn arrows of the map, each a button named by its sentence («A» requiere «B»). */
export function arrows(page: Page): Locator {
  return page.locator('svg .edge-hit');
}

/** The popover a selected card opens: its name, type, «Editar», «Cambiar» and its ⋮ menu. */
export function nodePopover(page: Page): Locator {
  return page.getByRole('dialog', { name: 'Información y acciones' });
}

/** The read-only side panel: the course summary, a node or a relation, named after it. */
export function sidePanel(page: Page, name: string): Locator {
  return page.getByRole('complementary', { name, exact: true });
}

/**
 * Bounding box of an element once it stopped moving: the initial «Ajustar» and the layout settle
 * a few frames after the cards appear, and a drag aimed at a moving card misses it.
 */
export async function settledBox(
  locator: Locator,
): Promise<{ x: number; y: number; width: number; height: number }> {
  await expect(locator).toBeVisible();
  let previous = await locator.boundingBox();
  await expect
    .poll(
      async () => {
        const current = await locator.boundingBox();
        const same =
          !!previous &&
          !!current &&
          Math.abs(previous.x - current.x) < 0.5 &&
          Math.abs(previous.y - current.y) < 0.5 &&
          Math.abs(previous.width - current.width) < 0.5;
        previous = current;
        return same;
      },
      { intervals: [100, 100, 150, 250], timeout: 10_000 },
    )
    .toBe(true);
  const box = await locator.boundingBox();
  if (!box) throw new Error('element has no box');
  return box;
}

/** Centre of a box. */
export function centreOf(box: { x: number; y: number; width: number; height: number }): {
  x: number;
  y: number;
} {
  return { x: box.x + box.width / 2, y: box.y + box.height / 2 };
}

/**
 * Opens the learning map and waits until the map is drawn and laid out: every card of the seed
 * is on screen and the first one stopped moving.
 */
export async function openLearningMap(page: Page): Promise<void> {
  await page.goto(MAP_URL);
  await expect(page.getByRole('tab', { name: 'Mapa de aprendizaje' })).toHaveAttribute(
    'aria-selected',
    'true',
    { timeout: PAGE_LOAD_TIMEOUT },
  );
  await expect(page.locator('[data-node]')).toHaveCount(7, { timeout: 15_000 });
  await settledBox(card(page, 'n-1'));
}

/**
 * Drags a connection with real mouse events from the port of a selected card («Conectar desde o
 * hacia …», only drawn on the selected card) and releases it over another card. The card dropped
 * on ends up requiring the one the drag started from.
 */
export async function dragConnection(page: Page, fromId: string, toId: string): Promise<void> {
  await card(page, fromId).click();
  const port = card(page, fromId)
    .locator('xpath=..')
    .getByRole('button', { name: /^Conectar desde o hacia / });
  const from = centreOf(await settledBox(port));
  const to = centreOf(await settledBox(card(page, toId)));
  await page.mouse.move(from.x, from.y);
  await page.mouse.down();
  await page.mouse.move((from.x + to.x) / 2, (from.y + to.y) / 2, { steps: 8 });
  // The target is read again once the button is down: the map may have shifted on pointerdown.
  const target = centreOf(await settledBox(card(page, toId)));
  await page.mouse.move(target.x, target.y, { steps: 8 });
  await page.mouse.up();
}

// -------------------------------------------------------------------------------------------------
// Prerequisites screen helpers
// -------------------------------------------------------------------------------------------------

/** The left column, «Unidades y nodos disponibles». */
export function candidates(page: Page): Locator {
  return page.getByRole('region', { name: 'Unidades y nodos disponibles' });
}

/** The row of a candidate unit: its main button, whose name starts with the unit name. */
export function unitRow(page: Page, name: string): Locator {
  return candidates(page).getByRole('button', { name: new RegExp(`^${name}\\b`) });
}

/** A node inside an unfolded unit (`#contents-<unit id>`), by the start of its name. */
export function nodeRow(page: Page, unitId: string, name: string): Locator {
  return page
    .locator(`#contents-${unitId}`)
    .getByRole('button', { name: new RegExp(`^${name}\\b`) });
}

/** The right panel, «Configuración de acceso». */
export function accessPanel(page: Page): Locator {
  return page.getByRole('complementary', { name: 'Configuración de acceso' });
}
