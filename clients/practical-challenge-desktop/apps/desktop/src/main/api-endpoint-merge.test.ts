import { describe, expect, it } from 'vitest';
import type { ApiEndpoint } from '../shared/api';
import type { ScannedRoute } from './api-scanner/route-types';
import { mergeEndpoints, normalizeRoutePath } from './api-endpoint-merge';

const published = (
  method: ApiEndpoint['method'],
  path: string,
  extra: Partial<ApiEndpoint> = {},
): ApiEndpoint => ({
  method,
  path,
  summary: `${method} ${path} (openapi)`,
  tag: 'students',
  parameters: [{ name: 'id', in: 'path', required: true, example: '1' }],
  ...extra,
});
const code = (
  method: ScannedRoute['method'],
  path: string,
  line = 10,
  partial = false,
): ScannedRoute => ({
  method,
  path,
  file: 'src/Students.java',
  line,
  partial,
});

describe('normalizeRoutePath', () => {
  it.each([
    ['/students/{id}', '/students/{}'],
    ['/students/{studentId}', '/students/{}'],
    ['/students/:id', '/students/{}'],
    ['/students/{id:int}', '/students/{}'],
    ['/Students/', '/students'],
    ['students', '/students'],
    ['/', '/'],
    ['/api/*/x', '/api/{}/x'],
  ])('%s -> %s', (input, expected) => {
    expect(normalizeRoutePath(input)).toBe(expected);
  });
});

describe('mergeEndpoints', () => {
  it('without code, the OpenAPI endpoints stay as they are and say they come from the API', () => {
    const result = mergeEndpoints([published('GET', '/students')], []);
    expect(result).toEqual([{ ...published('GET', '/students'), source: 'openapi' }]);
  });

  it('without OpenAPI, the code is the only source and nothing asks for a restart', () => {
    const result = mergeEndpoints(undefined, [code('GET', '/ping', 7)]);
    expect(result).toEqual([
      {
        method: 'GET',
        path: '/ping',
        summary: '',
        tag: 'ping',
        parameters: [],
        source: 'code',
        location: { file: 'src/Students.java', line: 7 },
      },
    ]);
  });

  it('the same method and path in code and OpenAPI is one endpoint: OpenAPI details, code location', () => {
    const result = mergeEndpoints(
      [published('GET', '/students/{id}')],
      [code('GET', '/students/{studentId}', 22)],
    );
    expect(result).toHaveLength(1);
    expect(result[0]).toMatchObject({
      source: 'both',
      summary: 'GET /students/{id} (openapi)',
      parameters: [{ name: 'id', in: 'path', required: true, example: '1' }],
      location: { file: 'src/Students.java', line: 22 },
    });
    expect(result[0]?.needsRestart).toBeUndefined();
  });

  it('a route that accepts any method matches every published method of that path, with no duplicates', () => {
    const result = mergeEndpoints(
      [published('GET', '/items'), published('POST', '/items')],
      [code('ANY', '/items')],
    );
    expect(
      result.map((endpoint) => `${endpoint.method} ${endpoint.path} ${endpoint.source}`),
    ).toEqual(['GET /items both', 'POST /items both']);
  });

  it('a different method on the same path is a different endpoint', () => {
    const result = mergeEndpoints([published('GET', '/items')], [code('DELETE', '/items')]);
    expect(result.map((endpoint) => `${endpoint.method} ${endpoint.source}`)).toEqual([
      'GET openapi',
      'DELETE code',
    ]);
  });

  it('code that the running backend does not publish yet asks for a restart', () => {
    const result = mergeEndpoints([published('GET', '/students')], [code('GET', '/ping', 3)]);
    expect(result[1]).toMatchObject({
      method: 'GET',
      path: '/ping',
      source: 'code',
      needsRestart: true,
    });
  });

  it('a prefix route from the code covers the published routes under it', () => {
    const result = mergeEndpoints(
      [published('DELETE', '/students/{id}'), published('GET', '/students')],
      [code('DELETE', '/students/*', 5, true)],
    );
    expect(result.map((endpoint) => endpoint.source)).toEqual(['both', 'openapi']);
  });

  it('an unresolved middle segment matches any one segment', () => {
    const result = mergeEndpoints([published('GET', '/v1/x')], [code('GET', '/*/x', 4, true)]);
    expect(result).toHaveLength(1);
    expect(result[0]?.source).toBe('both');
  });

  it('a code-only endpoint keeps what the scanner knew: any method, partial and path parameters', () => {
    const result = mergeEndpoints(undefined, [code('ANY', '/students/{id}/grades', 9, true)]);
    expect(result[0]).toMatchObject({
      method: 'GET',
      anyMethod: true,
      partial: true,
      tag: 'students',
      parameters: [{ name: 'id', in: 'path', required: true }],
    });
  });

  it('does not repeat the same code route declared twice', () => {
    const result = mergeEndpoints(undefined, [code('GET', '/a', 1), code('GET', '/A/', 8)]);
    expect(result).toHaveLength(1);
  });
});
