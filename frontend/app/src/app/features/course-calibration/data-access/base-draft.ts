import { BundleDraft, CaseDraft, DimensionDraft, LevelDraft } from './bundle-draft';
import { GoldenSetCase, GoldenSetVersion, LEVELS, RubricAnchors } from './calibration.models';
import { LevelHint } from './rubric-authoring.models';

const HINTS: readonly LevelHint[] = ['LOW', 'MEDIUM', 'HIGH'];

/** @returns the three levels of a criterion as editable drafts; a missing anchor starts empty */
export function levelsFromAnchors(anchors: RubricAnchors | null | undefined): DimensionDraft {
  const levels = LEVELS.map(level => ({
    behavior: anchors?.[level]?.behavior ?? '',
    example: anchors?.[level]?.example ?? '',
    score: anchors?.[level]?.reference_score ?? 0,
  }));
  return { levels: levels as [LevelDraft, LevelDraft, LevelDraft] };
}

/**
 * @param items the Golden Set versions of the course
 * @param rubricVersionId the rubric version the cases were prepared for
 * @returns the latest published Golden Set prepared for that rubric version, or null
 */
export function goldenSetPreparedFor(
  items: readonly GoldenSetVersion[],
  rubricVersionId: string,
): GoldenSetVersion | null {
  return (
    items
      .filter(
        item =>
          item.state === 'PUBLISHED' && item.prepared_for_rubric_version_id === rubricVersionId,
      )
      .sort((a, b) => b.version - a.version)[0] ?? null
  );
}

/**
 * @param cases the cases of a Golden Set version
 * @param keys the dimension keys of the rubric, in the order of its criteria
 * @returns the cases as editable drafts, scored per criterion by position
 */
export function casesFromGoldenSet(
  cases: readonly GoldenSetCase[],
  keys: readonly string[],
): CaseDraft[] {
  return [...cases]
    .sort((a, b) => a.order - b.order)
    .map(item => {
      const hint = item.metadata?.['level_hint'];
      return {
        // A case saved without a level stays without one: the teacher chooses it, nothing guesses.
        hint: HINTS.includes(hint as LevelHint) ? (hint as LevelHint) : null,
        messages: [...item.transcript]
          .sort((a, b) => a.position - b.position)
          .map(message => ({ role: message.role, text: message.content })),
        scores: keys.map(key =>
          typeof item.reference_scores?.[key] === 'number' ? item.reference_scores[key] : null,
        ),
        justifications: keys.map(key => item.score_justifications?.[key] ?? ''),
      };
    });
}

const normalize = (text: string): string => text.trim().replace(/\s+/g, ' ').toLowerCase();

/**
 * @returns a fingerprint of the levels and the cases, as the server compares them: case order and
 *   the level hint do not count, spacing and capitals do not either
 */
export function draftSignature(draft: BundleDraft): string {
  const levels = draft.dimensions.map(dimension =>
    dimension.levels.map(level => [
      normalize(level.behavior),
      normalize(level.example),
      Number(level.score),
    ]),
  );
  const cases = draft.cases
    .map(item =>
      JSON.stringify([
        item.messages.map(message => [message.role, normalize(message.text)]),
        item.scores,
        item.justifications.map(normalize),
      ]),
    )
    .sort();
  return JSON.stringify([levels, cases]);
}
