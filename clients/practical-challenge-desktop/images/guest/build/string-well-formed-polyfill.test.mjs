import test from 'node:test';
import assert from 'node:assert/strict';
import { isWellFormedString, toWellFormedString } from './string-well-formed-polyfill.mjs';

test('detects lone high and low surrogates', () => {
  assert.equal(isWellFormedString('\ud800'), false);
  assert.equal(isWellFormedString('\udc00'), false);
});

test('accepts valid surrogate pairs and empty strings', () => {
  assert.equal(isWellFormedString(''), true);
  assert.equal(isWellFormedString('\ud83d\ude00'), true);
  assert.equal(toWellFormedString('\ud83d\ude00'), '\ud83d\ude00');
});

test('replaces all unpaired surrogates with replacement characters', () => {
  assert.equal(toWellFormedString('a\ud800b\udc00c'), 'a\ufffdb\ufffdc');
});
