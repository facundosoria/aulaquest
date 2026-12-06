import { randomUUID } from 'node:crypto';
import {
  ASSESSMENT_CONTRACT_HEADER,
  ASSESSMENT_CONTRACT_VERSION,
  AUTHORIZATION_HEADER,
  REQUEST_ID_HEADER,
  sqlAssessmentPath,
  sqlGitAttemptViewSchema,
  sqlRunSchema,
  type SqlGitAttemptView,
  type SqlRun,
} from '@tpi/contracts';
import { parseRetryAfter } from './session-api-http';
import { SqlAttemptHttpError } from './sql-http-error';

/**
 * Practical cola la prueba de forma síncrona: el cliente espera más que los 3 s del motor SQL y menos que
 * nada infinito. Un corte del cliente no pierde el texto del editor ni el commit.
 */
export const SQL_REQUEST_TIMEOUT_MS = 65_000;

/** Tope de lo que se lee de una respuesta: un servidor roto no hace que la app guarde megabytes. */
const MAX_BODY_BYTES = 2 * 1024 * 1024;

export interface SqlAssessmentHttpOptions {
  readonly baseUrl: string;
  /**
   * Token de assessment de la sesión (el que renueva `SessionController.tokens`). Sin token no se llama a
   * nada: falla cerrado. Nunca un token de persona, ni un M2M, ni cabeceras `X-User-*`.
   */
  readonly sessionToken: () => Promise<string | undefined>;
  readonly fetch?: typeof fetch;
  readonly timeoutMs?: number;
  readonly newRequestId?: () => string;
}

/** Las rutas SQL del intento bajo el namespace assessment. Sandbox queda siempre detrás de Practical. */
export function createSqlAssessmentHttp(options: SqlAssessmentHttpOptions) {
  const doFetch = options.fetch ?? fetch;
  const baseUrl = options.baseUrl.replace(/\/+$/, '');
  const newRequestId = options.newRequestId ?? randomUUID;

  async function request<T>(
    attemptId: string,
    suffix: string,
    method: 'GET' | 'POST',
    schema: { parse(value: unknown): T },
    body?: unknown,
  ): Promise<T> {
    const token = await options.sessionToken();
    if (token === undefined || token.length === 0) throw new SqlAttemptHttpError(0);
    let response: Response;
    try {
      response = await doFetch(`${baseUrl}${sqlAssessmentPath(attemptId)}${suffix}`, {
        method,
        headers: {
          Accept: 'application/json',
          [AUTHORIZATION_HEADER]: `Bearer ${token}`,
          [ASSESSMENT_CONTRACT_HEADER]: ASSESSMENT_CONTRACT_VERSION,
          [REQUEST_ID_HEADER]: newRequestId(),
          ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
        },
        ...(body === undefined ? {} : { body: JSON.stringify(body) }),
        signal: AbortSignal.timeout(options.timeoutMs ?? SQL_REQUEST_TIMEOUT_MS),
        redirect: 'error',
      });
    } catch {
      throw new SqlAttemptHttpError(0);
    }
    if (!response.ok) {
      throw new SqlAttemptHttpError(
        response.status,
        parseRetryAfter(response.headers.get('Retry-After'), Date.now()),
      );
    }
    if (response.status === 204) return schema.parse(null);
    const text = await response.text();
    if (text.length > MAX_BODY_BYTES) throw new SqlAttemptHttpError(0);
    try {
      return schema.parse(JSON.parse(text) as unknown);
    } catch {
      throw new SqlAttemptHttpError(0);
    }
  }

  return {
    view: (attemptId: string): Promise<SqlGitAttemptView> =>
      request(attemptId, '', 'GET', sqlGitAttemptViewSchema),
    run: (attemptId: string, sql: string): Promise<SqlRun> =>
      request(attemptId, '/run', 'POST', sqlRunSchema, { sql }),
    cancel: (attemptId: string): Promise<void> =>
      request(attemptId, '/cancel', 'POST', { parse: () => undefined }),
  };
}

export type SqlAssessmentHttp = ReturnType<typeof createSqlAssessmentHttp>;
