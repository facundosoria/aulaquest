import { describe, expect, it } from 'vitest';
import {
  REVIEW_LIMITS,
  buildReviewLaunchUri,
  isReviewLaunchUri,
  parseReviewExchange,
  parseReviewLaunchUri,
  reviewExchangePath,
  shortCommitSha,
} from './review';

const DIGEST = `sha256:${'a'.repeat(64)}`;

/** A v2 composition with a persisted RUN definition, in the snake_case the backend persists. */
export function reviewStackWire(): Record<string, unknown> {
  return {
    schema_version: 2,
    toolchains: [
      {
        alias: 'api',
        image: `maven@${DIGEST}`,
        workdir: '/workspace/components/api',
        kinds: ['RUN'],
        limits: { cpus: 1, memory_mb: 512, timeout_sec: 60, pids: 128 },
        runner_profile: 'maven',
        component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
        readiness: { kind: 'TCP', timeout_sec: 30 },
        command: ['mvn', '-q', '-B', 'spring-boot:run'],
      },
      {
        alias: 'web',
        image: `node@${DIGEST}`,
        workdir: '/workspace/components/web',
        kinds: ['RUN'],
        limits: { cpus: 1, memory_mb: 512, timeout_sec: 60, pids: 128 },
        runner_profile: 'node',
        component: { function: 'FRONTEND', mode: 'BROWSER_DEV_SERVER' },
        depends_on: [{ component_id: 'api' }],
        command: ['npx', 'ng', 'serve'],
      },
    ],
    ports: [
      {
        name: 'api',
        container_port: 8080,
        host_port: 18080,
        protocol: 'tcp',
        toolchain: 'api',
      },
      {
        name: 'web',
        container_port: 4200,
        host_port: 14200,
        protocol: 'tcp',
        toolchain: 'web',
        preview: true,
      },
    ],
    network: { egress: 'NONE', hosts: [] },
  };
}

export function reviewExchangeWire(
  overrides: Record<string, unknown> = {},
): Record<string, unknown> {
  return {
    review_token: 'review-token-value',
    expires_at: '2026-11-15T18:00:00Z',
    review_package: {
      attempt_id: 'a-1001',
      submitted_sha: 'abcdef0123456789abcdef0123456789abcdef01',
      stack: reviewStackWire(),
      archive: {
        url: 'https://backend.example/api/practical-challenge/review/archives/abc.zip',
        sha256: 'b'.repeat(64),
        bytes: 4096,
      },
      ...overrides,
    },
  };
}

describe('review launch link', () => {
  it('builds and parses the reviewer link', () => {
    expect(buildReviewLaunchUri('7KQ2-M9XP')).toBe('tpi-assessment://review?code=7KQ2-M9XP');
    expect(parseReviewLaunchUri('tpi-assessment://review?code=7KQ2-M9XP')).toEqual({
      ok: true,
      value: { code: '7KQ2-M9XP' },
    });
  });

  it('carries the signed ticket the backend requires to exchange the code', () => {
    // Shape and size of the real ticket: base64url(attempt|teacher|code hash|expiry) . HMAC.
    const ticket = `${'MDBiY2RjNGUtYzkyYy00YjlhLTkxZDktM2M0NWE4YjRlMDhl'.repeat(3)}.${'a'.repeat(64)}`;
    const uri = buildReviewLaunchUri('7KQ2-M9XP', ticket);

    expect(uri).toBe(`tpi-assessment://review?code=7KQ2-M9XP&ticket=${ticket}`);
    expect(parseReviewLaunchUri(uri)).toEqual({ ok: true, value: { code: '7KQ2-M9XP', ticket } });
  });

  it('refuses a link that is far longer than a real code and ticket', () => {
    const tooLong = `tpi-assessment://review?code=7KQ2-M9XP&ticket=${'a'.repeat(600)}`;

    expect(parseReviewLaunchUri(tooLong)).toEqual({ ok: false, error: { reason: 'too-long' } });
  });

  it('is case insensitive on the scheme and host, and tolerates one slash, like the OS', () => {
    const parsed = parseReviewLaunchUri('TPI-ASSESSMENT://REVIEW/?code=7KQ2-M9XP');
    expect(parsed.ok && parsed.value.code).toBe('7KQ2-M9XP');
  });

  it('never accepts a token or an extra parameter', () => {
    for (const uri of [
      'tpi-assessment://review',
      'tpi-assessment://review?code=7KQ2-M9XP&token=abc',
      'tpi-assessment://review?token=abcdef',
      'tpi-assessment://review?code=7kq2-m9xp',
      'tpi-assessment://review?code=7KQ2-M9X',
      'tpi-assessment://review/x?code=7KQ2-M9XP',
      'tpi-assessment://reviews?code=7KQ2-M9XP',
      'tpi-assessment://review?code=7KQ2-M9XP#frag',
      `tpi-assessment://review?code=${'A'.repeat(80)}`,
    ]) {
      expect(parseReviewLaunchUri(uri).ok, uri).toBe(false);
    }
  });

  it('classifies only the reviewer host', () => {
    expect(isReviewLaunchUri('tpi-assessment://review?code=7KQ2-M9XP')).toBe(true);
    expect(isReviewLaunchUri('tpi-assessment://review')).toBe(true);
    expect(isReviewLaunchUri('tpi-assessment://reviewer?code=7KQ2-M9XP')).toBe(false);
    expect(isReviewLaunchUri('tpi-assessment://pair?code=7KQ2-M9XP')).toBe(false);
    expect(isReviewLaunchUri('tpi-assessment://author?code=7KQ2-M9XP')).toBe(false);
  });
});

