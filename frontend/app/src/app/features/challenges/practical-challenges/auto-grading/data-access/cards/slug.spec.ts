import { DEFAULT_SLUG, MAX_SLUG_LENGTH, slugify, uniqueSlug } from './slug';

describe('slugify', () => {
  it('lowercases and joins words with dashes', () => {
    expect(slugify('Casos Base y Conectividad Directa')).toBe('casos-base-y-conectividad-directa');
  });

  it('strips accents and tildes', () => {
    expect(slugify('Árboles ñandú')).toBe('arboles-nandu');
  });

  it('falls back to "prueba" when nothing is left', () => {
    expect(slugify('  --- ')).toBe(DEFAULT_SLUG);
    expect(DEFAULT_SLUG).toBe('prueba');
    expect(slugify('')).toBe('prueba');
  });

  it('collapses runs of other characters and trims dashes at both ends', () => {
    expect(slugify('--Hola,   mundo!!--')).toBe('hola-mundo');
  });

  it('cuts 100 characters down to 64', () => {
    const slug = slugify('a'.repeat(100));

    expect(MAX_SLUG_LENGTH).toBe(64);
    expect(slug).toBe('a'.repeat(64));
  });

  it('never ends with a dash after the cut', () => {
    const slug = slugify(`${'a'.repeat(63)} b`);

    expect(slug).toBe('a'.repeat(63));
  });
});

describe('uniqueSlug', () => {
  it('keeps the base when it is free', () => {
    expect(uniqueSlug('prueba-1', ['otra'])).toBe('prueba-1');
  });

  it('adds -2 on a collision, then -3', () => {
    expect(uniqueSlug('prueba', ['prueba'])).toBe('prueba-2');
    expect(uniqueSlug('prueba', ['prueba', 'prueba-2'])).toBe('prueba-3');
  });

  it('compares ids without case', () => {
    expect(uniqueSlug('casos', ['CASOS'])).toBe('casos-2');
    expect(uniqueSlug('casos', ['CASOS', 'Casos-2'])).toBe('casos-3');
  });

  it('shortens the base so the suffix never exceeds 64 characters', () => {
    const base = 'a'.repeat(64);

    const slug = uniqueSlug(base, [base]);

    expect(slug).toBe(`${'a'.repeat(62)}-2`);
    expect(slug.length).toBe(64);
  });

  it('does not leave a double dash when the shortened base ends in a dash', () => {
    const base = `${'a'.repeat(62)}-b`;

    expect(uniqueSlug(base, [base])).toBe(`${'a'.repeat(62)}-2`);
  });
});
