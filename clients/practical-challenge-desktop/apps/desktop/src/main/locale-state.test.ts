import { describe, expect, it, vi } from 'vitest';
import { createLocaleState } from './locale-state';

describe('locale state', () => {
  it('starts in Spanish unless told otherwise', () => {
    expect(createLocaleState().get()).toBe('es');
    expect(createLocaleState('pt').get()).toBe('pt');
  });

  it('accepts the three languages and tells the listeners once per real change', () => {
    const state = createLocaleState();
    const listener = vi.fn();
    state.subscribe(listener);

    expect(state.set('en')).toBe(true);
    expect(state.set('en')).toBe(true);
    expect(state.set('pt')).toBe(true);

    expect(state.get()).toBe('pt');
    expect(listener.mock.calls).toEqual([['en'], ['pt']]);
  });

  it.each(['fr', 'EN', '', null, undefined, 3, {}])(
    'refuses %j and keeps the language',
    (value) => {
      const state = createLocaleState('en');
      const listener = vi.fn();
      state.subscribe(listener);

      expect(state.set(value)).toBe(false);

      expect(state.get()).toBe('en');
      expect(listener).not.toHaveBeenCalled();
    },
  );

  it('stops calling a listener after it unsubscribes', () => {
    const state = createLocaleState();
    const listener = vi.fn();
    const stop = state.subscribe(listener);
    stop();
    state.set('en');
    expect(listener).not.toHaveBeenCalled();
  });
});
