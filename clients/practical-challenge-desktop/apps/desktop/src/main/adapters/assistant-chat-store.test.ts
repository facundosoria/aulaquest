import { mkdtemp, readdir, readFile, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  ASSISTANT_CHATS_DIR,
  chatScope,
  createAssistantChatStore,
  type StoredConversation,
} from './assistant-chat-store';
import type { SafeStorageLike } from './safe-secure-storage';

function testEncryption(available = true, backend = 'test-keychain'): SafeStorageLike {
  return {
    isEncryptionAvailable: () => available,
    encryptString: (text) => Buffer.from(`enc:${Buffer.from(text).toString('base64')}`),
    decryptString: (bytes) => {
      const value = bytes.toString('utf8');
      if (!value.startsWith('enc:')) throw new Error('invalid ciphertext');
      return Buffer.from(value.slice(4), 'base64').toString('utf8');
    },
    getSelectedStorageBackend: () => backend,
  };
}

const uuid = (n: number): string => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`;

function conversation(n: number, extra: Partial<StoredConversation> = {}): StoredConversation {
  return {
    id: uuid(n),
    title: `Question ${n}`,
    createdAt: n,
    updatedAt: n,
    turns: 1,
    display: [{ type: 'user', text: `secret question ${n}` }],
    model: [{ role: 'user', content: `secret question ${n}` }],
    ...extra,
  };
}

const SCOPE = chatScope('https://gw.example', 'student@example.com', 'attempt-1');
const OTHER = chatScope('https://gw.example', 'student@example.com', 'attempt-2');

describe('assistant chat store', () => {
  let dir: string;
  beforeEach(async () => {
    dir = await mkdtemp(join(tmpdir(), 'tpi-chats-'));
  });
  afterEach(async () => {
    await rm(dir, { recursive: true, force: true });
  });

  it('names the file after sha256(org:user:attempt), never after the attempt itself', () => {
    expect(SCOPE).toMatch(/^[0-9a-f]{64}$/);
    expect(SCOPE).not.toBe(OTHER);
    expect(chatScope('https://other', 'student@example.com', 'attempt-1')).not.toBe(SCOPE);
    expect(chatScope('https://gw.example', 'someone-else', 'attempt-1')).not.toBe(SCOPE);
  });

  it('writes the conversations encrypted and reads them back, newest first', async () => {
    const store = createAssistantChatStore({ dir, safeStorage: testEncryption() });
    await store.save(SCOPE, conversation(1));
    const items = await store.save(SCOPE, conversation(2));
    expect(items.map((c) => c.id)).toEqual([uuid(2), uuid(1)]);
    expect(items[0]).toEqual({
      id: uuid(2),
      title: 'Question 2',
      createdAt: 2,
      updatedAt: 2,
      turns: 1,
    });
    const files = await readdir(join(dir, ASSISTANT_CHATS_DIR));
    expect(files).toEqual([`${SCOPE}.bin`]);
    const raw = await readFile(join(dir, ASSISTANT_CHATS_DIR, files[0] ?? ''), 'utf8');
    expect(raw).not.toContain('secret question');
    expect(raw.startsWith('enc:')).toBe(true);
    // A new store (the app restarted) reads the same file.
    const again = createAssistantChatStore({ dir, safeStorage: testEncryption() });
    expect(await again.load(SCOPE, uuid(1))).toEqual(conversation(1));
    expect((await again.list(SCOPE)).map((c) => c.id)).toEqual([uuid(2), uuid(1)]);
  });

  it('replaces a conversation saved again and deletes one or the whole attempt', async () => {
    const store = createAssistantChatStore({ dir, safeStorage: testEncryption() });
    await store.save(SCOPE, conversation(1));
    await store.save(SCOPE, conversation(2));
    await store.save(SCOPE, conversation(1, { updatedAt: 9, turns: 3 }));
    expect((await store.list(SCOPE)).map((c) => [c.id, c.turns])).toEqual([
      [uuid(1), 3],
      [uuid(2), 1],
    ]);
    expect((await store.remove(SCOPE, uuid(1))).map((c) => c.id)).toEqual([uuid(2)]);
    await store.save(OTHER, conversation(5));
    await store.removeScope(SCOPE);
    expect(await store.list(SCOPE)).toEqual([]);
    expect(await readdir(join(dir, ASSISTANT_CHATS_DIR))).toEqual([`${OTHER}.bin`]);
    // Removing the last conversation removes the file too.
    await store.remove(OTHER, uuid(5));
    expect(await readdir(join(dir, ASSISTANT_CHATS_DIR))).toEqual([]);
  });

  it('keeps the attempts apart', async () => {
    const store = createAssistantChatStore({ dir, safeStorage: testEncryption() });
    await store.save(SCOPE, conversation(1));
    expect(await store.list(OTHER)).toEqual([]);
    expect(await store.load(OTHER, uuid(1))).toBeUndefined();
  });

  it('keeps at most 20 conversations per attempt, dropping the least recently updated', async () => {
    const store = createAssistantChatStore({ dir, safeStorage: testEncryption() });
    for (let n = 1; n <= 22; n++) await store.save(SCOPE, conversation(n));
    const items = await store.list(SCOPE);
    expect(items).toHaveLength(20);
    expect(items.at(-1)?.id).toBe(uuid(3));
  });

  it('drops the oldest conversations until the file fits its size cap, never the one saved', async () => {
    const big = (n: number) =>
      conversation(n, { display: [{ type: 'delta', text: 'x'.repeat(400) }] });
    const store = createAssistantChatStore({
      dir,
      safeStorage: testEncryption(),
      maxFileBytes: 1500,
    });
    await store.save(SCOPE, big(1));
    await store.save(SCOPE, big(2));
    const items = await store.save(SCOPE, big(3));
    expect(items.map((c) => c.id)).toEqual([uuid(3), uuid(2)]);
    // Saving an older one again keeps it (it is the one saved) and drops another.
    const kept = await store.save(SCOPE, big(0));
    expect(kept.map((c) => c.id)).toContain(uuid(0));
  });

  it('keeps chats in memory only, and says so once, when the OS cannot encrypt', async () => {
    const warnings: string[] = [];
    for (const safeStorage of [testEncryption(false), testEncryption(true, 'basic_text')]) {
      const store = createAssistantChatStore({
        dir,
        safeStorage,
        warn: (message) => warnings.push(message),
      });
      await store.save(SCOPE, conversation(1));
      expect(store.persistent()).toBe(false);
      expect(await store.load(SCOPE, uuid(1))).toEqual(conversation(1));
      await expect(readdir(join(dir, ASSISTANT_CHATS_DIR))).rejects.toThrow();
    }
    expect(warnings.filter((w) => w.includes('memory only'))).toHaveLength(2);
  });

  it('starts over when the file cannot be decrypted, and refuses a scope that is not a hash', async () => {
    const warnings: string[] = [];
    const store = createAssistantChatStore({
      dir,
      safeStorage: testEncryption(),
      warn: (message) => warnings.push(message),
    });
    await store.save(SCOPE, conversation(1));
    await writeFile(join(dir, ASSISTANT_CHATS_DIR, `${SCOPE}.bin`), 'plain garbage');
    expect(await store.list(SCOPE)).toEqual([]);
    expect(warnings).toHaveLength(1);
    await expect(store.list('../../etc')).rejects.toThrow('Invalid chat scope');
  });

  it('serializes the operations of one attempt', async () => {
    const store = createAssistantChatStore({ dir, safeStorage: testEncryption() });
    await Promise.all([1, 2, 3, 4, 5].map((n) => store.save(SCOPE, conversation(n))));
    expect(await store.list(SCOPE)).toHaveLength(5);
  });
});
