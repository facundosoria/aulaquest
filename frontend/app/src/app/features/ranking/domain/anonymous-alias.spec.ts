import { anonymousAlias } from './anonymous-alias';

describe('anonymousAlias', () => {
  it('gives a programming word and an adjective, in the order of each language', () => {
    for (let position = 1; position <= 100; position++) {
      // Spanish: "Lambda veloz" (noun, then a lowercase adjective). English: "Swift Lambda".
      expect(anonymousAlias('c-1', position, 'es')).toMatch(/^\p{Lu}\S* \p{Ll}+$/u);
      expect(anonymousAlias('c-1', position, 'en')).toMatch(/^\p{Lu}\S* \p{Lu}\S*$/u);
    }
  });

  it('is the same for the same course and position', () => {
    expect(anonymousAlias('c-1', 7, 'es')).toBe(anonymousAlias('c-1', 7, 'es'));
  });

  it('never repeats a name inside a course of a hundred students or more', () => {
    for (const course of ['c-1', 'cohort-2026', '6f1d2c4e-0000-4a5b-9c8d-123456789abc']) {
      const names = Array.from({ length: 512 }, (_, i) => anonymousAlias(course, i + 1, 'es'));
      expect(new Set(names).size).toBe(512);
    }
  });

  it('orders the names differently in each course', () => {
    const first = (course: string): string[] =>
      Array.from({ length: 5 }, (_, i) => anonymousAlias(course, i + 1, 'es')!);
    expect(first('c-1')).not.toEqual(first('c-2'));
  });

  it('returns null outside the pool, so the backend pseudonym stays', () => {
    expect(anonymousAlias('c-1', 0, 'es')).toBeNull();
    expect(anonymousAlias('c-1', 513, 'es')).toBeNull();
  });
});
