import {
  DISPLAY_NAME_MAX_LENGTH,
  countHttpServices,
  displayNameError,
  normalizeDisplayName,
  isValidComponentName,
  isValidRootPath,
  normalizeRootPath,
  rootsOverlap,
  suggestComponentName,
  suggestRootPath,
  toComponentSlug,
  toPendingComponent,
} from './component-add.models';

describe('component add models', () => {
  it('slugs a name to kebab-case', () => {
    expect(toComponentSlug('  Java Backend! ')).toBe('java-backend');
  });

  it('repeats the same technology and function with -2, -3 and never an existing id', () => {
    const existing = [
      { id: 'java-backend', rootPath: 'api' },
      { id: 'java-backend-2', rootPath: 'api-2' },
    ];
    expect(suggestComponentName('java', 'BACKEND', [])).toBe('java-backend');
    expect(suggestComponentName('java', 'BACKEND', existing)).toBe('java-backend-3');
    expect(suggestRootPath('BACKEND', existing)).toBe('api-3');
    expect(suggestRootPath('FRONTEND', existing)).toBe('web');
  });

  it('treats the top folder of a nested root as taken', () => {
    expect(suggestRootPath('BACKEND', [{ id: 'a', rootPath: 'api/v1' }])).toBe('api-2');
  });

  it('accepts only lowercase kebab-case ids', () => {
    expect(isValidComponentName('java-backend-2')).toBe(true);
    for (const bad of ['', 'Java', 'a_b', '-a', 'a--b', 'a b']) {
      expect(isValidComponentName(bad)).toBe(false);
    }
  });

  it('accepts relative paths of plain segments only', () => {
    expect(isValidRootPath('services/api')).toBe(true);
    expect(isValidRootPath('services\\api/')).toBe(true);
    for (const bad of ['', '/etc', '\\x', '../x', 'a/./b', 'a/../b', 'C:/x', 'a b']) {
      expect(isValidRootPath(bad)).toBe(false);
    }
    expect(normalizeRootPath(' services\\\\api// ')).toBe('services/api');
  });

  it('flags equal and nested roots but not siblings with a shared prefix', () => {
    expect(rootsOverlap('api', 'api')).toBe(true);
    expect(rootsOverlap('api', 'api/v2')).toBe(true);
    expect(rootsOverlap('api/v2', 'api')).toBe(true);
    expect(rootsOverlap('api', 'api-2')).toBe(false);
  });

  describe('display name', () => {
    it('trims it and treats blank as no name', () => {
      expect(normalizeDisplayName('  Servicio de notas \t')).toBe('Servicio de notas');
      expect(normalizeDisplayName('   ')).toBe('');
    });

    it('accepts empty, accented and exactly-limit names (spaces around do not count)', () => {
      expect(displayNameError('')).toBeNull();
      expect(displayNameError('  API de alumnos  ')).toBeNull();
      expect(displayNameError('x'.repeat(DISPLAY_NAME_MAX_LENGTH))).toBeNull();
      expect(displayNameError(` ${'x'.repeat(DISPLAY_NAME_MAX_LENGTH)} `)).toBeNull();
    });

    it('rejects a name past the limit', () => {
      expect(displayNameError('x'.repeat(DISPLAY_NAME_MAX_LENGTH + 1))).toBe('displayNameTooLong');
    });

    it('rejects control characters inside the name', () => {
      for (const value of ['a\nb', 'a\tb', 'a\u0000b', 'a\u007fb', 'a\u009fb']) {
        expect(displayNameError(value)).toBe('displayNameInvalid');
      }
    });
  });

  it('counts only the components flagged as HTTP services', () => {
    expect(countHttpServices([])).toBe(0);
    expect(
      countHttpServices([
        { id: 'a', rootPath: 'a', httpService: true },
        { id: 'b', rootPath: 'b' },
        { id: 'c', rootPath: 'c', httpService: false },
        { id: 'd', rootPath: 'd', httpService: true },
      ]),
    ).toBe(2);
  });

  it('keeps the readable name and the HTTP service flag of a component added to the draft', () => {
    const base = { technologyId: 'java', function: 'BACKEND' as const };
    expect(
      toPendingComponent({
        ...base,
        name: 'java-backend',
        rootPath: 'api',
        displayName: 'Servicio de notas',
        stackId: 'spring-boot',
      }),
    ).toEqual({
      id: 'java-backend',
      rootPath: 'api',
      displayName: 'Servicio de notas',
      httpService: true,
    });
    expect(toPendingComponent({ ...base, name: 'java-backend', rootPath: 'api' })).toEqual({
      id: 'java-backend',
      rootPath: 'api',
    });
  });
});
