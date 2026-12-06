import {
  MAX_JAVA_NAME_LENGTH,
  MAX_METHODS_PER_CARD,
  isValidBinaryClassName,
  isValidJavaIdentifier,
  parseMethodList,
} from './java-names';

describe('java-names', () => {
  describe('isValidBinaryClassName', () => {
    it('accepts ar.edu.utn.Foo, Foo, a.b.Outer$Inner and ñandú.Cálculo', () => {
      for (const name of ['ar.edu.utn.Foo', 'Foo', 'a.b.Outer$Inner', 'ñandú.Cálculo']) {
        expect({ name, valid: isValidBinaryClassName(name) }).toEqual({ name, valid: true });
      }
    });

    it('rejects ar.edu.9utn.Foo, a..B, a.B., class, true, _ and the empty name', () => {
      for (const name of ['ar.edu.9utn.Foo', 'a..B', 'a.B.', 'class', 'true', '_', '']) {
        expect({ name, valid: isValidBinaryClassName(name) }).toEqual({ name, valid: false });
      }
    });

    it('rejects a name of 257 characters and accepts one of 256', () => {
      expect(isValidBinaryClassName('a'.repeat(MAX_JAVA_NAME_LENGTH + 1))).toBe(false);
      expect(isValidBinaryClassName('a'.repeat(MAX_JAVA_NAME_LENGTH))).toBe(true);
    });

    it('rejects a reserved word used as one of the parts', () => {
      expect(isValidBinaryClassName('ar.edu.int.Foo')).toBe(false);
      expect(isValidBinaryClassName('ar.edu.utn.null')).toBe(false);
    });
  });

  describe('isValidJavaIdentifier', () => {
    it('accepts plain, $-prefixed, _-prefixed and accented identifiers', () => {
      for (const name of ['testGrafoVacio', '$x', '_x', 'ñandú', 'a1']) {
        expect({ name, valid: isValidJavaIdentifier(name) }).toEqual({ name, valid: true });
      }
    });

    it('rejects digits first, separators, reserved words and the empty name', () => {
      for (const name of ['9abc', 'a.b', 'a-b', 'void', 'false', '_', '', 'a b']) {
        expect({ name, valid: isValidJavaIdentifier(name) }).toEqual({ name, valid: false });
      }
    });

    it('rejects an identifier longer than 256 characters', () => {
      expect(isValidJavaIdentifier('m'.repeat(MAX_JAVA_NAME_LENGTH + 1))).toBe(false);
    });
  });

  describe('parseMethodList', () => {
    it('splits by comma, trims and drops empty entries', () => {
      expect(parseMethodList(' testA ,testB,, ')).toEqual({
        methods: ['testA', 'testB'],
        errors: [],
      });
    });

    it('returns no methods and no errors for a blank input', () => {
      expect(parseMethodList('   ')).toEqual({ methods: [], errors: [] });
    });

    it('reports every invalid name with its code', () => {
      expect(parseMethodList('testA, 9bad, class').errors).toEqual([
        { code: 'invalidName', name: '9bad' },
        { code: 'invalidName', name: 'class' },
      ]);
    });

    it('reports a name repeated within the card once', () => {
      expect(parseMethodList('testA, testB, testA, testA')).toEqual({
        methods: ['testA', 'testB', 'testA', 'testA'],
        errors: [{ code: 'duplicate', name: 'testA' }],
      });
    });

    it('accepts exactly 100 methods and reports more than 100', () => {
      const names = (count: number): string =>
        Array.from({ length: count }, (_, index) => `m${index}`).join(',');

      expect(parseMethodList(names(MAX_METHODS_PER_CARD)).errors).toEqual([]);
      expect(parseMethodList(names(MAX_METHODS_PER_CARD + 1)).errors).toEqual([
        { code: 'tooMany' },
      ]);
    });
  });
});
