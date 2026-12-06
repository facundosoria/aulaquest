import { describe, expect, it } from 'vitest';
import type { ApiRequest } from '../../shared/api';
import { authHeader, base64Utf8, withAuth } from './auth';
import { REDACTED, redactHeaders, toCurl } from './curl';
import { errorKey } from './errors';
import {
  createApiStore,
  exportCollections,
  importCollections,
  sanitizeStore,
  toSavedRequest,
  type ApiStoreData,
  type StoreBackend,
} from './store';
import {
  applyVariables,
  formatVariableLines,
  looksSecret,
  merged,
  missingVariables,
  parseVariableLines,
  persistable,
  substitute,
} from './variables';

const request = (overrides: Partial<ApiRequest> = {}): ApiRequest => ({
  method: 'GET',
  path: '/students',
  query: [],
  headers: [],
  body: '',
  ...overrides,
});

describe('variables', () => {
  it('replaces {{name}} and leaves an unknown one visible', () => {
    expect(substitute('/students/{{id}}?x={{ other }}', { id: '7' })).toBe(
      '/students/7?x={{ other }}',
    );
  });

  it('never reads a prototype property as a variable', () => {
    expect(substitute('{{constructor}} {{toString}}', {})).toBe('{{constructor}} {{toString}}');
  });

  it('lists the variables a text uses and nobody defined', () => {
    expect(missingVariables('{{a}} {{b}} {{a}}', { a: '1' })).toEqual(['b']);
  });

  it('parses name=value lines, drops invalid ones and keeps the last of a repeated name', () => {
    expect(parseVariableLines('id=7\n9bad=1\nsin igual\nid=8\nurl = http://x/y=z')).toEqual({
      id: '8',
      url: 'http://x/y=z',
    });
  });

  it('round-trips through the text form', () => {
    const variables = { id: '7', name: 'ana' };
    expect(parseVariableLines(formatVariableLines(variables))).toEqual(variables);
  });

  it('lets a component override a global variable', () => {
    expect(merged({ a: '1', b: '2' }, { b: '3' })).toEqual({ a: '1', b: '3' });
  });

  it('applies the variables to path, query values, header values and body, never to header names', () => {
    const applied = applyVariables(
      request({
        path: '/s/{{id}}',
        query: [{ name: 'q', value: '{{id}}' }],
        headers: [{ name: '{{id}}', value: 'v-{{id}}' }],
        body: '{"id":"{{id}}"}',
      }),
      { id: '7' },
    );
    expect(applied.path).toBe('/s/7');
    expect(applied.query).toEqual([{ name: 'q', value: '7' }]);
    expect(applied.headers).toEqual([{ name: '{{id}}', value: 'v-7' }]);
    expect(applied.body).toBe('{"id":"7"}');
  });

  it.each(['token', 'apiKey', 'API_SECRET', 'password', 'authHeader', 'sessionCookie', 'jwt'])(
    'treats %s as a credential: its value is not persisted',
    (name) => {
      expect(looksSecret(name)).toBe(true);
      expect(persistable({ [name]: 'abc', baseId: '7' })).toEqual({ [name]: '', baseId: '7' });
    },
  );
});

describe('auth', () => {
  it('builds Bearer, Basic and API key headers', () => {
    expect(authHeader({ type: 'bearer', token: ' abc ' })).toEqual({
      name: 'Authorization',
      value: 'Bearer abc',
    });
    expect(authHeader({ type: 'basic', user: 'ana', password: 'p:ss' })).toEqual({
      name: 'Authorization',
      value: `Basic ${base64Utf8('ana:p:ss')}`,
    });
    expect(authHeader({ type: 'apikey', header: 'X-Api-Key', value: 'k' })).toEqual({
      name: 'X-Api-Key',
      value: 'k',
    });
  });

  it('encodes Basic credentials as UTF-8', () => {
    expect(base64Utf8('ñandú:clave')).toBe('w7FhbmTDujpjbGF2ZQ==');
  });

  it('sends nothing when the data is incomplete or the header name is not valid', () => {
    expect(authHeader({ type: 'none' })).toBeUndefined();
    expect(authHeader({ type: 'bearer', token: '  ' })).toBeUndefined();
    expect(authHeader({ type: 'basic', user: '', password: 'x' })).toBeUndefined();
    expect(authHeader({ type: 'apikey', header: 'bad name', value: 'k' })).toBeUndefined();
    expect(authHeader({ type: 'apikey', header: 'X-Key', value: '' })).toBeUndefined();
  });

  it('does not override a header the student wrote by hand', () => {
    const typed = [{ name: 'authorization', value: 'Bearer mine' }];
    expect(withAuth(typed, { type: 'bearer', token: 'other' })).toBe(typed);
    expect(withAuth([], { type: 'bearer', token: 'other' })).toEqual([
      { name: 'Authorization', value: 'Bearer other' },
    ]);
  });
});

