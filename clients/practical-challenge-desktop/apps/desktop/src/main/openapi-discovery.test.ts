import { describe, expect, it, vi } from 'vitest';
import { OPENAPI_CANDIDATES, discoverEndpoints, parseOpenApiDocument } from './openapi-discovery';

/** Un springdoc real de ejemplo (recortado a lo que la UI entiende). */
const springdoc = {
  openapi: '3.0.1',
  info: { title: 'students-api', version: 'v0' },
  servers: [{ url: 'http://localhost:8080' }],
  paths: {
    '/students': {
      get: {
        tags: ['student-controller'],
        summary: 'List students',
        operationId: 'listStudents',
        parameters: [{ name: 'prefix', in: 'query', required: false, schema: { type: 'string' } }],
        responses: { '200': { description: 'OK' } },
      },
      post: {
        tags: ['student-controller'],
        summary: 'Create student',
        requestBody: {
          content: {
            'application/json': {
              schema: {
                type: 'object',
                properties: { name: { type: 'string' }, age: { type: 'integer' } },
              },
            },
          },
        },
      },
    },
    '/students/{id}': {
      parameters: [{ name: 'id', in: 'path', required: true, schema: { type: 'integer' } }],
      get: { summary: 'Get one', responses: { '200': { description: 'OK' } } },
      delete: { summary: 'Delete one' },
    },
  },
};

/** Un `AddOpenApi` de .NET (paths, schemas en components, tags en la operación). */
const dotnet = {
  openapi: '3.0.1',
  info: { title: 'Students | v1' },
  paths: {
    '/students': {
      get: {
        tags: ['Students'],
        summary: 'Gets all students',
        operationId: 'GetStudents',
        parameters: [{ name: 'prefix', in: 'query', schema: { type: 'string' } }],
        responses: { '200': { description: 'OK' } },
      },
    },
  },
  components: { schemas: { Student: { type: 'object' } } },
};

describe('parseOpenApiDocument', () => {
  it('parses a springdoc document: methods, tags, params and a body example', () => {
    const endpoints = parseOpenApiDocument(springdoc);
    expect(endpoints).toHaveLength(4);
    const get = endpoints?.find((ep) => ep.method === 'GET' && ep.path === '/students');
    expect(get).toMatchObject({
      method: 'GET',
      path: '/students',
      summary: 'List students',
      tag: 'student-controller',
    });
    expect(get?.parameters).toEqual([{ name: 'prefix', in: 'query', required: false }]);
    const post = endpoints?.find((ep) => ep.method === 'POST');
    expect(post?.bodyExample).toContain('"name"');
    expect(post?.bodyExample).toContain('"age"');
    const nested = endpoints?.find((ep) => ep.path === '/students/{id}' && ep.method === 'GET');
    expect(nested?.parameters).toContainEqual({
      name: 'id',
      in: 'path',
      required: true,
    });
  });

  it('parses a .NET AddOpenApi document and derives the tag from the path when absent', () => {
    const endpoints = parseOpenApiDocument(dotnet);
    expect(endpoints).toHaveLength(1);
    expect(endpoints?.[0]).toMatchObject({ method: 'GET', path: '/students', tag: 'Students' });
    const withoutTag = parseOpenApiDocument({
      paths: { '/ping': { get: {} } },
    });
    expect(withoutTag?.[0]?.tag).toBe('ping');
  });

  it('uses an explicit example over a generated one', () => {
    const endpoints = parseOpenApiDocument({
      paths: {
        '/x': {
          post: { requestBody: { content: { 'application/json': { example: { a: 1 } } } } },
        },
      },
    });
    expect(endpoints?.[0]?.bodyExample).toContain('"a": 1');
  });

  it.each([null, undefined, 3, 'text', {}, { paths: [] }, { paths: null }])(
    'returns undefined and never throws for invalid document %j',
    (doc) => {
      expect(() => parseOpenApiDocument(doc)).not.toThrow();
      expect(parseOpenApiDocument(doc)).toBeUndefined();
    },
  );

  it('treats a paths object with no understood operations as an empty document', () => {
    expect(parseOpenApiDocument({ paths: { '/x': 5, '/y': null } })).toEqual([]);
  });

  it('ignores $ref, security, callbacks and unknown methods', () => {
    const endpoints = parseOpenApiDocument({
      paths: {
        '/x': {
          parameters: [{ $ref: '#/components/parameters/thing' }],
          get: { summary: '', security: [], parameters: [{ name: 'q', in: 'bogus' }] },
          trace: { summary: 'not an HTTP method for us' },
        },
      },
    });
    expect(endpoints).toHaveLength(1);
    expect(endpoints?.[0]?.method).toBe('GET');
  });
});

