/**
 * Editing a practical challenge from its roadmap node: the data of the challenge first, then its
 * content, and the way back to the node.
 *
 * Browser flow with a simulated backend boundary: `/api/users/**` goes to the repository's auth
 * mock (login as PROFESSOR) and every other `/api/**` request is answered with `page.route`
 * fixtures, so no Motor, practical-challenge or Courses service is called. The roadmap dialog that
 * opens this screen is covered by its unit spec; this spec starts from the URL it navigates to.
 */
import { expect, test, type Page } from '@playwright/test';

import { loginAsTeacher } from './roadmap-teacher.fixtures';

const CHALLENGE_ID = 'challenge-e2e-1';
const COHORT_ID = '550e8400-e29b-41d4-a716-446655440000';
const RETURN_URL = '/dashboard';

const ENGINE = `/api/engine-challenge/challenges`;

const SETTINGS = {
  late_policy: 'ACCEPT',
  late_penalty_percent: null,
  time_limit_minutes: null,
  on_time_limit: null,
  cooldown_minutes: 0,
  grading_mode: 'AUTOMATIC',
  max_score: 100,
  threshold_inclusive: false,
  score_rounding: 'HALF_UP',
  counted_attempt: 'BEST',
  retry_penalty_percent: 0,
  coins: null,
  xp: null,
  xp_semantics: 'FLAT',
  quality_variation_enabled: true,
  ai_adjustment_enabled: true,
  items_allowed: true,
  // Items need at least one allowed effect: the form refuses to save `items_allowed` with none.
  allowed_item_effects: ['SHIELD', 'BOOST_XP', 'BOOST_COINS'],
  max_items_per_attempt: null,
  llm_allowed: false,
  results_visibility: 'ON_CORRECTION',
};

const CATALOG = {
  id: CHALLENGE_ID,
  author_id: 'author-1',
  type: 'PRACTICAL',
  status: 'DRAFT',
  incomplete: false,
  current_version: 1,
  title: 'Desafío de prueba',
  description: 'Resolver ejercicios básicos',
  difficulty: 'MEDIUM',
  mandatory: true,
  retries: 2,
  approval_threshold: 70,
  created_at: '2026-09-27T00:00:00Z',
  settings: SETTINGS,
};

const VERSION = {
  id: 'version-1',
  version_number: 1,
  title: CATALOG.title,
  description: CATALOG.description,
  difficulty: 'MEDIUM',
  mandatory: true,
  retries: 2,
  approval_threshold: 70,
  changed_fields: [],
  created_by: 'author-1',
  created_at: '2026-09-27T00:00:00Z',
  settings: SETTINGS,
};

const PRACTICAL = {
  id: CHALLENGE_ID,
  title: CATALOG.title,
  statement: 'Resolver ejercicios básicos',
  difficulty: 'MEDIUM',
  type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
  language: 'JAVA',
  repository_url: 'local://e2e',
  version_commit_sha: 'a'.repeat(40),
  course_cohort_id: COHORT_ID,
};

/**
 * Practical's technology catalog (`GET /technology-catalog`), only Java with the challenge's
 * modality: the form resolves the challenge's language against it before it saves.
 */
const TECHNOLOGY_CATALOG = {
  catalog_version: 1,
  technologies: [
    {
      id: 'java',
      version: '1',
      technology: 'java',
      framework: null,
      runtime: 'jvm',
      supported_roles: ['PROFESSOR', 'STUDENT'],
      execution_roles: ['BACKEND'],
      capabilities: ['ALGORITHMS_WITH_AUTOMATIC_TESTS'],
      available: true,
      availability_reason: null,
      language: 'JAVA',
      display_name: 'Java',
      extensions: ['java'],
      default_file: 'Main.java',
      available_frontend_kinds: ['none'],
      evaluation: {
        applicable_dimensions: [],
        available_style_checks: [],
        default_style_checks: [],
      },
      challenge_types: [
        {
          challenge_type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
          frontend_kind: 'none',
          persistence_kind: 'none',
          available: true,
          availability_reason: null,
        },
      ],
    },
  ],
};