describe('cURL', () => {
  it('builds the command with query, headers and body', () => {
    expect(
      toCurl(
        request({
          method: 'POST',
          path: '/students',
          query: [{ name: 'q', value: 'a b' }],
          headers: [{ name: 'Content-Type', value: 'application/json' }],
          body: '{"name":"Ana"}',
        }),
        'http://localhost:8080/',
      ),
    ).toBe(
      "curl -X POST 'http://localhost:8080/students?q=a+b' -H 'Content-Type: application/json' --data '{\"name\":\"Ana\"}'",
    );
  });

  it('quotes single quotes so nothing in the request can end the argument', () => {
    expect(toCurl(request({ path: "/x'y" }), 'http://h')).toBe("curl -X GET 'http://h/x'\\''y'");
  });

  it('redacts the credentials and never copies a secret', () => {
    const out = toCurl(
      request({
        headers: [
          { name: 'Authorization', value: 'Bearer secret-token' },
          { name: 'X-Api-Key', value: 'k-123' },
          { name: 'Accept', value: 'application/json' },
        ],
      }),
      'http://h',
    );
    expect(out).not.toContain('secret-token');
    expect(out).not.toContain('k-123');
    expect(out).toContain(`'Authorization: ${REDACTED}'`);
    expect(out).toContain("'Accept: application/json'");
  });

  it('does not send a body with GET', () => {
    expect(toCurl(request({ body: '{"a":1}' }), 'http://h')).not.toContain('--data');
  });

  it('redacts every sensitive header name regardless of case', () => {
    expect(redactHeaders([{ name: 'COOKIE', value: 'a=b' }])).toEqual([
      { name: 'COOKIE', value: REDACTED },
    ]);
  });
});

describe('error texts', () => {
  it('knows the codes main answers with', () => {
    for (const code of ['absolute-url', 'forbidden-header', 'no-target', 'invalid-target']) {
      expect(errorKey(code)).toBe(`api.error.${code}`);
    }
  });

  it('has nothing for an unknown or missing code', () => {
    expect(errorKey('surprise')).toBeUndefined();
    expect(errorKey(undefined)).toBeUndefined();
  });
});

