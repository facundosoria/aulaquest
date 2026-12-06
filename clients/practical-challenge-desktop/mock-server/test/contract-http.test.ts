/**
 * Exhaustive HTTP contract tests for the mock-server.
 *
 * Verifies that every route of the mock-server complies with the contract:
 * - Correct HTTP status codes
 * - Correct Content-Type headers
 * - Correct snake_case wire format
 * - Correct error shape (application/problem+json)
 * - Correct cache control headers
 *
 * These tests are the "living documentation" of the mock-server contract.
 */
import { afterEach, describe, expect, it } from 'vitest';
import { http, startMock, stopAllMocks } from './support';
import {
  API_BASE_PATH,
  exchangePath,
  refreshPath,
  logoutPath,
  pairingCodesPath,
  submitPath,
  authoringLaunchPath,
  createChallengePath,
  syncTemplatePath,
  gitChallengePath,
} from '@tpi/contracts';
import { DEFAULT_ATTEMPT_ID } from '../src/server';

afterEach(stopAllMocks);

// =============================================================================
// GET /public/ping
// =============================================================================

describe('GET /public/ping', () => {
  it('returns 200 with ok status', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', `${API_BASE_PATH}/public/ping`);
    expect(response.status).toBe(200);
    expect(response.json).toEqual({ status: 'ok' });
  });

  it('returns application/json content type', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', `${API_BASE_PATH}/public/ping`);
    expect(response.headers.get('content-type')).toContain('application/json');
  });

  it('returns no-store cache control', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', `${API_BASE_PATH}/public/ping`);
    expect(response.headers.get('cache-control')).toBe('no-store');
  });
});

// =============================================================================
// GET /public/assessment/consent/current
// =============================================================================

describe('GET /public/assessment/consent/current', () => {
  it('returns 200', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', `${API_BASE_PATH}/public/assessment/consent/current`);
    expect(response.status).toBe(200);
  });

  it('returns a valid consent document', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', `${API_BASE_PATH}/public/assessment/consent/current`);
    expect(response.json).toHaveProperty('version');
    expect(response.json).toHaveProperty('text');
    expect(response.json).toHaveProperty('text_hash');
    expect(response.json?.['text_hash']).toMatch(/^[0-9a-f]{64}$/);
  });

  it('returns a non-empty consent text', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', `${API_BASE_PATH}/public/assessment/consent/current`);
    expect(typeof response.json?.['text']).toBe('string');
    expect((response.json?.['text'] as string).length).toBeGreaterThan(0);
  });

  it('returns application/json content type', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', `${API_BASE_PATH}/public/assessment/consent/current`);
    expect(response.headers.get('content-type')).toContain('application/json');
  });
});

// =============================================================================
// POST /assessment/attempts/{attemptId}/pairing-codes
// =============================================================================

describe('POST /assessment/attempts/{attemptId}/pairing-codes', () => {
  it('returns 201 for the default attempt', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', pairingCodesPath(DEFAULT_ATTEMPT_ID));
    expect(response.status).toBe(201);
  });

  it('returns a valid pairing code response', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', pairingCodesPath(DEFAULT_ATTEMPT_ID));
    expect(response.json).toHaveProperty('code');
    expect(response.json).toHaveProperty('expires_at');
    expect(response.json).toHaveProperty('launch_uri');
    expect(response.json?.['code']).toMatch(/^[A-Z0-9]{4}-[A-Z0-9]{4}$/);
  });

  it('returns a launch_uri with the correct scheme', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', pairingCodesPath(DEFAULT_ATTEMPT_ID));
    expect(response.json?.['launch_uri']).toMatch(/^tpi-assessment:\/\/pair\?code=/);
  });

  it('returns 403 for unknown attempt (access denied)', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', pairingCodesPath('unknown-attempt'));
    expect(response.status).toBe(403);
    expect(response.json).toHaveProperty('type');
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });
});

// =============================================================================
// POST /public/assessment/sessions (exchange)
// =============================================================================

describe('POST /public/assessment/sessions (exchange)', () => {
  it('returns 400 for malformed request body', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', exchangePath(), {
      rawBody: 'not json',
    });
    expect(response.status).toBe(400);
    expect(response.json).toHaveProperty('type');
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });

  it('returns 400 for missing required fields', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', exchangePath(), {
      body: { code: 'ABCDEFGH' },
    });
    expect(response.status).toBe(400);
    expect(response.json).toHaveProperty('type');
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });

  it('returns 400 for invalid pairing code format', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', exchangePath(), {
      body: {
        code: 'INVALID',
        devicePublicKey: 'MCowBQYDK2VwAyEAtest',
        installId: '123e4567-e89b-12d3-a456-426614174000',
        consent: {
          version: '2026-1',
          acceptedAt: new Date().toISOString(),
          textHash: 'a'.repeat(64),
        },
        appVersion: '1.0.0',
        os: 'Windows',
      },
    });
    expect(response.status).toBe(400);
    expect(response.json).toHaveProperty('type');
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });
});

// =============================================================================
// POST /assessment/attempts/{attemptId}/submit
// =============================================================================

describe('POST /assessment/attempts/{attemptId}/submit', () => {
  it('returns 401 without authorization', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', submitPath(DEFAULT_ATTEMPT_ID));
    expect(response.status).toBe(401);
    expect(response.json).toHaveProperty('type');
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });

  it('returns 401 with invalid token', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', submitPath(DEFAULT_ATTEMPT_ID), {
      headers: { Authorization: 'Bearer invalid-token' },
    });
    expect(response.status).toBe(401);
    expect(response.json).toHaveProperty('type');
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });
});

