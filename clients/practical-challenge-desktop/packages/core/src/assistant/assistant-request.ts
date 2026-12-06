import type {
  AssistantChatMessage,
  AssistantChatRequest,
  AssistantRole,
  AssistantToolCall,
  AssistantToolChoice,
  AssistantToolDefinition,
} from '../ports/ai-assistant';
import { AssistantError } from './assistant-errors';

/** The only model name the app sends; practical decides the real model per policy. */
export const AI_ASSISTANT_MODEL = 'tpi-assistant';

/** Largest request body the main process forwards (the runner.sock frame is 512 KiB in total). */
export const AI_ASSISTANT_MAX_BODY_BYTES = 400 * 1024;
/**
 * Most tokens one step may ask for. It is the per-turn budget of the server
 * (`app.assistant.max-tokens-per-turn`, 60 000 by default): a larger value could never be honoured.
 */
export const AI_ASSISTANT_MAX_TOKENS = 60_000;
const TOOL_CHOICE_MODES: readonly string[] = ['none', 'auto', 'required'];
const MAX_MESSAGES = 400;
const MAX_TOOLS = 128;
const MAX_ID_LENGTH = 128;
const MAX_NAME_LENGTH = 128;

const ROLES: readonly AssistantRole[] = ['system', 'user', 'assistant', 'tool'];
/** Keys of the frame the shim sends; anything else (a session id, a token...) is refused. */
const FRAME_KEYS: readonly string[] = ['step_id', 'turn_id', 'body'];
/** Keys of the OpenAI body that the endpoint of contract 3.6 accepts. */
const BODY_KEYS: readonly string[] = [
  'model',
  'stream',
  'messages',
  'tools',
  'tool_choice',
  'max_tokens',
  'temperature',
  'top_p',
  'stop',
];
const MESSAGE_KEYS: readonly string[] = ['role', 'content', 'name', 'tool_call_id', 'tool_calls'];

/** What the controller reads off a validated `ai` frame. */
export interface ParsedAssistantFrame {
  readonly stepId: string;
  readonly turnId?: string;
  readonly body: AssistantChatRequest;
}

const invalid = (): AssistantError => new AssistantError('invalid-request');

const isRecord = (value: unknown): value is Record<string, unknown> =>
  value !== null && typeof value === 'object' && !Array.isArray(value);

function idOf(value: unknown): string {
  if (typeof value !== 'string' || value.length === 0 || value.length > MAX_ID_LENGTH) {
    throw invalid();
  }
  if (!/^[A-Za-z0-9_.:-]+$/.test(value)) throw invalid();
  return value;
}

function onlyKeys(record: Record<string, unknown>, allowed: readonly string[]): void {
  if (Object.keys(record).some((key) => !allowed.includes(key))) throw invalid();
}

/** Text parts of an OpenAI content array are joined; any other part type (image...) is refused. */
function contentOf(value: unknown): string | null {
  if (value === null || typeof value === 'string') return value;
  if (!Array.isArray(value)) throw invalid();
  const texts: string[] = [];
  for (const part of value) {
    if (!isRecord(part) || part['type'] !== 'text' || typeof part['text'] !== 'string') {
      throw invalid();
    }
    texts.push(part['text']);
  }
  return texts.join('');
}

function toolCallOf(value: unknown): AssistantToolCall {
  if (!isRecord(value)) throw invalid();
  onlyKeys(value, ['id', 'type', 'function', 'index']);
  const fn = value['function'];
  if (value['type'] !== 'function' || !isRecord(fn)) throw invalid();
  onlyKeys(fn, ['name', 'arguments']);
  if (typeof fn['name'] !== 'string' || fn['name'].length > MAX_NAME_LENGTH) throw invalid();
  if (typeof fn['arguments'] !== 'string') throw invalid();
  return {
    id: idOf(value['id']),
    type: 'function',
    function: { name: fn['name'], arguments: fn['arguments'] },
  };
}

function messageOf(value: unknown): AssistantChatMessage {
  if (!isRecord(value)) throw invalid();
  onlyKeys(value, MESSAGE_KEYS);
  const role = ROLES.find((candidate) => candidate === value['role']);
  if (role === undefined) throw invalid();
  const content = contentOf(value['content'] ?? null);
  const toolCalls = value['tool_calls'];
  if (toolCalls !== undefined && (!Array.isArray(toolCalls) || role !== 'assistant')) {
    throw invalid();
  }
  if (content === null && toolCalls === undefined) throw invalid();
  if (role === 'tool' && typeof value['tool_call_id'] !== 'string') throw invalid();
  return {
    role,
    content,
    ...(typeof value['name'] === 'string' && value['name'].length <= MAX_NAME_LENGTH
      ? { name: value['name'] }
      : {}),
    ...(typeof value['tool_call_id'] === 'string'
      ? { tool_call_id: idOf(value['tool_call_id']) }
      : {}),
    ...(Array.isArray(toolCalls) ? { tool_calls: toolCalls.map(toolCallOf) } : {}),
  };
}

