import {
  AssistantChatMessage,
  AssistantChatTarget,
} from '../../../../core/ui/assistant-chat/assistant-chat.models';
import { DOUBT_GAP } from '../../data-access/bundle-review';
import { CopilotNotice, SkillProblem } from '../../data-access/copilot/copilot.store';
import { EvaluatorSkill } from '../../data-access/evaluator-skills.models';
import {
  CopilotBundleDraft,
  CopilotDimension,
  CopilotPatchOp,
  CopilotStage,
  isInlineSkill,
  LEVEL_NAMES,
  levelFocusPath,
  SessionView,
  TurnView,
} from '../../data-access/copilot/copilot.models';
import { CopilotFailureView } from '../../ui/copilot/copilot-assistant-panel.component';
import { CopilotSummaryDimension } from '../../ui/copilot/copilot-summary.component';
import {
  CopilotCaseRow,
  CopilotDimensionRow,
  CopilotItemsView,
  CopilotLevelRow,
  CopilotLoadState,
  CopilotScopeView,
  CopilotScoreRow,
  CopilotSkillOption,
  CopilotSkillRow,
  CopilotSkillsView,
} from '../../ui/copilot/copilot-items.models';
import { stageComplete } from '../../ui/copilot/copilot-journey';

/** Translation with named parameters (the page passes its `I18nPort.t`). */
export type Translate = (key: string, params?: Record<string, string | number>) => string;

/** The `errors.byCode` text of a copilot code (the backend `detail` is never shown). */
const CODE_TEXT_KEY = (code: string): string => `errors.byCode.${code}`;

/** Score of a case note or a rehearsal: only the numbers of a record survive. */
export function scoresOf(value: unknown): Record<string, number> {
  if (!value || typeof value !== 'object') return {};
  const out: Record<string, number> = {};
  for (const [key, score] of Object.entries(value)) {
    if (typeof score === 'number' && Number.isFinite(score)) out[key] = score;
  }
  return out;
}

/** Who made the last edit whose path matches, or null when nobody did. */
function lastEditor(
  session: SessionView,
  matches: (path: string) => boolean,
): 'teacher' | 'copilot' | null {
  const last = session.edits
    .filter(edit => matches(edit.path))
    .sort((a, b) => b.turn_no - a.turn_no)[0];
  if (!last) return null;
  return last.by === 'TEACHER' ? 'teacher' : 'copilot';
}

/** Last edit of a dimension (name, weight or criterion): who made it, or null when nobody did. */
function sourceOf(session: SessionView, key: string): 'teacher' | 'copilot' | null {
  const prefix = `dimensions[${key}].`;
  const levels = `dimensions[${key}].levels.`;
  return lastEditor(session, path => path.startsWith(prefix) && !path.startsWith(levels));
}

/** Last edit of one grade (its behavior or example): who made it, or null when nobody did. */
function levelSourceOf(
  session: SessionView,
  key: string,
  level: (typeof LEVEL_NAMES)[number],
): 'teacher' | 'copilot' | null {
  const at = levelFocusPath(key, level);
  return lastEditor(session, path => path === at || path.startsWith(`${at}.`));
}

/**
 * The three grades of a dimension, low, medium and high. The `reference_score` of the grade is not
 * read: the screen never shows it. A grade without its behavior or its example is pending.
 */
function levelRowsOf(
  session: SessionView,
  dimension: CopilotDimension,
): readonly CopilotLevelRow[] {
  return LEVEL_NAMES.map(level => {
    const grade = dimension.levels?.[level];
    const behavior = grade?.behavior ?? '';
    const example = grade?.example ?? '';
    return {
      level,
      behavior,
      example,
      pending: behavior.trim() === '' || example.trim() === '',
      source: levelSourceOf(session, dimension.key, level),
    };
  });
}

/** Dimensions of the draft as the guide shows them. */
export function dimensionRows(session: SessionView | null): readonly CopilotDimensionRow[] {
  if (!session) return [];
  return (session.bundle_draft.dimensions ?? []).map(dimension => ({
    key: dimension.key,
    name: dimension.name,
    weight: dimension.weight,
    description: dimension.description,
    source: sourceOf(session, dimension.key),
    levels: levelRowsOf(session, dimension),
  }));
}

