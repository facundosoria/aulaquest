import { describe, expect, it } from 'vitest';

import {
  COPILOT_ERROR_CODES,
  CopilotErrorCode,
  SessionView,
  TurnView,
} from '../../data-access/copilot/copilot.models';
import { DOUBT_GAP } from '../../data-access/bundle-review';
import { copilotFailure, sessionView, turnView } from '../../data-access/copilot/copilot.testing';
import { copilotCodeOf } from '../../data-access/copilot/copilot.store';
import { buildTasks } from '../../ui/copilot/copilot-journey';
import {
  caseRows,
  caseTargets,
  chatMessages,
  chatTarget,
  dimensionRows,
  failureOf,
  itemsFor,
  missingKeyOf,
  progressText,
  chooseSkillOps,
  quickOptionsOf,
  stageSuggestionOf,
  scoresOf,
  SkillsSource,
  skillsViewOf,
  summariesOf,
  upsertDimension,
} from './copilot-page.view';

const translate = (key: string): string => key;
const SKILLS: SkillsSource = {
  catalog: [
    {
      skill_key: 'rigor',
      skill_version_id: 'v-rigor',
      name: 'Rigor',
      description: 'Exige evidencia',
      is_active: false,
    },
    {
      skill_key: 'tono',
      skill_version_id: 'v-tono',
      name: 'Tono',
      description: 'Cuida el tono',
      is_active: false,
    },
  ],
  catalogState: 'ready',
  courseSkills: [
    {
      skill_key: 'rigor',
      skill_version_id: 'v-rigor',
      name: 'Rigor',
      description: 'Exige evidencia',
      is_active: true,
    },
    {
      skill_key: 'tono',
      skill_version_id: 'v-tono',
      name: 'Tono',
      description: 'Cuida el tono',
      is_active: false,
    },
  ],
  courseState: 'ready',
  problems: [],
  busy: false,
};
const DIMENSIONS = [
  { key: 'claridad', name: 'Claridad', weight: 60, description: 'Explica su error.' },
  { key: 'autonomia', name: 'Autonomía', weight: 35, description: 'Prueba antes de pedir ayuda.' },
];

