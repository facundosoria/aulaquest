import { randomUUID } from 'node:crypto';
import {
  ASSESSMENT_CONTRACT_HEADER,
  ASSESSMENT_CONTRACT_VERSION,
  AUTHORING_LIMITS,
  AUTHORING_TOKEN_HEADER,
  CHALLENGE_API_BASE_PATH,
  REQUEST_ID_HEADER,
  authoringLaunchPath,
  authoringLaunchRequestToWire,
  authoringLaunchResponseFromWire,
  authoringLaunchResponseSchema,
  problemSlugOf,
  syncTemplatePath,
  templateSyncRequestToWire,
  templateSyncResponseFromWire,
  templateSyncResponseSchema,
} from '@tpi/contracts';
import type { ChallengeApiResult, ChallengeAuthoringApiPort } from '@tpi/core';
import { parseRetryAfter, readJson } from './session-api-http';

export interface HttpChallengeApiDeps {
  /** URL base del API Gateway sin barra final (configuración tipada). */
  readonly baseUrl: string;
  /** Base path de la API de desafíos; por defecto `CHALLENGE_API_BASE_PATH`. */
  readonly basePath?: string;
  readonly fetch?: typeof fetch;
  readonly timeoutMs?: number;
  readonly newRequestId?: () => string;
}

/**
 * `ChallengeAuthoringApiPort` sobre `fetch`, calcado de `createHttpSessionApi`: manda los headers
 * del contrato y el id de request, lleva el token de autoría solo en `X-Authoring-Token`, aplica
 * timeout, no sigue redirecciones, valida el cuerpo exitoso con los schemas del contrato y vuelve
 * valor todo fallo según el `type` del problem+json.
 *
 * Lo nuevo respecto del adapter de sesión: el cuerpo del REQUEST también tiene tope
 * (`AUTHORING_LIMITS.maxRequestBytes`); uno más grande no se envía. Solo
 * hay un POST de contenido (`POST /challenges/{id}/template/sync`, lo único que escribe la app) y el
 * launch, que es MOCK: el desafío ya llega creado en el canje.
 *
 * TODO: Etapa 2: reemplazar el token de autoría por identidad de persona con rol PROFESSOR por el
 * gateway (X-User-*), no el token de assessment.
 *
 * No loguea nada: cuerpos y tokens nunca llegan a un log.
 */
export function createHttpChallengeApi(deps: HttpChallengeApiDeps): ChallengeAuthoringApiPort {
  const doFetch = deps.fetch ?? fetch;
  const timeoutMs = deps.timeoutMs ?? 10_000;
  const newRequestId = deps.newRequestId ?? randomUUID;
  const basePath = deps.basePath ?? CHALLENGE_API_BASE_PATH;

  async function send<T>(
    path: string,
    init: { readonly token?: string; readonly body?: unknown },
    parse: (body: unknown) => T | undefined,
  ): Promise<ChallengeApiResult<T>> {
    const payload = init.body === undefined ? undefined : JSON.stringify(init.body);
    if (
      payload !== undefined &&
      Buffer.byteLength(payload, 'utf8') > AUTHORING_LIMITS.maxRequestBytes
    ) {
      return {
        ok: false,
        error: { kind: 'request-too-large', maxBytes: AUTHORING_LIMITS.maxRequestBytes },
      };
    }

    let response: Response;
    try {
      response = await doFetch(`${deps.baseUrl}${path}`, {
        method: 'POST',
        headers: {
          Accept: 'application/json',
          ...(payload === undefined ? {} : { 'Content-Type': 'application/json' }),
          [ASSESSMENT_CONTRACT_HEADER]: ASSESSMENT_CONTRACT_VERSION,
          [REQUEST_ID_HEADER]: newRequestId(),
          ...(init.token === undefined ? {} : { [AUTHORING_TOKEN_HEADER]: init.token }),
        },
        ...(payload === undefined ? {} : { body: payload }),
        signal: AbortSignal.timeout(timeoutMs),
        // Nunca se sigue una redirección: podría mandar el token a otro lado.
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
      const value = parse(body);
      return value === undefined
        ? { ok: false, error: { kind: 'invalid-response' } }
        : { ok: true, value };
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
  }

  const bySchema =
    <T>(schema: { safeParse(input: unknown): { success: true; data: T } | { success: false } }) =>
    (body: unknown): T | undefined => {
      const parsed = schema.safeParse(body);
      return parsed.success ? parsed.data : undefined;
    };

  return {
    launch: (request) =>
      send(authoringLaunchPath(basePath), { body: authoringLaunchRequestToWire(request) }, (body) =>
        bySchema(authoringLaunchResponseSchema)(authoringLaunchResponseFromWire(body)),
      ),
    syncTemplate: (credentials, challengeId, request) =>
      send(
        syncTemplatePath(challengeId, basePath),
        { token: credentials.token, body: templateSyncRequestToWire(request) },
        (body) => bySchema(templateSyncResponseSchema)(templateSyncResponseFromWire(body)),
      ),
  };
}
