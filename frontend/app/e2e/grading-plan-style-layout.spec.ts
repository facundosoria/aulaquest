/**
 * The Style (Estilo) row of the rubric tab, expanded: every check card takes the full width of the
 * row (one per row), stays inside it, and its AVOID / PREFER code blocks show every line without a
 * horizontal scrollbar at common desktop widths.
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

const STYLE_CHECKS = [
  'NAMING',
  'LONG_METHOD',
  'DUPLICATE_LITERAL',
  'UNUSED_CODE',
  'EMPTY_OR_BROAD_CATCH',
  'SYSTEM_OUT_OUTSIDE_MAIN',
  'LARGE_CLASS',
];

const SYSTEM_ITEM = {
  item_id: 'correctness',
  source: 'DETERMINISTIC',
  ref_type: 'DIMENSION',
  ref_id: 'CORRECTNESS',
  weight: 80,
  priority: 100,
  minimum: null,
  configuration: { label: 'CORRECTNESS', description: '', params: {} },
};
const STYLE_ITEM = {
  item_id: 'style',
  source: 'DETERMINISTIC',
  ref_type: 'DIMENSION',
  ref_id: 'STYLE',
  weight: 20,
  priority: 60,
  minimum: null,
  configuration: { label: 'STYLE', description: '', params: { styleChecks: STYLE_CHECKS } },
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
        available_style_checks: STYLE_CHECKS,
        default_style_checks: ['NAMING', 'LONG_METHOD', 'DUPLICATE_LITERAL'],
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

async function install(page: Page) {
  const version = {
    plan_version_id: PLAN_ID,
    version: 1,
    created_at: '2026-10-27T00:00:00Z',
    document: {
      schema_version: 1,
      language: 'JAVA',
      passing_threshold: 60,
      items: [SYSTEM_ITEM, STYLE_ITEM],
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

async function openStyleRow(page: Page, width: number, height: number): Promise<void> {
  await page.setViewportSize({ width, height });
  await loginAsTeacher(page);
  await install(page);
  await page.goto(url, { waitUntil: 'domcontentloaded' });
  await page.getByRole('tab', { name: /Rúbrica/i }).click({ timeout: 90_000 });
  const row = page.locator('app-grading-plan-row', { hasText: 'Estilo' }).first();
  await row.waitFor({ timeout: 60_000 });
  await row.locator('.row-more button').click();
  await page.locator('app-rubric-style-criteria .criterion').first().waitFor({ timeout: 30_000 });
}

/** Geometry of the cards and of every scroll container inside the code blocks, read once. */
const snapshot = (page: Page) =>
  page.evaluate(() => {
    const panel = document.querySelector('app-rubric-style-criteria')!;
    const cards = [...panel.querySelectorAll('.criterion')].map(card => {
      const box = card.getBoundingClientRect();
      const list = card.closest('.criteria')!.getBoundingClientRect();
      const blocks = [...card.querySelectorAll('generic-code-block')].map(block => {
        const own = block.getBoundingClientRect();
        const scrollers = [block, ...block.querySelectorAll('*')].filter(
          el => el.scrollWidth > el.clientWidth + 1 && getComputedStyle(el).overflowX !== 'visible',
        );
        return {
          blockWidth: own.width,
          left: own.left,
          right: own.right,
          top: own.top,
          scrollOverflow: scrollers.length > 0,
        };
      });
      return {
        left: box.left,
        right: box.right,
        top: box.top,
        width: box.width,
        listRight: list.right,
        listWidth: list.width,
        blocks,
      };
    });
    return {
      viewport: innerWidth,
      cards,
      body: (() => {
        const b = panel.closest('.row-body')!.getBoundingClientRect();
        return { left: b.left, right: b.right };
      })(),
      pageOverflowX: document.documentElement.scrollWidth > document.documentElement.clientWidth,
    };
  });

/**
 * Geometry once the layout has settled. The code font swaps in late on a busy machine and changes
 * every snippet's width, so read until two consecutive snapshots match instead of sleeping.
 */
const measure = async (page: Page) => {
  await page.evaluate(() => document.fonts.ready.then(() => undefined));
  let previous = '';
  let settled: Awaited<ReturnType<typeof snapshot>> | undefined;
  await expect
    .poll(
      async () => {
        settled = await snapshot(page);
        const current = JSON.stringify(settled);
        const stable = current === previous;
        previous = current;
        return stable;
      },
      { message: 'the Style row layout settles', intervals: [100, 100, 250, 500] },
    )
    .toBe(true);
  return settled!;
};

test.describe('the Style row of the rubric tab', () => {
  test.setTimeout(180_000);
  test.use({ locale: 'es-AR' });

  for (const [width, height] of [
    [1100, 800],
    [1511, 900],
    [1440, 900],
    [1920, 1080],
  ]) {
    test(`stacks the check cards full width, fully visible, at ${width} px`, async ({ page }) => {
      await openStyleRow(page, width, height);
      const m = await measure(page);
      test.info().annotations.push({ type: 'metrics', description: JSON.stringify(m) });

      expect(m.cards.length).toBeGreaterThan(1);
      for (const [i, card] of m.cards.entries()) {
        // One card per row, as wide as the list, inside it.
        expect(Math.abs(card.width - card.listWidth)).toBeLessThanOrEqual(1);
        expect(card.right).toBeLessThanOrEqual(card.listRight + 1);
        if (i > 0) expect(card.top).toBeGreaterThan(m.cards[i - 1].top);
        // Side by side only while the card is wide enough for the longest snippet (60rem).
        const [first, second] = card.blocks;
        expect(first.top === second.top).toBe(card.width >= 960);
        for (const block of card.blocks) {
          expect(block.right).toBeLessThanOrEqual(card.right + 1);
          // The longest snippet needs about 450 px; a narrower block (the row of a 1100 px window is
          // only ~410 px wide) may scroll inside itself, as the kit does, but never past the card.
          if (block.blockWidth >= 460) expect(block.scrollOverflow).toBe(false);
        }
      }
      expect(m.pageOverflowX).toBe(false);
    });
  }

  test('keeps a very long unbreakable line inside its block, never past the row', async ({
    page,
  }) => {
    await openStyleRow(page, 1100, 800);
    await page
      .locator('app-rubric-style-criteria generic-code-block code')
      .first()
      .evaluate(code => (code.textContent = `int ${'x'.repeat(400)} = 1;`));
    const m = await measure(page);
    for (const card of m.cards) {
      expect(card.right).toBeLessThanOrEqual(card.listRight + 1);
      for (const block of card.blocks) expect(block.right).toBeLessThanOrEqual(card.right + 1);
    }
    // The block scrolls on its own: the last-resort fallback.
    expect(m.cards[0].blocks[0].scrollOverflow).toBe(true);
    expect(m.pageOverflowX).toBe(false);
  });
});
