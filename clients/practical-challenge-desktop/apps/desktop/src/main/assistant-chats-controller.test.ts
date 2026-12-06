import { describe, expect, it, vi } from 'vitest';
import type { AssistantChatStore, StoredConversation } from './adapters/assistant-chat-store';
import {
  AssistantChatsError,
  MAX_CONVERSATION_BYTES,
  createAssistantChatsController,
  parseChatsRequest,
} from './assistant-chats-controller';

const ID = '00000000-0000-4000-8000-000000000001';

const conversation = (extra: Record<string, unknown> = {}): Record<string, unknown> => ({
  id: ID,
  title: 'Why does it fail?',
  createdAt: 1,
  updatedAt: 2,
  turns: 1,
  display: [{ type: 'user', text: 'Why does it fail?' }],
  model: [{ role: 'user', content: 'Why does it fail?' }],
  ...extra,
});

function fakeStore() {
  const saved = new Map<string, StoredConversation[]>();
  const summaries = (scope: string) =>
    (saved.get(scope) ?? []).map(({ id, title, createdAt, updatedAt, turns }) => ({
      id,
      title,
      createdAt,
      updatedAt,
      turns,
    }));
  return {
    persistent: () => true,
    list: vi.fn((scope: string) => Promise.resolve(summaries(scope))),
    load: vi.fn((scope: string, id: string) =>
      Promise.resolve((saved.get(scope) ?? []).find((c) => c.id === id)),
    ),
    save: vi.fn((scope: string, c: StoredConversation) => {
      saved.set(scope, [...(saved.get(scope) ?? []).filter((o) => o.id !== c.id), c]);
      return Promise.resolve(summaries(scope));
    }),
    remove: vi.fn((scope: string, id: string) => {
      saved.set(
        scope,
        (saved.get(scope) ?? []).filter((o) => o.id !== id),
      );
      return Promise.resolve(summaries(scope));
    }),
    removeScope: vi.fn(() => Promise.resolve()),
  } satisfies AssistantChatStore;
}

describe('parseChatsRequest', () => {
  it('accepts the four actions with exactly their fields', () => {
    expect(parseChatsRequest({ action: 'list' })).toEqual({ action: 'list' });
    expect(parseChatsRequest({ action: 'load', id: ID.toUpperCase() })).toEqual({
      action: 'load',
      id: ID,
    });
    expect(parseChatsRequest({ action: 'delete', id: ID })).toEqual({ action: 'delete', id: ID });
    expect(parseChatsRequest({ action: 'save', conversation: conversation() })).toMatchObject({
      action: 'save',
      conversation: { id: ID, turns: 1 },
    });
  });

  it.each([
    ['not an object', 'list'],
    ['unknown action', { action: 'export' }],
    ['unknown key', { action: 'list', attempt: 'other-attempt' }],
    ['a scope chosen by the IDE', { action: 'list', id: ID }],
    ['a bad id', { action: 'load', id: '../x' }],
    ['a missing id', { action: 'delete' }],
    ['an unknown conversation key', { action: 'save', conversation: conversation({ owner: 'x' }) }],
    ['a bad conversation id', { action: 'save', conversation: conversation({ id: 'x' }) }],
    ['a long title', { action: 'save', conversation: conversation({ title: 'x'.repeat(201) }) }],
    ['a bad time', { action: 'save', conversation: conversation({ updatedAt: -1 }) }],
    ['bad turns', { action: 'save', conversation: conversation({ turns: 1.5 }) }],
    [
      'a display entry without type',
      { action: 'save', conversation: conversation({ display: [{}] }) },
    ],
    [
      'a model message with a bad role',
      { action: 'save', conversation: conversation({ model: [{ role: 'root' }] }) },
    ],
    [
      'a conversation over the frame budget',
      {
        action: 'save',
        conversation: conversation({
          display: [{ type: 'delta', text: 'x'.repeat(MAX_CONVERSATION_BYTES) }],
        }),
      },
    ],
  ])('refuses %s', (_why, request) => {
    expect(() => parseChatsRequest(request)).toThrow(AssistantChatsError);
  });
});

describe('assistant chats controller', () => {
  it('uses the attempt scope the app resolves for the session, never one from the frame', async () => {
    const store = fakeStore();
    const scope = vi.fn((sessionId: string) =>
      Promise.resolve(sessionId === 's1' ? 'a'.repeat(64) : undefined),
    );
    const controller = createAssistantChatsController({ store, scope });
    expect(await controller.handle('s1', { action: 'save', conversation: conversation() })).toEqual(
      {
        items: [{ id: ID, title: 'Why does it fail?', createdAt: 1, updatedAt: 2, turns: 1 }],
        persistent: true,
      },
    );
    expect(store.save).toHaveBeenCalledWith('a'.repeat(64), expect.objectContaining({ id: ID }));
    expect(await controller.handle('s1', { action: 'load', id: ID })).toMatchObject({
      conversation: { id: ID },
    });
    expect(await controller.handle('s1', { action: 'load', id: ID.replace('1', '2') })).toEqual({
      conversation: null,
    });
    expect(await controller.handle('s1', { action: 'delete', id: ID })).toEqual({
      items: [],
      persistent: true,
    });
    expect(await controller.handle('s1', { action: 'list' })).toEqual({
      items: [],
      persistent: true,
    });
  });

  it('refuses when no attempt is bound (another session, or the attempt was submitted)', async () => {
    const store = fakeStore();
    const controller = createAssistantChatsController({
      store,
      scope: () => Promise.resolve(undefined),
    });
    await expect(controller.handle('s2', { action: 'list' })).rejects.toMatchObject({
      code: 'unavailable',
    });
    expect(store.list).not.toHaveBeenCalled();
  });

  it('validates before resolving the scope', async () => {
    const scope = vi.fn(() => Promise.resolve('a'.repeat(64)));
    const controller = createAssistantChatsController({ store: fakeStore(), scope });
    await expect(controller.handle('s1', { action: 'nope' })).rejects.toMatchObject({
      code: 'invalid',
    });
    expect(scope).not.toHaveBeenCalled();
  });
});
