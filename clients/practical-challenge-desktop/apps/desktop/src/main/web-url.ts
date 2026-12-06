/** Path of an attempt in the web app (`/challenges/practical/attempts/:intentoId`). */
const ATTEMPT_PATH = '/challenges/practical/attempts/';

/** What an attempt id may look like to be put into a URL: the backend uses UUIDs. */
const ATTEMPT_ID = /^[A-Za-z0-9-]{1,64}$/;

/**
 * The page "Open in web" opens (decision B): the attempt the app was paired with, where the student
 * sees its status and requests a new code, or the root of the web when the attempt is not known.
 * Only the configured base URL and a well-formed id are used, so the renderer cannot choose where
 * the browser goes.
 */
export function webUrlFor(webAppUrl: string, attemptId: string | undefined): string {
  return attemptId !== undefined && ATTEMPT_ID.test(attemptId)
    ? `${webAppUrl}${ATTEMPT_PATH}${attemptId}`
    : webAppUrl;
}