describe('discoverEndpoints', () => {
  it('tries the known routes in order and returns the first usable document', async () => {
    expect(OPENAPI_CANDIDATES).toEqual([
      '/v3/api-docs',
      '/openapi/v1.json',
      '/swagger/v1/swagger.json',
    ]);
    const fetchDoc = vi.fn((path: string) =>
      Promise.resolve(path === '/openapi/v1.json' ? JSON.stringify(dotnet) : undefined),
    );
    const result = await discoverEndpoints(fetchDoc);
    expect(result.kind).toBe('document');
    if (result.kind !== 'document') return;
    expect(result.source).toBe('/openapi/v1.json');
    expect(result.endpoints).toHaveLength(1);
    expect(fetchDoc.mock.calls.map((call) => call[0])).toEqual([
      '/v3/api-docs',
      '/openapi/v1.json',
    ]);
  });

  it('also tries an extra candidate, after the known routes', async () => {
    const fetchDoc = vi.fn((path: string) =>
      Promise.resolve(path === '/custom/openapi.json' ? JSON.stringify(springdoc) : undefined),
    );
    const result = await discoverEndpoints(fetchDoc, ['/custom/openapi.json']);
    expect(result.kind).toBe('document');
    if (result.kind === 'document') expect(result.source).toBe('/custom/openapi.json');
    expect(fetchDoc.mock.calls.map((call) => call[0])).toEqual([
      ...OPENAPI_CANDIDATES,
      '/custom/openapi.json',
    ]);
  });

  it('reads the path the component declares before the known ones, even if a known one also answers', async () => {
    const fetchDoc = vi.fn((path: string) =>
      Promise.resolve(
        path === '/api-docs'
          ? JSON.stringify(dotnet)
          : path === '/v3/api-docs'
            ? JSON.stringify(springdoc)
            : undefined,
      ),
    );
    const result = await discoverEndpoints(fetchDoc, [], ['/api-docs']);
    expect(result.kind).toBe('document');
    if (result.kind === 'document') expect(result.source).toBe('/api-docs');
    expect(fetchDoc.mock.calls.map((call) => call[0])).toEqual(['/api-docs']);
  });

  it('falls back to the known routes when the declared path does not answer or is not a document', async () => {
    const fetchDoc = vi.fn((path: string) =>
      Promise.resolve(
        path === '/api-docs'
          ? '<html>not json</html>'
          : path === '/openapi/v1.json'
            ? JSON.stringify(dotnet)
            : undefined,
      ),
    );
    const result = await discoverEndpoints(fetchDoc, [], ['/api-docs']);
    expect(result.kind).toBe('document');
    if (result.kind === 'document') expect(result.source).toBe('/openapi/v1.json');
    expect(fetchDoc.mock.calls.map((call) => call[0])).toEqual([
      '/api-docs',
      '/v3/api-docs',
      '/openapi/v1.json',
    ]);
  });

  it('probes a path only once when the declared one is also a known route', async () => {
    const fetchDoc = vi.fn(() => Promise.resolve(undefined));
    await discoverEndpoints(fetchDoc, ['/custom'], ['/v3/api-docs']);
    expect(fetchDoc.mock.calls.map((call) => (call as unknown[])[0])).toEqual([
      '/v3/api-docs',
      '/openapi/v1.json',
      '/swagger/v1/swagger.json',
      '/custom',
    ]);
  });

  it('keeps the usual order when the component declares nothing', async () => {
    const fetchDoc = vi.fn(() => Promise.resolve(undefined));
    await discoverEndpoints(fetchDoc, [], []);
    expect(fetchDoc.mock.calls.map((call) => (call as unknown[])[0])).toEqual([
      ...OPENAPI_CANDIDATES,
    ]);
  });

  it('returns no document when nothing responds', async () => {
    const result = await discoverEndpoints(() => Promise.resolve(undefined));
    expect(result).toEqual({ kind: 'none' });
  });

  it('skips an invalid JSON document and never throws when fetch rejects', async () => {
    const fetchDoc = vi.fn((path: string): Promise<string | undefined> => {
      if (path === '/v3/api-docs') return Promise.resolve('not json {{{');
      return Promise.reject(new Error('connection refused'));
    });
    await expect(discoverEndpoints(fetchDoc)).resolves.toEqual({ kind: 'none' });
  });

  it('accepts an empty-but-valid document as a document with no endpoints', async () => {
    const result = await discoverEndpoints((path) =>
      Promise.resolve(
        path === '/v3/api-docs' ? JSON.stringify({ openapi: '3.0.1', paths: {} }) : undefined,
      ),
    );
    expect(result).toEqual({ kind: 'document', source: '/v3/api-docs', endpoints: [] });
  });
});
