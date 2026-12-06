import { describe, expect, it } from 'vitest';
import { joinPaths, toMethod } from './route-types';

describe('joinPaths', () => {
  it('adds the leading slash and joins parts with a single slash', () => {
    expect(joinPaths('api', 'students')).toBe('/api/students');
    expect(joinPaths('/api/', '/students')).toBe('/api/students');
  });

  it('collapses repeated slashes inside a part', () => {
    expect(joinPaths('/api//v1', 'students')).toBe('/api/v1/students');
  });

  it('drops blank parts and trims whitespace', () => {
    expect(joinPaths('', ' /api ', '   ', 'x')).toBe('/api/x');
  });

  it('removes the trailing slash except for the root', () => {
    expect(joinPaths('/students/')).toBe('/students');
    expect(joinPaths('/')).toBe('/');
    expect(joinPaths('')).toBe('/');
    expect(joinPaths()).toBe('/');
  });

  it('keeps the "*" wildcard used for unresolved segments', () => {
    expect(joinPaths('/students', '*')).toBe('/students/*');
  });
});

describe('toMethod', () => {
  it('normalizes case and surrounding whitespace to the contract method', () => {
    expect(toMethod('get')).toBe('GET');
    expect(toMethod('  Post ')).toBe('POST');
    expect(toMethod('delete')).toBe('DELETE');
  });

  it('accepts every method the contract knows', () => {
    for (const method of ['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS']) {
      expect(toMethod(method)).toBe(method);
    }
  });

  it('returns undefined for anything that is not an HTTP method', () => {
    expect(toMethod('TRACE')).toBeUndefined();
    expect(toMethod('')).toBeUndefined();
    expect(toMethod('HttpMethod.Get')).toBeUndefined();
  });
});
