import { describe, expect, it } from 'vitest';

import {
  forgetNotebookSelection,
  loadNotebookSelection,
  notebookSelectionKey,
  saveNotebookSelection,
} from './notebook-selection';

function memoryStorage(): Storage {
  const values = new Map<string, string>();
  return {
    get length(): number {
      return values.size;
    },
    clear: () => values.clear(),
    key: index => [...values.keys()][index] ?? null,
    getItem: key => values.get(key) ?? null,
    setItem: (key, value) => values.set(key, value),
    removeItem: key => values.delete(key),
  };
}

describe('notebook selection per conversation', () => {
  it('keeps each conversation apart, the default one included', () => {
    const storage = memoryStorage();
    saveNotebookSelection('c1', '', ['a'], storage);
    saveNotebookSelection('c1', 'cv-1', ['b', 'c'], storage);
    expect(loadNotebookSelection('c1', '', storage)).toEqual(['a']);
    expect(loadNotebookSelection('c1', 'cv-1', storage)).toEqual(['b', 'c']);
    expect(loadNotebookSelection('c2', 'cv-1', storage)).toBeNull();
    expect(notebookSelectionKey('c1', '')).toBe('notebook-sources-unselected:c1:default');
  });

  it('tells "every source" apart from a conversation that never had a checklist', () => {
    const storage = memoryStorage();
    expect(loadNotebookSelection('c1', 'cv-1', storage)).toBeNull();
    saveNotebookSelection('c1', 'cv-1', [], storage);
    expect(loadNotebookSelection('c1', 'cv-1', storage)).toEqual([]);
    forgetNotebookSelection('c1', 'cv-1', storage);
    expect(loadNotebookSelection('c1', 'cv-1', storage)).toBeNull();
  });

  it('survives a damaged value or a blocked storage', () => {
    const storage = memoryStorage();
    storage.setItem(notebookSelectionKey('c1', ''), '{oops');
    expect(loadNotebookSelection('c1', '', storage)).toBeNull();
    storage.setItem(notebookSelectionKey('c1', ''), JSON.stringify(['a', 3]));
    expect(loadNotebookSelection('c1', '', storage)).toEqual(['a']);

    const blocked = {
      getItem: (): never => {
        throw new Error('blocked');
      },
      setItem: (): never => {
        throw new Error('blocked');
      },
      removeItem: (): never => {
        throw new Error('blocked');
      },
    };
    expect(loadNotebookSelection('c1', '', blocked)).toBeNull();
    expect(() => saveNotebookSelection('c1', '', ['a'], blocked)).not.toThrow();
    expect(() => forgetNotebookSelection('c1', '', blocked)).not.toThrow();
  });
});