function toolOf(value: unknown): AssistantToolDefinition {
  if (!isRecord(value) || value['type'] !== 'function' || !isRecord(value['function'])) {
    throw invalid();
  }
  const fn = value['function'];
  if (typeof fn['name'] !== 'string' || fn['name'].length > MAX_NAME_LENGTH) throw invalid();
  return {
    type: 'function',
    function: {
      name: fn['name'],
      ...(typeof fn['description'] === 'string' ? { description: fn['description'] } : {}),
      ...(isRecord(fn['parameters']) ? { parameters: fn['parameters'] } : {}),
    },
  };
}

function finiteNumber(value: unknown): number {
  if (typeof value !== 'number' || !Number.isFinite(value)) throw invalid();
  return value;
}

/** A positive whole number of tokens, at most {@link AI_ASSISTANT_MAX_TOKENS}. */
function maxTokensOf(value: unknown): number {
  if (typeof value !== 'number' || !Number.isInteger(value)) throw invalid();
  if (value < 1 || value > AI_ASSISTANT_MAX_TOKENS) throw invalid();
  return value;
}

/**
 * `tool_choice` is `none`, `auto`, `required` or one function the same request declares in `tools`.
 * Nothing else is forwarded: the value is rebuilt, so no extra key rides along.
 */
function toolChoiceOf(
  value: unknown,
  tools: readonly AssistantToolDefinition[],
): AssistantToolChoice {
  if (typeof value === 'string') {
    const mode = TOOL_CHOICE_MODES.find((candidate) => candidate === value);
    if (mode === undefined) throw invalid();
    return mode as AssistantToolChoice;
  }
  if (!isRecord(value) || value['type'] !== 'function' || !isRecord(value['function'])) {
    throw invalid();
  }
  onlyKeys(value, ['type', 'function']);
  onlyKeys(value['function'], ['name']);
  const name = value['function']['name'];
  if (typeof name !== 'string' || !tools.some((tool) => tool.function.name === name)) {
    throw invalid();
  }
  return { type: 'function', function: { name } };
}

/**
 * Validates the request of an `ai` frame coming from the IDE (untrusted input). Unknown keys at the
 * frame, body or message level are refused, so the IDE can neither choose a session nor carry
 * credentials; the model is always replaced by {@link AI_ASSISTANT_MODEL}.
 * @throws AssistantError `invalid-request` or `too-large`
 */
export function parseAssistantFrame(request: unknown): ParsedAssistantFrame {
  if (!isRecord(request)) throw invalid();
  onlyKeys(request, FRAME_KEYS);
  const stepId = idOf(request['step_id']);
  const turnId = request['turn_id'] === undefined ? undefined : idOf(request['turn_id']);
  const raw = request['body'];
  if (!isRecord(raw)) throw invalid();
  onlyKeys(raw, BODY_KEYS);
  // The limit is in bytes: the UTF-8 size of the body, not its length in UTF-16 units.
  if (new TextEncoder().encode(JSON.stringify(raw)).length > AI_ASSISTANT_MAX_BODY_BYTES) {
    throw new AssistantError('too-large');
  }
  const messages = raw['messages'];
  if (!Array.isArray(messages) || messages.length === 0 || messages.length > MAX_MESSAGES) {
    throw invalid();
  }
  if (typeof raw['stream'] !== 'boolean') throw invalid();
  // Phase 3 keys the per-turn limits of the server by the turn: a streamed step must name it.
  if (raw['stream'] && turnId === undefined) throw invalid();
  const rawTools = raw['tools'];
  if (rawTools !== undefined && (!Array.isArray(rawTools) || rawTools.length > MAX_TOOLS)) {
    throw invalid();
  }
  const tools = rawTools === undefined ? undefined : (rawTools as unknown[]).map(toolOf);
  const stop = raw['stop'];
  if (
    stop !== undefined &&
    typeof stop !== 'string' &&
    !(Array.isArray(stop) && stop.every((item) => typeof item === 'string'))
  ) {
    throw invalid();
  }
  const body: AssistantChatRequest = {
    model: AI_ASSISTANT_MODEL,
    stream: raw['stream'],
    messages: messages.map(messageOf),
    ...(tools === undefined ? {} : { tools }),
    ...(raw['tool_choice'] === undefined
      ? {}
      : { tool_choice: toolChoiceOf(raw['tool_choice'], tools ?? []) }),
    ...(raw['max_tokens'] === undefined ? {} : { max_tokens: maxTokensOf(raw['max_tokens']) }),
    ...(raw['temperature'] === undefined ? {} : { temperature: finiteNumber(raw['temperature']) }),
    ...(raw['top_p'] === undefined ? {} : { top_p: finiteNumber(raw['top_p']) }),
    ...(stop === undefined ? {} : { stop }),
  };
  return { stepId, ...(turnId === undefined ? {} : { turnId }), body };
}
