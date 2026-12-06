/**
 * Wire types of the evaluator skills and the context estimate of llm-service, over the versioned
 * catalog (`/api/llm/evaluator-skill-catalog`, `/api/llm/courses/{id}/evaluator-skill-attachments`,
 * `/api/llm/evaluator-skill-versions/{id}/content` and `/api/llm/evaluator-skill-context/estimate`).
 * Snake_case like the rest of the calibration wire.
 */

/** A version of a skill as the catalog lists it (`SkillCatalogEntry`). */
export interface SkillCatalogEntry {
  skill_version_id: string;
  artifact_id: string;
  skill_key: string;
  name: string;
  description?: string | null;
  visibility: string;
  state: string;
  author_id?: string | null;
  execution_order: number;
  tags: string[];
  /** Number of the version; the screen keeps the highest one of each skill. */
  version?: number;
}

/** A version a course has attached (`SkillVersionResponse`, without its text). */
export interface SkillVersion {
  skill_version_id: string;
  artifact_id: string;
  skill_key: string;
  name: string;
  description?: string | null;
  version: number;
  state: string;
  content_hash: string;
  content_markdown?: string | null;
}

/**
 * A skill of the evaluator as the screens use it: the version it would run (the one the course
 * has attached if it is on, otherwise the latest), and whether the course has it on.
 */
export interface EvaluatorSkill {
  skill_key: string;
  skill_version_id: string;
  name: string;
  description: string;
  is_active: boolean;
  version?: number;
  visibility?: string;
  state?: string;
  tags?: string[];
}

/** The text a skill adds to the evaluator prompt, read on demand. */
export interface EvaluatorSkillContent {
  skill_key: string;
  name: string;
  system_instruction: string;
  version: number;
  content_hash?: string;
}

/**
 * @param entries every version the catalog listed
 * @returns one skill per key, the latest version of each, as the screens use them
 */
export function latestSkills(entries: readonly SkillCatalogEntry[]): EvaluatorSkill[] {
  const latest = new Map<string, SkillCatalogEntry>();
  for (const entry of entries) {
    const known = latest.get(entry.skill_key);
    if (!known || (entry.version ?? 0) > (known.version ?? 0)) {
      latest.set(entry.skill_key, entry);
    }
  }
  return [...latest.values()].map(entry => ({
    skill_key: entry.skill_key,
    skill_version_id: entry.skill_version_id,
    name: entry.name,
    description: entry.description ?? '',
    is_active: false,
    version: entry.version,
    visibility: entry.visibility,
    state: entry.state,
    tags: entry.tags,
  }));
}

/**
 * @param catalog the skills the course could pick (latest version of each)
 * @param attached the versions the course has on
 * @returns the picker list: every skill with `is_active`, and the attached version in place of
 *   the latest one; a skill the course has on but the catalog no longer lists stays in the list
 */
export function withCourseState(
  catalog: readonly EvaluatorSkill[],
  attached: readonly SkillVersion[],
): EvaluatorSkill[] {
  const onByKey = new Map(attached.map(version => [version.skill_key, version]));
  const merged = catalog.map(skill => {
    const on = onByKey.get(skill.skill_key);
    return on
      ? {
          ...skill,
          skill_version_id: on.skill_version_id,
          version: on.version,
          state: on.state,
          is_active: true,
        }
      : skill;
  });
  const known = new Set(catalog.map(skill => skill.skill_key));
  const orphans = attached
    .filter(version => !known.has(version.skill_key))
    .map<EvaluatorSkill>(version => ({
      skill_key: version.skill_key,
      skill_version_id: version.skill_version_id,
      name: version.name,
      description: version.description ?? '',
      is_active: true,
      version: version.version,
      state: version.state,
    }));
  const byKey = new Map([...merged, ...orphans].map(skill => [skill.skill_key, skill]));
  return [
    ...attached.map(version => byKey.get(version.skill_key)!),
    ...merged.filter(skill => !skill.is_active),
  ];
}

/** Tokens the evaluator context would take, per component and in total. */
export interface ContextEstimate {
  model: string;
  estimated_tokens: number;
  limit_tokens: number;
  components: Record<string, number>;
  /** False when the server only approximated the count (about four characters per token). */
  exact_tokenizer: boolean;
  within_limit: boolean;
}

/** Component key of the Golden Set cases in an estimate. */
export const CASES_COMPONENT = 'golden_set_cases';
/** Prefix of a skill's component key in an estimate. */
export const SKILL_COMPONENT_PREFIX = 'skill_';

/**
 * Past this share of the limit the estimate warns before it is exceeded.
 */
export const ESTIMATE_WARNING_RATIO = 0.8;

/** Where an estimate stands against the limit. */
export type EstimateTone = 'success' | 'warning' | 'danger';

/**
 * @param estimate a context estimate
 * @returns `danger` past the limit, `warning` close to it, `success` otherwise
 */
export function estimateTone(estimate: ContextEstimate): EstimateTone {
  if (!estimate.within_limit || estimate.estimated_tokens > estimate.limit_tokens) {
    return 'danger';
  }
  return estimate.estimated_tokens > estimate.limit_tokens * ESTIMATE_WARNING_RATIO
    ? 'warning'
    : 'success';
}

/**
 * @param keys skill keys in any order
 * @returns the same keys, once each and sorted, so two selections compare as text
 */
export function skillSelectionKey(keys: Iterable<string>): string {
  return [...new Set(keys)].sort().join('|');
}
