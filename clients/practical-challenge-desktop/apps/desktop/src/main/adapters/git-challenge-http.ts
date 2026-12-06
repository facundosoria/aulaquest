import {
  ASSESSMENT_CONTRACT_HEADER,
  ASSESSMENT_CONTRACT_VERSION,
  AUTHORIZATION_HEADER,
  gitChallengeFromWire,
  gitChallengePath,
  gitChallengeSchema,
  problemSlugOf,
} from '@tpi/contracts';
import type { GitChallengeApiPort, SessionApiResult } from '@tpi/core';
import type { GitChallenge } from '@tpi/contracts';
import { parseRetryAfter, readJson } from './session-api-http';

export interface HttpGitChallengeDeps {
  /** API Gateway base URL without a trailing slash (typed config). */
  readonly baseUrl: string;
  readonly fetch?: typeof fetch;
  readonly timeoutMs?: number;
}

/**
 * `GitChallengeApiPort` over `fetch`: asks the assessment proxy for a single-use device-proof
 * challenge of one session. This private Git v2 route uses the assessment Bearer credential.
 */
export function createHttpGitChallengeApi(deps: HttpGitChallengeDeps): GitChallengeApiPort {
  const doFetch = deps.fetch ?? fetch;
  const timeoutMs = deps.timeoutMs ?? 10_000;

  return {
    async challenge(credentials): Promise<SessionApiResult<GitChallenge>> {
      let response: Response;
      try {
        response = await doFetch(`${deps.baseUrl}${gitChallengePath(credentials.sessionId)}`, {
          method: 'POST',
          headers: {
            Accept: 'application/json',
            [ASSESSMENT_CONTRACT_HEADER]: ASSESSMENT_CONTRACT_VERSION,
            [AUTHORIZATION_HEADER]: `Bearer ${credentials.token}`,
          },
          signal: AbortSignal.timeout(timeoutMs),
          // The challenge route never redirects; following one could send the token elsewhere.
          redirect: 'error',
        });
      } catch (error) {
        return {
          ok: false,
          error: {
            kind: 'network',
            timedOut: error instanceof Error && error.name === 'TimeoutError',
          },
        };
      }

      const body = await readJson(response);
      if (response.ok) {
        const parsed = gitChallengeSchema.safeParse(gitChallengeFromWire(body));
        return parsed.success
          ? { ok: true, value: parsed.data }
          : { ok: false, error: { kind: 'invalid-response' } };
      }
      const slug = problemSlugOf(body);
      const retryAfterSec = parseRetryAfter(response.headers.get('Retry-After'), Date.now());
      return {
        ok: false,
        error: {
          kind: 'problem',
          status: response.status,
          ...(slug === undefined ? {} : { slug }),
          ...(retryAfterSec === undefined ? {} : { retryAfterSec }),
        },
      };
    },
  };
}
