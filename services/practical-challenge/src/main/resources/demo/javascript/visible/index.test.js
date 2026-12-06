import { expect, test } from 'vitest';
import { greet } from '../src/index.js';

test('greets the supplied name', () => {
  expect(greet('World')).toBe('Hello, World!');
});
