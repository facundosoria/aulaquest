import { describe, expect, it } from 'vitest';

import { emailOfCredential } from './google-credential';

function token(claims: object): string {
  const bytes = new TextEncoder().encode(JSON.stringify(claims));
  const payload = btoa(String.fromCharCode(...bytes))
    .replace(/\+/g, '-')
    .replace(/\//g, '_')
    .replace(/=+$/, '');
  return `header.${payload}.signature`;
}

describe('emailOfCredential', () => {
  it('reads the address and lowercases it', () => {
    expect(emailOfCredential(token({ email: ' usuario17@example.com ' }))).toBe('usuario17@example.com');
  });

  it('reads an address with characters outside ASCII elsewhere in the token', () => {
    expect(emailOfCredential(token({ name: 'Zoë Pérez', email: 'usuario18@example.com' }))).toBe(
      'usuario18@example.com',
    );
  });

  it('gives null when the token has no address', () => {
    expect(emailOfCredential(token({ sub: '1' }))).toBeNull();
    expect(emailOfCredential(token({ email: 42 }))).toBeNull();
  });

  it('gives null, and never throws, for something that is not a token', () => {
    expect(emailOfCredential('')).toBeNull();
    expect(emailOfCredential('abc')).toBeNull();
    expect(emailOfCredential('a.%%%.c')).toBeNull();
    expect(emailOfCredential('a.bm90LWpzb24.c')).toBeNull();
  });
});