describe('store', () => {
  const memory = (): StoreBackend & { raw: Map<string, string> } => {
    const raw = new Map<string, string>();
    return {
      raw,
      getItem: (key) => raw.get(key) ?? null,
      setItem: (key, value) => {
        raw.set(key, value);
      },
    };
  };

  const data = (): ApiStoreData => ({
    history: [{ method: 'GET', path: '/students', status: 200, elapsedMs: 12, target: 'api' }],
    collections: [
      {
        name: 'Alumnos',
        items: [
          {
            name: 'Listar',
            request: {
              target: 'api',
              method: 'GET',
              path: '/students?x=1',
              headers: [{ name: 'Accept', value: 'application/json' }],
            },
          },
        ],
      },
    ],
    variables: { '*': { baseId: '7', token: 'should-not-persist' }, api: { page: '2' } },
  });

  it('saves and loads per intent scope', () => {
    const backend = memory();
    createApiStore(backend, 'scope-a').save(data());
    expect(createApiStore(backend, 'scope-b').load()).toEqual(sanitizeStore({ version: 0 }));
    const loaded = createApiStore(backend, 'scope-a').load();
    expect(loaded.history).toHaveLength(1);
    expect(loaded.collections[0]?.items[0]?.name).toBe('Listar');
  });

  it('never writes a credential value of a variable to disk', () => {
    const backend = memory();
    createApiStore(backend, 's').save(data());
    const stored = [...backend.raw.values()].join('');
    expect(stored).not.toContain('should-not-persist');
    expect(createApiStore(backend, 's').load().variables['*']).toEqual({ baseId: '7', token: '' });
  });

  it('never stores the body or the headers of a history entry', () => {
    const backend = memory();
    const withExtras = {
      ...data(),
      history: [
        {
          method: 'POST',
          path: '/x',
          status: 201,
          elapsedMs: 3,
          body: 'secret',
          headers: [{ a: 1 }],
        },
      ],
    } as unknown as ApiStoreData;
    createApiStore(backend, 's').save(withExtras);
    const stored = [...backend.raw.values()].join('');
    expect(stored).not.toContain('secret');
    const history = (JSON.parse(stored) as { history: Record<string, unknown>[] }).history;
    expect(Object.keys(history[0] ?? {}).sort()).toEqual(['elapsedMs', 'method', 'path', 'status']);
  });

  it('redacts a sensitive header even if one slips into a saved request', () => {
    const backend = memory();
    const risky = {
      ...data(),
      collections: [
        {
          name: 'c',
          items: [
            {
              name: 'i',
              request: {
                method: 'GET',
                path: '/x',
                headers: [{ name: 'Authorization', value: 'Bearer real-secret' }],
              },
            },
          ],
        },
      ],
    } as ApiStoreData;
    createApiStore(backend, 's').save(risky);
    expect([...backend.raw.values()].join('')).not.toContain('real-secret');
  });

  it('keeps the body of a request only when the student asked for it', () => {
    const base = {
      method: 'POST' as const,
      path: '/students',
      headers: [{ name: 'Authorization', value: 'Bearer t' }],
      body: '{"a":1}',
    };
    const without = toSavedRequest(base, { target: 'api', includeBody: false });
    const withBody = toSavedRequest(base, { target: 'api', includeBody: true });
    expect(without).not.toHaveProperty('body');
    expect(withBody.body).toBe('{"a":1}');
    expect(without.headers).toEqual([{ name: 'Authorization', value: REDACTED }]);
  });

  it('survives a storage that throws and one that returns garbage', () => {
    const broken: StoreBackend = {
      getItem: () => {
        throw new Error('blocked');
      },
      setItem: () => {
        throw new Error('quota');
      },
    };
    expect(createApiStore(broken, 's').load()).toEqual(sanitizeStore({ version: 0 }));
    expect(() => {
      createApiStore(broken, 's').save(data());
    }).not.toThrow();
    const garbage = memory();
    garbage.setItem('tpi.api.v1.s', '{not json');
    expect(createApiStore(garbage, 's').load().collections).toEqual([]);
  });

  it('persists nothing without a scope or without storage', () => {
    const backend = memory();
    createApiStore(backend, undefined).save(data());
    expect(backend.raw.size).toBe(0);
    expect(createApiStore(undefined, 's').load().history).toEqual([]);
  });

  it('exports and imports collections, and refuses anything that is not that format', () => {
    const exported = exportCollections(data().collections);
    expect(importCollections(exported)).toEqual(data().collections);
    expect(importCollections('{"version":2,"collections":[]}')).toBeUndefined();
    expect(importCollections('not json')).toBeUndefined();
    expect(importCollections('x'.repeat(1_048_577))).toBeUndefined();
    expect(
      importCollections('{"version":1,"collections":[{"name":"","items":[]}]}'),
    ).toBeUndefined();
  });

  it('drops request paths that are not relative and unknown methods when importing', () => {
    const hostile = JSON.stringify({
      version: 1,
      collections: [
        {
          name: 'c',
          items: [
            { name: 'a', request: { method: 'GET', path: 'http://evil/x', headers: [] } },
            { name: 'b', request: { method: 'TRACE', path: '/x', headers: [] } },
            { name: 'ok', request: { method: 'GET', path: '/ok', headers: [] } },
          ],
        },
      ],
    });
    const imported = importCollections(hostile);
    expect(imported?.[0]?.items.map((item) => item.name)).toEqual(['ok']);
  });
});
