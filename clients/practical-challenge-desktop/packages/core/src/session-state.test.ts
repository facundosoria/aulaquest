import { describe, expect, it } from 'vitest';
import {
  canTransition,
  createSessionStateStore,
  type SessionState,
  type SessionStateKind,
} from './session-state';

const KINDS: SessionStateKind[] = ['unpaired', 'pairing', 'active', 'lost', 'blocked'];

describe('session state machine', () => {
  it('starts unpaired', () => {
    expect(createSessionStateStore().get()).toEqual({ kind: 'unpaired' });
  });

  it('allows the documented transitions', () => {
    const allowed: [SessionStateKind, SessionStateKind][] = [
      ['unpaired', 'pairing'],
      ['pairing', 'active'],
      ['pairing', 'unpaired'],
      ['pairing', 'blocked'],
      ['active', 'lost'],
      ['active', 'unpaired'],
      ['active', 'blocked'],
      ['lost', 'pairing'],
      ['lost', 'unpaired'],
      ['blocked', 'unpaired'],
    ];
    for (const [from, to] of allowed) {
      expect(canTransition(from, to), `${from} -> ${to}`).toBe(true);
    }
  });

  it('never goes from lost straight back to active (single-use pairing, decision B)', () => {
    expect(canTransition('lost', 'active')).toBe(false);
  });

  it('never leaves blocked except by restarting unpaired', () => {
    for (const to of KINDS.filter((k) => k !== 'blocked' && k !== 'unpaired')) {
      expect(canTransition('blocked', to)).toBe(false);
    }
  });

  it('throws on an illegal transition instead of accepting it silently', () => {
    const store = createSessionStateStore({ kind: 'lost', reason: 'revoked' });
    expect(() => {
      store.set({ kind: 'active', sessionId: 's', expiresAt: 'x', renewal: 'ok' });
    }).toThrow(/lost -> active/);
    expect(store.get().kind).toBe('lost');
  });

  it('notifies subscribers and supports unsubscribing', () => {
    const store = createSessionStateStore();
    const seen: SessionState[] = [];
    const unsubscribe = store.subscribe((state) => seen.push(state));
    store.set({ kind: 'pairing', phase: 'consent' });
    unsubscribe();
    store.set({ kind: 'unpaired' });
    expect(seen).toEqual([{ kind: 'pairing', phase: 'consent' }]);
  });
});
