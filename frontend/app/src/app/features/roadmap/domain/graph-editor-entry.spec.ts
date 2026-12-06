import { initialGraphOwner } from './graph-editor-entry';

describe('initialGraphOwner', () => {
  const nodes = [{ id: 'a' }, { id: 'b' }];

  it('opens the requested node when it belongs to the roadmap', () => {
    let calls = 0;
    const owner = initialGraphOwner(nodes, 'b', () => {
      calls++;
      return 'a';
    });

    expect(owner).toBe('b');
    expect(calls).toBe(0);
  });

  it('falls back when the requested node is unknown', () => {
    expect(initialGraphOwner(nodes, 'missing', () => 'a')).toBe('a');
  });

  it('falls back when no node is requested', () => {
    expect(initialGraphOwner(nodes, null, () => 'a')).toBe('a');
    expect(initialGraphOwner(nodes, '', () => 'a')).toBe('a');
  });

  it('returns the fallback even when it is null', () => {
    expect(initialGraphOwner([], 'a', () => null)).toBeNull();
  });
});
