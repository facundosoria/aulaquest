import { criterionKeys } from './authoring-criteria';
import { DraftProblem, I18nText } from './bundle-draft';
import { BUNDLE_LEVELS, RubricBundleError } from './rubric-authoring.models';

const P = 'calibrationFlow.problems';
const FIELDS = ['behavior', 'example', 'reference_score'] as const;
const CODES = [
  'REQUIRED',
  'INVALID_TYPE',
  'TOO_LONG',
  'OUT_OF_RANGE',
  'UNKNOWN_FIELD',
  'INVALID_VALUE',
  'KEYS_MISMATCH',
  'ROLES_MISSING',
  'LEVELS_NOT_ORDERED',
  'NOT_JSON',
  'DIMENSIONS_INVALID',
  'WEIGHTS_INVALID',
];

/** A criterion as the screen knows it: its name, and its key in the bundle when the file has one. */
export interface CriterionRef {
  name: string;
  key?: string;
}

/**
 * The lines that say what one criterion lacks, one per level with cases missing ("Faltan 2 casos
 * bajos en Claridad"). The same words serve the copilot, the bundle and the review of the draft.
 *
 * @param criterion the criterion's name, as the teacher knows it
 * @param missing the cases missing per level
 * @returns one translatable line per level that lacks cases; none when nothing is missing
 */
export function coverageLines(
  criterion: string,
  missing: Partial<Record<'LOW' | 'MEDIUM' | 'HIGH', number>> | undefined,
): I18nText[] {
  return (['LOW', 'MEDIUM', 'HIGH'] as const).flatMap(level => {
    const count = missing?.[level] ?? 0;
    return count > 0
      ? [{ key: `calibrationCopilot.coverage.${level}`, params: { count, criterion } }]
      : [];
  });
}

/** Expand coverage issues into teacher-readable messages for each missing level. */
export function describeBundleErrors(
  error: RubricBundleError,
  criteria: readonly CriterionRef[],
): DraftProblem[] {
  if (
    (error.code === 'LEVELS_MISSING' || error.code === 'LEVELS_INCOMPLETE') &&
    error.params?.missing
  ) {
    const keys = criterionKeys(criteria.map(item => item.name));
    const wanted = error.params.criterion ?? '';
    const index = criteria.findIndex((item, at) => (item.key ?? keys[at]) === wanted);
    const criterion = criteria[index]?.name ?? '';
    return coverageLines(criterion, error.params.missing).map(what => ({
      step: 'cases' as const,
      index: 0,
      where: { key: `${P}.whereAllCases` },
      what,
    }));
  }
  return [describeBundleError(error, criteria)];
}

/** @returns what the code says, in plain words (an unknown code reads as "is not valid") */
function whatOf(error: RubricBundleError, field?: string): I18nText {
  const code = CODES.includes(error.code) ? error.code : 'INVALID_VALUE';
  if (code === 'REQUIRED' && field) return { key: `${P}.required.${field}` };
  return { key: `${P}.code.${code}` };
}

/**
 * Turns an error the server found in a bundle (`golden_cases[2].reference_scores.claridad`,
 * `dimensions[1].levels.medium.example`) into words and a place to go, the same shape as the
 * problems found on the page. The teacher never sees the path or the server's message.
 *
 * @param error one error of the bundle
 * @param criteria the criteria of the bundle, in order
 */
export function describeBundleError(
  error: RubricBundleError,
  criteria: readonly CriterionRef[],
): DraftProblem {
  const keys = criterionKeys(criteria.map(item => item.name));
  const nameOf = (index: number): string => criteria[index]?.name ?? '';
  const indexOfKey = (key: string): number => keys.indexOf(key);

  const level = /^dimensions\[(\d+)\]\.levels\.(low|medium|high)(?:\.(\w+))?/.exec(error.path);
  if (level) {
    const index = Number(level[1]);
    const field = FIELDS.find(item => item === level[3]);
    return {
      step: 'levels',
      index,
      where: { key: `${P}.whereLevel.${level[2]}`, params: { criterion: nameOf(index) } },
      what: whatOf(error, field === 'reference_score' ? 'score' : field),
    };
  }
  const dimension = /^dimensions\[(\d+)\]/.exec(error.path);
  if (dimension) {
    const index = Number(dimension[1]);
    return {
      step: error.code === 'LEVELS_NOT_ORDERED' ? 'levels' : 'criteria',
      index,
      where: { key: `${P}.whereCriterion`, params: { criterion: nameOf(index) } },
      what: whatOf(error),
    };
  }
  const score = /^golden_cases\[(\d+)\]\.(reference_scores|score_justifications)(?:\.(\w+))?/.exec(
    error.path,
  );
  if (score) {
    const n = Number(score[1]) + 1;
    const index = score[3] ? indexOfKey(score[3]) : -1;
    return {
      step: 'cases',
      index: n - 1,
      where:
        index >= 0
          ? { key: `${P}.whereCaseCriterion`, params: { n, criterion: nameOf(index) } }
          : { key: `${P}.whereCase`, params: { n } },
      what: whatOf(error, score[2] === 'reference_scores' ? 'score' : undefined),
    };
  }
  const item = /^golden_cases\[(\d+)\]/.exec(error.path);
  if (item) {
    const n = Number(item[1]) + 1;
    return {
      step: 'cases',
      index: n - 1,
      where: { key: `${P}.whereCase`, params: { n } },
      what: whatOf(error, error.path.includes('.transcript') ? 'message' : undefined),
    };
  }
  const onCases = error.path.startsWith('golden_cases');
  return {
    step: onCases ? 'cases' : 'criteria',
    index: 0,
    where: { key: onCases ? `${P}.whereAllCases` : `${P}.whereRubric` },
    what: whatOf(error),
  };
}

/** @returns the level names a problem may carry, for the translations */
export const PROBLEM_LEVELS = BUNDLE_LEVELS;
