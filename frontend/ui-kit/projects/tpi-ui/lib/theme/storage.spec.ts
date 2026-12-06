import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { readStored, writeStored } from './storage';

describe('storage helpers', () => {
  beforeEach(() => localStorage.clear());
  afterEach(() => vi.unstubAllGlobals());

  it('round-trips a value and removes it with null', () => {
    writeStored('k', 'v');
    expect(readStored('k')).toBe('v');
    writeStored('k', null);
    expect(readStored('k')).toBeNull();
  });

  it('returns null for a missing key', () => {
    expect(readStored('missing')).toBeNull();
  });

  it('does not throw when browser storage is blocked', () => {
    const blocked = () => {
      throw new DOMException('blocked', 'SecurityError');
    };
    vi.stubGlobal('localStorage', { getItem: blocked, setItem: blocked, removeItem: blocked });
    expect(readStored('k')).toBeNull();
    expect(() => writeStored('k', 'v')).not.toThrow();
    expect(() => writeStored('k', null)).not.toThrow();
  });

  it('does nothing without a storage (server-side rendering)', () => {
    vi.stubGlobal('localStorage', undefined);
    expect(readStored('k')).toBeNull();
    expect(() => writeStored('k', 'v')).not.toThrow();
  });
});
