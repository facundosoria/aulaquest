import { Criterion, criterionKeys, toDimensionInputs } from './authoring-criteria';
import {
  AUTHORING_LIMITS,
  BUNDLE_LEVELS,
  BundleLevel,
  LevelHint,
  RubricBundle,
  TranscriptRole,
} from './rubric-authoring.models';

/** One level of a criterion while the teacher reviews it. */
export interface LevelDraft {
  behavior: string;
  example: string;
  score: number;
}

/** The three levels of a criterion, low to high. */
export interface DimensionDraft {
  levels: [LevelDraft, LevelDraft, LevelDraft];
}

export interface MessageDraft {
  role: TranscriptRole;
  text: string;
}

/** A test case: a made-up conversation and the score the teacher gives it in each criterion. */
export interface CaseDraft {
  /** The level the teacher says this case is; null until it is chosen. */
  hint: LevelHint | null;
  messages: MessageDraft[];
  /** One per criterion, in the order of the criteria; null while it has no score. */
  scores: (number | null)[];
  justifications: string[];
}

/** The levels and test cases under review, aligned by position with the criteria. */
export interface BundleDraft {
  dimensions: DimensionDraft[];
  cases: CaseDraft[];
}

/** Score zones of the bars: low below 40, medium below 70, high from 70. */
export type ScoreZone = 'low' | 'medium' | 'high';
export const ZONE_MEDIUM_FROM = 40;
export const ZONE_HIGH_FROM = 70;

/** @returns the zone a 0-100 score falls in */
export function zoneOf(score: number): ScoreZone {
  if (score < ZONE_MEDIUM_FROM) return 'low';
  return score < ZONE_HIGH_FROM ? 'medium' : 'high';
}

/** @returns a whole number between 0 and 100, or null when the text is not a number */
export function parseScore(text: string | number): number | null {
  const value = typeof text === 'number' ? text : Number(String(text).trim());
  if (String(text).trim() === '' || !Number.isFinite(value)) return null;
  return Math.max(0, Math.min(100, Math.round(value)));
}

/** @returns the bundle the server proposed or validated, as an editable draft */
export function draftFromBundle(bundle: RubricBundle, criteria: readonly Criterion[]): BundleDraft {
  const keys = criterionKeys(criteria.map(item => item.name));
  const dimensions = keys.map(key => {
    const found = bundle.dimensions.find(item => item.key === key);
    const levels = BUNDLE_LEVELS.map(level => ({
      behavior: found?.levels?.[level]?.behavior ?? '',
      example: found?.levels?.[level]?.example ?? '',
      score: found?.levels?.[level]?.reference_score ?? 0,
    }));
    return { levels: levels as DimensionDraft['levels'] };
  });
  const cases = bundle.golden_cases.map(item => ({
    hint: item.level_hint ?? null,
    messages: item.transcript.map(message => ({ role: message.role, text: message.content })),
    scores: keys.map(key =>
      typeof item.reference_scores?.[key] === 'number' ? item.reference_scores[key] : null,
    ),
    justifications: keys.map(key => item.score_justifications?.[key] ?? ''),
  }));
  return { dimensions, cases };
}

/** Starting scores of a blank draft: one per zone, low to high. */
const BLANK_SCORES = [20, 55, 85] as const;

/** @returns empty levels and cases to write by hand, a short chat started in each case */
export function blankDraft(criteria: number, cases: number): BundleDraft {
  return {
    dimensions: Array.from({ length: criteria }, () => ({
      levels: BLANK_SCORES.map(score => ({
        behavior: '',
        example: '',
        score,
      })) as DimensionDraft['levels'],
    })),
    cases: Array.from({ length: cases }, () => ({
      hint: null,
      messages: [
        { role: 'STUDENT' as const, text: '' },
        { role: 'TUTOR' as const, text: '' },
      ],
      scores: Array.from({ length: criteria }, () => null),
      justifications: Array.from({ length: criteria }, () => ''),
    })),
  };
}

/** @returns the draft as the confirmation takes it (`schema_version` 1) */
export function bundleFromDraft(criteria: readonly Criterion[], draft: BundleDraft): RubricBundle {
  const inputs = toDimensionInputs(criteria);
  return {
    schema_version: 1,
    dimensions: inputs.map((input, index) => ({
      ...input,
      levels: Object.fromEntries(
        BUNDLE_LEVELS.map((level, position) => {
          const value = draft.dimensions[index].levels[position];
          return [
            level,
            {
              behavior: value.behavior.trim(),
              example: value.example.trim(),
              reference_score: value.score,
            },
          ];
        }),
      ) as Record<BundleLevel, { behavior: string; example: string; reference_score: number }>,
    })),
    golden_cases: draft.cases.map(item => ({
      ...(item.hint ? { level_hint: item.hint } : {}),
      transcript: item.messages.map(message => ({ role: message.role, content: message.text })),
      reference_scores: Object.fromEntries(
        inputs.map((input, index) => [input.key, item.scores[index] ?? 0]),
      ),
      score_justifications: Object.fromEntries(
        inputs.map((input, index) => [input.key, item.justifications[index]?.trim() ?? '']),
      ),
    })),
  };
}