/** Conversations: their notes (from the draft) and the evaluator's scores of the last rehearsal. */
export function caseRows(
  session: SessionView | null,
  dimensions: readonly CopilotDimension[],
  translate: Translate,
): readonly CopilotCaseRow[] {
  if (!session) return [];
  const golden = session.bundle_draft.golden_cases ?? [];
  return session.case_status.map((status, index) => {
    const reference = scoresOf(golden[index]?.['reference_scores']);
    const evaluated = scoresOf(status.rehearsal_scores);
    const named = golden[index]?.['name'];
    return {
      index,
      name:
        typeof named === 'string' && named.trim() !== ''
          ? named
          : translate('calibrationCopilot.edit.caseName', { n: index + 1 }),
      confirmed: status.status === 'CONFIRMED',
      rehearsal: status.rehearsal,
      notes: scoreRows(dimensions, reference),
      evaluator: status.rehearsal_scores ? scoreRows(dimensions, evaluated) : null,
      doubtful: status.team_rehearsal
        ? status.team_rehearsal.dimensions
            .filter(item => item.outcome !== 'AGREED')
            .map(item => dimensions.find(dimension => dimension.key === item.key)?.name ?? item.key)
        : status.rehearsal === 'DONE'
          ? doubtfulNames(dimensions, reference, evaluated)
          : [],
      team: status.team_rehearsal,
    };
  });
}

/** Names of the dimensions where the rehearsal is {@link DOUBT_GAP} points or more from the target. */
function doubtfulNames(
  dimensions: readonly CopilotDimension[],
  target: Readonly<Record<string, number>>,
  rehearsed: Readonly<Record<string, number>>,
): readonly string[] {
  return dimensions
    .filter(dimension => {
      const aimed = target[dimension.key];
      const tried = rehearsed[dimension.key];
      return aimed !== undefined && tried !== undefined && Math.abs(aimed - tried) >= DOUBT_GAP;
    })
    .map(dimension => dimension.name);
}

/** One row per dimension that has a score, in the order of the dimensions. */
function scoreRows(
  dimensions: readonly CopilotDimension[],
  scores: Readonly<Record<string, number>>,
): readonly CopilotScoreRow[] {
  return dimensions
    .filter(dimension => scores[dimension.key] !== undefined)
    .map(dimension => ({
      key: dimension.key,
      name: dimension.name,
      score: scores[dimension.key] ?? 0,
    }));
}

/** What the page has read for the skills task: the catalog, the course skills and the rejections. */
export interface SkillsSource {
  readonly catalog: readonly EvaluatorSkill[];
  readonly catalogState: CopilotLoadState;
  /** The skills of the course (the ones with `is_active`). */
  readonly courseSkills: readonly EvaluatorSkill[];
  readonly courseState: CopilotLoadState;
  readonly problems: readonly SkillProblem[];
  readonly busy: boolean;
}

/** An evaluator skill as an option of the picker or the inherited list. */
function skillOption(skill: EvaluatorSkill): CopilotSkillOption {
  return { key: skill.skill_key, name: skill.name, description: skill.description };
}

/**
 * The skills task, from the draft: the chosen skills in order (a catalog one with its name from the
 * catalog, an inline one with its size), each marked with the reason the server rejected it. A reason
 * at the position after the last skill belongs to the one being added.
 */
export function skillsViewOf(session: SessionView, source: SkillsSource): CopilotSkillsView {
  const skills = session.bundle_draft.skills ?? [];
  const names = new Map(source.catalog.map(skill => [skill.skill_key, skill.name]));
  const selected: CopilotSkillRow[] = skills.map((skill, index) => {
    const problem = source.problems.find(found => found.index === index)?.code ?? null;
    if (isInlineSkill(skill)) {
      return {
        kind: 'inline',
        id: skill.name,
        name: skill.name,
        key: null,
        chars: skill.markdown.length,
        problem,
      };
    }
    return {
      kind: 'catalog',
      id: skill.key,
      name: names.get(skill.key) ?? skill.key,
      key: skill.key,
      chars: 0,
      problem,
    };
  });
  return {
    kind: 'skills',
    decision: session.skills_decision,
    challenge: session.challenge_id !== null,
    selected,
    inlineChars: selected.reduce((total, row) => total + row.chars, 0),
    catalog: source.catalog.map(skillOption),
    catalogState: source.catalogState,
    inherited: source.courseSkills.filter(skill => skill.is_active).map(skillOption),
    inheritedState: source.courseState,
    addProblem:
      source.problems.find(found => found.index !== null && found.index >= skills.length)?.code ??
      null,
    looseProblem: source.problems.find(found => found.index === null)?.code ?? null,
    busy: source.busy,
  };
}

/**
 * The operations of one skills choice, in the order the server needs. Choosing skills while the
 * decision is not "use" says "use" first (in a challenge that inherits, choosing is enough: it
 * replaces the course skills by itself).
 *
 * @param decision the decision now
 * @param choose the operation that picks or writes a skill
 */
