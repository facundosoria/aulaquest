import { describe, expect, it } from 'vitest';

import {
  groupSourcesByUnit,
  loadUnselectedSources,
  saveUnselectedSources,
} from './agent-chat-sources';

class MemoryStorage {
  readonly items = new Map<string, string>();
  getItem(key: string): string | null {
    return this.items.get(key) ?? null;
  }
  setItem(key: string, value: string): void {
    this.items.set(key, value);
  }
  removeItem(key: string): void {
    this.items.delete(key);
  }
}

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

describe('agent chat sources', () => {
  it('groups the sources by unit, in the order each unit first comes', () => {
    const groups = groupSourcesByUnit([
      { id: 'a', name: 'a.pdf', unit: 'Unidad 1' },
      { id: 'b', name: 'b.pdf', unit: 'Unidad 1' },
      { id: 'c', name: 'c.pdf', unit: 'Unidad 2' },
      { id: 'd', name: 'd.pdf', unit: null },
    ]);

    expect(groups.map(group => [group.unit, group.sources.map(source => source.id)])).toEqual([
      ['Unidad 1', ['a', 'b']],
      ['Unidad 2', ['c']],
      [null, ['d']],
    ]);
    expect(groupSourcesByUnit([])).toEqual([]);
    // A unit that comes back later joins its group: no unit is listed twice.
    const mixed = groupSourcesByUnit([
      { id: 'a', name: 'a.pdf', unit: 'Unidad 1' },
      { id: 'b', name: 'b.pdf', unit: 'Unidad 2' },
      { id: 'c', name: 'c.pdf', unit: 'Unidad 1' },
    ]);
    expect(mixed.map(group => [group.unit, group.sources.map(source => source.id)])).toEqual([
      ['Unidad 1', ['a', 'c']],
      ['Unidad 2', ['b']],
    ]);
    const missing = [{ id: 'e', name: 'e.pdf' }] as unknown as Parameters<
      typeof groupSourcesByUnit
    >[0];
    expect(groupSourcesByUnit(missing)).toEqual([{ unit: null, sources: missing }]);
  });

  it('remembers the unticked sources per course and forgets them when none is', () => {
    const storage = new MemoryStorage();
    saveUnselectedSources('c1', ['d2'], storage);

    expect(loadUnselectedSources('c1', storage)).toEqual(['d2']);
    expect(loadUnselectedSources('c2', storage)).toEqual([]);

    saveUnselectedSources('c1', [], storage);
    expect(storage.items.size).toBe(0);
  });

  it('starts with every source ticked on a damaged value or a blocked storage', () => {
    const storage = new MemoryStorage();
    storage.setItem('agent-chat-sources-unselected:c1', '{not json');
    expect(loadUnselectedSources('c1', storage)).toEqual([]);
    storage.setItem('agent-chat-sources-unselected:c1', JSON.stringify(['d1', 7, null]));
    expect(loadUnselectedSources('c1', storage)).toEqual(['d1']);
    storage.setItem('agent-chat-sources-unselected:c1', JSON.stringify({ d1: true }));
    expect(loadUnselectedSources('c1', storage)).toEqual([]);

    expect(loadUnselectedSources('c1', blocked)).toEqual([]);
    expect(() => saveUnselectedSources('c1', ['d1'], blocked)).not.toThrow();
  });
});
