import { canonicalizeJcs } from '@tpi/contracts';

/** Where the attempt key came from (design section 3). */
export type AttemptKeySource = 'exchange' | 'session-fallback';

export interface AttemptIdentity {
  /** `a-<attemptId>` when the exchange carries the attempt id, otherwise `s-<sessionId>`. */
  readonly key: string;
  readonly source: AttemptKeySource;
  /** `tpi-ws-<key>`: the name the attempt's workspace volume will have (the new backing volume adds `.data`; labelled legacy `-data` backings are reused). */
  readonly workspaceVolume: string;
}

/**
 * An attempt id is used inside a Docker resource name and a label, so it is only trusted when it is
 * plain when short: 1 to 36 characters, starting with a letter or a digit. Longer ids are hashed
 * with the injected SHA-256 function, retaining attempt identity across sessions. Unsafe short ids
 * use the session fallback; ordinary existing attempt keys and workspace names remain unchanged.
 */
const ATTEMPT_ID_PATTERN = /^[A-Za-z0-9][A-Za-z0-9_-]*$/;

export const workspaceVolumeName = (attemptKey: string): string => `tpi-ws-${attemptKey}`;

/**
 * The workspace identity of a paired session (DSK-017). When the exchange carries `attempt_id` (design
 * D8) the same attempt keeps the same key, and so the same workspace. A backend that does not send it
 * yet leaves the key following the SESSION, so a new pairing opens a new workspace.
 */
export function deriveAttemptIdentity(
  input: {
    readonly sessionId: string;
    readonly attemptId?: string | undefined;
  },
  hashText?: (text: string) => string,
): AttemptIdentity {
  const { attemptId } = input;
  if (attemptId !== undefined && (attemptId.length > 36 || ATTEMPT_ID_PATTERN.test(attemptId))) {
    let key = `a-${attemptId}`;
    if (attemptId.length > 36) {
      const hash = hashText?.(attemptId);
      if (hash === undefined || !/^[0-9a-f]{64}$/.test(hash)) {
        throw new RangeError('A long attempt id requires a SHA-256 hash function.');
      }
      // 160 bits, with a prefix longer than any raw 36-character id: no raw/hash namespace overlap.
      key = `a-h-${hash.slice(0, 40)}`;
    }
    return { key, source: 'exchange', workspaceVolume: workspaceVolumeName(key) };
  }
  const key = `s-${input.sessionId}`;
  return { key, source: 'session-fallback', workspaceVolume: workspaceVolumeName(key) };
}

/**
 * `stackHash` of `ENV_REPORTED` ([CON-101]): the lowercase hex SHA-256 of the RFC 8785 canonical JSON
 * of the stack AS DELIVERED (the snake_case object of the exchange, `stackWire`), never of the lossy
 * parsed model. `hashText` hashes the UTF-8 bytes of a string; the core has no crypto of its own.
 * Throws `JcsError` for a value that is not JSON data.
 */
export function stackHashOf(stackWire: unknown, hashText: (text: string) => string): string {
  return hashText(canonicalizeJcs(stackWire));
}
