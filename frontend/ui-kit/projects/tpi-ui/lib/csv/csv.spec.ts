import { describe, expect, it } from 'vitest';
import { CsvParseError, csvCellText, parseCsv, toCsv } from './csv';

const BOM = String.fromCharCode(0xfeff);

describe('parseCsv', () => {
  it('returns no rows for empty input', () => {
    expect(parseCsv('')).toEqual([]);
    expect(parseCsv(null)).toEqual([]);
    expect(parseCsv(undefined)).toEqual([]);
    expect(parseCsv('\n\r\n\n')).toEqual([]);
    expect(parseCsv(`${BOM}`)).toEqual([]);
  });

  it('parses simple rows with any line terminator and an optional final one', () => {
    const expected = [
      ['a', 'b'],
      ['1', '2'],
    ];
    expect(parseCsv('a,b\n1,2')).toEqual(expected);
    expect(parseCsv('a,b\r\n1,2\r\n')).toEqual(expected);
    expect(parseCsv('a,b\r1,2\r')).toEqual(expected);
    expect(parseCsv('a,b\n1,2\n')).toEqual(expected);
  });

  it('keeps empty fields, including trailing ones', () => {
    expect(parseCsv('a,,c\n,,\n1,')).toEqual([
      ['a', '', 'c'],
      ['', '', ''],
      ['1', ''],
    ]);
  });

  it('handles quoted fields with delimiters, quotes and line breaks', () => {
    expect(parseCsv('"a,b","say ""hi""","line1\nline2","crlf\r\nbreak"')).toEqual([
      ['a,b', 'say "hi"', 'line1\nline2', 'crlf\r\nbreak'],
    ]);
  });

  it('distinguishes an empty quoted field from an empty line', () => {
    expect(parseCsv('""\n\n"",')).toEqual([[''], ['', '']]);
    expect(parseCsv('a\n\nb', { skipEmptyLines: false })).toEqual([['a'], [''], ['b']]);
  });

  it('strips a leading BOM only', () => {
    expect(parseCsv(`${BOM}name,age\nAda,36`)).toEqual([
      ['name', 'age'],
      ['Ada', '36'],
    ]);
    expect(parseCsv(`a,${BOM}b`)).toEqual([['a', `${BOM}b`]]);
    expect(parseCsv(`${BOM}"quoted",x`)).toEqual([['quoted', 'x']]);
  });

  it('keeps quotes that appear inside unquoted fields', () => {
    expect(parseCsv('5" pipe,ab"c')).toEqual([['5" pipe', 'ab"c']]);
  });

  it('keeps text after a closing quote', () => {
    expect(parseCsv('"ab"cd,e')).toEqual([['abcd', 'e']]);
  });

  it('supports other delimiters', () => {
    expect(parseCsv('a;b\n"x;y";z', { delimiter: ';' })).toEqual([
      ['a', 'b'],
      ['x;y', 'z'],
    ]);
    expect(parseCsv('a\tb', { delimiter: '\t' })).toEqual([['a', 'b']]);
    expect(parseCsv('a,b', { delimiter: ';' })).toEqual([['a,b']]);
  });

  it('rejects invalid delimiters', () => {
    for (const delimiter of ['', ',,', '"', '\n', '\r']) {
      expect(() => parseCsv('a', { delimiter })).toThrow(RangeError);
    }
  });

  it('tolerates an unterminated quote by default', () => {
    expect(parseCsv('a,"open\nstill open')).toEqual([['a', 'open\nstill open']]);
  });

  it('throws on an unterminated quote in strict mode, reporting the line', () => {
    expect(() => parseCsv('a\nb,"open\nmore', { strict: true })).toThrow(CsvParseError);
    try {
      parseCsv('a\nb,"open\nmore', { strict: true });
    } catch (error) {
      expect((error as CsvParseError).line).toBe(2);
      expect((error as CsvParseError).name).toBe('CsvParseError');
    }
    expect(() => parseCsv('a,"ok"', { strict: true })).not.toThrow();
  });

  it('parses unicode and long fields', () => {
    expect(parseCsv('ñandú,日本語,😀\n')).toEqual([['ñandú', '日本語', '😀']]);
    const long = 'x'.repeat(100_000);
    expect(parseCsv(`${long},y`)).toEqual([[long, 'y']]);
  });

  describe('header mode', () => {
    it('returns objects keyed by the first row', () => {
      expect(parseCsv('name,age\nAda,36\nLin,41', { header: true })).toEqual([
        { name: 'Ada', age: '36' },
        { name: 'Lin', age: '41' },
      ]);
    });

    it('fills missing cells, drops extra ones and keeps the last duplicate column', () => {
      expect(parseCsv('a,b,a\n1\n1,2,3,4', { header: true })).toEqual([
        { a: '', b: '' },
        { a: '3', b: '2' },
      ]);
    });

    it('returns no records for empty input or a header only', () => {
      expect(parseCsv('', { header: true })).toEqual([]);
      expect(parseCsv('a,b\n', { header: true })).toEqual([]);
    });

    it('strips the BOM from the first column name', () => {
      expect(parseCsv(`${BOM}id\n1`, { header: true })).toEqual([{ id: '1' }]);
    });
  });
});

