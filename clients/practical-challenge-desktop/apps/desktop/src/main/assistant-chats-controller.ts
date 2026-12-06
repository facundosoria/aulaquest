import type {
  AssistantChatStore,
  ConversationSummary,
  StoredConversation,
} from './adapters/assistant-chat-store';

/** A saved conversation must fit one bridge frame with its envelope (`MAX_FRAME_BYTES` is 512 KiB). */
export const MAX_CONVERSATION_BYTES = 384 * 1024;
const MAX_TITLE_CHARS = 200;
const MAX_DISPLAY_ENTRIES = 4000;
const MAX_MODEL_MESSAGES = 400;
const MAX_TURNS = 10_000;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const CONVERSATION_KEYS = new Set([
  'id',
  'title',
  'createdAt',
  'updatedAt',
  'turns',
  'display',
  'model',
]);
const REQUEST_KEYS = new Set(['action', 'id', 'conversation']);
const ROLES = new Set(['system', 'user', 'assistant', 'tool']);

export class AssistantChatsError extends Error {
  constructor(
    readonly code: 'invalid' | 'unavailable',
    message: string,
  ) {
    super(message);
    this.name = 'AssistantChatsError';
  }
}

/** What a `chats` request answers: the list (after a list, save or delete) or one conversation. */
export type AssistantChatsResult =
  | { readonly items: readonly ConversationSummary[]; readonly persistent: boolean }
  | { readonly conversation: StoredConversation | null };

/** The `chats` operation of the Runner bridge. The IDE never names the attempt: the app does. */
export interface AssistantChatsBridgeHandler {
  handle(sessionId: string, request: unknown): Promise<AssistantChatsResult>;
}

type ChatsRequest =
  | { readonly action: 'list' }
  | { readonly action: 'load' | 'delete'; readonly id: string }
  | { readonly action: 'save'; readonly conversation: StoredConversation };

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

const isTimestamp = (value: unknown): value is number =>
  typeof value === 'number' && Number.isInteger(value) && value >= 0;

const invalid = (why: string): AssistantChatsError =>
  new AssistantChatsError('invalid', `The chats request was refused: ${why}.`);

function parseConversation(value: unknown): StoredConversation {
  if (!isRecord(value)) throw invalid('the conversation is not an object');
  for (const key of Object.keys(value))
    if (!CONVERSATION_KEYS.has(key)) throw invalid('unknown key');
  const { id, title, createdAt, updatedAt, turns, display, model } = value;
  if (typeof id !== 'string' || !UUID.test(id)) throw invalid('bad id');
  if (typeof title !== 'string' || title.length > MAX_TITLE_CHARS) throw invalid('bad title');
  if (!isTimestamp(createdAt) || !isTimestamp(updatedAt)) throw invalid('bad time');
  if (typeof turns !== 'number' || !Number.isInteger(turns) || turns < 0 || turns > MAX_TURNS)
    throw invalid('bad turns');
  if (
    !Array.isArray(display) ||
    display.length > MAX_DISPLAY_ENTRIES ||
    !display.every((entry) => isRecord(entry) && typeof entry['type'] === 'string')
  )
    throw invalid('bad display');
  if (
    !Array.isArray(model) ||
    model.length > MAX_MODEL_MESSAGES ||
    !model.every((m) => isRecord(m) && typeof m['role'] === 'string' && ROLES.has(m['role']))
  )
    throw invalid('bad model');
  if (Buffer.byteLength(JSON.stringify(value)) > MAX_CONVERSATION_BYTES) throw invalid('too large');
  return {
    id: id.toLowerCase(),
    title,
    createdAt,
    updatedAt,
    turns,
    display: display as Record<string, unknown>[],
    model: model as Record<string, unknown>[],
  };
}

/** Strict validation of the frame the IDE sent: unknown keys, actions or shapes are refused. */
export function parseChatsRequest(value: unknown): ChatsRequest {
  if (!isRecord(value)) throw invalid('not an object');
  for (const key of Object.keys(value)) if (!REQUEST_KEYS.has(key)) throw invalid('unknown key');
  const { action } = value;
  if (action === 'list') {
    if ('id' in value || 'conversation' in value) throw invalid('unexpected field');
    return { action };
  }
  if (action === 'load' || action === 'delete') {
    if ('conversation' in value) throw invalid('unexpected field');
    if (typeof value['id'] !== 'string' || !UUID.test(value['id'])) throw invalid('bad id');
    return { action, id: value['id'].toLowerCase() };
  }
  if (action === 'save') {
    if ('id' in value) throw invalid('unexpected field');
    return { action, conversation: parseConversation(value['conversation']) };
  }
  throw invalid('unknown action');
}

/**
 * Main-process side of the saved assistant chats. `scope` maps the session the bridge belongs to onto
 * the file of its attempt (`undefined`: no attempt bound, or it was submitted), so a request can only
 * reach the chats of the attempt the app paired with.
 */
export function createAssistantChatsController(deps: {
  readonly store: AssistantChatStore;
  readonly scope: (sessionId: string) => Promise<string | undefined>;
}): AssistantChatsBridgeHandler {
  return {
    async handle(sessionId, request) {
      const parsed = parseChatsRequest(request);
      const scope = await deps.scope(sessionId);
      if (scope === undefined) {
        throw new AssistantChatsError('unavailable', 'There is no attempt to keep chats for.');
      }
      const listed = (items: readonly ConversationSummary[]): AssistantChatsResult => ({
        items,
        persistent: deps.store.persistent(),
      });
      switch (parsed.action) {
        case 'list':
          return listed(await deps.store.list(scope));
        case 'load':
          return { conversation: (await deps.store.load(scope, parsed.id)) ?? null };
        case 'save':
          return listed(await deps.store.save(scope, parsed.conversation));
        case 'delete':
          return listed(await deps.store.remove(scope, parsed.id));
      }
    },
  };
}
