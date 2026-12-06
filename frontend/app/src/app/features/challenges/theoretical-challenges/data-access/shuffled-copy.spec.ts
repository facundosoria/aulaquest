import { describe, expect, it } from 'vitest';

import { shuffledCopy } from './shuffled-copy';

describe('shuffledCopy', () => {
  /** Always draws 0: Fisher-Yates moves every item. */
  const first = (): number => 0;
  /** Always draws just under 1: Fisher-Yates leaves the order as it was. */
  const last = (): number => 0.999;

  const orderedItems = ['Calcular el hash', 'Ubicar la posición', 'Agregar la clave'];

  it('never leaves the original order of two or more items', () => {
    expect(shuffledCopy(['a', 'b'], last)).toEqual(['b', 'a']);
    expect(shuffledCopy(orderedItems, last)).not.toEqual(orderedItems);
    expect(shuffledCopy(orderedItems, first)).not.toEqual(orderedItems);
    expect([...shuffledCopy(orderedItems)].sort()).toEqual([...orderedItems].sort());
    expect(shuffledCopy(['solo'])).toEqual(['solo']);
  });
});
