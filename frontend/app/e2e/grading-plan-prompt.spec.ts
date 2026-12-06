/**
 * The prompt of the AI criteria in the grading plan: one document for the whole plan, opened in a
 * drawer from the summary (or from any AI row). "Editar" edits the private guidance of the rubric
 * (sections with a title and a content); the platform rules are read-only and the criteria locked.
 * The approval is explicit and confirmed inline inside the drawer.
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

import { POLICY_ORIGINAL } from '../src/app/features/challenges/practical-challenges/data-access/llm-grading-prompt.policy';

/** The rules the platform ships, as the backend sends them: the whole text, and its editable part. */
const PLATFORM_RULES = POLICY_ORIGINAL.editable;
const PLATFORM_TEXT = POLICY_ORIGINAL.base;

const AI_ITEM = {
  item_id: 'hola',
  source: 'NON_DETERMINISTIC',
  ref_type: 'LLM_CRITERION',
  ref_id: 'hola',
  weight: 40,
  priority: 30,
  minimum: null,
  configuration: { label: 'hola', description: 'hola mundo', params: {} },
};
const SYSTEM_ITEM = {
  item_id: 'correctness',
  source: 'DETERMINISTIC',
  ref_type: 'DIMENSION',
  ref_id: 'CORRECTNESS',
  weight: 60,
  priority: 100,
  minimum: null,
  configuration: { label: 'CORRECTNESS', description: '', params: {} },
};

/**
 * The technology catalog of the backend for Java: without it the language of the challenge is
 * unknown and the rubric tab stays locked.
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
        applicable_dimensions: ['correctness', 'complexity', 'style'],
        available_style_checks: [
          'NAMING',
          'LONG_METHOD',
          'DUPLICATE_LITERAL',
          'UNUSED_CODE',
          'EMPTY_OR_BROAD_CATCH',
          'SYSTEM_OUT_OUTSIDE_MAIN',
          'LARGE_CLASS',
        ],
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

interface WireSection {
  section_id: string;
  title: string;
  content: string;
}

interface WireItem {
  item_id: string;
  configuration: { label: string; description: string; params: Record<string, unknown> };
}

interface WireDocument {
  items?: WireItem[];
  prompt_instructions?: string | null;
  instruction_sections?: WireSection[];
}

interface FakeState {
  promptInstructions: string | null;
  instructionSections: WireSection[];
  /** The AI item as the backend stores it; a save replaces it. */
  aiItem: typeof AI_ITEM;
  approved: boolean;
  saves: unknown[];
  previews: unknown[];
  approvals: unknown[];
}

function documentOf(state: FakeState): Record<string, unknown> {
  return {
    schema_version: 1,
    language: 'JAVA',
    passing_threshold: 60,
    items: [SYSTEM_ITEM, state.aiItem],
    instruction_sections: state.instructionSections,
    ...(state.promptInstructions ? { prompt_instructions: state.promptInstructions } : {}),
  };
}

function planState(state: FakeState): Record<string, unknown> {
  const version = {
    plan_version_id: PLAN_ID,
    version: 1,
    created_at: '2026-10-27T00:00:00Z',
    document: documentOf(state),
  };
  return {
    candidate: version,
    active: state.approved ? version : null,
    pending_prompt_item_ids: state.approved ? [] : ['hola'],
  };
}

function promptOf(state: FakeState, approvalStatus: string): Record<string, unknown> {
  return {
    rubric_version_id: 'rubric-1',
    prompt_template_version: 'practical-grading-v1',
    preview_sha256: 'a'.repeat(64),
    system_instructions: state.promptInstructions
      ? `${state.promptInstructions}\n\n(sandbox, score and format rules)`
      : PLATFORM_TEXT,
    input_json: JSON.stringify({
      criteria: [{ criterion_id: 'hola', label: 'hola', description: 'hola mundo', weight: 100 }],
      private_instruction_sections: state.instructionSections,
      submission: { language: '{{attempt.language}}' },
    }),
    output_schema_json: JSON.stringify({ required: ['criteria', 'summary'] }),
    approval_status: approvalStatus,
    approved_by: approvalStatus === 'APPROVED' ? 'profesor' : null,
    approved_at: approvalStatus === 'APPROVED' ? '2026-10-27T00:00:00Z' : null,
  };
}