/** A text of the dictionaries with its parameters (a `level` param is a `ScoreZone`). */
export interface I18nText {
  key: string;
  params?: Record<string, string | number>;
}

/** Something to fix in the draft, with where to go to fix it. */
export interface DraftProblem {
  step: 'criteria' | 'levels' | 'cases';
  /** The criterion (criteria, levels) or the case (cases) to open. */
  index: number;
  where: I18nText;
  what: I18nText;
}

const P = 'calibrationFlow.problems';

/** @returns what is wrong with the conversation of a case, in the order the screen shows it */
export function messageProblems(item: CaseDraft): I18nText[] {
  const problems: I18nText[] = [];
  const roles = new Set(item.messages.map(message => message.role));
  if (item.messages.length < AUTHORING_LIMITS.minMessages) {
    problems.push({ key: `${P}.fewMessages`, params: { min: AUTHORING_LIMITS.minMessages } });
  } else if (!roles.has('STUDENT') || !roles.has('TUTOR')) {
    problems.push({ key: `${P}.rolesMissing` });
  }
  if (item.messages.some(message => !message.text.trim())) {
    problems.push({ key: `${P}.emptyMessage` });
  }
  if (item.messages.some(message => message.text.length > AUTHORING_LIMITS.messageMax)) {
    problems.push({ key: `${P}.messageTooLong`, params: { max: AUTHORING_LIMITS.messageMax } });
  }
  return problems;
}

/** @returns how many things are missing in a case (for its badge in the list) */
export function caseProblemCount(item: CaseDraft): number {
  return (
    item.scores.filter(score => score === null).length +
    messageProblems(item).length +
    (item.hint === null ? 1 : 0)
  );
}

/** @returns whether a criterion's levels go up from low to high */
export function levelsOrdered(dimension: DimensionDraft): boolean {
  const [low, medium, high] = dimension.levels;
  return low.score < medium.score && medium.score < high.score;
}

/**
 * @returns everything that keeps the draft from being confirmed, levels first and then cases,
 *   each with where it is and what is missing
 */
export function draftProblems(criteria: readonly Criterion[], draft: BundleDraft): DraftProblem[] {
  const problems: DraftProblem[] = [];
  criteria.forEach((criterion, index) => {
    const dimension = draft.dimensions[index];
    if (!dimension) return;
    dimension.levels.forEach((level, position) => {
      const where = {
        key: `${P}.whereLevel.${BUNDLE_LEVELS[position]}`,
        params: { criterion: criterion.name },
      };
      if (!level.behavior.trim()) {
        problems.push({ step: 'levels', index, where, what: { key: `${P}.missingBehavior` } });
      }
      if (!level.example.trim()) {
        problems.push({ step: 'levels', index, where, what: { key: `${P}.missingExample` } });
      }
    });
    if (!levelsOrdered(dimension)) {
      problems.push({
        step: 'levels',
        index,
        where: { key: `${P}.whereCriterion`, params: { criterion: criterion.name } },
        what: { key: `${P}.levelsNotOrdered` },
      });
    }
  });
  draft.cases.forEach((item, index) => {
    const where = { key: `${P}.whereCase`, params: { n: index + 1 } };
    if (item.hint === null) {
      problems.push({ step: 'cases', index, where, what: { key: `${P}.missingLevel` } });
    }
    messageProblems(item).forEach(what => problems.push({ step: 'cases', index, where, what }));
    item.scores.forEach((score, position) => {
      if (score === null) {
        problems.push({
          step: 'cases',
          index,
          where: {
            key: `${P}.whereCaseCriterion`,
            params: { n: index + 1, criterion: criteria[position]?.name ?? '' },
          },
          what: { key: `${P}.missingScore` },
        });
      }
    });
  });
  return problems;
}

/** @returns a new message of the role at the end of the case, unless it already has 12 */
export function addMessage(item: CaseDraft, role: TranscriptRole): CaseDraft {
  if (item.messages.length >= AUTHORING_LIMITS.maxMessages) return item;
  return { ...item, messages: [...item.messages, { role, text: '' }] };
}
