import { describe, it, expect, vi, beforeEach } from 'vitest';
import { EventEmitter } from 'node:events';
import type { IncomingMessage } from 'node:http';

vi.mock('node:http', () => ({
  default: {
    get: vi.fn(),
  },
}));

import { probeHttp } from './http-probe';
import http from 'node:http';

const mockHttpGet = vi.mocked(http.get);

interface FakeRequest extends EventEmitter {
  setTimeout: ReturnType<typeof vi.fn>;
  destroy: ReturnType<typeof vi.fn>;
}

interface FakeResponse extends EventEmitter {
  statusCode: number | undefined;
  resume: ReturnType<typeof vi.fn>;
}

function createFakeRequest(): FakeRequest {
  const req = new EventEmitter() as FakeRequest;
  req.setTimeout = vi.fn();
  req.destroy = vi.fn();
  return req;
}

function createFakeResponse(statusCode?: number): FakeResponse {
  const res = new EventEmitter() as FakeResponse;
  res.statusCode = statusCode;
  res.resume = vi.fn();
  return res;
}

describe('probeHttp', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('returns true for status 200', async () => {
    const req = createFakeRequest();
    const res = createFakeResponse(200);
    mockHttpGet.mockImplementation(((_url: string | URL, cb?: (res: IncomingMessage) => void) => {
      if (cb) cb(res as unknown as IncomingMessage);
      return req as unknown as http.ClientRequest;
    }) as typeof http.get);

    const result = await probeHttp('http://localhost:8080');

    expect(result).toBe(true);
  });

  it('returns true for status 404', async () => {
    const req = createFakeRequest();
    const res = createFakeResponse(404);
    mockHttpGet.mockImplementation(((_url: string | URL, cb?: (res: IncomingMessage) => void) => {
      if (cb) cb(res as unknown as IncomingMessage);
      return req as unknown as http.ClientRequest;
    }) as typeof http.get);

    const result = await probeHttp('http://localhost:8080');

    expect(result).toBe(true);
  });

  it('returns false for status 500', async () => {
    const req = createFakeRequest();
    const res = createFakeResponse(500);
    mockHttpGet.mockImplementation(((_url: string | URL, cb?: (res: IncomingMessage) => void) => {
      if (cb) cb(res as unknown as IncomingMessage);
      return req as unknown as http.ClientRequest;
    }) as typeof http.get);

    const result = await probeHttp('http://localhost:8080');

    expect(result).toBe(false);
  });

  it('returns false on timeout', async () => {
    const req = createFakeRequest();
    mockHttpGet.mockImplementation(() => {
      setTimeout(() => req.emit('error', new Error('timeout')), 10);
      return req as unknown as http.ClientRequest;
    });

    const result = await probeHttp('http://localhost:8080', 100);

    expect(result).toBe(false);
  }, 3000);

  it('returns false on connection error', async () => {
    const req = createFakeRequest();
    mockHttpGet.mockImplementation(() => {
      setTimeout(() => req.emit('error', new Error('ECONNREFUSED')), 10);
      return req as unknown as http.ClientRequest;
    });

    const result = await probeHttp('http://localhost:8080');

    expect(result).toBe(false);
  });

  it('returns false when statusCode is missing', async () => {
    const req = createFakeRequest();
    const res = createFakeResponse(undefined);
    mockHttpGet.mockImplementation(((_url: string | URL, cb?: (res: IncomingMessage) => void) => {
      if (cb) cb(res as unknown as IncomingMessage);
      return req as unknown as http.ClientRequest;
    }) as typeof http.get);

    const result = await probeHttp('http://localhost:8080');

    expect(result).toBe(false);
  });
});