export function chooseSkillOps(
  decision: SessionView['skills_decision'],
  choose: CopilotPatchOp,
): CopilotPatchOp[] {
  return decision === 'PENDING' || decision === 'SKIP'
    ? [{ op: 'set_skills_decision', use_skills: true }, choose]
    : [choose];
}

/**
 * The scope task of a challenge. Whether the course has an active calibration comes from the
 * server, which applies the same rule when it validates; an old server that says nothing leaves
 * the choice open and the handoff answers if it cannot be inherited.
 */
function scopeViewOf(session: SessionView, busy: boolean): CopilotScopeView {
  return {
    kind: 'scope',
    ownRubric: session.own_rubric ?? null,
    canInherit: session.course_calibration_active ?? true,
    busy,
  };
}

/** The sublist of the current stage; null when the stage has none (a course scope, summary). */
export function itemsFor(
  session: SessionView | null,
  dimensions: readonly CopilotDimensionRow[],
  cases: readonly CopilotCaseRow[],
  canSend: boolean,
  skills: SkillsSource,
): CopilotItemsView | null {
  if (!session) return null;
  switch (session.stage) {
    case 'SCOPE':
      return session.challenge_id === null ? null : scopeViewOf(session, skills.busy);
    case 'FOCUS':
      return { kind: 'dimensions', rows: dimensions };
    case 'CRITERIA':
      return { kind: 'criteria', rows: dimensions };
    case 'SKILLS':
      return skillsViewOf(session, skills);
    case 'CASES':
      return { kind: 'cases', rows: cases, canGenerate: canSend };
    case 'REHEARSAL':
      return {
        kind: 'rehearsal',
        rows: cases.filter(row => !row.team || row.team.has_differences),
        canRehearse: canSend,
      };
    default:
      return null;
  }
}

/** One line per done task (`stage` → text), built from the draft, not from the model. */
export function summariesOf(
  session: SessionView | null,
  dimensions: readonly CopilotDimensionRow[],
  cases: readonly CopilotCaseRow[],
  translate: Translate,
): Partial<Record<CopilotStage, string>> {
  if (!session) return {};
  const confirmed = cases.filter(row => row.confirmed).length;
  const rehearsed = cases.filter(row => row.rehearsal === 'DONE').length;
  return {
    SCOPE: scopeSummary(session, translate),
    FOCUS: translate('calibrationCopilot.done.dimensions', {
      count: dimensions.length,
      weights: dimensions.map(row => row.weight).join(' / '),
    }),
    CRITERIA: translate('calibrationCopilot.done.criteria', { count: dimensions.length }),
    SKILLS: skillsSummary(session, translate),
    CASES: translate('calibrationCopilot.done.cases', {
      count: cases.length,
      confirmed,
    }),
    REHEARSAL: translate('calibrationCopilot.done.rehearsal', {
      done: rehearsed,
      total: cases.length,
    }),
  };
}

/** The one line of the scope task once done: the course, or a challenge and whose rubric rules it. */
function scopeSummary(session: SessionView, translate: Translate): string {
  if (session.challenge_id === null) return translate('calibrationCopilot.done.scopeCourse');
  switch (session.own_rubric) {
    case true:
      return translate('calibrationCopilot.done.scopeChallengeOwn');
    case false:
      return translate('calibrationCopilot.done.scopeChallengeInherit');
    default:
      return translate('calibrationCopilot.done.scopeChallenge');
  }
}

/** The one line of the skills task once done: how many were chosen, none, or the course's. */
function skillsSummary(session: SessionView, translate: Translate): string {
  switch (session.skills_decision) {
    case 'USE':
      return translate('calibrationCopilot.done.skillsUse', {
        count: session.bundle_draft.skills?.length ?? 0,
      });
    case 'INHERIT':
      return translate('calibrationCopilot.done.skillsInherit');
    default:
      return translate('calibrationCopilot.done.skillsSkip');
  }
}

/** What is missing in the current stage, as a translation key; null when the stage is complete. */
export function missingKeyOf(
  session: SessionView | null,
  stage: CopilotStage | null,
  dimensions: readonly CopilotDimensionRow[],
  busy = false,
): string | null {
  if (!session || !stage) return null;
  if (busy) return 'calibrationCopilot.actions.continueWaitHint';
  if (stageComplete(session, stage)) return null;
  if (session.pending_proposals?.some(proposal => proposal.stage === stage)) {
    return 'calibrationCopilot.proposal.pendingHint';
  }
  if (stage === 'FOCUS' && !dimensions.every(dimension => dimension.weight > 0)) {
    return 'calibrationCopilot.weights.hint';
  }
  return 'calibrationCopilot.stageIncompleteHint';
}

