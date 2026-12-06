/** A token usage report, when the stream carries one. */
export interface ChatTokens {
  readonly inputTokens: number;
  readonly outputTokens: number;
}

/** What the administrator chat of llm-service streams. */
export type ChatStreamEvent =
  | { readonly type: 'delta'; readonly text: string }
  | { readonly type: 'done'; readonly tokens?: ChatTokens }
  | { readonly type: 'error'; readonly message: string };

/** What the SSE parser read and what is left for the next chunk. */
export interface ParsedSse {
  readonly events: readonly ChatStreamEvent[];
  readonly rest: string;
  /** Type of the last event read (or of the previous chunk), so text-only blocks can continue it. */
  readonly lastType: ChatStreamEvent['type'] | null;
}

/** Longest test message a chat accepts, front and service alike. */
export const MAX_CHAT_MESSAGE_LENGTH = 2000;

/** A message was empty: the chat never reaches llm-service. */
export class EmptyChatMessageError extends Error {
  constructor() {
    super('The chat message is empty');
    this.name = 'EmptyChatMessageError';
  }
}

/** A message is longer than the chat accepts: it never reaches llm-service. */
export class LongChatMessageError extends Error {
  constructor(readonly maxLength: number) {
    super(`The chat message is longer than ${maxLength} characters`);
    this.name = 'LongChatMessageError';
  }
}

const EVENT_BOUNDARY = /\r?\n\r?\n/;
const EVENT_FIELD = 'event:';
const DATA_FIELD = 'data:';

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null;

const tokenCount = (value: unknown): number | undefined =>
  typeof value === 'number' && Number.isInteger(value) && value >= 0 ? value : undefined;

/**
 * @param line a complete SSE field line
 * @param field the field it declares, colon included
 * @returns its value, without the single space the format allows after the colon
 */
function fieldValue(line: string, field: string): string {
  const value = line.slice(field.length);
  return value.startsWith(' ') ? value.slice(1) : value;
}

/**
 * Reads the token usage of a `done` event. llm-service sends no usage today, so a `done` with an
 * empty payload simply carries none; the tolerant read keeps working if it starts sending it.
 *
 * @param payload data of the event
 * @returns the usage, or undefined when the event carries none
 */
function tokensOf(payload: string): ChatTokens | undefined {
  if (!payload.trim()) {
    return undefined;
  }
  try {
    const value: unknown = JSON.parse(payload);
    if (!isRecord(value)) {
      return undefined;
    }
    const inputTokens = tokenCount(value['inputTokens'] ?? value['input_tokens']);
    const outputTokens = tokenCount(value['outputTokens'] ?? value['output_tokens']);
    return inputTokens !== undefined && outputTokens !== undefined
      ? { inputTokens, outputTokens }
      : undefined;
  } catch {
    return undefined;
  }
}

/**
 * A `delta` carries the provider text as-is. It is read as a JSON envelope only when it clearly
 * is one (an object with a `text` string), so a reply that happens to be JSON keeps its text.
 *
 * @param payload data of the event
 * @returns the text of the delta
 */
function deltaText(payload: string): string {
  try {
    const value: unknown = JSON.parse(payload);
    if (isRecord(value) && typeof value['text'] === 'string') {
      return value['text'];
    }
  } catch {
    // The common case: the provider text is not JSON.
  }
  return payload;
}

/**
 * `event` is one of the stream's events, `comment` a block of `:` lines and `blank` the extra
 * newline of a run of three or more, which the boundary regex leaves empty between blocks.
 */
type SseBlockKind = 'event' | 'comment' | 'text' | 'blank';

/** One SSE block split into its fields, before deciding whether it is an event at all. */
interface SseBlock {
  readonly kind: SseBlockKind;
  /** The `event:` name, or null when the block has no such field. */
  readonly name: string | null;
  readonly data: readonly string[];
  /** The block as it arrived, so a block that is only text can be kept verbatim. */
  readonly raw: string;
}

/**
 * Reads one block. Only a block that starts with `event:` is an event: llm-service always names
 * them, so a provider answer that continues after a blank line and happens to contain a line such
 * as `data:` or `event:` is not swallowed as if it were protocol.
 *
 * @param block one complete SSE block, without its blank line
 * @returns the block and its fields
 */
function readBlock(block: string): SseBlock {
  if (!block) {
    return { kind: 'blank', name: null, data: [], raw: block };
  }
  const lines = block.split(/\r?\n/);
  const content = lines.filter(line => line.length > 0);
  if (!content[0]?.startsWith(EVENT_FIELD)) {
    return content.every(line => line.startsWith(':'))
      ? { kind: 'comment', name: null, data: [], raw: block }
      : { kind: 'text', name: null, data: [], raw: block };
  }
  let name: string | null = null;
  const data: string[] = [];
  for (const line of lines) {
    if (line.startsWith(EVENT_FIELD)) {
      name = fieldValue(line, EVENT_FIELD);
    } else if (line.startsWith(DATA_FIELD)) {
      data.push(fieldValue(line, DATA_FIELD));
    }
  }
  return { kind: 'event', name, data, raw: block };
}

/**
 * @param block the fields of one event block
 * @returns the event it describes, or null for unknown events
 */
function toEvent(block: SseBlock): ChatStreamEvent | null {
  const payload = block.data.join('\n');
  switch (block.name) {
    case 'delta':
      return { type: 'delta', text: deltaText(payload) };
    case 'done': {
      const tokens = tokensOf(payload);
      return tokens ? { type: 'done', tokens } : { type: 'done' };
    }
    case 'error':
      return { type: 'error', message: payload };
    default:
      return null;
  }
}

/**
 * Reads the events of an SSE stream that arrives in chunks. It keeps the incomplete tail so the
 * next chunk can finish it, and tolerates CRLF, comments and multi-line data.
 *
 * llm-service writes the provider text verbatim into `data:`, so a reply with a blank line inside
 * it arrives as a block with no `event:` field. That block continues the previous `delta` exactly
 * as it arrived: its line breaks, its `:` lines and any `data:` or `event:` line it quotes are part
 * of the answer, not protocol. Losing half an answer silently is worse than one extra separator.
 *
 * @param buffer everything received so far that was not parsed yet
 * @param previousType type of the last event of the previous chunk, so text that continues a delta
 *                     is still recognised after a chunk boundary
 * @returns the complete events, the tail waiting for more data and the last type read
 */
export function parseSse(
  buffer: string,
  previousType: ChatStreamEvent['type'] | null = null,
): ParsedSse {
  const blocks = buffer.split(EVENT_BOUNDARY);
  const rest = blocks.pop() ?? '';
  const events: ChatStreamEvent[] = [];
  let lastType = previousType;
  for (const block of blocks) {
    const read = readBlock(block);
    if (read.kind === 'comment') {
      continue;
    }
    if (read.kind === 'blank') {
      // A run of three or more line breaks: each extra pair belongs to the answer.
      if (lastType === 'delta') {
        events.push({ type: 'delta', text: '\n\n' });
      }
      continue;
    }
    if (read.kind === 'text') {
      if (lastType === 'delta' && read.raw.trim()) {
        events.push({ type: 'delta', text: `\n\n${read.raw}` });
        lastType = 'delta';
      }
      continue;
    }
    const event = toEvent(read);
    if (event) {
      events.push(event);
      lastType = event.type;
    }
  }
  return { events, rest, lastType };
}
