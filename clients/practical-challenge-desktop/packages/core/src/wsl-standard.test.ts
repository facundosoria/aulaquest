import { describe, expect, it } from 'vitest';
import { MIN_ENGINE_MEMORY_BYTES, RECOMMENDED_ENGINE_MEMORY_BYTES } from './wsl-standard';

describe('the engine memory thresholds (decisions D1 and D3)', () => {
  it('blocks below 2 GiB and recommends 4 GiB', () => {
    expect(MIN_ENGINE_MEMORY_BYTES).toBe(2 * 1024 ** 3);
    expect(RECOMMENDED_ENGINE_MEMORY_BYTES).toBe(4 * 1024 ** 3);
  });
});
