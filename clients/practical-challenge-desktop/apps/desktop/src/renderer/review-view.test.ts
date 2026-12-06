import { beforeAll, describe, expect, it } from 'vitest';
import type { ReviewView } from '../shared/ipc';
import { setLocale } from './i18n';
import {
  describeBytes,
  describeComponents,
  describeLogs,
  describeRemaining,
  describeReview,
  expiresInSecondsOf,
  formatExpiry,
} from './review-view';

const NOW = Date.parse('2026-11-15T17:00:00Z');
const COMPONENT = { alias: 'web', mode: 'BROWSER_DEV_SERVER', outcome: 'ready' as const };

beforeAll(() => {
  setLocale('en');
});

describe('review screen view', () => {
  it('offers the code field when there is nothing open', () => {
    const view = describeReview({ kind: 'idle' });
    expect(view).toMatchObject({
      tone: 'neutral',
      canStop: false,
      canPreview: false,
    });
    expect(view.detail).toContain('Open the review link');
  });

  it.each<[ReviewView, string]>([
    [{ kind: 'launching' }, 'busy'],
    [{ kind: 'preparing', attemptId: 'a-1', submittedSha: 'abcdef0', archiveBytes: 2048 }, 'busy'],
    [
      { kind: 'starting', attemptId: 'a-1', submittedSha: 'abcdef0', components: [COMPONENT] },
      'busy',
    ],
    [{ kind: 'stopping' }, 'busy'],
  ])('shows %j as a busy state', (view, tone) => {
    const described = describeReview(view);
    expect(described.tone).toBe(tone);
    expect(described.canStop).toBe(false);
  });

  it('shows the commit and size of a ready review without internal ids', () => {
    const view = describeReview({
      kind: 'ready',
      attemptId: 'a-1001',
      submittedSha: 'abcdef0123456789',
      components: [COMPONENT],
      files: 12,
      bytes: 2 * 1024 * 1024,
      expiresAt: new Date(NOW + 90 * 1000).toISOString(),
      previewAvailable: true,
    });
    expect(view.tone).toBe('ok');
    expect(view.detail).toContain('abcdef0');
    expect(view.detail).toContain('2.0 MB');
    expect(view.detail).not.toContain('a-1001');
    expect(view.items).toEqual([]);
    expect(view.canStop).toBe(true);
    expect(view.canPreview).toBe(true);
    expect(view.canInspect).toBe(true);
    expect(view.components).toEqual([
      { alias: 'web', mode: 'BROWSER_DEV_SERVER', outcome: 'ready' },
    ]);
  });

  it('keeps the rootful Linux advisory visible on a ready review', () => {
    const view = describeReview({
      kind: 'ready',
      attemptId: 'a-1',
      submittedSha: 'abcdef0',
      components: [],
      files: 1,
      bytes: 10,
      expiresAt: new Date(NOW + 1000).toISOString(),
      previewAvailable: false,
      notice: 'Docker Engine on this Linux machine runs rootful.',
    });
    expect(view.items.join(' ')).toContain('rootful');
  });

  it('reports the TTL as the reason a review closed itself', () => {
    const view = describeReview({ kind: 'stopped', reason: 'ttl' });
    expect(view.tone).toBe('neutral');
    expect(view.detail).toContain('time limit');
  });

  it('shows the failure message and the components that failed', () => {
    const view = describeReview({
      kind: 'failed',
      reason: 'composition',
      message: 'Not every component of this submission started.',
      components: [
        {
          alias: 'api',
          mode: 'HTTP_SERVICE',
          outcome: 'failed',
          reason: 'The component did not become ready.',
        },
      ],
    });
    expect(view.tone).toBe('fail');
    expect(view.title).toBe('The components did not start');
    expect(view.components[0]?.reason).toContain('did not become ready');
  });

  it('words every failure reason with its own title', () => {
    const titleOf = (reason: Extract<ReviewView, { kind: 'failed' }>['reason']): string =>
      describeReview({ kind: 'failed', reason, message: 'x' }).title;
    const titles = [
      'invalid-code',
      'code-used',
      'docker-unavailable',
      'exchange',
      'network',
      'unsupported-stack',
      'workspace',
      'composition',
      'internal',
    ] as const;
    // Only the two generic reasons share a title; every other failure says what happened.
    expect(new Set(titles.map(titleOf)).size).toBe(8);
    expect(titleOf('exchange')).toBe(titleOf('internal'));
    expect(titleOf('docker-unavailable')).toContain('Docker');
    expect(titleOf('code-used')).toContain('already used');
  });
});

describe('review screen helpers', () => {
  it('formats sizes for a person', () => {
    expect(describeBytes(640 * 1024)).toBe('640 KB');
    expect(describeBytes(2.5 * 1024 * 1024)).toBe('2.5 MB');
  });

  it('describes the time left', () => {
    expect(describeRemaining(0)).toBe('closing now');
    expect(describeRemaining(40)).toBe('40 s left');
    expect(describeRemaining(90)).toBe('1 min 30 s left');
  });

  it('never counts time backwards', () => {
    expect(expiresInSecondsOf(new Date(NOW - 5000).toISOString(), NOW)).toBe(0);
    expect(expiresInSecondsOf('not a date', NOW)).toBeUndefined();
  });

  it('formats an instant in UTC, independent of the system locale', () => {
    expect(formatExpiry('2026-11-15T18:05:00Z')).toBe('2026-11-15 18:05 UTC');
  });

  it('lists the runs after the controller lines', () => {
    expect(
      describeLogs({
        lines: ['Review ready.'],
        runs: [
          {
            runId: 'rr-1',
            alias: 'api',
            command: 'mvn spring-boot:run',
            status: 'finished',
            exitCode: 0,
          },
        ],
      }),
    ).toEqual(['Review ready.', 'run rr-1 api: mvn spring-boot:run — finished exit 0']);
  });

  it('reports the components of a composition in order', () => {
    expect(
      describeComponents([
        { alias: 'api', mode: 'HTTP_SERVICE', outcome: 'skipped', reason: 'dependency not ready' },
      ]),
    ).toEqual([
      { alias: 'api', mode: 'HTTP_SERVICE', outcome: 'skipped', reason: 'dependency not ready' },
    ]);
  });
});