/** What the screens under test read; anything else under `/api/` (except the auth mock) is a 404. */
async function installBackend(page: Page, courseAi: boolean): Promise<{ updates: unknown[] }> {
  const updates: unknown[] = [];
  const json = (body: unknown, status = 200) => ({
    status,
    contentType: 'application/json',
    body: JSON.stringify(body),
  });
  await page.route('**/api/**', async route => {
    const request = route.request();
    const { pathname } = new URL(request.url());
    const method = request.method();
    if (pathname.startsWith('/api/users')) return route.fallback();
    if (pathname === '/api/notifications/stream') return route.fulfill({ status: 204, body: '' });
    if (
      pathname.startsWith('/api/notifications') ||
      pathname === '/api/backoffice/system-settings'
    ) {
      return route.fulfill(json(pathname.endsWith('unread-count') ? { count: 0 } : []));
    }
    if (pathname === `${ENGINE}/authoring-parameters`) {
      return route.fulfill(
        json({
          max_retries: 4,
          xp_by_difficulty: { easy: 100, medium: 250, hard: 500 },
          xp_by_complexity: { low: 10, medium: 20, high: 30 },
          quality_variation_percent: 15,
          ai_adjustment_percent: 20,
          versions: { 'PAR-13': 3 },
        }),
      );
    }
    if (pathname === `${ENGINE}/${CHALLENGE_ID}`) {
      if (method === 'PUT') {
        updates.push(request.postDataJSON());
        return route.fulfill(json(CATALOG));
      }
      return route.fulfill(json(CATALOG));
    }
    if (pathname === `${ENGINE}/${CHALLENGE_ID}/versiones`) return route.fulfill(json([VERSION]));
    if (pathname === `${ENGINE}/${CHALLENGE_ID}/opening`)
      return route.fulfill(json({ opens_at: null }));
    if (pathname === `/api/practical-challenge/challenges/${CHALLENGE_ID}`) {
      return route.fulfill(json(PRACTICAL));
    }
    if (pathname === `/api/practical-challenge/challenges/${CHALLENGE_ID}/template/files`) {
      return route.fulfill(json([]));
    }
    if (pathname === '/api/practical-challenge/languages') return route.fulfill(json([]));
    if (pathname === '/api/practical-challenge/technology-catalog') {
      return route.fulfill(json(TECHNOLOGY_CATALOG));
    }
    if (pathname === `/api/course/course-cohorts/${COHORT_ID}`) {
      return route.fulfill(json({ id: COHORT_ID, status: 'ACTIVE', ai_enabled: courseAi }));
    }
    return route.fulfill(json({}, 404));
  });
  return { updates };
}

function editUrl(extra: Record<string, string> = {}): string {
  const query = new URLSearchParams({
    origin: 'course',
    courseCohortId: COHORT_ID,
    nodeUnitId: 'unit-1',
    returnUrl: RETURN_URL,
    ...extra,
  });
  return `/challenges/${CHALLENGE_ID}/edit?${query.toString()}`;
}