async function installBackend(page: Page, state: FakeState, seen: string[]): Promise<void> {
  const json = (body: unknown, status = 200) => ({
    status,
    contentType: 'application/json',
    body: JSON.stringify(body),
  });
  await page.route('**/api/**', async route => {
    const request = route.request();
    const { pathname } = new URL(request.url());
    const method = request.method();
    seen.push(`${method} ${pathname}`);
    if (pathname.startsWith('/api/users')) return route.fallback();
    if (pathname === '/api/notifications/stream') return route.fulfill({ status: 204, body: '' });
    if (
      pathname.startsWith('/api/notifications') ||
      pathname === '/api/backoffice/system-settings'
    ) {
      return route.fulfill(json(pathname.endsWith('unread-count') ? { count: 0 } : []));
    }
    if (pathname === '/api/practical-challenge/technology-catalog') {
      return route.fulfill(json(TECHNOLOGY_CATALOG));
    }
    if (pathname === PRACTICAL) {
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
    }
    if (pathname === `${PRACTICAL}/template/files`) return route.fulfill(json([]));
    if (pathname === `${PRACTICAL}/grading-plan`) {
      if (method === 'PUT') {
        const body = request.postDataJSON() as { document?: WireDocument };
        state.saves.push(body);
        state.promptInstructions = body.document?.prompt_instructions ?? null;
        state.instructionSections = body.document?.instruction_sections ?? [];
        const savedAi = body.document?.items?.find(item => item.item_id === 'hola');
        if (savedAi) state.aiItem = { ...state.aiItem, configuration: savedAi.configuration };
        state.approved = false;
      }
      return route.fulfill(json(planState(state)));
    }
    if (pathname === `${PRACTICAL}/grading-plan/prompt-previews`) {
      const body = request.postDataJSON() as { document?: WireDocument };
      state.previews.push(body);
      const custom = body.document?.prompt_instructions ?? null;
      return route.fulfill(
        json([
          {
            item_id: 'hola',
            editable_instructions: custom ?? PLATFORM_RULES,
            default_instructions: PLATFORM_RULES,
          },
        ]),
      );
    }
    if (pathname === `${PRACTICAL}/grading-plan/versions/${PLAN_ID}/prompts`) {
      return route.fulfill(
        json([
          {
            plan_version_id: PLAN_ID,
            item_id: 'hola',
            prompt: promptOf(state, state.approved ? 'APPROVED' : 'PENDING'),
          },
        ]),
      );
    }
    if (pathname === `${PRACTICAL}/grading-plan/versions/${PLAN_ID}/prompts/approval`) {
      state.approvals.push(request.postDataJSON() ?? {});
      state.approved = true;
      return route.fulfill(json(planState(state)));
    }
    if (pathname === `${PRACTICAL}/grading-plan/versions/${PLAN_ID}/items/hola/prompt/approval`) {
      state.approvals.push(request.postDataJSON());
      state.approved = true;
      return route.fulfill(
        json({ plan_version_id: PLAN_ID, item_id: 'hola', prompt: promptOf(state, 'APPROVED') }),
      );
    }
    if (pathname === `/api/course/course-cohorts/${COHORT_ID}`) {
      return route.fulfill(json({ id: COHORT_ID, status: 'ACTIVE', ai_enabled: true }));
    }
    return route.fulfill(json({}, 404));
  });
}

const editUrl = `/challenges/practical/edit/${CHALLENGE_ID}?origin=course&courseCohortId=${COHORT_ID}&usesAi=true&aiEvaluator=LLM`;

async function openPlan(page: Page, initial: Partial<FakeState> = {}): Promise<FakeState> {
  await loginAsTeacher(page);
  const state: FakeState = {
    promptInstructions: null,
    instructionSections: [],
    aiItem: AI_ITEM,
    approved: false,
    saves: [],
    previews: [],
    approvals: [],
    ...initial,
  };
  await installBackend(page, state, []);
  await page.goto(editUrl, { waitUntil: 'domcontentloaded' });
  await page.getByRole('tab', { name: /Rúbrica/i }).click({ timeout: 60_000 });
  await openPrompt(page);
  return state;
}

/** The prompt lives in a drawer: the summary opens it (so does every AI row). */
async function openPrompt(page: Page): Promise<void> {
  await page
    .locator('app-grading-plan-summary')
    .getByRole('button', { name: 'Revisar prompt' })
    .click({ timeout: 60_000 });
  await expect(page.locator('app-grading-plan-prompt')).toBeVisible({ timeout: 60_000 });
}

