/** Query parameter that tells the progress screen of a student where "back" goes. */
export const RETURN_TO_QUERY_PARAM = 'returnTo';

/** Where the progress of one student is read by staff: the route commands and their query. */
export interface StudentProgressLink {
  readonly commands: readonly string[];
  readonly queryParams: Readonly<Record<string, string>>;
}

/**
 * Link to the progress of one student in a course, for the professor, manager or admin of it.
 *
 * @param cohortId cohort the student takes part in.
 * @param studentId user id of the student (the id Roadmap, Accounting and Motor call `studentId`,
 *   not the id of the membership).
 * @param returnTo in-app path "back" goes to; leave it out to go back to the participants.
 * @returns the link, ready for `routerLink` and `queryParams`.
 */
export function studentProgressLink(
  cohortId: string,
  studentId: string,
  returnTo?: string,
): StudentProgressLink {
  return {
    commands: ['/courses', cohortId, 'students', studentId, 'progress'],
    queryParams: returnTo ? { [RETURN_TO_QUERY_PARAM]: returnTo } : {},
  };
}

/**
 * The in-app path a `returnTo` parameter asks to go back to, or `undefined` when it is not one.
 * The parameter comes from the URL, so anything that could leave the app (another host, a scheme,
 * a protocol-relative `//host`) is refused, and the query and the fragment are dropped.
 *
 * @param raw value of the `returnTo` query parameter.
 */
export function safeReturnPath(raw: string | null | undefined): string | undefined {
  const path = raw?.split(/[?#]/)[0]?.trim();
  return path && /^\/(?![/\\])[^\s\\]*$/.test(path) ? path : undefined;
}
