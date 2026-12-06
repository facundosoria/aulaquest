/** Scoped storage feature of the student tour. */
export const TOUR_FEATURE = 'student-tour';

/**
 * Session flag the tour leaves when it hands the student over to a challenge: the id of the step it
 * goes on from when they are back in the course. Kept apart from the service so a page can look
 * for it without loading driver.js.
 */
export const TOUR_RESUME_KEY = 'resume';

/**
 * The flag is `<step>:<course>`: the step the tour goes on from and the course it was left from, so
 * a flag left behind (the student went elsewhere) never starts the tour in another course.
 */
export function resumeFlag(step: string, course: string): string {
  return `${step}:${course}`;
}

/** What `resumeFlag` wrote: the step and, when it names one, the course. */
export function parseResumeFlag(flag: string): { step: string; course: string | null } {
  const at = flag.indexOf(':');
  return at < 0
    ? { step: flag, course: null }
    : { step: flag.slice(0, at), course: flag.slice(at + 1) };
}
