import { describe, expect, it } from 'vitest';
import { mergeLabels } from './labels';

describe('mergeLabels', () => {
  const defaults = { title: 'Título', action: 'Abrir' };

  it('keeps the defaults when there are no overrides', () => {
    expect(mergeLabels(defaults, {})).toEqual(defaults);
    expect(mergeLabels(defaults, null)).toEqual(defaults);
    expect(mergeLabels(defaults, undefined)).toEqual(defaults);
  });

  it('applies the overrides', () => {
    expect(mergeLabels(defaults, { action: 'Open' })).toEqual({ title: 'Título', action: 'Open' });
  });

  it('keeps the default of a key set to undefined', () => {
    expect(mergeLabels(defaults, { title: undefined, action: 'Open' })).toEqual({
      title: 'Título',
      action: 'Open',
    });
  });

  it('does not mutate the defaults', () => {
    mergeLabels(defaults, { title: 'Otro' });
    expect(defaults.title).toBe('Título');
  });
});
