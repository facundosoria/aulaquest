import { describe, expect, it } from 'vitest';
import { greet } from './greeter';

describe('greet', () => {
  it('greets the given name', () => {
    expect(greet('Ada')).toBe('Hello, Ada!');
  });

  it('greets the world when there is no name', () => {
    expect(greet()).toBe('Hello, World!');
    expect(greet('   ')).toBe('Hello, World!');
  });
});
