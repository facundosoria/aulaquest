import {
  ConsumptionRole,
  CourseBudget,
  CoursePool,
  UserConsumption,
  UsersConsumption,
  UsersPage,
} from './ai-consumption.models';

/**
 * Deterministic fixtures of the users consumption screen (Prompt 5). Real amounts as the service
 * sends them: exact decimal strings, up to four decimals, and professors in the `0.0000` sentinel
 * for the fields they do not have. UUIDs are stables to make assertions readable.
 */

/** Student of the fixtures, with a consumed amount and a remaining one. */
export const STUDENT_UUID = '09819779-7a70-424a-bb10-91a5e117498c';
/** Professor of the fixtures: allocated and remaining come in the "not applicable" sentinel. */
export const PROFESSOR_UUID = 'a1b2c3d4-0000-4000-8000-000000000001';
/** Course shared by the fixtures, in a pool of its own. */
export const COURSE_UUID = '34f19b88-1065-4f46-813c-74cf47113115';

/** One student with real values, the happy path of the table. */
export const MOCK_STUDENT: UserConsumption = {
  userId: STUDENT_UUID,
  courseCohortId: COURSE_UUID,
  allocatedUsd: '50.0000',
  consumedUsd: '16.7500',
  remainingUsd: '33.2500',
  calls: 12,
  tokens: 3_000,
};

/** A professor: no allocation, the service sends the sentinel in the fields he does not have. */
export const MOCK_PROFESSOR: UserConsumption = {
  userId: PROFESSOR_UUID,
  courseCohortId: COURSE_UUID,
  allocatedUsd: '0.0000',
  consumedUsd: '8.0000',
  remainingUsd: '0.0000',
  calls: 4,
  tokens: 1_000,
};

/** Page of the first page of the fixtures. */
export const MOCK_USERS_PAGE: UsersPage = {
  number: 0,
  size: 10,
  totalItems: 2,
  totalPages: 1,
};

/** One pool of the course the fixtures share. */
export const MOCK_COURSE_POOL: CoursePool = {
  courseCohortId: COURSE_UUID,
  totalUsd: '50.0000',
  allocatedUsd: '16.7500',
  availableUsd: '33.2500',
};

/**
 * Answer of `GET .../users` for the fixtures.
 *
 * @param role role of the tab that asked for them.
 * @param items rows to list; students by default.
 * @param page pagination to return.
 * @param coursePools pools to return.
 * @returns the answer the screen reads.
 */
export function usersFixture(
  role: ConsumptionRole,
  items: UserConsumption[] = role === 'PROFESSOR' ? [MOCK_PROFESSOR] : [MOCK_STUDENT],
  page: UsersPage = MOCK_USERS_PAGE,
  coursePools: CoursePool[] = [MOCK_COURSE_POOL],
): UsersConsumption {
  return { role, includeNonAi: false, estimated: true, items, coursePools, page };
}

/** Answer of `PUT .../ai-budget`, the pool after the admin sets its total. */
export const MOCK_SET_BUDGET: CourseBudget = {
  totalUsd: '60.0000',
  allocatedUsd: '16.7500',
  availableUsd: '43.2500',
  consumedUsd: '16.7500',
  version: 2,
};