describe('csvCellText', () => {
  it('converts values to text', () => {
    expect(csvCellText(null)).toBe('');
    expect(csvCellText(undefined)).toBe('');
    expect(csvCellText('x')).toBe('x');
    expect(csvCellText(0)).toBe('0');
    expect(csvCellText(false)).toBe('false');
    expect(csvCellText(10n)).toBe('10');
    expect(csvCellText(new Date('2024-01-02T03:04:05Z'))).toBe('2024-01-02T03:04:05.000Z');
    expect(csvCellText(new Date(NaN))).toBe('');
    expect(csvCellText({ a: 1 })).toBe('{"a":1}');
    expect(csvCellText([1, 2])).toBe('[1,2]');
  });

  it('does not throw on circular structures', () => {
    const loop: Record<string, unknown> = {};
    loop['self'] = loop;
    expect(() => csvCellText(loop)).not.toThrow();
  });
});

describe('toCsv', () => {
  const rows = [
    { id: 1, name: 'Ada', note: 'plain' },
    { id: 2, name: 'Lin, "L"', note: 'two\nlines' },
  ];

  it('writes a header and rows with CRLF and no trailing terminator', () => {
    expect(toCsv(rows, ['id', 'name'])).toBe('id,name\r\n1,Ada\r\n2,"Lin, ""L"""');
  });

  it('quotes cells with delimiters, quotes and line breaks (RFC 4180)', () => {
    expect(toCsv(rows, ['note'], { header: false })).toBe('plain\r\n"two\nlines"');
    expect(toCsv([{ a: 'x\ry' }], ['a'], { header: false })).toBe('"x\ry"');
    expect(toCsv([{ a: 'say "hi"' }], ['a'], { header: false })).toBe('"say ""hi"""');
  });

  it('supports column definitions with headers and formatters', () => {
    const csv = toCsv(
      rows,
      [
        { key: 'id', header: 'ID' },
        { key: 'name', header: 'Full name', format: value => String(value).toUpperCase() },
      ],
      { eol: '\n' },
    );
    expect(csv).toBe('ID,Full name\n1,ADA\n2,"LIN, ""L"""');
  });

  it('exports missing properties, null and undefined as empty cells', () => {
    expect(toCsv([{ a: 1 }, { a: null, b: undefined }], ['a', 'b'] as never)).toBe(
      'a,b\r\n1,\r\n,',
    );
  });

  it('serialises dates, booleans and objects', () => {
    expect(
      toCsv([{ d: new Date('2024-01-01T00:00:00Z'), b: true, o: { x: 1 } }], ['d', 'b', 'o'], {
        header: false,
      }),
    ).toBe('2024-01-01T00:00:00.000Z,true,"{""x"":1}"');
  });

  it('adds the BOM and the trailing terminator on request', () => {
    expect(toCsv([{ a: 1 }], ['a'], { bom: true, trailingEol: true })).toBe(`${BOM}a\r\n1\r\n`);
    expect(toCsv([{ a: 1 }], ['a']).startsWith(`${BOM}`)).toBe(false);
  });

  it('returns an empty string for no rows without a header, and the header alone otherwise', () => {
    expect(toCsv([], ['a'], { header: false })).toBe('');
    expect(toCsv<{ a: number }>(null, ['a'])).toBe('a');
    expect(toCsv([], ['a'], { trailingEol: true })).toBe('a\r\n');
    expect(toCsv([], [], { header: false })).toBe('');
  });

  it('quotes the delimiter of a custom separator', () => {
    expect(toCsv([{ a: 'x;y', b: 'p,q' }], ['a', 'b'], { delimiter: ';', header: false })).toBe(
      '"x;y";p,q',
    );
  });

  it('rejects invalid delimiters', () => {
    expect(() => toCsv(rows, ['id'], { delimiter: '"' })).toThrow(RangeError);
    expect(() => toCsv(rows, ['id'], { delimiter: '' })).toThrow(RangeError);
  });

  it('quotes header cells too', () => {
    expect(toCsv([{ a: 1 }], [{ key: 'a', header: 'A, "b"' }])).toBe('"A, ""b"""\r\n1');
  });

  it('neutralises formulas only when asked, and never alters numbers', () => {
    const data = [{ t: '=SUM(A1)', n: -5, m: '-note', ok: 'safe', p: '+1', a: '@x' }];
    const keys = ['t', 'n', 'm', 'ok', 'p', 'a'] as const;
    expect(toCsv(data, keys, { header: false })).toBe('=SUM(A1),-5,-note,safe,+1,@x');
    expect(toCsv(data, keys, { header: false, escapeFormulas: true })).toBe(
      "'=SUM(A1),-5,'-note,safe,'+1,'@x",
    );
    expect(toCsv([{ t: '\tx' }], ['t'], { header: false, escapeFormulas: true })).toBe("'\tx");
  });

  it('protects formatted output too when escaping formulas', () => {
    expect(
      toCsv([{ t: 'a' }], [{ key: 't', format: () => '=1+1' }], {
        header: false,
        escapeFormulas: true,
      }),
    ).toBe("'=1+1");
  });

  it('round-trips through parseCsv', () => {
    const tricky = [
      { a: 'plain', b: 'with,comma', c: 'with "quotes"', d: 'multi\nline', e: '' },
      { a: ' padded ', b: 'ñandú', c: '😀', d: 'a\r\nb', e: ';' },
    ];
    const keys = ['a', 'b', 'c', 'd', 'e'] as const;
    for (const options of [{}, { bom: true }, { eol: '\n' as const }, { delimiter: ';' }]) {
      const csv = toCsv(tricky, keys, options);
      expect(parseCsv(csv, { header: true, delimiter: options.delimiter })).toEqual(tricky);
    }
  });
});
