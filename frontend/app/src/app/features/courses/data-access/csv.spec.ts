import { CSV_SEPARATOR, csvDocument, csvField } from './csv';

describe('csv', () => {
  it('splits the fields on a semicolon, which spreadsheets in es-AR expect', () => {
    expect(CSV_SEPARATOR).toBe(';');
  });

  it('leaves a plain field as it is', () => {
    expect(csvField('Román Riquelme')).toBe('Román Riquelme');
    expect(csvField('')).toBe('');
  });

  it('quotes a field that holds the separator, a quote or a line break', () => {
    expect(csvField('Pérez; Juan')).toBe('"Pérez; Juan"');
    expect(csvField('El "Pato"')).toBe('"El ""Pato"""');
    expect(csvField('línea 1\nlínea 2')).toBe('"línea 1\nlínea 2"');
    expect(csvField('fin\r')).toBe('"fin\r"');
  });

  it('builds the file with a BOM, one line per row and CRLF line ends', () => {
    const file = csvDocument([
      ['Nombre', 'Email'],
      ['Ana', 'usuario14@example.com'],
    ]);

    expect(file.startsWith('﻿')).toBe(true);
    expect(file.slice(1)).toBe('Nombre;Email\r\nAna;usuario14@example.com\r\n');
  });

  it('quotes the fields of every row, header included', () => {
    expect(csvDocument([['a;b'], ['c"d']]).slice(1)).toBe('"a;b"\r\n"c""d"\r\n');
  });

  it('neutralizes a field a spreadsheet would run as a formula', () => {
    expect(csvField('=1+1')).toBe("'=1+1");
    expect(csvField('@SUM(A1:A2)')).toBe("'@SUM(A1:A2)");
    expect(csvField('+54 9 351')).toBe("'+54 9 351");
  });

  it('neutralizes first and then quotes a formula that holds a quote or the separator', () => {
    expect(csvField('=HYPERLINK("http://x","click")')).toBe(
      '"\'=HYPERLINK(""http://x"",""click"")"',
    );
    expect(csvField('=A1;B1')).toBe('"\'=A1;B1"');
  });

  it('neutralizes a field that starts with a tab or a carriage return', () => {
    expect(csvField('\tcmd')).toBe("'\tcmd");
    expect(csvField('\rcmd')).toBe('"\'\rcmd"');
  });

  it('leaves a sign or an at sign in the middle of a field untouched', () => {
    expect(csvField('usuario14@example.com')).toBe('usuario14@example.com');
    expect(csvField('TP 2 - Recursión')).toBe('TP 2 - Recursión');
  });

  it('neutralizes the formulas of every row of a file, header included', () => {
    expect(csvDocument([['=cmd'], ['-2+3']]).slice(1)).toBe("'=cmd\r\n'-2+3\r\n");
  });
});