// =============================================================================
// POST /public/assessment/sessions/{sessionId}/token/refresh
// =============================================================================

describe('POST /public/assessment/sessions/{sessionId}/token/refresh', () => {
  it('returns 401 for invalid session', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', refreshPath('invalid-session'), {
      body: {},
    });
    expect(response.status).toBe(401);
    expect(response.json).toHaveProperty('type');
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });

  it('returns 401 for malformed session id', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', refreshPath('invalid-session'), {
      rawBody: 'not json',
    });
    expect(response.status).toBe(401);
    expect(response.json).toHaveProperty('type');
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });
});

// =============================================================================
// POST /public/assessment/sessions/{sessionId}/logout
// =============================================================================

describe('POST /public/assessment/sessions/{sessionId}/logout', () => {
  it('returns 401 for invalid session', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', logoutPath('invalid-session'));
    expect(response.status).toBe(401);
    expect(response.json).toHaveProperty('type');
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });
});

// =============================================================================
// POST /public/authoring/sessions
// =============================================================================

describe('POST /public/authoring/sessions', () => {
  it('returns 400 for malformed request body', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', authoringLaunchPath(), {
      rawBody: 'not json',
    });
    expect(response.status).toBe(400);
    expect(response.json).toHaveProperty('type');
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });

  it('returns 404 for unknown authoring code', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', authoringLaunchPath(), {
      body: { code: 'ZZZZ-ZZZZ' },
    });
    expect(response.status).toBe(404);
    expect(response.json).toHaveProperty('type');
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });
});

// =============================================================================
// POST /challenges
// =============================================================================

describe('POST /challenges', () => {
  it('returns 401 without authorization', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', createChallengePath(), {
      body: { title: 'Test' },
    });
    expect(response.status).toBe(401);
    expect(response.json).toHaveProperty('type');
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });
});

// =============================================================================
// POST /challenges/{id}/template/sync
// =============================================================================

describe('POST /challenges/{id}/template/sync', () => {
  it('returns 401 without authorization', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', syncTemplatePath('some-challenge'), {
      body: { files: [] },
    });
    expect(response.status).toBe(401);
    expect(response.json).toHaveProperty('type');
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });
});

// =============================================================================
// POST /assessment/sessions/{sessionId}/git/challenge
// =============================================================================

describe('POST /assessment/sessions/{sessionId}/git/challenge', () => {
  it('returns 401 for invalid session', async () => {
    const mock = await startMock();
    const response = await http(mock, 'POST', gitChallengePath('invalid-session'));
    expect(response.status).toBe(401);
    expect(response.json).toHaveProperty('type');
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });
});

// =============================================================================
// 404 Not Found
// =============================================================================

describe('404 Not Found', () => {
  it('returns 404 for unknown routes', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', `${API_BASE_PATH}/unknown/route`);
    expect(response.status).toBe(404);
    expect(response.json).toHaveProperty('type');
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });

  it('returns 404 for unknown public routes', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', `${API_BASE_PATH}/public/unknown`);
    expect(response.status).toBe(404);
    expect(response.json).toHaveProperty('type');
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });

  it('returns 404 for unknown session subroutes', async () => {
    const mock = await startMock();
    const response = await http(
      mock,
      'GET',
      `${API_BASE_PATH}/public/assessment/sessions/invalid/unknown`,
    );
    expect(response.status).toBe(404);
    expect(response.json).toHaveProperty('type');
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });
});

// =============================================================================
// Content-Type headers
// =============================================================================

describe('Content-Type headers', () => {
  it('returns application/json for successful responses', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', `${API_BASE_PATH}/public/ping`);
    expect(response.headers.get('content-type')).toContain('application/json');
  });

  it('returns application/problem+json for error responses', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', `${API_BASE_PATH}/unknown/route`);
    expect(response.headers.get('content-type')).toContain('application/problem+json');
  });
});

// =============================================================================
// Cache-Control headers
// =============================================================================

describe('Cache-Control headers', () => {
  it('returns no-store for error responses', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', `${API_BASE_PATH}/unknown/route`);
    expect(response.headers.get('cache-control')).toBe('no-store');
  });

  it('returns no-store for successful responses', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', `${API_BASE_PATH}/public/ping`);
    expect(response.headers.get('cache-control')).toBe('no-store');
  });
});

// =============================================================================
// Error body shape validation
// =============================================================================

describe('Error body shape', () => {
  it('contains all required problem+json fields', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', `${API_BASE_PATH}/unknown/route`);
    const body = response.json;
    expect(body).toBeDefined();
    expect(body).toHaveProperty('timestamp');
    expect(body).toHaveProperty('status');
    expect(body).toHaveProperty('error');
    expect(body).toHaveProperty('message');
    expect(body).toHaveProperty('type');
    expect(body).toHaveProperty('detail');
  });

  it('has a valid type URI', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', `${API_BASE_PATH}/unknown/route`);
    expect(response.json?.['type']).toMatch(/^https:\/\/tpi\.utn\.frc\/errors\//);
  });

  it('has a numeric status', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', `${API_BASE_PATH}/unknown/route`);
    expect(typeof response.json?.['status']).toBe('number');
  });

  it('has a string timestamp', async () => {
    const mock = await startMock();
    const response = await http(mock, 'GET', `${API_BASE_PATH}/unknown/route`);
    expect(typeof response.json?.['timestamp']).toBe('string');
  });
});