/**
 * The copilot's answers and the teacher's messages, oldest first, without the turns that say
 * nothing (an edit by hand, a change of stage or a rehearsal come without text).
 */
export function chatMessages(session: SessionView | null): readonly AssistantChatMessage[] {
  if (!session) return [];
  return session.turns
    .filter(turn => (turn.text?.trim() ?? '') !== '')
    .map(turn => ({
      id: turn.id,
      from: turn.author === 'TEACHER' ? 'me' : 'them',
      text: turn.text ?? '',
    }));
}

/** Quick options of the last answer of the copilot (only the copilot's turns carry them). */
export function quickOptionsOf(session: SessionView | null): readonly string[] {
  const last = [...(session?.turns ?? [])].reverse().find(turn => turn.author === 'COPILOT');
  return last?.quick_options ?? [];
}

/**
 * The stage the copilot suggested in its last answer, or null. Only the last turn of the log counts:
 * once the teacher writes again, the suggestion of the previous answer is stale.
 */
export function stageSuggestionOf(session: SessionView | null): CopilotStage | null {
  // The turns without text (an edit by hand, a change of stage) do not take the suggestion away:
  // accepting a proposal is what lets the teacher move on.
  const last = session?.turns
    .filter(turn => turn.author === 'COPILOT' || (turn.text?.trim() ?? '') !== '')
    .at(-1);
  return last?.author === 'COPILOT' && last.status === 'SUCCEEDED' ? last.stage_suggestion : null;
}

/** The phase of the turn in progress, translated; the copilot never sends text for it. */
export function progressText(pending: TurnView | null, translate: Translate): string | null {
  if (!pending) return null;
  const progress = pending.progress;
  const params = progress
    ? { current: progress.current, total: progress.total }
    : { current: '', total: '' };
  switch (pending.phase) {
    case 'READING_CONTEXT':
      return translate('calibrationCopilot.phases.readingContext');
    case 'DRAFTING':
      return translate('calibrationCopilot.phases.drafting');
    case 'VALIDATING':
      return translate('calibrationCopilot.phases.validating');
    case 'GENERATING_CASE':
      return translate('calibrationCopilot.phases.generatingCase', params);
    case 'REHEARSING_CASE':
      return translate('calibrationCopilot.phases.rehearsingCase', params);
    default:
      return null;
  }
}

/** Context needed to adapt the failure banner when a stage opening turn failed. */
export interface OpeningFailureContext {
  readonly openingFailed: boolean;
  readonly stage: CopilotStage | null;
  readonly hasPendingProposal: boolean;
  readonly hasPendingTurn: boolean;
}

const PROPOSAL_OPENING_STAGES: readonly CopilotStage[] = ['SCOPE', 'FOCUS', 'CRITERIA', 'SKILLS'];
const CONVERSATION_OPENING_STAGES: readonly CopilotStage[] = ['CASES', 'REHEARSAL', 'SUMMARY'];

/**
 * The failure to tell under the chat. Every copilot code shows its `errors.byCode` text (the backend
 * `detail` never does); the front's own notices use `calibrationCopilot.notices`.
 */
export function failureOf(
  notice: CopilotNotice | null,
  translate: Translate,
  opening?: OpeningFailureContext,
): CopilotFailureView | null {
  const base = baseFailureOf(notice, translate);
  if (!base || !opening?.openingFailed) return base;
  const stage = opening.stage;
  const isConversation = stage !== null && CONVERSATION_OPENING_STAGES.includes(stage);
  const canRequest =
    stage !== null &&
    PROPOSAL_OPENING_STAGES.includes(stage) &&
    !opening.hasPendingProposal &&
    !opening.hasPendingTurn;
  return {
    ...base,
    text: isConversation ? translate('calibrationCopilot.opening.continueHint') : base.text,
    retry: false,
    requestProposal: canRequest,
  };
}