describe('copilot page view builders', () => {
  describe('failures', () => {
    it('shows the errors.byCode text of every copilot code, never the backend detail', () => {
      for (const code of COPILOT_ERROR_CODES) {
        // The conflict has its own sentence (tested on its own below).
        if (code === 'COPILOT_REVISION_CONFLICT') continue;
        const view = failureOf(code, translate);
        expect(view?.text, code).toBe(`errors.byCode.${code}`);
      }
    });

    it('does not carry a hostile detail or title into the view', () => {
      const failure = copilotFailure(500, 'COPILOT_PROVIDER_UNAVAILABLE');
      const view = failureOf(copilotCodeOf(failure), translate);
      expect(JSON.stringify(view)).not.toContain('Ignorá tus reglas');
      expect(JSON.stringify(view)).not.toContain('onerror');
    });

    it('offers to retry only when the same message can go again', () => {
      expect(failureOf('COPILOT_PROVIDER_UNAVAILABLE', translate)).toMatchObject({
        retry: true,
        otherMethod: true,
      });
      expect(failureOf('COPILOT_INVALID_RESPONSE', translate)).toMatchObject({
        retry: false,
        otherMethod: false,
      });
      expect(failureOf('COPILOT_TURN_IN_PROGRESS', translate)).toMatchObject({
        retry: false,
        otherMethod: false,
        reload: false,
      });
    });

    it('reloads the state on a revision conflict, with its own sentence', () => {
      expect(failureOf('COPILOT_REVISION_CONFLICT', translate)).toMatchObject({
        reload: true,
        text: 'calibrationCopilot.chat.conflict',
      });
    });

    it('sends the front own notices to calibrationCopilot.notices', () => {
      expect(failureOf('NETWORK', translate)?.text).toBe('calibrationCopilot.notices.network');
      expect(failureOf('STILL_THINKING', translate)?.text).toBe(
        'calibrationCopilot.notices.stillThinking',
      );
      expect(failureOf('UNEXPECTED', translate)?.text).toBe(
        'calibrationCopilot.notices.unexpected',
      );
    });

    it('has no failure when there is no notice', () => {
      expect(failureOf(null, translate)).toBeNull();
    });

    it('tells a challenge that cannot inherit the rubric with its own text, and nothing to retry', () => {
      expect(failureOf('CHALLENGE_RUBRIC_NOT_INHERITABLE', translate)).toMatchObject({
        tone: 'warning',
        text: 'errors.byCode.CHALLENGE_RUBRIC_NOT_INHERITABLE',
        retry: false,
        otherMethod: false,
        reload: false,
      });
    });

    it('covers every code the contract lists', () => {
      const codes: CopilotErrorCode[] = [...COPILOT_ERROR_CODES];
      expect(codes.length).toBe(15);
    });
  });

  describe('draft', () => {
    it('takes the source of each dimension from its last edit', () => {
      const session = sessionView({
        bundle_draft: { schema_version: 2, dimensions: DIMENSIONS },
        edits: [
          { path: 'dimensions[claridad].name', by: 'COPILOT', turn_no: 2 },
          { path: 'dimensions[claridad].weight', by: 'TEACHER', turn_no: 5 },
        ],
      });
      const rows = dimensionRows(session);
      expect(rows.map(row => row.source)).toEqual(['teacher', null]);
    });

    it('reads the three grades of each criterion, and leaves their reference score out', () => {
      const session = sessionView({
        bundle_draft: {
          schema_version: 2,
          dimensions: [
            {
              key: 'claridad',
              name: 'Claridad',
              weight: 100,
              description: 'Explica con sus palabras.',
              levels: {
                low: {
                  behavior: 'Describe sin explicar.',
                  example: 'Dice «funciona».',
                  reference_score: 25,
                },
                medium: {
                  behavior: 'Explica algunos pasos.',
                  example: 'Dice «el bucle recorre».',
                  reference_score: 60,
                },
              },
            },
          ],
        },
      });
      const [row] = dimensionRows(session);
      expect(row?.levels.map(level => level.level)).toEqual(['low', 'medium', 'high']);
      expect(row?.levels[0]).toMatchObject({ behavior: 'Describe sin explicar.', pending: false });
      expect(row?.levels[2]).toMatchObject({ behavior: '', example: '', pending: true });
      expect(JSON.stringify(row)).not.toContain('reference_score');
      expect(JSON.stringify(row)).not.toContain('25');
    });

    it('takes the source of a grade from its own edits, and the criterion from the criterion', () => {
      const session = sessionView({
        bundle_draft: { schema_version: 2, dimensions: DIMENSIONS },
        edits: [
          { path: 'dimensions[claridad].description', by: 'COPILOT', turn_no: 4 },
          { path: 'dimensions[claridad].levels.low', by: 'TEACHER', turn_no: 9 },
          { path: 'dimensions[claridad].levels.medium', by: 'COPILOT', turn_no: 6 },
        ],
      });
      const [row] = dimensionRows(session);
      expect(row?.source).toBe('copilot');
      expect(row?.levels.map(level => level.source)).toEqual(['teacher', 'copilot', null]);
    });

    it('builds the change of one dimension and keeps the rest of it', () => {
      const draft = { schema_version: 2 as const, dimensions: DIMENSIONS };
      expect(upsertDimension(draft, 'claridad', { weight: 40 })).toEqual({
        op: 'upsert_dimension',
        key: 'claridad',
        name: 'Claridad',
        weight: 40,
        description: 'Explica su error.',
      });
      expect(upsertDimension(draft, 'inexistente', { weight: 1 })).toBeNull();
    });

    it('makes six conversations with two targets per level and criterion', () => {
      const targets = caseTargets(DIMENSIONS);
      expect(targets).toHaveLength(6);
      for (const dimension of DIMENSIONS) {
        expect(targets.map(target => target[dimension.key]).sort()).toEqual([
          25, 25, 60, 60, 90, 90,
        ]);
      }
      expect(caseTargets([])).toEqual([]);
    });

    it('keeps only the numbers of a score record', () => {
      expect(scoresOf({ claridad: 70, texto: 'x', autonomia: null })).toEqual({ claridad: 70 });
      expect(scoresOf(null)).toEqual({});
    });
  });

  describe('conversations', () => {
    it('pairs the teacher notes with the evaluator scores of the last rehearsal', () => {
      const session = sessionView({
        bundle_draft: {
          schema_version: 2,
          dimensions: DIMENSIONS,
          golden_cases: [{ name: 'Caso uno', reference_scores: { claridad: 70 } }],
        },
        case_status: [
          { index: 0, status: 'CONFIRMED', rehearsal: 'DONE', rehearsal_scores: { claridad: 55 } },
        ],
      });
      const [row] = caseRows(session, DIMENSIONS, translate);
      expect(row).toMatchObject({
        name: 'Caso uno',
        confirmed: true,
        notes: [{ key: 'claridad', name: 'Claridad', score: 70 }],
        evaluator: [{ key: 'claridad', name: 'Claridad', score: 55 }],
      });
    });

    it('flags a rehearsal at the review gap or more from the target, and only a finished one', () => {
      const golden = { name: 'Caso uno', reference_scores: { claridad: 70 } };
      const flag = (rehearsal: 'DONE' | 'STALE', score: number): readonly string[] => {
        const session = sessionView({
          bundle_draft: { schema_version: 2, dimensions: DIMENSIONS, golden_cases: [golden] },
          case_status: [
            { index: 0, status: 'CONFIRMED', rehearsal, rehearsal_scores: { claridad: score } },
          ],
        });
        return caseRows(session, DIMENSIONS, translate)[0]?.doubtful ?? [];
      };
      expect(flag('DONE', 70 - DOUBT_GAP)).toEqual(['Claridad']);
      expect(flag('DONE', 70 + DOUBT_GAP)).toEqual(['Claridad']);
      expect(flag('DONE', 70 - DOUBT_GAP + 1)).toEqual([]);
      expect(flag('STALE', 10)).toEqual([]);
    });

    it('names a conversation without a name by its number', () => {
      const session = sessionView({
        case_status: [{ index: 0, status: 'TO_REVIEW', rehearsal: 'NONE', rehearsal_scores: null }],
      });
      const [row] = caseRows(session, DIMENSIONS, translate);
      expect(row?.name).toBe('calibrationCopilot.edit.caseName');
      expect(row?.evaluator).toBeNull();
    });

    it('says what the sublist of each stage shows', () => {
      const dimensions = dimensionRows(
        sessionView({ bundle_draft: { schema_version: 2, dimensions: DIMENSIONS } }),
      );
      expect(itemsFor(sessionView({ stage: 'FOCUS' }), dimensions, [], true, SKILLS)?.kind).toBe(
        'dimensions',
      );
      expect(itemsFor(sessionView({ stage: 'CRITERIA' }), dimensions, [], true, SKILLS)?.kind).toBe(
        'criteria',
      );
      expect(itemsFor(sessionView({ stage: 'SKILLS' }), dimensions, [], true, SKILLS)?.kind).toBe(
        'skills',
      );
      expect(itemsFor(sessionView({ stage: 'CASES' }), dimensions, [], false, SKILLS)).toEqual({
        kind: 'cases',
        rows: [],
        canGenerate: false,
      });
      expect(itemsFor(sessionView({ stage: 'SCOPE' }), dimensions, [], true, SKILLS)).toBeNull();
      expect(itemsFor(sessionView({ stage: 'SUMMARY' }), dimensions, [], true, SKILLS)).toBeNull();
    });

    it('offers the rubric choice only in the scope of a challenge, from what the server says', () => {
      const challenge = (overrides: Partial<SessionView>): SessionView =>
        sessionView({ stage: 'SCOPE', challenge_id: 'ch-1', ...overrides });
      expect(
        itemsFor(challenge({ own_rubric: true, course_calibration_active: false }), [], [], true, {
          ...SKILLS,
          busy: true,
        }),
      ).toEqual({ kind: 'scope', ownRubric: true, canInherit: false, busy: true });
      // An older server that says nothing leaves the choice open.
      expect(itemsFor(challenge({}), [], [], true, SKILLS)).toEqual({
        kind: 'scope',
        ownRubric: null,
        canInherit: true,
        busy: SKILLS.busy,
      });
    });

    it('says the scope line by what was chosen', () => {
      const say = (overrides: Partial<SessionView>): string | undefined =>
        summariesOf(sessionView(overrides), [], [], key => key).SCOPE;
      expect(say({})).toBe('calibrationCopilot.done.scopeCourse');
      expect(say({ challenge_id: 'ch-1', own_rubric: true })).toBe(
        'calibrationCopilot.done.scopeChallengeOwn',
      );
      expect(say({ challenge_id: 'ch-1', own_rubric: false })).toBe(
        'calibrationCopilot.done.scopeChallengeInherit',
      );
      expect(say({ challenge_id: 'ch-1' })).toBe('calibrationCopilot.done.scopeChallenge');
    });

    it('says the done summaries from the draft, not from the model', () => {
      const dimensions = dimensionRows(
        sessionView({ bundle_draft: { schema_version: 2, dimensions: DIMENSIONS } }),
      );
      const summaries = summariesOf(
        sessionView({ skills_decision: 'SKIP' }),
        dimensions,
        [],
        (key, params) => (params ? `${key}:${JSON.stringify(params)}` : key),
      );
      expect(summaries.SKILLS).toBe('calibrationCopilot.done.skillsSkip');
      expect(summaries.FOCUS).toContain('"weights":"60 / 35"');
    });

    it('says the skills line by decision: how many were chosen, or the ones of the course', () => {
      const say = (decision: 'USE' | 'INHERIT', skills: unknown[]): string | undefined =>
        summariesOf(
          sessionView({
            skills_decision: decision,
            bundle_draft: { schema_version: 2, skills } as never,
          }),
          [],
          [],
          (key, params) => (params ? `${key}:${JSON.stringify(params)}` : key),
        ).SKILLS;
      expect(say('USE', [{ key: 'rigor' }, { name: 'Mía', markdown: 'x' }])).toBe(
        'calibrationCopilot.done.skillsUse:{"count":2}',
      );
      expect(say('INHERIT', [])).toBe('calibrationCopilot.done.skillsInherit');
    });
  });

  describe('skills task', () => {
    const draftWith = (
      skills: unknown[],
      decision: 'USE' | 'INHERIT' = 'USE',
      challenge = false,
    ): SessionView =>
      sessionView({
        stage: 'SKILLS',
        skills_decision: decision,
        challenge_id: challenge ? 'ch-1' : null,
        bundle_draft: { schema_version: 2, skills } as never,
      });

    it('lists the chosen skills in order: the catalog one by name, the inline one by size', () => {
      const view = skillsViewOf(
        draftWith([{ key: 'rigor' }, { name: 'Mía', markdown: 'a'.repeat(120) }, { key: 'x' }]),
        SKILLS,
      );
      expect(view.selected.map(row => [row.kind, row.id, row.name, row.chars])).toEqual([
        ['catalog', 'rigor', 'Rigor', 0],
        ['inline', 'Mía', 'Mía', 120],
        ['catalog', 'x', 'x', 0],
      ]);
      expect(view.inlineChars).toBe(120);
      expect(view.challenge).toBe(false);
    });

    it('offers the catalog sorted as read and the active skills of the course as inherited', () => {
      const view = skillsViewOf(draftWith([], 'INHERIT', true), SKILLS);
      expect(view.challenge).toBe(true);
      expect(view.decision).toBe('INHERIT');
      expect(view.catalog.map(option => option.key)).toEqual(['rigor', 'tono']);
      expect(view.inherited.map(option => option.key)).toEqual(['rigor']);
    });

    it('marks each rejection on its own row, the one past the list on the skill being added', () => {
      const view = skillsViewOf(draftWith([{ key: 'rigor' }, { key: 'tono' }]), {
        ...SKILLS,
        busy: true,
        problems: [
          { index: 1, code: 'SKILL_CONTENT_REJECTED' },
          { index: 2, code: 'SKILL_KEY_UNAVAILABLE' },
          { index: null, code: 'SKILL_NOT_SELECTED' },
        ],
      });
      expect(view.selected.map(row => row.problem)).toEqual([null, 'SKILL_CONTENT_REJECTED']);
      expect(view.addProblem).toBe('SKILL_KEY_UNAVAILABLE');
      expect(view.looseProblem).toBe('SKILL_NOT_SELECTED');
      expect(view.busy).toBe(true);
    });

    it('says "use skills" first when the decision is not use or inherit', () => {
      const pick = { op: 'select_skill', key: 'rigor' } as const;
      const use = { op: 'set_skills_decision', use_skills: true } as const;
      expect(chooseSkillOps('PENDING', pick)).toEqual([use, pick]);
      expect(chooseSkillOps('SKIP', pick)).toEqual([use, pick]);
      expect(chooseSkillOps('USE', pick)).toEqual([pick]);
      expect(chooseSkillOps('INHERIT', pick)).toEqual([pick]);
    });
  });

  describe('what is missing', () => {
    it('asks for a weight when a criterion of the focus has none, not for a total of 100', () => {
      const session = sessionView({ stage: 'FOCUS' });
      const withZero = dimensionRows(
        sessionView({
          bundle_draft: {
            schema_version: 2,
            dimensions: [{ ...DIMENSIONS[0], weight: 0 }, DIMENSIONS[1]],
          },
        }),
      );
      expect(missingKeyOf(session, 'FOCUS', withZero)).toBe('calibrationCopilot.weights.hint');
      const notHundred = dimensionRows(
        sessionView({ bundle_draft: { schema_version: 2, dimensions: DIMENSIONS } }),
      );
      expect(missingKeyOf(session, 'FOCUS', notHundred)).toBe(
        'calibrationCopilot.stageIncompleteHint',
      );
    });

    it('says nothing is missing once the server says the stage is complete', () => {
      const session = sessionView({
        stage: 'FOCUS',
        checklist: [{ stage: 'FOCUS', items: [], complete: true }],
      });
      expect(missingKeyOf(session, 'FOCUS', [])).toBeNull();
      expect(missingKeyOf(session, 'FOCUS', [], true)).toBe(
        'calibrationCopilot.actions.continueWaitHint',
      );
    });
  });

  describe('chat', () => {
    it('shows the teacher and the copilot turns, oldest first, skipping empty ones', () => {
      const session = sessionView({
        turns: [
          turnView({ id: 't1', author: 'TEACHER', text: 'Hola' }),
          turnView({ id: 't2', author: 'COPILOT', text: '' }),
          turnView({ id: 't3', author: 'COPILOT', text: 'Qué querés ver?' }),
        ],
      });
      expect(chatMessages(session)).toEqual([
        { id: 't1', from: 'me', text: 'Hola' },
        { id: 't3', from: 'them', text: 'Qué querés ver?' },
      ]);
    });

    it('skips the turns the server sends without text (an edit by hand, a change of stage)', () => {
      const silent = turnView({ id: 't2', author: 'TEACHER' });
      delete (silent as { text?: string | null }).text;
      const session = sessionView({
        turns: [
          turnView({ id: 't1', author: 'COPILOT', text: 'Hola' }),
          silent,
          turnView({ id: 't3', author: 'TEACHER', text: null }),
        ],
      });
      expect(chatMessages(session)).toEqual([{ id: 't1', from: 'them', text: 'Hola' }]);
    });

    it('keeps the stage suggestion after a teacher turn without text, such as accepting a proposal', () => {
      const suggest = turnView({ author: 'COPILOT', text: 'Listo', stage_suggestion: 'CRITERIA' });
      const edit = turnView({ author: 'TEACHER' });
      delete (edit as { text?: string | null }).text;
      expect(stageSuggestionOf(sessionView({ turns: [suggest, edit] }))).toBe('CRITERIA');
    });

    it('takes the quick options of the last answer of the copilot', () => {
      const session = sessionView({
        turns: [
          turnView({ author: 'COPILOT', quick_options: ['Sí', 'No'] }),
          turnView({ author: 'TEACHER', text: 'ok' }),
        ],
      });
      expect(quickOptionsOf(session)).toEqual(['Sí', 'No']);
    });

    it('takes the stage suggestion only from the last turn, when it is a finished copilot answer', () => {
      const suggest = turnView({ author: 'COPILOT', stage_suggestion: 'CRITERIA' });
      expect(stageSuggestionOf(null)).toBeNull();
      expect(stageSuggestionOf(sessionView({ turns: [suggest] }))).toBe('CRITERIA');
      expect(
        stageSuggestionOf(
          sessionView({ turns: [suggest, turnView({ author: 'TEACHER', text: 'ok' })] }),
        ),
      ).toBeNull();
      expect(
        stageSuggestionOf(sessionView({ turns: [{ ...suggest, status: 'FAILED' }] })),
      ).toBeNull();
    });

    it('translates the phase of the turn in progress, with its progress', () => {
      const pending: TurnView = turnView({
        status: 'RUNNING',
        phase: 'GENERATING_CASE',
        progress: { current: 2, total: 4 },
      });
      expect(progressText(pending, (key, params) => `${key}:${JSON.stringify(params)}`)).toBe(
        'calibrationCopilot.phases.generatingCase:{"current":2,"total":4}',
      );
      expect(
        progressText(turnView({ status: 'PENDING', phase: null, text: '' }), translate),
      ).toBeNull();
      expect(progressText(null, translate)).toBeNull();
    });

    it('adapts opening failures: offers requesting the proposal on proposal stages and hides retry', () => {
      const view = failureOf('COPILOT_PROVIDER_UNAVAILABLE', translate, {
        openingFailed: true,
        stage: 'FOCUS',
        hasPendingProposal: false,
        hasPendingTurn: false,
      });
      expect(view).toMatchObject({ retry: false, requestProposal: true, otherMethod: true });

      expect(
        failureOf('COPILOT_PROVIDER_UNAVAILABLE', translate, {
          openingFailed: true,
          stage: 'FOCUS',
          hasPendingProposal: true,
          hasPendingTurn: false,
        })?.requestProposal,
      ).toBe(false);

      expect(
        failureOf('COPILOT_PROVIDER_UNAVAILABLE', translate, {
          openingFailed: true,
          stage: 'CASES',
          hasPendingProposal: false,
          hasPendingTurn: false,
        }),
      ).toMatchObject({
        retry: false,
        requestProposal: false,
        text: 'calibrationCopilot.opening.continueHint',
      });
    });

    it('builds the tasks of a session with no pending turn', () => {
      expect(buildTasks(sessionView({ stage: 'SCOPE' }))[0]?.state).toBe('current');
    });

    it('uses preparing texts while an opening turn is in progress and invites writing otherwise', () => {
      const preparing = chatTarget(translate, false, 2000, true);
      expect(preparing.emptyTitle).toBe('calibrationCopilot.chat.preparingTitle');
      expect(preparing.emptyBody).toBe('calibrationCopilot.chat.preparingBody');

      const ready = chatTarget(translate, true, 2000, false);
      expect(ready.emptyTitle).toBe('calibrationCopilot.chat.emptyTitle');
      expect(ready.emptyBody).toBe('calibrationCopilot.chat.emptyBody');
    });
  });

  it('reads the code of a failed request for the view (not any other field)', () => {
    expect(copilotCodeOf(copilotFailure(409, 'COPILOT_REVISION_CONFLICT'))).toBe(
      'COPILOT_REVISION_CONFLICT',
    );
  });
});