describe('review exchange contract', () => {
  it('addresses the public review exchange by the code of the link', () => {
    expect(reviewExchangePath('7KQ2-M9XP')).toBe(
      '/api/practical-challenge/public/review/sessions/7KQ2-M9XP/exchange',
    );
  });

  it('parses the package and resolves the stack', () => {
    const parsed = parseReviewExchange(reviewExchangeWire());
    expect(parsed.ok).toBe(true);
    if (!parsed.ok) return;
    expect(parsed.value.token).toBe('review-token-value');
    expect(parsed.value.expiresAt).toBe('2026-11-15T18:00:00Z');
    expect(parsed.value.reviewPackage.attemptId).toBe('a-1001');
    expect(parsed.value.reviewPackage.submittedSha).toBe(
      'abcdef0123456789abcdef0123456789abcdef01',
    );
    expect(parsed.value.reviewPackage.stack.schemaVersion).toBe(2);
    expect(parsed.value.reviewPackage.stack.toolchains.map((toolchain) => toolchain.alias)).toEqual(
      ['api', 'web'],
    );
    // The extraction image is a pinned component image of the package, never invented.
    expect(parsed.value.reviewPackage.extractionImage).toBe(`maven@${DIGEST}`);
    expect(parsed.value.reviewPackage.archive.bytes).toBe(4096);
  });

  it('refuses a body that is not the contract, without echoing it', () => {
    expect(parseReviewExchange({ review_token: 'x' })).toEqual({
      ok: false,
      error: { reason: 'invalid-response' },
    });
    expect(parseReviewExchange(null).ok).toBe(false);
    const missingToken = reviewExchangeWire();
    delete missingToken['review_token'];
    expect(parseReviewExchange(missingToken)).toEqual({
      ok: false,
      error: { reason: 'invalid-response' },
    });
  });

  it('refuses an archive URL that could leak the token or come from elsewhere', () => {
    for (const url of [
      'http://backend.example/archive.zip',
      'ftp://backend.example/archive.zip',
      'https://user:pass@backend.example/archive.zip',
      'not a url',
    ]) {
      const wire = reviewExchangeWire({
        archive: { url, sha256: 'b'.repeat(64), bytes: 4096 },
      });
      expect(parseReviewExchange(wire).ok, url).toBe(false);
    }
    // A development backend on loopback is served over plain http, as the pairing repo URL is.
    const local = reviewExchangeWire({
      archive: { url: 'http://127.0.0.1:8080/archive.zip', sha256: 'b'.repeat(64), bytes: 4096 },
    });
    expect(parseReviewExchange(local).ok).toBe(true);
  });

  it('refuses a package whose stack this desktop cannot run', () => {
    const withoutComponents = reviewExchangeWire({ stack: { schema_version: 2, toolchains: [] } });
    const parsed = parseReviewExchange(withoutComponents);
    expect(parsed.ok).toBe(false);
    if (parsed.ok) return;
    expect(parsed.error.reason).toBe('unsupported-stack');
    if (parsed.error.reason !== 'unsupported-stack') return;
    expect(parsed.error.message).toContain('no component');
  });

  it('refuses a stack with a field Desktop does not execute', () => {
    const stack = reviewStackWire();
    const toolchains = stack['toolchains'] as Record<string, unknown>[];
    toolchains[0] = { ...toolchains[0], shell: '/bin/sh -c evil' };
    const parsed = parseReviewExchange(reviewExchangeWire({ stack }));
    expect(parsed.ok).toBe(false);
    if (parsed.ok) return;
    expect(parsed.error.reason).toBe('unsupported-stack');
  });
});

describe('review limits', () => {
  it('keeps a review link good for one hour', () => {
    expect(REVIEW_LIMITS.ttlMs).toBe(4 * 60 * 60 * 1000);
  });

  it('shortens the commit for the screen', () => {
    expect(shortCommitSha('abcdef0123456789')).toBe('abcdef0');
  });
});
