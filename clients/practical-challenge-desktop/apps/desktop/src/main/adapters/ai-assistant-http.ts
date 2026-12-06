import { randomUUID } from 'node:crypto';
import {
  ASSESSMENT_CONTRACT_HEADER,
  ASSESSMENT_CONTRACT_VERSION,
  AUTHORIZATION_HEADER,
  REQUEST_ID_HEADER,
} from '@tpi/contracts';
import {
  AssistantError,
  assistantFailureFromProblem,
  parseAiBudgetHeaders,
  type AssistanceLevel,
  type AssistantErrorDetail,
  type NextTurnSource,
  type AiAssistantPort,
  type AssistantCompletion,
  type AssistantCompletionRequest,
  type AssistantStreamEvent,
} from '@tpi/core';
import { z } from 'zod';
import { AI_MAX_RESPONSE_BYTES, AI_MAX_STEP_BYTES } from './runner-protocol';
import { createSseParser, SseLimitError } from './sse-parser';
import { parseRetryAfter, readJson } from './session-api-http';

interface HttpAiAssistantDeps {
  readonly baseUrl: string;
  /** The session token, or `undefined` when the session is not the live one. */
  readonly token: (sessionId: string) => Promise<string | undefined>;
  readonly fetch?: typeof fetch;
  /**
   * Timeout of a phase 2 step. Default 300 s, the same bound as Practical and the gateway's SSE route.
   * A stream keeps its own 5-minute cap (the gateway's) unless set.
   */
  readonly timeoutMs?: number;
  readonly newRequestId?: () => string;
  /** How long a stream may stay open after its `end` event before the app closes it. Default 2 s. */
  readonly endGraceMs?: number;
}

export const IDEMPOTENCY_KEY_HEADER = 'Idempotency-Key';
export const AI_TURN_ID_HEADER = 'X-AI-Turn-Id';
/** Timeout de un paso fase 2: alineado con Practical y con la ruta SSE del gateway (300 s). */
export const DEFAULT_TIMEOUT_MS = 300_000;
/** Hard cap of an SSE step: the gateway closes the assessment stream route at 300 s. */
export const STREAM_TIMEOUT_MS = 5 * 60_000;
const CANCEL_TIMEOUT_MS = 5_000;
/** Longest SSE event data the app accepts from the platform. */
const MAX_EVENT_BYTES = 256 * 1024;
/**
 * Most bytes of one SSE stream. The bridge relays at most `AI_MAX_STEP_BYTES` of events to the IDE;
 * the wire also carries field names, comments and keep-alives, so the raw budget is twice that.
 */
const MAX_STREAM_BYTES = 2 * AI_MAX_STEP_BYTES;
/** `end` is the last event of a step: a peer that keeps the connection open after it is not waited for. */
const DEFAULT_END_GRACE_MS = 2_000;

/**
 * Reads the answer of a phase 2 step. Its limit is the largest answer the bridge can hand to the IDE
 * (`AI_MAX_RESPONSE_BYTES`), not the 64 KiB of the session API bodies: an `apply_patch` answer is
 * easily larger. Above the limit the step fails as `too-large`; anything that is not JSON is
 * `invalid-response`.
 */
async function readCompletion(response: Response): Promise<unknown> {
  const declared = response.headers.get('Content-Length');
  if (declared !== null && Number(declared) > AI_MAX_RESPONSE_BYTES) {
    await response.body?.cancel().catch(() => undefined);
    throw new AssistantError('too-large');
  }
  const reader = response.body?.getReader();
  if (reader === undefined) throw new AssistantError('invalid-response');
  const chunks: Uint8Array[] = [];
  let size = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.byteLength;
    if (size > AI_MAX_RESPONSE_BYTES) {
      await reader.cancel().catch(() => undefined);
      throw new AssistantError('too-large');
    }
    chunks.push(value);
  }
  try {
    return JSON.parse(Buffer.concat(chunks).toString('utf8')) as unknown;
  } catch {
    throw new AssistantError('invalid-response');
  }
}

const toolCallSchema = z.object({
  id: z.string().min(1),
  type: z.literal('function'),
  function: z.object({ name: z.string().min(1), arguments: z.string() }),
});

