import { describe, expect, it, vi } from 'vitest';
import {
  consumeReturnPosition,
  returnPosKey,
  saveReturnPosition,
  type ReturnPosition,
} from './return-position';

describe('return-position', () => {
  const createMockStorage = (): Storage => {
    const store = new Map<string, string>();
    return {
      getItem: vi.fn((key: string) => store.get(key) ?? null),
      setItem: vi.fn((key: string, value: string) => {
        store.set(key, value);
      }),
      removeItem: vi.fn((key: string) => {
        store.delete(key);
      }),
      clear: vi.fn(() => store.clear()),
      key: vi.fn((_index: number) => null),
      length: 0,
    };
  };

  it('generates a key without forbidden tokens or keywords', () => {
    const key = returnPosKey('course-1', 'section-2');
    expect(key).toBe('educa_return_pos:course-1:section-2');
    expect(key).not.toMatch(/token|role|jwt|session|secret/i);
  });

  it('saves and consumes return position once (one-shot)', () => {
    const storage = createMockStorage();
    const pose: ReturnPosition = { x: 12.5, z: -8.2, rotY: 1.57, camYaw: -0.75 };

    saveReturnPosition('course-a', 'section-b', pose, storage);
    expect(storage.setItem).toHaveBeenCalledWith(
      'educa_return_pos:course-a:section-b',
      JSON.stringify(pose),
    );

    const firstRead = consumeReturnPosition('course-a', 'section-b', storage);
    expect(firstRead).toEqual(pose);
    expect(storage.removeItem).toHaveBeenCalledWith('educa_return_pos:course-a:section-b');

    // Second read must be null because the key was consumed and removed
    const secondRead = consumeReturnPosition('course-a', 'section-b', storage);
    expect(secondRead).toBeNull();
  });

  it('keeps the challenge node and the attempt opened there for the item recap', () => {
    const storage = createMockStorage();
    const pose: ReturnPosition = {
      x: 1,
      z: 2,
      rotY: 0,
      challengeNodeId: 'node-1',
      challengeAttemptId: 'attempt-1',
    };

    saveReturnPosition('course-a', 'section-b', pose, storage);

    expect(consumeReturnPosition('course-a', 'section-b', storage)).toEqual(pose);
  });

  it('ignores calls with empty courseId or sectionId', () => {
    const storage = createMockStorage();
    const pose: ReturnPosition = { x: 1, z: 2, rotY: 0 };

    saveReturnPosition('', 'section-b', pose, storage);
    expect(storage.setItem).not.toHaveBeenCalled();

    saveReturnPosition('course-a', '', pose, storage);
    expect(storage.setItem).not.toHaveBeenCalled();

    expect(consumeReturnPosition('', 'section-b', storage)).toBeNull();
    expect(consumeReturnPosition('course-a', '', storage)).toBeNull();
  });

  it('returns null and cleans up if storage holds corrupt JSON', () => {
    const storage = createMockStorage();
    storage.setItem('educa_return_pos:course-a:section-b', 'not-valid-json');

    const result = consumeReturnPosition('course-a', 'section-b', storage);
    expect(result).toBeNull();
    expect(storage.removeItem).toHaveBeenCalledWith('educa_return_pos:course-a:section-b');
  });

  it('returns null if coordinates or rotation are not finite numbers', () => {
    const storage = createMockStorage();
    storage.setItem(
      'educa_return_pos:course-a:section-b',
      JSON.stringify({ x: 'invalid', z: 1, rotY: 0 }),
    );

    const result = consumeReturnPosition('course-a', 'section-b', storage);
    expect(result).toBeNull();
  });

  it('gracefully handles storage exceptions during save and consume', () => {
    const faultyStorage: Storage = {
      getItem: vi.fn(() => {
        throw new Error('Storage disabled');
      }),
      setItem: vi.fn(() => {
        throw new Error('Quota exceeded');
      }),
      removeItem: vi.fn(() => {
        throw new Error('Storage error');
      }),
      clear: vi.fn(),
      key: vi.fn(() => null),
      length: 0,
    };

    expect(() =>
      saveReturnPosition('course-a', 'section-b', { x: 1, z: 2, rotY: 0 }, faultyStorage),
    ).not.toThrow();

    expect(() => consumeReturnPosition('course-a', 'section-b', faultyStorage)).not.toThrow();
    expect(consumeReturnPosition('course-a', 'section-b', faultyStorage)).toBeNull();
  });

  it('keeps return positions isolated by course and section', () => {
    const storage = createMockStorage();
    const pose = { x: 1, z: 2, rotY: 0 };
    saveReturnPosition('course-a', 'section-a', pose, storage);
    saveReturnPosition('course-a', 'section-b', { ...pose, x: 3 }, storage);
    saveReturnPosition('course-b', 'section-a', { ...pose, x: 4 }, storage);

    expect(consumeReturnPosition('course-a', 'section-a', storage)).toMatchObject(pose);
    expect(consumeReturnPosition('course-a', 'section-a', storage)).toBeNull();
    expect(consumeReturnPosition('course-a', 'section-b', storage)).toMatchObject({ x: 3 });
    expect(consumeReturnPosition('course-b', 'section-a', storage)).toMatchObject({ x: 4 });
  });

  it('falls back to the initial position if a saved pose cannot be removed', () => {
    const storage = createMockStorage();
    saveReturnPosition('course-a', 'section-b', { x: 1, z: 2, rotY: 0 }, storage);
    vi.mocked(storage.removeItem).mockImplementation(() => {
      throw new DOMException('Storage access denied', 'SecurityError');
    });

    expect(consumeReturnPosition('course-a', 'section-b', storage)).toBeNull();
  });

  it('does not interrupt leaving the world when the sessionStorage getter is blocked', () => {
    const getter = vi.spyOn(window, 'sessionStorage', 'get').mockImplementation(() => {
      throw new DOMException('Storage access denied', 'SecurityError');
    });
    try {
      expect(() =>
        saveReturnPosition('course-a', 'section-b', { x: 1, z: 2, rotY: 0 }),
      ).not.toThrow();
      expect(getter).toHaveBeenCalledTimes(1);
    } finally {
      getter.mockRestore();
    }
  });

  it('returns no pose when the sessionStorage getter is blocked', () => {
    const getter = vi.spyOn(window, 'sessionStorage', 'get').mockImplementation(() => {
      throw new DOMException('Storage access denied', 'SecurityError');
    });
    try {
      expect(consumeReturnPosition('course-a', 'section-b')).toBeNull();
      expect(getter).toHaveBeenCalledTimes(1);
    } finally {
      getter.mockRestore();
    }
  });

  it('uses injected storage without touching the blocked browser getter', () => {
    const storage = createMockStorage();
    const pose = { x: 1, z: 2, rotY: 0, camYaw: 0.5 };
    const getter = vi.spyOn(window, 'sessionStorage', 'get').mockImplementation(() => {
      throw new DOMException('Storage access denied', 'SecurityError');
    });
    try {
      saveReturnPosition('course-a', 'section-b', pose, storage);
      expect(consumeReturnPosition('course-a', 'section-b', storage)).toEqual(pose);
      expect(consumeReturnPosition('course-a', 'section-b', storage)).toBeNull();
      expect(getter).not.toHaveBeenCalled();
    } finally {
      getter.mockRestore();
    }
  });
});
