/**
 * The summary panel of the rubric tab (`.plan-side`) while the editor fills the viewport: the tab
 * panel is the only scroller, the document must not scroll, the panel must fit inside the visible
 * part of that scroller, and a wheel up over the panel must scroll it right away.
 *
 * Browser flow with a simulated backend (auth mock plus `page.route`); it needs the dev server with
 * the grading plan on (`npm run dev:grading-plan`-style configuration).
 */
import { expect, test, type Page } from '@playwright/test';

import { loginAsTeacher } from './roadmap-teacher.fixtures';

const CHALLENGE_ID = 'challenge-plan-1';
const COHORT_ID = '550e8400-e29b-41d4-a716-446655440000';
const PLAN_ID = 'plan-v1';
const PRACTICAL = `/api/practical-challenge/challenges/${CHALLENGE_ID}`;

const aiItem = (n: number) => ({
  item_id: `ai-${n}`,
  source: 'NON_DETERMINISTIC',
  ref_type: 'LLM_CRITERION',
  ref_id: `ai-${n}`,
  weight: 5,
  priority: 30,
  minimum: null,
  configuration: { label: `criterio ${n}`, description: 'desc '.repeat(30), params: {} },
});
const SYSTEM_ITEM = {
  item_id: 'correctness',
  source: 'DETERMINISTIC',
  ref_type: 'DIMENSION',
  ref_id: 'CORRECTNESS',
  weight: 20,
  priority: 100,
  minimum: null,
  configuration: { label: 'CORRECTNESS', description: '', params: {} },
};
const CATALOG = {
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
        applicable_dimensions: ['correctness', 'complexity', 'style'],
        available_style_checks: ['NAMING', 'LONG_METHOD'],
        default_style_checks: ['NAMING'],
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

async function install(page: Page, rows: number) {
  const items = [SYSTEM_ITEM, ...Array.from({ length: rows }, (_, i) => aiItem(i + 1))];
  const version = {
    plan_version_id: PLAN_ID,
    version: 1,
    created_at: '2026-10-27T00:00:00Z',
    document: {
      schema_version: 1,
      language: 'JAVA',
      passing_threshold: 60,
      items,
      instruction_sections: [],
    },
  };
  const json = (body: unknown, status = 200) => ({
    status,
    contentType: 'application/json',
    body: JSON.stringify(body),
  });
  await page.route('**/api/**', async route => {
    const { pathname } = new URL(route.request().url());
    if (pathname.startsWith('/api/users')) return route.fallback();
    if (pathname === '/api/notifications/stream') return route.fulfill({ status: 204, body: '' });
    if (pathname.startsWith('/api/notifications') || pathname === '/api/backoffice/system-settings')
      return route.fulfill(json(pathname.endsWith('unread-count') ? { count: 0 } : []));
    if (pathname === '/api/practical-challenge/technology-catalog')
      return route.fulfill(json(CATALOG));
    if (pathname === PRACTICAL)
      return route.fulfill(
        json({
          id: CHALLENGE_ID,
          title: 'Desafío de prueba',
          statement: 'Resolver',
          difficulty: 'MEDIUM',
          type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
          language: 'JAVA',
          repository_url: 'local://e2e',
          version_commit_sha: 'a'.repeat(40),
          course_cohort_id: COHORT_ID,
        }),
      );
    if (pathname === `${PRACTICAL}/template/files`) return route.fulfill(json([]));
    if (pathname === `${PRACTICAL}/grading-plan`)
      return route.fulfill(json({ candidate: version, active: null, pending_prompt_item_ids: [] }));
    if (pathname === `/api/course/course-cohorts/${COHORT_ID}`)
      return route.fulfill(json({ id: COHORT_ID, status: 'ACTIVE', ai_enabled: true }));
    return route.fulfill(json({}, 404));
  });
}

const url = `/challenges/practical/edit/${CHALLENGE_ID}?origin=course&courseCohortId=${COHORT_ID}&usesAi=true&aiEvaluator=LLM`;

async function openRubric(page: Page, width: number, height: number): Promise<void> {
  await page.setViewportSize({ width, height });
  await loginAsTeacher(page);
  await install(page, 14);
  await page.goto(url, { waitUntil: 'domcontentloaded' });
  await page.getByRole('tab', { name: /Rúbrica/i }).click({ timeout: 90_000 });
  await page.locator('.plan-side').waitFor({ timeout: 60_000 });
}

const metrics = (page: Page) =>
  page.evaluate(() => {
    const side = document.querySelector('.plan-side')!;
    const scroller = document.querySelector('.rubric-panel')!;
    const box = side.getBoundingClientRect();
    return {
      docHeight: document.documentElement.scrollHeight,
      viewport: innerHeight,
      windowY: scrollY,
      sideTop: box.top,
      sideBottom: box.bottom,
      scrollerTop: scroller.getBoundingClientRect().top,
      scrollerBottom: scroller.getBoundingClientRect().bottom,
      sideScroll: side.scrollTop,
      sideOverflows: side.scrollHeight > side.clientHeight,
      pageOverflowX: document.documentElement.scrollWidth > innerWidth,
    };
  });

test.describe('the summary panel of the rubric tab', () => {
  test.setTimeout(180_000);
  test.use({ locale: 'es-AR' });

  test('stays inside its scroller and scrolls up at once from any state', async ({ page }) => {
    await openRubric(page, 1440, 900);
    const wheel = async (dy: number) => {
      const box = (await page.locator('.plan-side').boundingBox())!;
      await page.mouse.move(box.x + box.width / 2, box.y + 200);
      await page.mouse.wheel(0, dy);
      await page.waitForTimeout(300);
    };

    let m = await metrics(page);
    expect(m.sideOverflows).toBe(true);
    expect(m.docHeight).toBeLessThanOrEqual(m.viewport);
    expect(m.sideBottom).toBeLessThanOrEqual(m.scrollerBottom + 1);

    for (let i = 0; i < 12; i++) await wheel(400);
    m = await metrics(page);
    expect(m.windowY).toBe(0);
    expect(m.sideTop).toBeGreaterThanOrEqual(m.scrollerTop);
    expect(m.sideBottom).toBeLessThanOrEqual(m.scrollerBottom + 1);
    const atEnd = m.sideScroll;
    expect(atEnd).toBeGreaterThan(0);

    await wheel(-200);
    m = await metrics(page);
    expect(m.sideScroll).toBeLessThan(atEnd);
    expect(m.windowY).toBe(0);
  });

  test('has no horizontal scroll at 390 px and the panel is not sticky', async ({ page }) => {
    await openRubric(page, 390, 800);
    expect((await metrics(page)).pageOverflowX).toBe(false);
    await expect(page.locator('.plan-side')).toHaveCSS('position', 'static');
    await expect(page.locator('.plan-side')).toHaveCSS('max-height', 'none');
    // The template actions wrap into one full-width line each, inside the viewport.
    const actions = await page.locator('.plan-main .template-action').evaluateAll(nodes =>
      nodes.map(node => {
        const box = node.getBoundingClientRect();
        return { top: box.top, left: box.left, right: box.right };
      }),
    );
    expect(actions.length).toBe(2);
    expect(actions[1].top).toBeGreaterThan(actions[0].top);
    expect(actions[0].left).toBeGreaterThanOrEqual(0);
    expect(actions[0].right).toBeLessThanOrEqual(390);
  });
});