const completionSchema = z.object({
  id: z.string().min(1),
  object: z.literal('chat.completion'),
  created: z.number(),
  model: z.string(),
  choices: z
    .array(
      z.object({
        index: z.number().int().nonnegative(),
        message: z.object({
          role: z.literal('assistant'),
          content: z.string().nullable(),
          tool_calls: z.array(toolCallSchema).optional(),
        }),
        finish_reason: z.string().nullable(),
      }),
    )
    .min(1),
  usage: z
    .object({
      prompt_tokens: z.number(),
      completion_tokens: z.number(),
      total_tokens: z.number(),
    })
    .optional(),
});

const streamEventSchemas = {
  text_delta: z.object({ step_id: z.string(), text: z.string() }),
  tool_call: z.object({
    step_id: z.string(),
    tool_call: z.object({ id: z.string(), name: z.string(), arguments: z.string() }),
    allowed: z.boolean(),
  }),
  usage: z.object({
    step_id: z.string(),
    prompt_tokens: z.number(),
    completion_tokens: z.number(),
  }),
  end: z.object({ step_id: z.string(), finish_reason: z.string() }),
} as const;

/** Campos de Problem Details que lee la app: `code` y `params` (`reason`, `next_turn_source`, ...). */
interface ProblemFields {
  readonly code: unknown;
  readonly params: Record<string, unknown> | undefined;
  /** Only used to classify the failure: the text never travels to the student. */
  readonly text: string;
}

/** Lee `params` de un objeto de error, cuando es un objeto. */
function paramsOf(record: Record<string, unknown>): Record<string, unknown> | undefined {
  const params = record['params'];
  return params !== null && typeof params === 'object' && !Array.isArray(params)
    ? (params as Record<string, unknown>)
    : undefined;
}

const NEXT_TURN_SOURCES: readonly NextTurnSource[] = [
  'STUDENT_PRIMARY',
  'STUDENT_BACKUP',
  'SYSTEM',
  'NONE',
];
const ASSISTANCE_LEVELS: readonly AssistanceLevel[] = ['SOCRATIC_TUTOR', 'ASSISTED', 'AGENT'];

function nonNegativeInt(value: unknown): number | undefined {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0 ? value : undefined;
}

/** Lee el detalle de `params`; un valor fuera de tipo se descarta. */
function detailOf(params: Record<string, unknown> | undefined): AssistantErrorDetail | undefined {
  if (params === undefined) return undefined;
  const source = NEXT_TURN_SOURCES.find((value) => value === params['next_turn_source']);
  const assistance = ASSISTANCE_LEVELS.find((value) => value === params['assistance']);
  const usedTokens = nonNegativeInt(params['used_tokens']);
  const capTokens = nonNegativeInt(params['cap_tokens']);
  const detail: AssistantErrorDetail = {
    ...(source === undefined ? {} : { nextTurnSource: source }),
    ...(usedTokens === undefined ? {} : { usedTokens }),
    ...(capTokens === undefined ? {} : { capTokens }),
    ...(assistance === undefined ? {} : { assistance }),
  };
  return Object.keys(detail).length === 0 ? undefined : detail;
}

/** Reads the `code` extension and `params` of a Problem Details body, when there are. */
async function problemOf(response: Response): Promise<ProblemFields> {
  const body = await readJson(response);
  if (body === null || typeof body !== 'object' || Array.isArray(body)) {
    return { code: undefined, params: undefined, text: '' };
  }
  const record = body as Record<string, unknown>;
  const params = paramsOf(record);
  const reason = params?.['reason'];
  const text = ['title', 'detail', 'message']
    .map((key) => record[key])
    .filter((value): value is string => typeof value === 'string')
    .concat(typeof reason === 'string' ? [reason] : [])
    .join(' ')
    .slice(0, 500);
  return { code: record['code'], params, text };
}

async function failureOf(response: Response): Promise<AssistantError> {
  const retryAfter = parseRetryAfter(response.headers.get('Retry-After'), Date.now());
  const problem = await problemOf(response);
  const code = assistantFailureFromProblem(
    response.status,
    problem.code,
    problem.params?.['reason'],
    problem.text,
    problem.params,
  );
  return new AssistantError(code, retryAfter, detailOf(problem.params));
}

/** Forma del evento SSE `error` del contrato 3.6; los `params` se validan campo a campo. */
const streamErrorSchema = z.object({
  status: z.number().optional(),
  code: z.string().optional(),
  params: z.record(z.string(), z.unknown()).optional(),
});

/**
 * Failure de un evento SSE `error`. Sin datos legibles, o sin `code` ni `status`, es `upstream` como
 * antes; el resto se mapea por `code` y `reason`.
 */
