/** Which calibration rules a challenge (`governing` in `GET /calibration/challenges`). */
export type ChallengeGoverning = 'INHERITS' | 'OWN' | 'FROZEN';

/** One challenge of the course, as llm-service reads it (snake_case wire, no title). */
export interface CourseChallengeCalibration {
  challenge_id: string;
  /** Only when llm-service has the title; today Roadmap names the challenges. */
  title?: string | null;
  governing: ChallengeGoverning;
  calibration_run_id?: string | null;
  state?: string | null;
  frozen_at?: string | null;
  /** KD7: the course calibration was activated after the one of this challenge. */
  course_calibration_newer: boolean;
  /** The teacher has an open copilot session for this challenge. */
  copilot_session_active: boolean;
}

/** `GET /api/llm/courses/{courseId}/calibration/challenges`. */
export interface CourseChallengeCalibrations {
  challenges: CourseChallengeCalibration[];
}

/** A challenge ready to show: its name resolved and what the copilot entry does. */
export interface CourseChallengeRow {
  challengeId: string;
  /** The name, or empty when nobody knows it (the section says "Desafío sin nombre"). */
  name: string;
  governing: ChallengeGoverning;
  courseCalibrationNewer: boolean;
  /** When the calibration was frozen (ISO), only for a frozen challenge with a readable date. */
  frozenAt: string | null;
  /** Continue the open conversation instead of starting one. */
  sessionActive: boolean;
}

const KNOWN_GOVERNING: readonly ChallengeGoverning[] = ['INHERITS', 'OWN', 'FROZEN'];

/**
 * @param value the `governing` of the wire
 * @returns it, or `INHERITS` for a value this front does not know (the safe, most common reading)
 */
export function governingOf(value: string): ChallengeGoverning {
  return KNOWN_GOVERNING.find(known => known === value) ?? 'INHERITS';
}

/** @returns the moment a frozen challenge was frozen, or null (also when the date is unreadable) */
function frozenAtOf(item: CourseChallengeCalibration): string | null {
  const at = item.frozen_at;
  if (governingOf(item.governing) !== 'FROZEN' || !at || Number.isNaN(Date.parse(at))) return null;
  return at;
}

/**
 * Puts a name on every challenge and orders them by it.
 *
 * @param items the challenges llm-service reports
 * @param titles the names Roadmap knows, by challenge id
 * @returns the rows, named challenges first in alphabetical order
 */
export function toChallengeRows(
  items: readonly CourseChallengeCalibration[],
  titles: ReadonlyMap<string, string>,
): CourseChallengeRow[] {
  return items
    .map(item => ({
      challengeId: item.challenge_id,
      name: (item.title ?? titles.get(item.challenge_id) ?? '').trim(),
      governing: governingOf(item.governing),
      frozenAt: frozenAtOf(item),
      courseCalibrationNewer: item.course_calibration_newer === true,
      sessionActive: item.copilot_session_active === true,
    }))
    .sort((a, b) => {
      if (!a.name !== !b.name) return a.name ? -1 : 1;
      return a.name.localeCompare(b.name);
    });
}