/** Closes the prompt drawer, so the page header can be used. */
async function closePrompt(page: Page): Promise<void> {
  await page.keyboard.press('Escape');
  await expect(page.locator('app-grading-plan-prompt')).toBeHidden();
}

const shot = (name: string): string => test.info().outputPath(name);

const panel = (page: Page) => page.locator('app-grading-plan-prompt');
const approve = (page: Page) => page.getByTestId('prompt-approve').locator('button');
const edit = (page: Page) => page.getByTestId('prompt-edit').locator('button');
const guidanceSections = (page: Page) => page.getByTestId('prompt-guidance-section');

const criterionFields = (page: Page) => page.getByTestId('prompt-criterion');

/** Opens the prompt for editing and rewrites the description of the AI criterion in place. */
async function editCriterion(page: Page, description: string): Promise<void> {
  await edit(page).click();
  await expect(page.getByTestId('prompt-criteria-editor')).toBeVisible();
  await criterionFields(page).first().locator('textarea').fill(description);
}

const NEW_DESCRIPTION = 'Los nombres dicen qué guardan, sin abreviaturas.';
const SECTION = { section_id: 'tone', title: 'Devolución', content: 'Explicá cada descuento.' };

/** The description of the AI criterion in a document sent to the backend. */
const descriptionIn = (document: WireDocument | undefined): string | undefined =>
  document?.items?.find(item => item.item_id === 'hola')?.configuration.description;