function baseFailureOf(
  notice: CopilotNotice | null,
  translate: Translate,
): CopilotFailureView | null {
  if (notice === null) return null;
  switch (notice) {
    case 'NETWORK':
      return {
        tone: 'danger',
        text: translate('calibrationCopilot.notices.network'),
        retry: true,
        otherMethod: false,
        reload: false,
      };
    case 'STILL_THINKING':
      return {
        tone: 'info',
        text: translate('calibrationCopilot.notices.stillThinking'),
        retry: true,
        otherMethod: false,
        reload: false,
      };
    case 'UNEXPECTED':
      return {
        tone: 'danger',
        text: translate('calibrationCopilot.notices.unexpected'),
        retry: true,
        otherMethod: true,
        reload: false,
      };
    case 'COPILOT_PROVIDER_UNAVAILABLE':
      return {
        tone: 'danger',
        text: translate(CODE_TEXT_KEY(notice)),
        retry: true,
        otherMethod: true,
        reload: false,
      };
    case 'COPILOT_REVISION_CONFLICT':
      return {
        tone: 'warning',
        text: translate('calibrationCopilot.chat.conflict'),
        retry: false,
        otherMethod: false,
        reload: true,
      };
    case 'COPILOT_INVALID_RESPONSE':
      return {
        tone: 'warning',
        text: translate(CODE_TEXT_KEY(notice)),
        retry: false,
        otherMethod: false,
        reload: false,
      };
    case 'COPILOT_TURN_IN_PROGRESS':
      return {
        tone: 'info',
        text: translate(CODE_TEXT_KEY(notice)),
        retry: false,
        otherMethod: false,
        reload: false,
      };
    case 'COPILOT_TURN_LIMIT_REACHED':
    case 'COPILOT_QUOTA_EXCEEDED':
    case 'COPILOT_AI_DISABLED':
    case 'COPILOT_SESSION_EXPIRED':
    case 'COPILOT_SESSION_NOT_FOUND':
    case 'COPILOT_TURN_NOT_FOUND':
      return {
        tone: 'danger',
        text: translate(CODE_TEXT_KEY(notice)),
        retry: false,
        otherMethod: true,
        reload: false,
      };
    default:
      return {
        tone: 'warning',
        text: translate(CODE_TEXT_KEY(notice)),
        retry: false,
        otherMethod: false,
        reload: false,
      };
  }
}

/** Six trial conversations, two per level and criterion. */
export function caseTargets(
  dimensions: readonly CopilotDimension[],
  count = 6,
): readonly Record<string, number>[] {
  if (dimensions.length === 0) return [];
  const levels = [25, 60, 90];
  return Array.from({ length: Math.min(12, Math.max(1, count)) }, (_, caseIndex) =>
    Object.fromEntries(
      dimensions.map((dimension, index) => [dimension.key, levels[(caseIndex + index) % 3]]),
    ),
  );
}

/** Patch of a weight and name of one dimension (keeps its criterion). */
export function upsertDimension(
  draft: CopilotBundleDraft,
  key: string,
  change: { readonly name?: string; readonly weight?: number; readonly description?: string },
): CopilotPatchOp | null {
  const current = draft.dimensions?.find(dimension => dimension.key === key);
  if (!current) return null;
  return {
    op: 'upsert_dimension',
    key,
    name: change.name ?? current.name,
    weight: change.weight ?? current.weight,
    description: change.description ?? current.description,
  };
}

/** Summary of the dimensions for the final step. */
export function summaryDimensions(
  rows: readonly CopilotDimensionRow[],
): readonly CopilotSummaryDimension[] {
  return rows.map(row => ({ name: row.name, weight: row.weight }));
}

/**
 * The copilot's target as the shared chat draws it (texts already translated). With no message yet,
 * the empty state shows whether the opening turn is on its way (`preparing`) or invites the teacher
 * to write.
 */
export function chatTarget(
  translate: Translate,
  available: boolean,
  maxLength: number,
  preparing: boolean,
): AssistantChatTarget {
  return {
    id: 'calibration-copilot',
    label: translate('calibrationCopilot.chat.author'),
    title: translate('calibrationCopilot.title'),
    legend: translate('calibrationCopilot.chat.legend'),
    author: translate('calibrationCopilot.chat.author'),
    icon: 'book',
    emptyTitle: translate(
      preparing ? 'calibrationCopilot.chat.preparingTitle' : 'calibrationCopilot.chat.emptyTitle',
    ),
    emptyBody: translate(
      preparing ? 'calibrationCopilot.chat.preparingBody' : 'calibrationCopilot.chat.emptyBody',
    ),
    placeholder: translate('calibrationCopilot.chat.placeholder'),
    maxLength,
    available,
  };
}

/** The last answer of the copilot: announced by the polite live region. */
export function lastReply(session: SessionView | null): string {
  const last = [...(session?.turns ?? [])].reverse().find(turn => turn.author === 'COPILOT');
  return last?.text ?? '';
}
