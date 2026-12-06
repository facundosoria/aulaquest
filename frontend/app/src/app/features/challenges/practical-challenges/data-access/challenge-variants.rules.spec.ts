import { HttpErrorResponse } from '@angular/common/http';

import { describe, expect, it } from 'vitest';

import { ApiError } from '../../../../core/models/problem-details.model';
import {
  PROVISIONING_POLL_INITIAL_MS,
  PROVISIONING_POLL_MAX_MS,
} from './challenge-provisioning.poller';
import { ChallengeVariant, VariantProvisioningDetail } from './challenge-variants.models';
import {
  addVariantBlock,
  buildVariantRows,
  canAddVariant,
  effectiveStatus,
  isBaseRow,
  provisioningBadgeKey,
  provisioningPollDelayMs,
  toProvisioningDetail,
  variantErrorKind,
  variantLabel,
} from './challenge-variants.rules';

const BASE_ID = 'challenge-1';

const row = (
  id: string,
  status: ChallengeVariant['provisioningStatus'] = 'READY',
): ChallengeVariant => ({
  id,
  challengeId: BASE_ID,
  provisioningStatus: status,
  creationDatetime: '2026-10-30T12:00:00Z',
});

const POOL: ChallengeVariant[] = [row(BASE_ID), row('variant-a'), row('variant-b', 'FAILED')];

