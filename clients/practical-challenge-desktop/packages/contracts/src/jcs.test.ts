import { describe, expect, it } from 'vitest';
import { canonicalizeJcs, JcsError } from './jcs';

/** The IEEE 754 double with these 64 bits, as the RFC 8785 appendix B lists them. */
function fromBits(hex: string): number {
  const view = new DataView(new ArrayBuffer(8));
  view.setBigUint64(0, BigInt(`0x${hex}`));
  return view.getFloat64(0);
}

describe('canonicalizeJcs: literals and structure', () => {
  it('serializes the literals', () => {
    expect(canonicalizeJcs(null)).toBe('null');
    expect(canonicalizeJcs(true)).toBe('true');
    expect(canonicalizeJcs(false)).toBe('false');
  });

  it('emits no whitespace', () => {
    expect(canonicalizeJcs({ a: [1, 2, { b: null }], c: 'x' })).toBe(
      '{"a":[1,2,{"b":null}],"c":"x"}',
    );
  });

  it('keeps array order and sorts object members by key', () => {
    expect(canonicalizeJcs({ b: [3, 1, 2], a: {}, c: [] })).toBe('{"a":{},"b":[3,1,2],"c":[]}');
  });

  it('is independent of the insertion order of the keys', () => {
    const one = canonicalizeJcs({ z: 1, a: { y: 2, b: 3 } });
    const other = canonicalizeJcs({ a: { b: 3, y: 2 }, z: 1 });
    expect(one).toBe(other);
  });
});

describe('canonicalizeJcs: key ordering (RFC 8785, 3.2.3)', () => {
  it('sorts by UTF-16 code units, which puts a surrogate pair before U+FB33', () => {
    const input = JSON.parse(
      '{"\\u20ac":"Euro Sign","\\r":"Carriage Return","\\ufb33":"Hebrew Letter Dalet With Dagesh","1":"One","\\ud83d\\ude00":"Emoji: Grinning Face","\\u0080":"Control","\\u00f6":"Latin Small Letter O With Diaeresis"}',
    ) as Record<string, string>;
    // The order is read from the text: a parsed object would list "1" first whatever the text says.
    const keys = [...canonicalizeJcs(input).matchAll(/"((?:[^"\\]|\\.)*)":"/g)].map(
      (match) => JSON.parse(`"${match[1] ?? ''}"`) as string,
    );
    expect(keys).toEqual(['\r', '1', '\u0080', 'ö', '€', '\u{1f600}', 'דּ']);
  });

  it('sorts keys that are prefixes of each other by length', () => {
    expect(canonicalizeJcs({ ab: 1, a: 2, abc: 3 })).toBe('{"a":2,"ab":1,"abc":3}');
  });

  it('sorts uppercase before lowercase (code unit order, not locale order)', () => {
    expect(canonicalizeJcs({ a: 1, B: 2 })).toBe('{"B":2,"a":1}');
  });
});

describe('canonicalizeJcs: strings (RFC 8785, 3.2.2.2)', () => {
  it('escapes the two-character sequences and lowercase \\u00xx for other control characters', () => {
    expect(canonicalizeJcs('\b\t\n\f\r"\\')).toBe('"\\b\\t\\n\\f\\r\\"\\\\"');
    expect(canonicalizeJcs('\u0000\u001f\u000f')).toBe('"\\u0000\\u001f\\u000f"');
  });

  it('does not escape the solidus, DEL or non-ASCII characters', () => {
    expect(canonicalizeJcs('/\u007f€\u{1f600}')).toBe('"/\u007f€\u{1f600}"');
  });

  it('escapes member names the same way', () => {
    expect(canonicalizeJcs({ 'a\nb': 1 })).toBe('{"a\\nb":1}');
  });

  it('rejects a lone surrogate, in a value or in a key', () => {
    expect(() => canonicalizeJcs('\ud800')).toThrow(JcsError);
    expect(() => canonicalizeJcs('\udc00x')).toThrow(JcsError);
    expect(() => canonicalizeJcs({ '\ud800': 1 })).toThrow(JcsError);
  });

  it('accepts a valid surrogate pair', () => {
    expect(canonicalizeJcs('😀')).toBe('"\u{1f600}"');
  });
});