test.describe('the prompt of the AI criteria', () => {
  test.setTimeout(180_000);
  // The copy checked below is the Spanish one (tab "Rúbrica", "Falta aprobar"...).
  test.use({ locale: 'es-AR' });

  test('shows one document with the system part locked, and a saved prompt can be approved', async ({
    page,
  }) => {
    // A plan with private guidance: the document shows it only when it has a section.
    await openPlan(page, { instructionSections: [SECTION] });

    await expect(panel(page).locator('.frame')).toHaveCount(1);
    await expect(panel(page)).toContainText('Falta aprobar');
    // The criteria the AI reads are completed by the system: a locked block, never a field.
    await expect(panel(page).locator('.locked')).toContainText('Criterios que lee la IA');
    await expect(panel(page).locator('.locked')).toContainText('hola');
    await expect(panel(page).locator('.locked textarea')).toHaveCount(0);
    await expect(panel(page).locator('.frame textarea')).toHaveCount(0);
    // The private guidance is part of the document the teacher reads.
    await expect(page.getByTestId('prompt-guidance')).toContainText('Guía privada de la rúbrica');
    await expect(page.getByTestId('prompt-guidance')).toContainText(SECTION.content);
    await expect(approve(page)).toBeEnabled();
    await expect(page.getByTestId('prompt-approve-hint')).toHaveCount(0);

    await panel(page).scrollIntoViewIfNeeded();
    await panel(page).screenshot({ path: shot('prompt-saved.png') });
  });

  test('editing opens what is written in place and makes a draft that can be approved at once', async ({
    page,
  }) => {
    const state = await openPlan(page, { instructionSections: [SECTION] });

    await edit(page).click();
    // The platform rules stay read-only text, in the language of the screen: no field, no restore.
    const rules = panel(page).locator('.frame .rules');
    await expect(rules).toContainText('Evaluás soluciones de programación en repositorios');
    await expect(rules).not.toContainText('Devolvé solo el objeto JSON');
    await expect(panel(page).getByText('Restaurar texto de la plataforma')).toHaveCount(0);
    // What is already written opens as fields with its text; nothing can be added or removed.
    const criterion = criterionFields(page).first();
    await expect(criterion.locator('input')).toHaveValue('hola');
    await expect(criterion.locator('textarea')).toHaveValue('hola mundo');
    const section = guidanceSections(page).first();
    await expect(section.locator('input')).toHaveValue(SECTION.title);
    await expect(section.locator('textarea')).toHaveValue(SECTION.content);
    await expect(page.getByTestId('prompt-guidance-add')).toHaveCount(0);
    await expect(page.getByTestId('prompt-guidance-remove')).toHaveCount(0);

    await criterion.locator('textarea').fill(NEW_DESCRIPTION);

    await expect(panel(page)).toContainText('Borrador');
    await expect(approve(page)).toBeEnabled();
    await expect(page.getByTestId('prompt-approve-hint')).toHaveCount(0);
    await expect(panel(page)).not.toContainText('Reglas propias');
    await expect
      .poll(
        () =>
          descriptionIn(
            (state.previews.at(-1) as { document?: WireDocument } | undefined)?.document,
          ),
        { timeout: 15_000 },
      )
      .toBe(NEW_DESCRIPTION);
    const last = state.previews.at(-1) as { document: WireDocument };
    expect(last.document.prompt_instructions ?? null).toBeNull();
    expect(last.document.instruction_sections).toEqual([SECTION]);

    await panel(page).scrollIntoViewIfNeeded();
    await panel(page).screenshot({ path: shot('prompt-draft-editing.png') });
  });

  test('a section left with no title shows its error on the field', async ({ page }) => {
    await openPlan(page, { instructionSections: [SECTION] });
    await edit(page).click();

    await guidanceSections(page).first().locator('input').fill('');

    await expect(guidanceSections(page).first()).toContainText('Falta el título de la sección.');
  });

  test('save, then approve for good after confirming', async ({ page }) => {
    const state = await openPlan(page);
    await editCriterion(page, NEW_DESCRIPTION);
    // A draft can be approved at once (one request saves and approves); here it is saved first.
    await expect(approve(page)).toBeEnabled();

    await closePrompt(page);
    await page.getByRole('button', { name: 'Guardar cambios' }).first().click();
    await expect.poll(() => state.saves.length, { timeout: 15_000 }).toBe(1);
    const saved = state.saves[0] as { document: WireDocument };
    expect(descriptionIn(saved.document)).toBe(NEW_DESCRIPTION);
    expect(saved.document.prompt_instructions ?? null).toBeNull();

    // Saved: the prompt now offers the approval, and nothing was approved by the save itself.
    await openPrompt(page);
    await expect(panel(page)).toContainText('Falta aprobar');
    await expect(approve(page)).toBeEnabled();
    expect(state.approvals).toHaveLength(0);

    await approve(page).click();
    // The confirmation is inline, inside the drawer: no second overlay on top of it.
    await expect(page.getByRole('alertdialog')).toHaveCount(0);
    const confirm = page.getByTestId('prompt-approve-confirm');
    await expect(confirm).toContainText('definitivamente');
    expect(state.approvals).toHaveLength(0);
    await confirm.screenshot({ path: shot('prompt-confirm.png') });

    await page.getByTestId('prompt-approve-yes').locator('button').click();
    await expect.poll(() => state.approvals.length, { timeout: 15_000 }).toBe(1);
    await expect(panel(page)).toContainText('Aprobado');
    await expect(page.getByTestId('prompt-approve')).toHaveCount(0);

    await panel(page).scrollIntoViewIfNeeded();
    await panel(page).screenshot({ path: shot('prompt-approved.png') });
  });

  test('own rules a stored plan carries stay read-only and are sent unchanged', async ({
    page,
  }) => {
    const state = await openPlan(page, { promptInstructions: 'Reglas propias guardadas.' });

    await expect(panel(page)).toContainText('Reglas propias');
    await expect(panel(page).locator('.frame .rules')).toContainText('Reglas propias guardadas.');
    await editCriterion(page, NEW_DESCRIPTION);
    await expect(panel(page).getByText('Restaurar texto de la plataforma')).toHaveCount(0);

    await closePrompt(page);
    await page.getByRole('button', { name: 'Guardar cambios' }).first().click();
    await expect.poll(() => state.saves.length, { timeout: 15_000 }).toBe(1);
    const saved = state.saves[0] as { document: WireDocument };
    expect(saved.document.prompt_instructions).toBe('Reglas propias guardadas.');
    expect(descriptionIn(saved.document)).toBe(NEW_DESCRIPTION);
  });

  test('backing out of the confirmation approves nothing', async ({ page }) => {
    const state = await openPlan(page);

    await approve(page).click();
    await page.getByTestId('prompt-approve-cancel').locator('button').click();

    expect(state.approvals).toHaveLength(0);
    await expect(page.getByTestId('prompt-approve-confirm')).toHaveCount(0);
    await expect(approve(page)).toBeEnabled();
  });
});
