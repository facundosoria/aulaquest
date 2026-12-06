import { createHash, randomUUID } from 'node:crypto';
import { mkdir, readFile, rename, rm, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import type { SafeStorageLike } from './safe-secure-storage';

/** The folder of the user data directory that keeps the saved assistant chats, one file per attempt. */
export const ASSISTANT_CHATS_DIR = 'assistant-chats';
/** Conversations kept per attempt: saving one more drops the least recently updated. */
export const MAX_CONVERSATIONS_PER_ATTEMPT = 20;
/** The plaintext of one attempt file: past it the least recently updated conversations are dropped. */
export const MAX_CHAT_FILE_BYTES = 2 * 1024 * 1024;

/** One saved conversation. `display` and `model` are the extension's own data, validated by shape only. */
export interface StoredConversation {
  readonly id: string;
  readonly title: string;
  readonly createdAt: number;
  readonly updatedAt: number;
  readonly turns: number;
  /** What the student saw (the transcript the page replays). */
  readonly display: readonly Record<string, unknown>[];
  /** The compacted history the model gets back when the conversation is resumed. */
  readonly model: readonly Record<string, unknown>[];
}

/** What the history list shows of a conversation. */
export interface ConversationSummary {
  readonly id: string;
  readonly title: string;
  readonly createdAt: number;
  readonly updatedAt: number;
  readonly turns: number;
}

export interface AssistantChatStore {
  /** Whether the chats are written to disk (encrypted) or only kept in memory. */
  readonly persistent: () => boolean;
  /** The conversations of the attempt, most recently updated first. */
  list(scope: string): Promise<readonly ConversationSummary[]>;
  load(scope: string, id: string): Promise<StoredConversation | undefined>;
  /** Adds or replaces a conversation; answers the list after the caps were applied. */
  save(scope: string, conversation: StoredConversation): Promise<readonly ConversationSummary[]>;
  remove(scope: string, id: string): Promise<readonly ConversationSummary[]>;
  /** Forgets every conversation of the attempt (the attempt was submitted). */
  removeScope(scope: string): Promise<void>;
}

export interface AssistantChatStoreDeps {
  /** `app.getPath('userData')`. */
  readonly dir: string;
  /** The OS `safeStorage`; never the container volume store, which does not encrypt. */
  readonly safeStorage: SafeStorageLike;
  readonly warn?: (message: string) => void;
  readonly maxConversations?: number;
  readonly maxFileBytes?: number;
}

const SCOPE = /^[0-9a-f]{64}$/;

/**
 * The file name of an attempt: `sha256(org:user:attempt)` in hex. The app computes it from the
 * session it paired with; the IDE never names it.
 */
export function chatScope(org: string, user: string, attempt: string): string {
  return createHash('sha256').update(`${org}:${user}:${attempt}`).digest('hex');
}

const summaryOf = (c: StoredConversation): ConversationSummary => ({
  id: c.id,
  title: c.title,
  createdAt: c.createdAt,
  updatedAt: c.updatedAt,
  turns: c.turns,
});

const newestFirst = (a: StoredConversation, b: StoredConversation): number =>
  b.updatedAt - a.updatedAt;

/**
 * Saved assistant conversations, one encrypted file per attempt under
 * `userData/assistant-chats/<scope>.bin`. There is no plaintext: when the OS cannot encrypt
 * (`safeStorage` unavailable, or the Linux `basic_text` backend), the chats stay in memory for the
 * life of the app and that is logged once. Operations on one attempt never overlap.
 */
export function createAssistantChatStore(deps: AssistantChatStoreDeps): AssistantChatStore {
  const maxConversations = deps.maxConversations ?? MAX_CONVERSATIONS_PER_ATTEMPT;
  const maxFileBytes = deps.maxFileBytes ?? MAX_CHAT_FILE_BYTES;
  const folder = join(deps.dir, ASSISTANT_CHATS_DIR);
  const memory = new Map<string, StoredConversation[]>();
  const queues = new Map<string, Promise<unknown>>();
  let warnedMemoryOnly = false;

  const encryptionAvailable = (): boolean => {
    const available =
      deps.safeStorage.isEncryptionAvailable() &&
      deps.safeStorage.getSelectedStorageBackend?.() !== 'basic_text';
    if (!available && !warnedMemoryOnly) {
      warnedMemoryOnly = true;
      deps.warn?.(
        'The operating system cannot encrypt: assistant chats are kept in memory only and are lost when the app closes.',
      );
    }
    return available;
  };

  const fileOf = (scope: string): string => {
    if (!SCOPE.test(scope)) throw new Error('Invalid chat scope.');
    return join(folder, `${scope}.bin`);
  };

  /** Runs `task` after the previous operation of the same attempt finished. */
  function queued<T>(scope: string, task: () => Promise<T>): Promise<T> {
    const previous = queues.get(scope) ?? Promise.resolve();
    const next = previous.then(task, task);
    const tail = next.catch(() => undefined);
    queues.set(scope, tail);
    void tail.then(() => {
      if (queues.get(scope) === tail) queues.delete(scope);
    });
    return next;
  }

  async function read(scope: string): Promise<StoredConversation[]> {
    const file = fileOf(scope);
    if (!encryptionAvailable()) return [...(memory.get(scope) ?? [])];
    let bytes: Buffer;
    try {
      bytes = await readFile(file);
    } catch (error) {
      if (isMissing(error)) return [];
      throw error;
    }
    try {
      const parsed = JSON.parse(deps.safeStorage.decryptString(bytes)) as unknown;
      if (!isRecord(parsed) || parsed['v'] !== 1 || !Array.isArray(parsed['conversations'])) {
        throw new Error('shape');
      }
      return (parsed['conversations'] as unknown[]).filter(isStoredConversation);
    } catch {
      // A file this build cannot read (another OS user, a damaged file) starts the attempt over.
      deps.warn?.('A saved assistant chat file could not be read; it is replaced.');
      return [];
    }
  }

  async function write(scope: string, conversations: StoredConversation[]): Promise<void> {
    const file = fileOf(scope);
    if (conversations.length === 0) {
      memory.delete(scope);
      await rm(file, { force: true });
      return;
    }
    if (!encryptionAvailable()) {
      memory.set(scope, conversations);
      return;
    }
    await mkdir(folder, { recursive: true, mode: 0o700 });
    const temporary = `${file}.${randomUUID()}.tmp`;
    const encrypted = deps.safeStorage.encryptString(JSON.stringify({ v: 1, conversations }));
    try {
      await writeFile(temporary, encrypted, { mode: 0o600 });
      await rename(temporary, file);
    } catch (error) {
      await rm(temporary, { force: true }).catch(() => undefined);
      throw error;
    }
  }

  /** Newest first, at most `maxConversations`, and the oldest dropped until the file fits. */
  function capped(conversations: StoredConversation[], keep: string): StoredConversation[] {
    const sorted = [...conversations].sort(newestFirst).slice(0, maxConversations);
    const size = (list: StoredConversation[]): number =>
      Buffer.byteLength(JSON.stringify({ v: 1, conversations: list }));
    while (sorted.length > 1 && size(sorted) > maxFileBytes) {
      const victim = sorted.findLastIndex((c) => c.id !== keep);
      if (victim < 0) break;
      sorted.splice(victim, 1);
    }
    return sorted;
  }

  return {
    persistent: () => encryptionAvailable(),
    list: (scope) =>
      queued(scope, async () => (await read(scope)).sort(newestFirst).map(summaryOf)),
    load: (scope, id) => queued(scope, async () => (await read(scope)).find((c) => c.id === id)),
    save: (scope, conversation) =>
      queued(scope, async () => {
        const others = (await read(scope)).filter((c) => c.id !== conversation.id);
        const next = capped([...others, conversation], conversation.id);
        await write(scope, next);
        return next.map(summaryOf);
      }),
    remove: (scope, id) =>
      queued(scope, async () => {
        const next = (await read(scope)).filter((c) => c.id !== id).sort(newestFirst);
        await write(scope, next);
        return next.map(summaryOf);
      }),
    removeScope: (scope) =>
      queued(scope, async () => {
        memory.delete(scope);
        await rm(fileOf(scope), { force: true });
      }),
  };
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isStoredConversation(value: unknown): value is StoredConversation {
  return (
    isRecord(value) &&
    typeof value['id'] === 'string' &&
    typeof value['title'] === 'string' &&
    typeof value['createdAt'] === 'number' &&
    typeof value['updatedAt'] === 'number' &&
    typeof value['turns'] === 'number' &&
    Array.isArray(value['display']) &&
    Array.isArray(value['model'])
  );
}

function isMissing(error: unknown): boolean {
  return error instanceof Error && 'code' in error && error.code === 'ENOENT';
}
