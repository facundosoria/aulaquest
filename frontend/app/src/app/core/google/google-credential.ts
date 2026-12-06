/**
 * Reads the address inside a Google ID token. It is used only to decide
 * whether to show a notice before sending the token: the backend verifies the
 * token's signature, audience and expiry, and never trusts this value.
 *
 * @param credential the ID token Google returned
 * @returns the address in lowercase, or `null` when the token is not readable
 */
export function emailOfCredential(credential: string): string | null {
  const payload = credential.split('.')[1];
  if (!payload) return null;
  try {
    const base64 = payload.replace(/-/g, '+').replace(/_/g, '/');
    const padded = base64.padEnd(base64.length + ((4 - (base64.length % 4)) % 4), '=');
    const bytes = Uint8Array.from(atob(padded), char => char.charCodeAt(0));
    const claims = JSON.parse(new TextDecoder().decode(bytes)) as { email?: unknown };
    return typeof claims.email === 'string' ? claims.email.trim().toLowerCase() : null;
  } catch {
    return null;
  }
}
