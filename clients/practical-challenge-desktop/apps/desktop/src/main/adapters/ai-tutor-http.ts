import { randomUUID } from 'node:crypto';
import {
  ASSESSMENT_CONTRACT_HEADER,
  ASSESSMENT_CONTRACT_VERSION,
  AUTHORIZATION_HEADER,
} from '@tpi/contracts';
import { TutorError, type AiTutorPort, type TutorErrorCode } from '@tpi/core';
import { z } from 'zod';
import { parseRetryAfter, readJson } from './session-api-http';

interface HttpAiTutorDeps {
  readonly baseUrl: string;
  readonly token: (sessionId: string) => Promise<string | undefined>;
  readonly fetch?: typeof fetch;
  readonly timeoutMs?: number;
}

const responseSchema = z.object({
  message: z.string().trim().min(1),
  state: z.enum(['completed', 'blocked', 'unavailable']),
  conversation_id: z.string().min(1),
});

const MAX_MATERIAL_ID_LENGTH = 128;
const materialsSchema = z.object({
  items: z.array(
    z.object({
      id: z.string().min(1).max(MAX_MATERIAL_ID_LENGTH),
      name: z.string(),
    }),
  ),
});

const openingSchema = z.object({
  conversation_id: z.string().min(1).optional(),
  welcome_message: z.string().optional(),
});

function failureCode(status: number): TutorErrorCode {
  if (status === 401 || status === 409 || status === 410) return 'session-ended';
  if (status === 403) return 'denied';
  if (status === 429) return 'rate-limited';
  if (status === 408 || status === 504) return 'timeout';
  if (status === 422) return 'invalid-selection';
  if (status === 400) return 'invalid-message';
  return 'unavailable';
}

/** Main-process transport: credentials are read at send time and redirects are refused. */
export function createHttpAiTutor(deps: HttpAiTutorDeps): AiTutorPort {
  const headers = (token: string, json: boolean): Record<string, string> => ({
    Accept: 'application/json',
    ...(json ? { 'Content-Type': 'application/json' } : {}),
    [ASSESSMENT_CONTRACT_HEADER]: ASSESSMENT_CONTRACT_VERSION,
    [AUTHORIZATION_HEADER]: `Bearer ${token}`,
    'X-Request-Id': randomUUID(),
  });
  return {
    /**
     * Wire contract (isolated here): POST .../ai/conversation, empty body, idempotent; returns
     * `{ conversation_id?, welcome_message? }`. The welcome is only present on first creation.
     */
    async openConversation(sessionId) {
      const token = await deps.token(sessionId);
      if (token === undefined) throw new TutorError('session-ended');
      let response: Response;
      try {
        response = await (deps.fetch ?? fetch)(
          `${deps.baseUrl}/api/practical-challenge/assessment/sessions/${encodeURIComponent(sessionId)}/ai/conversation`,
          {
            method: 'POST',
            redirect: 'error',
            headers: headers(token, false),
            signal: AbortSignal.timeout(Math.min(deps.timeoutMs ?? 10_000, 10_000)),
          },
        );
      } catch (error) {
        throw new TutorError(
          error instanceof Error && error.name === 'TimeoutError' ? 'timeout' : 'unavailable',
        );
      }
      if (!response.ok) {
        await response.body?.cancel();
        throw new TutorError(failureCode(response.status));
      }
      const parsed = openingSchema.safeParse(await readJson(response));
      if (!parsed.success) throw new TutorError('invalid-response');
      return {
        conversationId: parsed.data.conversation_id,
        welcomeMessage: parsed.data.welcome_message,
      };
    },
    /**
     * Wire contract (isolated here): GET .../ai/materials with the session token; the attempt and
     * the learner come from the token. Returns `{ items: [{ id, name }] }`.
     */
    async listMaterials(sessionId) {
      const token = await deps.token(sessionId);
      if (token === undefined) throw new TutorError('session-ended');
      let response: Response;
      try {
        response = await (deps.fetch ?? fetch)(
          `${deps.baseUrl}/api/practical-challenge/assessment/sessions/${encodeURIComponent(sessionId)}/ai/materials`,
          {
            method: 'GET',
            redirect: 'error',
            headers: headers(token, false),
            signal: AbortSignal.timeout(Math.min(deps.timeoutMs ?? 10_000, 10_000)),
          },
        );
      } catch (error) {
        throw new TutorError(
          error instanceof Error && error.name === 'TimeoutError' ? 'timeout' : 'unavailable',
        );
      }
      if (!response.ok) {
        await response.body?.cancel();
        throw new TutorError(failureCode(response.status));
      }
      const parsed = materialsSchema.safeParse(await readJson(response));
      if (!parsed.success) throw new TutorError('invalid-response');
      return parsed.data.items.map((item) => ({ id: item.id, name: item.name }));
    },
    async ask(request) {
      const token = await deps.token(request.sessionId);
      if (token === undefined) throw new TutorError('session-ended');
      let response: Response;
      try {
        response = await (deps.fetch ?? fetch)(
          `${deps.baseUrl}/api/practical-challenge/assessment/sessions/${encodeURIComponent(request.sessionId)}/ai/messages`,
          {
            method: 'POST',
            redirect: 'error',
            headers: {
              Accept: 'application/json',
              'Content-Type': 'application/json',
              [ASSESSMENT_CONTRACT_HEADER]: ASSESSMENT_CONTRACT_VERSION,
              [AUTHORIZATION_HEADER]: `Bearer ${token}`,
              'X-Request-Id': randomUUID(),
            },
            body: JSON.stringify({
              content: request.message,
              client_request_id: request.clientRequestId,
              ...(request.documentIds === undefined || request.documentIds.length === 0
                ? {}
                : { document_ids: request.documentIds }),
            }),
            signal: AbortSignal.timeout(deps.timeoutMs ?? 55_000),
          },
        );
      } catch (error) {
        throw new TutorError(
          error instanceof Error && error.name === 'TimeoutError' ? 'timeout' : 'unavailable',
        );
      }
      if (!response.ok) {
        if (response.status === 409) {
          const problem = z.object({
            type: z.literal('https://tpi.utn.frc/errors/tutor-result-uncertain'),
          });
          if (problem.safeParse(await readJson(response)).success) {
            throw new TutorError('result-uncertain');
          }
        } else if (response.status === 403) {
          const body = await readJson(response);
          const code =
            body !== null && typeof body === 'object' && !Array.isArray(body)
              ? ((body as Record<string, unknown>)['code'] ??
                (body as Record<string, unknown>)['errorCode'])
              : undefined;
          if (code === 'TUTOR_DISABLED') {
            throw new TutorError('disabled');
          }
        } else {
          await response.body?.cancel();
        }
        throw new TutorError(
          failureCode(response.status),
          parseRetryAfter(response.headers.get('Retry-After'), Date.now()),
        );
      }
      const parsed = responseSchema.safeParse(await readJson(response));
      if (!parsed.success) throw new TutorError('invalid-response');
      return {
        message: parsed.data.message,
        state: parsed.data.state,
        conversationId: parsed.data.conversation_id,
      };
    },
  };
}