test.describe('editing a challenge from its roadmap node', () => {
  test.setTimeout(150_000);

  test.beforeEach(async ({ page }) => {
    await loginAsTeacher(page);
  });

  test('saves the data and goes back to the node', async ({ page }) => {
    const { updates } = await installBackend(page, true);
    await page.goto(editUrl({ usesAi: 'true' }), { waitUntil: 'domcontentloaded' });

    const back = page.getByTestId('save-and-return');
    await expect(back).toBeVisible({ timeout: 60_000 });
    await expect(page.getByTestId('submit-challenge')).toContainText(/continuar al contenido/i);

    await back.click();
    await expect.poll(() => updates.length, { timeout: 30_000 }).toBe(1);
    await page.waitForURL(url => url.pathname === RETURN_URL, { timeout: 30_000 });
  });

  test('saves the data and continues to the content with the same course context', async ({
    page,
  }) => {
    const { updates } = await installBackend(page, true);
    await page.goto(editUrl({ usesAi: 'true' }), { waitUntil: 'domcontentloaded' });

    await expect(page.getByTestId('submit-challenge')).toBeVisible({ timeout: 60_000 });
    await page.getByTestId('submit-challenge').click();

    await expect.poll(() => updates.length, { timeout: 30_000 }).toBe(1);
    await page.waitForURL(url => url.pathname === `/challenges/practical/edit/${CHALLENGE_ID}`, {
      timeout: 30_000,
    });
    const params = new URL(page.url()).searchParams;
    expect(params.get('nodeUnitId')).toBe('unit-1');
    expect(params.get('returnUrl')).toBe(RETURN_URL);
    expect(params.get('courseCohortId')).toBe(COHORT_ID);
    expect(params.get('usesAi')).toBe('true');
    // The Evaluator was left unchecked: the content editor offers no AI criteria.
    expect(params.get('aiEvaluator')).toBe('INTERNAL');

    // The content editor stays on screen (it is not sent to another page) and has its way out.
    const exit = page.getByTestId('exit-without-saving');
    await expect(exit).toBeVisible({ timeout: 60_000 });
    await page.waitForTimeout(2_000);
    expect(new URL(page.url()).pathname).toBe(`/challenges/practical/edit/${CHALLENGE_ID}`);

    // Leaving it goes back to the node and hands the challenge back.
    await exit.click();
    await page.waitForURL(url => url.pathname === RETURN_URL, { timeout: 30_000 });
    const state = await page.evaluate(() => (history.state ?? {}) as Record<string, unknown>);
    expect(state['createdChallengeForNode']).toEqual({
      nodeUnitId: 'unit-1',
      challengeId: CHALLENGE_ID,
    });
  });

  test('offers no AI options when the node does not use AI', async ({ page }) => {
    await installBackend(page, true);
    await page.goto(editUrl({ usesAi: 'false' }), { waitUntil: 'domcontentloaded' });

    await expect(page.getByTestId('submit-challenge')).toBeVisible({ timeout: 60_000 });
    await expect(page.locator('generic-filter-chips.ai-uses')).toHaveCount(0);
  });

  test('lets a challenge saved without AI turn on the Tutor and the Evaluator', async ({
    page,
  }) => {
    await installBackend(page, true);
    await page.goto(editUrl({ usesAi: 'true' }), { waitUntil: 'domcontentloaded' });

    const chips = page.locator('generic-filter-chips.ai-uses button');
    await expect(chips).toHaveCount(2, { timeout: 60_000 });
    await expect(chips.first()).toBeEnabled();
    await expect(chips.last()).toBeEnabled();
    await expect(page.getByText('El uso de IA no se puede cambiar al editar.')).toHaveCount(0);

    await chips.last().click();
    await expect(chips.last()).toHaveAttribute('aria-pressed', 'true');
  });

  test('keeps the plain save, which opens the challenge, when it does not come from a node', async ({
    page,
  }) => {
    const { updates } = await installBackend(page, true);
    await page.goto(`/challenges/${CHALLENGE_ID}/edit`, { waitUntil: 'domcontentloaded' });

    await expect(page.getByTestId('submit-challenge')).toBeVisible({ timeout: 60_000 });
    await expect(page.getByTestId('save-and-return')).toHaveCount(0);

    await page.getByTestId('submit-challenge').click();
    await expect.poll(() => updates.length, { timeout: 30_000 }).toBe(1);
    // With no node nor course to go back to, the saved challenge opens.
    await page.waitForURL(url => url.pathname === `/challenges/${CHALLENGE_ID}`, {
      timeout: 30_000,
    });
  });
});
