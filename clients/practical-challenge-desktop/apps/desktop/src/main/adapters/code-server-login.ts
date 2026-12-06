import { PortError } from '@tpi/core';

export interface EditorSessionCookie {
  readonly name: string;
  readonly value: string;
}

const COOKIE_NAME = 'code-server-session';

export type FetchLike = (
  input: string,
  init: { method: string; headers: Record<string, string>; body: string; redirect: 'manual' },
) => Promise<{ status: number; headers: { getSetCookie(): string[] } }>;

/**
 * Performs the code-server password login from the main process and returns the session cookie,
 * so the student never types the per-session secret (IDE-016). The secret goes in the request
 * body to the loopback editor only and is never logged.
 *
 * code-server answers a correct password with a redirect and `Set-Cookie`, a wrong one with the
 * login page again and no cookie.
 */
export async function loginToCodeServer(
  editorUrl: string,
  secret: string,
  fetchImpl: FetchLike = fetch,
): Promise<EditorSessionCookie> {
  const base = new URL(editorUrl);
  if (base.hostname !== '127.0.0.1' && base.hostname !== 'localhost') {
    throw new PortError('denied', 'The editor login is only allowed against a loopback address.');
  }
  let response;
  try {
    response = await fetchImpl(new URL('login', base).href, {
      method: 'POST',
      headers: { 'content-type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({ password: secret }).toString(),
      redirect: 'manual',
    });
  } catch (cause) {
    throw new PortError('unavailable', 'The editor did not answer the login request.', { cause });
  }
  for (const header of response.headers.getSetCookie()) {
    const pair = header.split(';', 1)[0] ?? '';
    const separator = pair.indexOf('=');
    if (separator > 0 && pair.slice(0, separator).trim() === COOKIE_NAME) {
      return { name: COOKIE_NAME, value: pair.slice(separator + 1).trim() };
    }
  }
  throw new PortError(
    'denied',
    `The editor rejected the session secret (HTTP ${String(response.status)}).`,
  );
}