describe('canonicalizeJcs: numbers (RFC 8785, 3.2.2.3 and appendix B)', () => {
  const vectors: readonly (readonly [string, string])[] = [
    ['0000000000000000', '0'],
    ['8000000000000000', '0'],
    ['0000000000000001', '5e-324'],
    ['8000000000000001', '-5e-324'],
    ['7fefffffffffffff', '1.7976931348623157e+308'],
    ['ffefffffffffffff', '-1.7976931348623157e+308'],
    ['4340000000000000', '9007199254740992'],
    ['c340000000000000', '-9007199254740992'],
    ['4430000000000000', '295147905179352830000'],
    ['44b52d02c7e14af5', '9.999999999999997e+22'],
    ['44b52d02c7e14af6', '1e+23'],
    ['44b52d02c7e14af7', '1.0000000000000001e+23'],
    ['444b1ae4d6e2ef4e', '999999999999999700000'],
    ['444b1ae4d6e2ef4f', '999999999999999900000'],
    ['444b1ae4d6e2ef50', '1e+21'],
    ['3eb0c6f7a0b5ed8c', '9.999999999999997e-7'],
    ['3eb0c6f7a0b5ed8d', '0.000001'],
    ['41dfffffffc00000', '2147483647'],
    ['4024000000000000', '10'],
    ['3ff0000000000000', '1'],
  ];

  it.each(vectors)('formats the double 0x%s as %s', (bits, expected) => {
    expect(canonicalizeJcs(fromBits(bits))).toBe(expected);
  });

  it('formats the usual cases', () => {
    expect(canonicalizeJcs(-0)).toBe('0');
    expect(canonicalizeJcs(1.5)).toBe('1.5');
    expect(canonicalizeJcs(-1)).toBe('-1');
    expect(canonicalizeJcs(1e30)).toBe('1e+30');
  });

  it('rejects the values JSON cannot represent', () => {
    expect(() => canonicalizeJcs(Number.NaN)).toThrow(JcsError);
    expect(() => canonicalizeJcs(Number.POSITIVE_INFINITY)).toThrow(JcsError);
    expect(() => canonicalizeJcs(Number.NEGATIVE_INFINITY)).toThrow(JcsError);
  });
});

describe('canonicalizeJcs: the RFC 8785 example (3.2.3)', () => {
  it('reproduces the published output byte for byte', () => {
    const input = JSON.parse(
      '{"numbers": [333333333.33333329, 1E30, 4.50, 2e-3, 0.000000000000000000000000001],' +
        '"string": "\\u20ac$\\u000F\\u000aA\'\\u0042\\u0022\\u005c\\\\\\"\\/",' +
        '"literals": [null, true, false]}',
    ) as unknown;
    expect(canonicalizeJcs(input)).toBe(
      '{"literals":[null,true,false],"numbers":[333333333.3333333,1e+30,4.5,0.002,1e-27],' +
        '"string":"€$\\u000f\\nA\'B\\"\\\\\\\\\\"/"}',
    );
  });
});

describe('canonicalizeJcs: limits', () => {
  it('rejects what is not JSON data', () => {
    expect(() => canonicalizeJcs(undefined)).toThrow(JcsError);
    expect(() => canonicalizeJcs(() => 1)).toThrow(JcsError);
    expect(() => canonicalizeJcs(Symbol('x'))).toThrow(JcsError);
    expect(() => canonicalizeJcs(10n)).toThrow(JcsError);
    expect(() => canonicalizeJcs({ a: undefined })).toThrow(JcsError);
    expect(() => canonicalizeJcs([undefined])).toThrow(JcsError);
  });

  it('rejects objects that are not plain (a Date, a Map, a class instance)', () => {
    expect(() => canonicalizeJcs(new Date(0))).toThrow(JcsError);
    expect(() => canonicalizeJcs(new Map())).toThrow(JcsError);
    expect(() =>
      canonicalizeJcs(
        new (class Foo {
          readonly x = 1;
        })(),
      ),
    ).toThrow(JcsError);
  });

  it('accepts an object without a prototype', () => {
    const bare = Object.create(null) as Record<string, unknown>;
    bare['k'] = 1;
    expect(canonicalizeJcs(bare)).toBe('{"k":1}');
  });

  it('rejects a cycle and an excessive depth instead of overflowing the stack', () => {
    const cyclic: Record<string, unknown> = {};
    cyclic['self'] = cyclic;
    expect(() => canonicalizeJcs(cyclic)).toThrow(JcsError);
    let deep: unknown = 0;
    for (let i = 0; i < 200; i += 1) deep = [deep];
    expect(() => canonicalizeJcs(deep)).toThrow(JcsError);
  });

  it('does not treat a shared (not cyclic) reference as a cycle', () => {
    const shared = { x: 1 };
    expect(canonicalizeJcs({ a: shared, b: shared })).toBe('{"a":{"x":1},"b":{"x":1}}');
  });

  it('keeps a __proto__ member of parsed JSON as data', () => {
    const parsed = JSON.parse('{"__proto__":{"x":1},"a":2}') as unknown;
    expect(canonicalizeJcs(parsed)).toBe('{"__proto__":{"x":1},"a":2}');
  });
});
