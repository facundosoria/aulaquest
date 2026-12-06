import { describe, expect, it } from 'vitest';
import { assertTrustedSender } from './ipc-guard';

describe('assertTrustedSender', () => {
  it('accepts exactly the trusted sender', () => {
    const window = {};
    expect(() => {
      assertTrustedSender(window, window);
    }).not.toThrow();
  });

  it('refuses another sender, a missing window and no trusted sender', () => {
    const window = {};
    for (const [sender, trusted] of [
      [{}, window],
      [window, {}],
      [window, null],
      [window, undefined],
      [null, window],
    ] as [unknown, unknown][]) {
      expect(() => {
        assertTrustedSender(sender, trusted);
      }).toThrow('Unauthorized sender');
    }
  });
});
