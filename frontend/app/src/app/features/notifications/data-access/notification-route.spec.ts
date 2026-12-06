import { describe, expect, it } from 'vitest';

import type { UserNotification } from './models/notification.model';
import { fallbackRouteForNotification } from './notification-route';

function item(partial: Partial<UserNotification>): UserNotification {
  return {
    id: 'n-1',
    userId: 'u-1',
    title: '',
    body: '',
    isRead: false,
    createdAt: '2026-01-01T00:00:00Z',
    targetUrl: null,
    category: null,
    ...partial,
  };
}

describe('fallbackRouteForNotification', () => {
  it.each([
    ['GRADES', '/courses'],
    ['CHALLENGES', '/courses'],
    ['CHAT', '/chat'],
    ['MARKET', '/marketplace'],
    ['SYSTEM', '/profile'],
    ['ACCOUNT', '/profile'],
  ])('maps category %s → %s', (category, expected) => {
    expect(fallbackRouteForNotification(item({ category }))).toBe(expected);
  });

  it.each([
    ['NOTAS'], // Spanish alias for GRADES
    ['DESAFIOS'], // Spanish alias for CHALLENGES
    ['MENSAJES'], // Spanish alias for CHAT
    ['SUBASTAS'], // Spanish alias for MARKET
    ['AUCTIONS'],
    ['SISTEMA'], // Spanish alias for SYSTEM
  ])('resolves Spanish alias %s to a route', alias => {
    expect(fallbackRouteForNotification(item({ category: alias }))).not.toBeNull();
  });

  it('returns null for ALERTS (no generic destination)', () => {
    expect(fallbackRouteForNotification(item({ category: 'ALERTS' }))).toBeNull();
  });

  it('returns null for COMMUNITY: community notices carry their own per-thread link', () => {
    expect(fallbackRouteForNotification(item({ category: 'COMMUNITY' }))).toBeNull();
    expect(fallbackRouteForNotification(item({ category: 'COMUNIDAD' }))).toBeNull();
  });

  it('returns null for an unknown category', () => {
    expect(fallbackRouteForNotification(item({ category: 'UNKNOWN_XYZ' }))).toBeNull();
  });

  it('returns null when category is null', () => {
    expect(fallbackRouteForNotification(item({ category: null }))).toBeNull();
  });

  it('ignores targetUrl — the caller decides whether to use it', () => {
    expect(fallbackRouteForNotification(item({ category: 'GRADES', targetUrl: '/other' }))).toBe(
      '/courses',
    );
  });

  it('treats empty string targetUrl like null (|| behaviour in navigator)', () => {
    expect(fallbackRouteForNotification(item({ category: 'CHALLENGES', targetUrl: '' }))).toBe(
      '/courses',
    );
  });
});
