/**
 * How often the course screens read their lists again in the background (`pollEvery`), so changes
 * made by other people show up without F5 or a refresh button. A change made on the screen itself
 * still reloads at once.
 */

/** Lists that other people change while a professor is looking: participants, roster, groups. */
export const COURSES_POLL_FAST_MS = 15_000;

/** Lists that change seldom, or whose read is heavy, such as the attendance history. */
export const COURSES_POLL_SLOW_MS = 30_000;