function streamErrorOf(data: unknown): AssistantError {
  const parsed = streamErrorSchema.safeParse(data);
  if (!parsed.success) return new AssistantError('upstream');
  const { status, code, params } = parsed.data;
  const failure = assistantFailureFromProblem(
    status ?? 502,
    code,
    params?.['reason'],
    undefined,
    params,
  );
  // The response was already 200: a size rejection is only trusted when the platform names it by code.
  const sizeFailure = failure === 'conversation-too-long' || failure === 'request-rejected';
  const named = code === 'ai-conversation-too-long' || code === 'ai-request-rejected';
  if (sizeFailure && !named) return new AssistantError('upstream');
  return new AssistantError(failure, undefined, detailOf(params));
}

/** Parsea el `data` de un evento SSE; un `error` ilegible se deja pasar como `undefined`. */
function parseEventData(event: string, data: string): unknown {
  try {
    return JSON.parse(data) as unknown;
  } catch {
    if (event === 'error') return undefined;
    throw new AssistantError('invalid-response');
  }
}

/** Maps a parsed SSE event of contract 3.6 to the port's event; `undefined` for unknown events. */
function toStreamEvent(event: string, data: unknown): AssistantStreamEvent | undefined {
  switch (event) {
    case 'text_delta': {
      const parsed = streamEventSchemas.text_delta.safeParse(data);
      if (!parsed.success) throw new AssistantError('invalid-response');
      return { type: 'text_delta', stepId: parsed.data.step_id, text: parsed.data.text };
    }
    case 'tool_call': {
      const parsed = streamEventSchemas.tool_call.safeParse(data);
      if (!parsed.success) throw new AssistantError('invalid-response');
      return {
        type: 'tool_call',
        stepId: parsed.data.step_id,
        toolCall: parsed.data.tool_call,
        allowed: parsed.data.allowed,
      };
    }
    case 'usage': {
      const parsed = streamEventSchemas.usage.safeParse(data);
      if (!parsed.success) throw new AssistantError('invalid-response');
      return {
        type: 'usage',
        stepId: parsed.data.step_id,
        promptTokens: parsed.data.prompt_tokens,
        completionTokens: parsed.data.completion_tokens,
      };
    }
    case 'end': {
      const parsed = streamEventSchemas.end.safeParse(data);
      if (!parsed.success) throw new AssistantError('invalid-response');
      return { type: 'end', stepId: parsed.data.step_id, finishReason: parsed.data.finish_reason };
    }
    case 'error':
      throw streamErrorOf(data);
    default:
      // Unknown events are ignored so the platform can add some without breaking the app.
      return undefined;
  }
}

/**
 * Main-process transport of contract 3.6. The session token is read at send time and added here (the
 * IDE never sees it), redirects are refused, and no upstream body is ever returned to the IDE: only
 * the validated answer or a categorised {@link AssistantError}.
 */
