/**
 * Session ids name every Docker resource the app creates (`tpi-<kind>-<id>`), so they must be
 * safe inside a Docker name: alphanumerics plus `_.-`, starting with an alphanumeric.
 */
export const SESSION_ID_PATTERN = /^[A-Za-z0-9][A-Za-z0-9_.-]{0,40}$/;

export function isValidSessionId(value: string): boolean {
  return SESSION_ID_PATTERN.test(value);
}

/**
 * uid:gid of the student inside every container and volume: files a toolchain writes stay
 * editable from the IDE, and no container the app creates runs as root (IDE-002, RUN-004).
 */
export const STUDENT_USER = '1000:1000';
