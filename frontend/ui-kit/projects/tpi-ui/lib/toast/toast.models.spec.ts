import { describe, expect, it } from 'vitest';
import { toToastKind } from './toast.models';

describe('toToastKind', () => {
  it('maps every pre-0.5.0 colour name to its semantic tone', () => {
    expect(toToastKind('cyan')).toBe('info');
    expect(toToastKind('gold')).toBe('warning');
    expect(toToastKind('green')).toBe('success');
    expect(toToastKind('red')).toBe('danger');
  });

  it('keeps neutral as neutral', () => {
    expect(toToastKind('neutral')).toBe('neutral');
  });

  it('passes current tones through unchanged', () => {
    for (const tone of ['info', 'success', 'warning', 'danger'] as const) {
      expect(toToastKind(tone)).toBe(tone);
    }
  });
});