export function createHttpAiAssistant(deps: HttpAiAssistantDeps): AiAssistantPort {
  const doFetch = deps.fetch ?? fetch;
  const newRequestId = deps.newRequestId ?? randomUUID;
  const pathOf = (sessionId: string): string =>
    `${deps.baseUrl}/api/practical-challenge/assessment/sessions/${encodeURIComponent(sessionId)}/ai/completions`;

  const headersOf = (
    token: string,
    request: AssistantCompletionRequest,
    accept: string,
  ): Record<string, string> => ({
    Accept: accept,
    'Content-Type': 'application/json',
    [ASSESSMENT_CONTRACT_HEADER]: ASSESSMENT_CONTRACT_VERSION,
    [AUTHORIZATION_HEADER]: `Bearer ${token}`,
    [REQUEST_ID_HEADER]: newRequestId(),
    [IDEMPOTENCY_KEY_HEADER]: request.stepId,
    ...(request.turnId === undefined ? {} : { [AI_TURN_ID_HEADER]: request.turnId }),
  });

  async function post(
    request: AssistantCompletionRequest,
    accept: string,
    signal: AbortSignal,
  ): Promise<Response> {
    const token = await deps.token(request.sessionId);
    if (token === undefined) throw new AssistantError('session-ended');
    try {
      return await doFetch(pathOf(request.sessionId), {
        method: 'POST',
        redirect: 'error',
        headers: headersOf(token, request, accept),
        body: JSON.stringify(request.body),
        signal,
      });
    } catch (error) {
      if (signal.aborted && !(error instanceof Error && error.name === 'TimeoutError')) {
        throw new AssistantError('cancelled');
      }
      throw new AssistantError(
        error instanceof Error && error.name === 'TimeoutError' ? 'timeout' : 'unavailable',
      );
    }
  }

  return {
    async complete(request, signal) {
      const timeout = AbortSignal.timeout(deps.timeoutMs ?? DEFAULT_TIMEOUT_MS);
      const response = await post(
        request,
        'application/json',
        signal === undefined ? timeout : AbortSignal.any([signal, timeout]),
      );
      if (!response.ok) throw await failureOf(response);
      let body: unknown;
      try {
        body = await readCompletion(response);
      } catch (error) {
        if (error instanceof AssistantError) throw error;
        if (signal?.aborted === true) throw new AssistantError('cancelled');
        throw new AssistantError(
          error instanceof Error && error.name === 'TimeoutError' ? 'timeout' : 'unavailable',
        );
      }
      const parsed = completionSchema.safeParse(body);
      if (!parsed.success) throw new AssistantError('invalid-response');
      const budget = parseAiBudgetHeaders(response.headers);
      return (
        budget === undefined ? parsed.data : { ...parsed.data, budget }
      ) as AssistantCompletion;
    },

    async stream(request, onEvent, signal) {
      const response = await post(
        request,
        'text/event-stream',
        AbortSignal.any([signal, AbortSignal.timeout(deps.timeoutMs ?? STREAM_TIMEOUT_MS)]),
      );
      if (!response.ok) throw await failureOf(response);
      const reader = response.body?.getReader();
      if (reader === undefined) throw new AssistantError('invalid-response');
      // The budget travels in the headers, so it is known before the first event of the stream.
      const budget = parseAiBudgetHeaders(response.headers);
      if (budget !== undefined) onEvent({ type: 'budget', budget });
      const decoder = new TextDecoder();
      const progress = { ended: false };
      let closeAfterEnd: ReturnType<typeof setTimeout> | undefined;
      const parser = createSseParser(
        (event, data) => {
          // `end` is terminal: whatever the peer sends after it is not part of the step.
          if (progress.ended) return;
          const mapped = toStreamEvent(event, parseEventData(event, data));
          if (mapped === undefined) return;
          if (mapped.type === 'end') {
            progress.ended = true;
            // A well-behaved peer closes right away. One that keeps the connection open must not
            // turn a finished step into a timeout: after a short grace the app closes it itself.
            closeAfterEnd = setTimeout(() => {
              void reader.cancel().catch(() => undefined);
            }, deps.endGraceMs ?? DEFAULT_END_GRACE_MS);
          }
          onEvent(mapped);
        },
        MAX_EVENT_BYTES,
        MAX_STREAM_BYTES,
      );
      try {
        for (;;) {
          const { done, value } = await reader.read();
          if (done) break;
          parser.push(decoder.decode(value, { stream: true }));
        }
        parser.push(decoder.decode());
        parser.end();
      } catch (error) {
        await reader.cancel().catch(() => undefined);
        // The answer is complete once `end` arrived: a late failure of the connection changes nothing.
        if (!progress.ended) {
          if (error instanceof AssistantError) throw error;
          if (error instanceof SseLimitError) throw new AssistantError('too-large');
          if (signal.aborted) throw new AssistantError('cancelled');
          throw new AssistantError(
            error instanceof Error && error.name === 'TimeoutError' ? 'timeout' : 'unavailable',
          );
        }
      } finally {
        clearTimeout(closeAfterEnd);
      }
      // A stream that closes without its `end` event is incomplete: never read as finished.
      if (!progress.ended) throw new AssistantError(signal.aborted ? 'cancelled' : 'unavailable');
    },

    async cancel(sessionId, stepId) {
      const token = await deps.token(sessionId);
      if (token === undefined) return;
      try {
        const response = await doFetch(
          `${pathOf(sessionId)}/${encodeURIComponent(stepId)}/cancel`,
          {
            method: 'POST',
            redirect: 'error',
            headers: {
              Accept: 'application/json',
              [ASSESSMENT_CONTRACT_HEADER]: ASSESSMENT_CONTRACT_VERSION,
              [AUTHORIZATION_HEADER]: `Bearer ${token}`,
              [REQUEST_ID_HEADER]: newRequestId(),
            },
            signal: AbortSignal.timeout(CANCEL_TIMEOUT_MS),
          },
        );
        await response.body?.cancel();
      } catch {
        // Best effort: the step may be gone already, and the local stream is closed anyway.
      }
    },
  };
}
