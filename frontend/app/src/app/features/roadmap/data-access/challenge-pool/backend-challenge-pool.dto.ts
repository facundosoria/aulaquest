/**
 * Backend DTOs for the Motor challenge pool (HU-47, base `/api/roadmap`).
 *
 * On the wire the fields are snake_case (`challenge_id`, `author_id`); the global
 * `caseConverterInterceptor` turns them into camelCase before the adapter reads them, so this
 * DTO mirrors what the adapter actually sees. Same convention as `backend-badges.dto.ts`.
 */
export interface BackendChallengePoolItem {
  challengeId: string;
  type: string;
  title: string;
  difficulty: string;
  authorId: string;
  /** Cohort the challenge belongs to; absent for a personal one or an older Motor. */
  courseCohortId?: string | null;
}