describe('challenge variants rules', () => {
  describe('isBaseRow', () => {
    it('takes the base as the row whose id is the challenge id it shares with the pool', () => {
      expect(isBaseRow(row(BASE_ID))).toBe(true);
      expect(isBaseRow(row('variant-a'))).toBe(false);
    });
  });

  describe('variantLabel', () => {
    it('labels the base as the base', () => {
      expect(variantLabel(POOL[0], POOL)).toEqual({ kind: 'base' });
    });

    it('numbers the variants by creation order, starting at 1 after the base', () => {
      expect(variantLabel(POOL[1], POOL)).toEqual({ kind: 'variant', number: 1 });
      expect(variantLabel(POOL[2], POOL)).toEqual({ kind: 'variant', number: 2 });
    });
  });

  describe('addVariantBlock and canAddVariant', () => {
    const allowed = { baseStatus: 'READY', canManage: true, supportsVariants: true } as const;

    it('allows adding when the caller can manage, the kind supports variants and the base is READY', () => {
      expect(addVariantBlock(allowed)).toBeNull();
      expect(canAddVariant(allowed)).toBe(true);
    });

    it('treats a missing base status as READY, as the contract does', () => {
      expect(addVariantBlock({ ...allowed, baseStatus: null })).toBeNull();
    });

    it('blocks a read-only caller first, even when the base is not ready', () => {
      expect(addVariantBlock({ ...allowed, canManage: false, baseStatus: 'PROVISIONING' })).toBe(
        'read-only',
      );
      expect(canAddVariant({ ...allowed, canManage: false })).toBe(false);
    });

    it('blocks a kind that cannot have variants, such as Sokoban', () => {
      expect(addVariantBlock({ ...allowed, supportsVariants: false })).toBe('unsupported');
    });

    it('blocks while the base is still being created or has failed', () => {
      expect(addVariantBlock({ ...allowed, baseStatus: 'PROVISIONING' })).toBe('base-not-ready');
      expect(addVariantBlock({ ...allowed, baseStatus: 'FAILED' })).toBe('base-not-ready');
    });
  });

  describe('provisioningBadgeKey', () => {
    it('names each status with its own translation key', () => {
      expect(provisioningBadgeKey('PROVISIONING')).toBe('challengeVariants.status.PROVISIONING');
      expect(provisioningBadgeKey('READY')).toBe('challengeVariants.status.READY');
      expect(provisioningBadgeKey('FAILED')).toBe('challengeVariants.status.FAILED');
    });

    it('reads a missing status as READY', () => {
      expect(provisioningBadgeKey(null)).toBe('challengeVariants.status.READY');
      expect(effectiveStatus(undefined)).toBe('READY');
    });
  });

  describe('provisioningPollDelayMs', () => {
    it('starts at one second and backs off until it saturates at three', () => {
      expect(provisioningPollDelayMs(0)).toBe(PROVISIONING_POLL_INITIAL_MS);
      expect(provisioningPollDelayMs(1)).toBeGreaterThan(provisioningPollDelayMs(0));
      expect(provisioningPollDelayMs(2)).toBeGreaterThan(provisioningPollDelayMs(1));
      expect(provisioningPollDelayMs(50)).toBe(PROVISIONING_POLL_MAX_MS);
    });

    it('never goes below the first delay for a negative attempt', () => {
      expect(provisioningPollDelayMs(-3)).toBe(PROVISIONING_POLL_INITIAL_MS);
    });
  });

  describe('toProvisioningDetail', () => {
    it('keeps the status, retryability and error code of the answer', () => {
      expect(
        toProvisioningDetail({
          challengeId: 'variant-a',
          status: 'FAILED',
          retryable: true,
          errorCode: 'git-unavailable',
          baselineMatches: null,
          updatedAt: '2026-10-30T12:00:00Z',
        }),
      ).toEqual({ status: 'FAILED', retryable: true, errorCode: 'git-unavailable' });
    });
  });

  describe('variantErrorKind', () => {
    const fromStatus = (status: number): unknown =>
      new ApiError(
        {
          type: 'about:blank',
          title: 't',
          status,
          detail: 'd',
          instance: '',
          requestId: 'r',
        },
        null,
      );

    it('maps 403, 404, 422 and 5xx to their kinds', () => {
      expect(variantErrorKind(fromStatus(403))).toBe('forbidden');
      expect(variantErrorKind(fromStatus(404))).toBe('not-found');
      expect(variantErrorKind(fromStatus(422))).toBe('not-allowed');
      expect(variantErrorKind(fromStatus(500))).toBe('server');
      expect(variantErrorKind(fromStatus(503))).toBe('server');
    });

    it('reads a raw HTTP error the same way', () => {
      expect(variantErrorKind(new HttpErrorResponse({ status: 404 }))).toBe('not-found');
    });

    it('calls anything else unknown', () => {
      expect(variantErrorKind(fromStatus(409))).toBe('unknown');
      expect(variantErrorKind(new Error('network'))).toBe('unknown');
    });
  });

  describe('buildVariantRows', () => {
    it('labels every row in order and applies the polled details over the listed status', () => {
      const details = new Map<string, VariantProvisioningDetail>([
        ['variant-a', { status: 'PROVISIONING', retryable: false, errorCode: null }],
        ['variant-b', { status: 'READY', retryable: false, errorCode: null }],
      ]);

      const rows = buildVariantRows(POOL, details);

      expect(rows.map(item => [item.id, item.isBase, item.provisioningStatus])).toEqual([
        [BASE_ID, true, 'READY'],
        ['variant-a', false, 'PROVISIONING'],
        ['variant-b', false, 'READY'],
      ]);
      expect(rows[1].label).toEqual({ kind: 'variant', number: 1 });
      expect(rows[2].label).toEqual({ kind: 'variant', number: 2 });
    });

    it('carries the name of a named variant and trims it, null when missing or blank', () => {
      const named: ChallengeVariant[] = [
        POOL[0],
        { ...POOL[1], name: '  Con recursión ' },
        { ...POOL[2], name: '   ' },
      ];

      const rows = buildVariantRows(named, new Map());

      expect(rows.map(item => item.name)).toEqual([null, 'Con recursión', null]);
    });

    it('is retryable only when the status read says so', () => {
      const details = new Map<string, VariantProvisioningDetail>([
        ['variant-b', { status: 'FAILED', retryable: true, errorCode: 'x' }],
      ]);
      const rows = buildVariantRows(POOL, details);
      expect(rows.find(item => item.id === 'variant-b')?.retryable).toBe(true);
      expect(rows.find(item => item.id === 'variant-a')?.retryable).toBe(false);
    });
  });
});
