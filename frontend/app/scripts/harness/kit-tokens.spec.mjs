import assert from 'node:assert/strict';
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';

import { readKitTokenDeclarations, stripCssComments } from './kit-tokens.mjs';

test('reads every custom property the kit declares, in file order', () => {
  const dir = mkdtempSync(join(tmpdir(), 'kit-'));
  mkdirSync(join(dir, 'theme'));
  writeFileSync(join(dir, 'theme.css'), ':root { --tpi-text: #111; }\n');
  writeFileSync(join(dir, 'kit.css'), '/* --ignored: 1px; */\n.x { --radius-card: 14px }\n');
  writeFileSync(join(dir, 'theme', 'tokens.css'), ':root{--space-1:0.25rem;--space-2: 0.5rem}');

  assert.deepEqual(readKitTokenDeclarations(dir), [
    { name: '--tpi-text', value: '#111' },
    { name: '--radius-card', value: '14px' },
    { name: '--space-1', value: '0.25rem' },
    { name: '--space-2', value: '0.5rem' },
  ]);
});

test('returns nothing when the kit is not installed', () => {
  assert.deepEqual(readKitTokenDeclarations(join(tmpdir(), 'no-such-kit')), []);
});

test('blanks comments but keeps the line count', () => {
  const text = 'a {\n/* one\ntwo */\ncolor: red; }';
  assert.equal(stripCssComments(text).split('\n').length, 4);
  assert.ok(!stripCssComments(text).includes('one'));
});

test('reads the same names as the old declaredProps, empty values included', () => {
  const dir = mkdtempSync(join(tmpdir(), 'kit-'));
  writeFileSync(join(dir, 'theme.css'), ':root { --empty:; --spaced : 1px; --last: 2px }\n');
  assert.deepEqual(
    readKitTokenDeclarations(dir).map(t => t.name),
    ['--empty', '--spaced', '--last'],
  );
});
