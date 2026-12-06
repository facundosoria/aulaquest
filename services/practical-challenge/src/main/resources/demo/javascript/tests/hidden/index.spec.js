import { expect, test } from 'vitest';
import { greet } from '../../src/index.js';

test('keeps the supplied name intact', () => {
  expect(greet('Ada Lovelace')).toBe('Hello, Ada Lovelace!');
});
