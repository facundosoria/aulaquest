import { describe, expect, it } from 'vitest';
import { CHEST_SYMBOLS } from './chest-game';

describe('CHEST_SYMBOLS catalogue', () => {
  it('defines all 14 distinct symbols matching the backend deck', () => {
    expect(CHEST_SYMBOLS).toHaveLength(14);
    const ids = CHEST_SYMBOLS.map(symbol => symbol.id);
    expect(new Set(ids).size).toBe(14);
    expect(ids).toEqual([
      'kotlin',
      'go',
      'typescript',
      'javascript',
      'csharp',
      'python',
      'sql',
      'php',
      'rust',
      'neo4j',
      'mongodb',
      'java',
      'css',
      'html',
    ]);
  });

  it('maps every symbol to a non-empty label and chest card asset path', () => {
    for (const symbol of CHEST_SYMBOLS) {
      expect(symbol.name.trim().length).toBeGreaterThan(0);
      expect(symbol.image).toMatch(/^assets\/roadmap\/chest\/cards\/[a-z0-9]+\.(svg|webp)$/);
    }
  });
});
