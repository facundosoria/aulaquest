import { describe, expect, it, vi } from 'vitest';
import type { ServerResponse } from 'node:http';

import { Problem, problemBody, writeProblem, TYPE_PREFIX } from '../src/problem';

describe('problem', () => {
  describe('Problem', () => {
    it('sets status, slug, message', () => {
      const problem = new Problem(404, 'not-found', 'Resource not found');
      expect(problem.status).toBe(404);
      expect(problem.slug).toBe('not-found');
      expect(problem.message).toBe('Resource not found');
      expect(problem.name).toBe('Problem');
    });

    it('retryAfterSec is optional', () => {
      const problem = new Problem(429, 'rate-limited', 'Too many requests', 60);
      expect(problem.retryAfterSec).toBe(60);
    });

    it('retryAfterSec defaults to undefined', () => {
      const problem = new Problem(400, 'bad-request', 'Bad request');
      expect(problem.retryAfterSec).toBeUndefined();
    });

    it('extensions default to empty object', () => {
      const problem = new Problem(400, 'bad-request', 'Bad request');
      expect(problem.extensions).toEqual({});
    });

    it('extensions can be set', () => {
      const problem = new Problem(400, 'bad-request', 'Bad request', undefined, {
        field: 'value',
      });
      expect(problem.extensions).toEqual({ field: 'value' });
    });

    it('is an instance of Error', () => {
      const problem = new Problem(400, 'bad-request', 'Bad request');
      expect(problem).toBeInstanceOf(Error);
    });
  });

  describe('problemBody', () => {
    it('returns correct timestamp', () => {
      const problem = new Problem(400, 'bad-request', 'Bad request');
      const body = problemBody(problem, 1704067200000);
      expect(body.timestamp).toBe('2024-01-01T00:00:00.000Z');
    });

    it('returns correct status', () => {
      const problem = new Problem(404, 'not-found', 'Not found');
      const body = problemBody(problem, 1704067200000);
      expect(body.status).toBe(404);
    });

    it('returns correct error reason', () => {
      const problem = new Problem(404, 'not-found', 'Not found');
      const body = problemBody(problem, 1704067200000);
      expect(body.error).toBe('Not Found');
    });

    it('returns correct message', () => {
      const problem = new Problem(400, 'bad-request', 'Bad request');
      const body = problemBody(problem, 1704067200000);
      expect(body.message).toBe('Bad request');
    });

    it('returns correct type with prefix', () => {
      const problem = new Problem(400, 'bad-request', 'Bad request');
      const body = problemBody(problem, 1704067200000);
      expect(body.type).toBe(`${TYPE_PREFIX}bad-request`);
    });

    it('returns correct detail', () => {
      const problem = new Problem(400, 'bad-request', 'Bad request');
      const body = problemBody(problem, 1704067200000);
      expect(body.detail).toBe('Bad request');
    });

    it('includes retry_after_seconds for rate-limited', () => {
      const problem = new Problem(429, 'rate-limited', 'Too many requests', 30);
      const body = problemBody(problem, 1704067200000);
      expect(body.retry_after_seconds).toBe(30);
    });

    it('omits retry_after_seconds for non-rate-limited', () => {
      const problem = new Problem(400, 'bad-request', 'Bad request');
      const body = problemBody(problem, 1704067200000);
      expect(body.retry_after_seconds).toBeUndefined();
    });

    it('includes extensions', () => {
      const problem = new Problem(400, 'bad-request', 'Bad request', undefined, {
        custom: 'value',
      });
      const body = problemBody(problem, 1704067200000);
      expect(body.custom).toBe('value');
    });

    it('uses fallback reason for unknown status', () => {
      const problem = new Problem(599, 'unknown', 'Unknown');
      const body = problemBody(problem, 1704067200000);
      expect(body.error).toBe('Error');
    });

    it('handles 400 Bad Request', () => {
      const problem = new Problem(400, 'bad-request', 'Bad Request');
      const body = problemBody(problem, 1704067200000);
      expect(body.error).toBe('Bad Request');
    });

    it('handles 401 Unauthorized', () => {
      const problem = new Problem(401, 'unauthorized', 'Unauthorized');
      const body = problemBody(problem, 1704067200000);
      expect(body.error).toBe('Unauthorized');
    });

    it('handles 403 Forbidden', () => {
      const problem = new Problem(403, 'forbidden', 'Forbidden');
      const body = problemBody(problem, 1704067200000);
      expect(body.error).toBe('Forbidden');
    });

    it('handles 404 Not Found', () => {
      const problem = new Problem(404, 'not-found', 'Not Found');
      const body = problemBody(problem, 1704067200000);
      expect(body.error).toBe('Not Found');
    });

    it('handles 503 Service Unavailable', () => {
      const problem = new Problem(503, 'service-unavailable', 'Service Unavailable');
      const body = problemBody(problem, 1704067200000);
      expect(body.error).toBe('Service Unavailable');
    });

    it('TYPE_PREFIX is correct', () => {
      expect(TYPE_PREFIX).toBe('https://tpi.utn.frc/errors/');
    });
  });

  describe('writeProblem', () => {
    interface CapturedResponse {
      status: number;
      headers: Record<string, string>;
      body: string;
    }

    function createMockResponse() {
      const captured: CapturedResponse = { status: 0, headers: {}, body: '' };
      const writeHead = vi.fn<(status: number, headers: Record<string, string>) => void>(
        (status, headers) => {
          captured.status = status;
          Object.assign(captured.headers, headers);
        },
      );
      const end = vi.fn<(body: string) => void>((body) => {
        captured.body = body;
      });
      return { writeHead, end, captured };
    }

    function parseBody(body: string): { status: number; error: string } {
      return JSON.parse(body) as { status: number; error: string };
    }

    it('sets correct status code', () => {
      const mock = createMockResponse();
      const problem = new Problem(404, 'not-found', 'Not found');
      writeProblem(mock as unknown as ServerResponse, problem, 1704067200000);
      expect(mock.writeHead).toHaveBeenCalledWith(
        404,
        expect.objectContaining({
          'Content-Type': 'application/problem+json',
        }),
      );
    });

    it('sets Content-Type to application/problem+json', () => {
      const mock = createMockResponse();
      const problem = new Problem(400, 'bad-request', 'Bad request');
      writeProblem(mock as unknown as ServerResponse, problem, 1704067200000);
      expect(mock.captured.headers['Content-Type']).toBe('application/problem+json');
    });

    it('sets Cache-Control to no-store', () => {
      const mock = createMockResponse();
      const problem = new Problem(400, 'bad-request', 'Bad request');
      writeProblem(mock as unknown as ServerResponse, problem, 1704067200000);
      expect(mock.captured.headers['Cache-Control']).toBe('no-store');
    });

    it('sets Retry-After header when retryAfterSec is present', () => {
      const mock = createMockResponse();
      const problem = new Problem(429, 'rate-limited', 'Too many requests', 60);
      writeProblem(mock as unknown as ServerResponse, problem, 1704067200000);
      expect(mock.captured.headers['Retry-After']).toBe('60');
    });

    it('omits Retry-After header when retryAfterSec is absent', () => {
      const mock = createMockResponse();
      const problem = new Problem(400, 'bad-request', 'Bad request');
      writeProblem(mock as unknown as ServerResponse, problem, 1704067200000);
      expect(mock.captured.headers['Retry-After']).toBeUndefined();
    });

    it('writes JSON body', () => {
      const mock = createMockResponse();
      const problem = new Problem(400, 'bad-request', 'Bad request');
      writeProblem(mock as unknown as ServerResponse, problem, 1704067200000);
      const parsed = parseBody(mock.captured.body);
      expect(parsed.status).toBe(400);
      expect(parsed.error).toBe('Bad Request');
    });

    it('sets Content-Length header', () => {
      const mock = createMockResponse();
      const problem = new Problem(400, 'bad-request', 'Bad request');
      writeProblem(mock as unknown as ServerResponse, problem, 1704067200000);
      expect(mock.captured.headers['Content-Length']).toBeDefined();
    });

    it('accepts custom headers', () => {
      const mock = createMockResponse();
      const problem = new Problem(400, 'bad-request', 'Bad request');
      writeProblem(mock as unknown as ServerResponse, problem, 1704067200000, {
        'X-Custom': 'value',
      });
      expect(mock.captured.headers['X-Custom']).toBe('value');
    });
  });
});
