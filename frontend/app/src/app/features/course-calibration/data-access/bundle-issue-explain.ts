import { I18nText } from './bundle-draft';

const X = 'calibrationFlow.bundle.explain';
const LEVELS = ['low', 'medium', 'high'] as const;
const LEVEL_FIELDS = ['behavior', 'example', 'reference_score'] as const;

/** A criterion of the file as the teacher's agent wrote it: the key the scores use and its name. */
export interface BundleCriterionName {
  key: string;
  name: string;
}

/** What the teacher reads about one error or warning of the file. */
export interface IssueExplanation {
  /** The place the teacher looks at: "Caso 3", "Criterio Autonomía", "En general". */
  group: { id: string; label: I18nText };
  /** What is wrong, in plain words. */
  title: I18nText;
  /** What to do about it, to say to the agent. */
  fix: I18nText;
}

/** A short summary of what a valid file creates, read from the file itself. */
export interface BundleSummary {
  criteria: string[];
  cases: number;
  skills: number;
}

function explained(
  group: IssueExplanation['group'],
  title: string,
  fix: string,
  params: Record<string, string | number> = {},
): IssueExplanation {
  return { group, title: { key: `${X}.${title}`, params }, fix: { key: `${X}.${fix}`, params } };
}

/**
 * Says an error or a warning of the file, found at a JSON pointer, in the teacher's words: where it
 * is (a case, a criterion), what is wrong and how to fix it. A pointer it does not know falls back
 * to a general sentence; the technical message stays available for the agent.
 *
 * @param path JSON pointer of the issue (`/golden_cases/2/reference_scores`)
 * @param criteria the criteria of the file, in order, to name them
 * @returns the issue in words
 */
export function explainBundleIssue(
  path: string,
  criteria: readonly BundleCriterionName[],
): IssueExplanation {
  const tokens = path.split('/').filter(token => token !== '');
  const [root, index, field, detail, extra] = tokens;
  const position = /^\d+$/.test(index ?? '') ? Number(index) : -1;
  const file = { id: 'file', label: { key: `${X}.group.file` } };

  if (root === 'dimensions' && position >= 0) {
    const name = criteria[position]?.name || `${position + 1}`;
    const group = {
      id: `criterion-${position}`,
      label: { key: `${X}.group.criterion`, params: { name } },
    };
    const level = (LEVELS as readonly string[]).includes(detail ?? '') ? (detail ?? '') : '';
    if (field === 'levels' && level) {
      const where = { criterion: name, level: `${X}.level.${level}` };
      const part = (LEVEL_FIELDS as readonly string[]).includes(extra ?? '') ? extra : '';
      return explained(group, part ? `levelField.${part}` : 'levelMissing', 'levelFix', where);
    }
    if (field === 'levels')
      return explained(group, 'levelsMissing', 'levelsFix', { criterion: name });
    if (field === 'weight') return explained(group, 'weight', 'criterionFix', { criterion: name });
    return explained(group, 'criterion', 'criterionFix', { criterion: name });
  }
  if (root === 'golden_cases' && position >= 0) {
    const n = position + 1;
    const group = { id: `case-${n}`, label: { key: `${X}.group.case`, params: { n } } };
    if (field === 'reference_scores' && detail) {
      const name = criteria.find(item => item.key === detail)?.name ?? detail;
      return explained(group, 'scoreOf', 'scoreFix', { n, criterion: name });
    }
    if (field === 'reference_scores') return explained(group, 'scoresMissing', 'scoreFix', { n });
    if (field === 'rehearsal_scores') return explained(group, 'rehearsal', 'rehearsalFix', { n });
    if (field === 'transcript') return explained(group, 'transcript', 'transcriptFix', { n });
    if (field === 'score_justifications') {
      return explained(group, 'justification', 'justificationFix', { n });
    }
    return explained(group, 'caseGeneric', 'caseFix', { n });
  }
  if (root === 'dimensions') return explained(file, 'criteria', 'criteriaFix');
  if (root === 'golden_cases') return explained(file, 'cases', 'casesFix');
  if (root === 'skills') return explained(file, 'skills', 'skillsFix');
  return explained(file, 'generic', 'genericFix');
}

/**
 * Reads what a file creates, from the file itself (nothing is asked to the server).
 *
 * @param bundle the file as parsed
 * @returns the names of its criteria and the number of its cases and guidelines
 */
export function summarizeBundle(bundle: unknown): BundleSummary {
  const root = (typeof bundle === 'object' && bundle !== null ? bundle : {}) as Record<
    string,
    unknown
  >;
  const list = (value: unknown): unknown[] => (Array.isArray(value) ? value : []);
  return {
    criteria: list(root['dimensions']).map(item => {
      const name = (item as { name?: unknown } | null)?.name;
      return typeof name === 'string' ? name : '';
    }),
    cases: list(root['golden_cases']).length,
    skills: list(root['skills']).length,
  };
}

/** @returns the criteria of the file with the key their scores use, in order */
export function criteriaOfBundle(bundle: unknown): BundleCriterionName[] {
  const dimensions = (bundle as { dimensions?: unknown } | null)?.dimensions;
  if (!Array.isArray(dimensions)) return [];
  return dimensions.map(item => {
    const value = (item ?? {}) as { key?: unknown; name?: unknown };
    return {
      key: typeof value.key === 'string' ? value.key : '',
      name: typeof value.name === 'string' ? value.name : '',
    };
  });
}
