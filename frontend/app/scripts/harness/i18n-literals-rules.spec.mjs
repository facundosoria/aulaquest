import assert from 'node:assert/strict';
import { test } from 'node:test';

import { htmlLines, scanSource, tsLines } from './i18n-literals-rules.mjs';

const TS = 'src/app/features/x/x.component.ts';
const HTML = 'src/app/features/x/x.component.html';

test('flags string literals with Spanish in TypeScript', () => {
  // GIVEN
  const source = ["const a = 'Guardá los cambios';", 'const b = "¿Seguro?";', "const c = 'ok';"];

  // WHEN / THEN
  assert.deepEqual(tsLines(source.join('\n')), [1, 2]);
});

test('ignores Spanish in line and block comments', () => {
  // GIVEN
  const source = [
    '// Acción del botón',
    '/**',
    ' * Descripción larga',
    ' */',
    "const key = 'admin.title'; // título",
  ];

  // WHEN / THEN
  assert.deepEqual(tsLines(source.join('\n')), []);
});

test('reports each line of a template literal and skips its HTML comments', () => {
  // GIVEN
  const source = [
    'template: `',
    '  <!-- Sección -->',
    '  <h1>{{ title() }}</h1>',
    '  <p>Página</p>',
    '`,',
  ];

  // WHEN / THEN
  assert.deepEqual(tsLines(source.join('\n')), [4]);
});

test('skips the CSS comments of inline styles', () => {
  // GIVEN
  const source = [
    'styles: `',
    '  /* La banda',
    '     "Sin explicación" */',
    '  .a { color: red; }',
    '`,',
  ];

  // WHEN / THEN
  assert.deepEqual(tsLines(source.join('\n')), []);
});

test('keeps line numbers after escapes and URLs inside strings', () => {
  // GIVEN
  const source = ["const url = 'https://x.dev';", "const s = 'it\\'s';", "const t = 'Menú';"];

  // WHEN / THEN
  assert.deepEqual(tsLines(source.join('\n')), [3]);
});

test('an unclosed quote only drops its own line', () => {
  // GIVEN: a quote inside a regular expression
  const source = ['const re = /[\'"]/;', "const t = 'Menú';"];

  // WHEN / THEN
  assert.deepEqual(tsLines(source.join('\n')), [2]);
});

test('flags Spanish in HTML outside comments', () => {
  // GIVEN
  const source = ['<!-- Botón de acción -->', '<button>Guardá</button>', "<p>{{ 'a.b' | t }}</p>"];

  // WHEN / THEN
  assert.deepEqual(htmlLines(source.join('\n')), [2]);
});

test('an i18n-exempt marker with a reason exempts its line and the next one', () => {
  // GIVEN
  const source = [
    '// i18n-exempt: agreed fallback while the dictionary loads',
    "const a = 'Ocurrió un error';",
    "const b = 'Sin conexión'; // i18n-exempt: proper noun",
    "const c = 'ok';",
    "const d = 'Menú';",
  ];

  // WHEN / THEN
  assert.deepEqual(scanSource(source.join('\n'), TS), [5]);
});

test('a marker without a reason exempts nothing', () => {
  // GIVEN
  const source = ['<!-- i18n-exempt: -->', '<p>Página</p>'];

  // WHEN / THEN
  assert.deepEqual(scanSource(source.join('\n'), HTML), [2]);
});
