import { describe, expect, it } from 'vitest';
import {
  MAX_REQUEST_BODY_BYTES,
  MAX_RESPONSE_BODY_BYTES,
  REQUEST_TIMEOUT_MS,
  buildUrl,
  capUtf8,
  isAllowedMethod,
  isForbiddenHeader,
  utf8Length,
  validateRequest,
} from './api-request-policy';
import type { ApiRequest } from '../shared/api';

const valid = () => ({
  method: 'GET',
  path: '/students',
  query: [{ name: 'prefix', value: 'a' }],
  headers: [{ name: 'Accept', value: 'application/json' }],
  body: '',
});

describe('api request policy - limits and helpers', () => {
  it('exposes the documented limits', () => {
    expect(MAX_REQUEST_BODY_BYTES).toBe(1024 * 1024);
    expect(MAX_RESPONSE_BODY_BYTES).toBe(2 * 1024 * 1024);
    expect(REQUEST_TIMEOUT_MS).toBe(15_000);
  });

  it('counts UTF-8 bytes, including multibyte characters', () => {
    expect(utf8Length('abc')).toBe(3);
    expect(utf8Length('ñ')).toBe(2);
    expect(utf8Length('€')).toBe(3);
    expect(utf8Length('😀')).toBe(4);
  });

  it('truncates a response without cutting a code point and warns', () => {
    expect(capUtf8('hola', 10)).toEqual({ body: 'hola', truncated: false });
    expect(capUtf8('abcdef', 3)).toEqual({ body: 'abc', truncated: true });
    expect(capUtf8('😀😀', 4)).toEqual({ body: '😀', truncated: true });
    expect(capUtf8('', 0)).toEqual({ body: '', truncated: false });
  });

  it('allows only the documented methods', () => {
    for (const method of ['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS'])
      expect(isAllowedMethod(method)).toBe(true);
    for (const method of ['TRACE', 'CONNECT', 'get', '', 'FETCH'])
      expect(isAllowedMethod(method)).toBe(false);
  });

  it('forbids hop-by-hop, host and proxy headers case-insensitively', () => {
    for (const name of [
      'Host',
      'host',
      'Connection',
      'Proxy-Authorization',
      'proxy-anything',
      'Transfer-Encoding',
      'Content-Length',
      ':authority',
    ])
      expect(isForbiddenHeader(name)).toBe(true);
    expect(isForbiddenHeader('Accept')).toBe(false);
    expect(isForbiddenHeader('X-Trace')).toBe(false);
  });
});

describe('api request policy - validateRequest', () => {
  it('normalizes a valid relative request', () => {
    const result = validateRequest(valid());
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(result.request).toEqual({
      method: 'GET',
      path: '/students',
      query: [{ name: 'prefix', value: 'a' }],
      headers: [{ name: 'Accept', value: 'application/json' }],
      body: '',
    });
  });

  it('resolves in-root dot segments but never an escaping ..', () => {
    expect(validateRequest({ ...valid(), path: '/a/../b' })).toMatchObject({ ok: true });
    for (const path of ['/../etc/passwd', '/a/../../x', '..', '/..'])
      expect(validateRequest({ ...valid(), path }).ok).toBe(false);
  });

  it.each([
    ['an absolute http URL', 'http://evil.example/x'],
    ['a scheme', 'https://evil.example/x'],
    ['a protocol-relative host', '//evil.example/x'],
    ['a custom scheme', 'file:///etc/passwd'],
    ['a host with a port', 'evil.example:9999/x'],
    ['userinfo', '/path@evil.example'],
    ['a backslash', '/a\\b'],
    ['a control character', '/a\u0000b'],
    ['an empty path', ''],
    ['a non-string path', 42],
  ])('rejects %s', (_name, path) => {
    expect(validateRequest({ ...valid(), path })).toMatchObject({ ok: false });
  });

  it('rejects methods outside the allow-list', () => {
    expect(validateRequest({ ...valid(), method: 'TRACE' })).toEqual({
      ok: false,
      error: 'invalid-method',
    });
    expect(validateRequest({ ...valid(), method: 7 }).ok).toBe(false);
  });

  it('rejects forbidden headers and malformed pairs', () => {
    expect(
      validateRequest({ ...valid(), headers: [{ name: 'Host', value: 'evil' }] }),
    ).toMatchObject({ error: 'forbidden-header' });
    expect(
      validateRequest({ ...valid(), headers: [{ name: 'Proxy-X', value: 'y' }] }),
    ).toMatchObject({ error: 'forbidden-header' });
    expect(validateRequest({ ...valid(), headers: 'nope' }).ok).toBe(false);
    expect(validateRequest({ ...valid(), headers: [{ name: 1, value: 'x' }] }).ok).toBe(false);
    expect(validateRequest({ ...valid(), headers: [{ name: 'X', value: 'a\r\nX: b' }] }).ok).toBe(
      false,
    );
    expect(validateRequest({ ...valid(), query: 'nope' }).ok).toBe(false);
    expect(
      validateRequest({
        ...valid(),
        headers: Array.from({ length: 100 }, () => ({ name: 'X', value: 'y' })),
      }).ok,
    ).toBe(false);
  });

  it('bounds the request body to 1 MiB', () => {
    expect(validateRequest({ ...valid(), body: 'x'.repeat(MAX_REQUEST_BODY_BYTES + 1) })).toEqual({
      ok: false,
      error: 'body-too-large',
    });
    expect(
      validateRequest({ ...valid(), body: '€'.repeat(Math.ceil(MAX_REQUEST_BODY_BYTES / 3)) }).ok,
    ).toBe(false);
    expect(validateRequest({ ...valid(), body: 5 }).ok).toBe(false);
  });

  it.each([null, undefined, 3, 'text', [], { method: 'GET' }])(
    'never throws on junk input %j',
    (raw) => {
      expect(() => validateRequest(raw)).not.toThrow();
      expect(validateRequest(raw).ok).toBe(false);
    },
  );
});

describe('api request policy - buildUrl', () => {
  it('builds a loopback URL with the query, never touching another origin', () => {
    const request = validateRequest(valid());
    if (!request.ok) throw new Error('fixture');
    expect(buildUrl('http://127.0.0.1:4500', request.request)).toBe(
      'http://127.0.0.1:4500/students?prefix=a',
    );
  });

  it('refuses a crafted request whose path would leave the origin', () => {
    const crafted: ApiRequest = {
      ...(valid() as unknown as ApiRequest),
      path: 'http://evil.example/x',
    };
    expect(() => buildUrl('http://127.0.0.1:4500', crafted)).toThrow();
  });
});
