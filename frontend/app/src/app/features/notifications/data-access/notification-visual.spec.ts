import { describe, expect, it } from 'vitest';

import { notificationVisual } from './notification-visual';

describe('notificationVisual', () => {
  it('gives each known category its own icon and tone', () => {
    expect(notificationVisual('CHAT')).toEqual({ icon: 'chat', tone: 'info' });
    expect(notificationVisual('CHALLENGES')).toEqual({ icon: 'swords', tone: 'accent' });
  });

  it('shows community notices with the users icon, by code or Spanish alias', () => {
    expect(notificationVisual('COMMUNITY')).toEqual({ icon: 'users', tone: 'info' });
    expect(notificationVisual('comunidad')).toEqual({ icon: 'users', tone: 'info' });
  });

  it('falls back to the bell for unknown or missing categories', () => {
    expect(notificationVisual('CUSTOM_ADMIN')).toEqual({ icon: 'bell', tone: 'neutral' });
    expect(notificationVisual(null)).toEqual({ icon: 'bell', tone: 'neutral' });
  });
});

describe('community notification visuals', () => {
  it('selects the visual by type even when the category is system', () => {
    expect(notificationVisual('SISTEMA', 'COMMUNITY_ANSWER_RECEIVED')).toEqual({
      icon: 'chat',
      tone: 'accent',
    });
    expect(notificationVisual('SISTEMA', 'COMMUNITY_COMMENT_RECEIVED')).toEqual({
      icon: 'chat',
      tone: 'accent',
    });
    expect(notificationVisual('SISTEMA', 'COMMUNITY_ANSWER_ACCEPTED')).toEqual({
      icon: 'star',
      tone: 'success',
    });
  });

  it('distinguishes pending reports from reviewed reports', () => {
    expect(notificationVisual('COMUNIDAD', 'COMMUNITY_REPORT_CREATED')).toEqual({
      icon: 'chat',
      tone: 'danger',
    });
    expect(notificationVisual('COMUNIDAD', 'COMMUNITY_REPORT_REVIEWED')).toEqual({
      icon: 'chat',
      tone: 'info',
    });
    expect(notificationVisual('COMUNIDAD', 'COMMUNITY_REPORTS_PENDING_REMINDER')).toEqual({
      icon: 'chat',
      tone: 'danger',
    });
  });

  it('shows released challenge resolutions as successful', () => {
    expect(notificationVisual('SISTEMA', 'COMMUNITY_CHALLENGE_RESOLUTIONS_RELEASED')).toEqual({
      icon: 'check',
      tone: 'success',
    });
  });

  it.each(['HIDE', 'DUPLICATE', 'LOCK', 'CLOSE'])(
    'marks moderation action %s as restrictive',
    action => {
      expect(notificationVisual('SISTEMA', 'COMMUNITY_CONTENT_MODERATED', { action })).toEqual({
        icon: 'chat',
        tone: 'danger',
      });
    },
  );

  it.each(['RESTORE', 'UNLOCK', 'REOPEN'])('marks moderation action %s as restorative', action => {
    expect(notificationVisual('SISTEMA', 'COMMUNITY_CONTENT_MODERATED', { action })).toEqual({
      icon: 'chat',
      tone: 'info',
    });
  });

  it.each([{ action: 'new_action' }, { action: 42 }, {}])(
    'uses an informational moderation visual for unknown action %o',
    params => {
      expect(notificationVisual('SISTEMA', 'COMMUNITY_CONTENT_MODERATED', params)).toEqual({
        icon: 'chat',
        tone: 'info',
      });
    },
  );

  it('normalizes type and action', () => {
    expect(
      notificationVisual('SISTEMA', ' community_content_moderated ', { action: ' lock ' }),
    ).toEqual({ icon: 'chat', tone: 'danger' });
  });

  it.each([
    ['COMMUNITY_AGENT_REPLY_READY', 'bot'],
    ['COMMUNITY_CONTENT_EDITED', 'edit'],
    ['COMMUNITY_TEACHER_VALIDATION_CHANGED', 'users'],
    ['COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED', 'users'],
    ['COMMUNITY_FUTURE_EVENT', 'users'],
  ] as const)('selects the informational icon for %s', (type, icon) => {
    expect(notificationVisual('SISTEMA', type)).toEqual({ icon, tone: 'info' });
  });

  it('preserves category visuals for non-community and missing types', () => {
    expect(notificationVisual(' chat ', 'CHAT_MESSAGE')).toEqual({ icon: 'chat', tone: 'info' });
    expect(notificationVisual('CHALLENGES', 'CHALLENGE_NEW')).toEqual({
      icon: 'swords',
      tone: 'accent',
    });
    expect(notificationVisual('ALERTS', 'ALERT_NEW')).toEqual({ icon: 'alert', tone: 'danger' });
    expect(notificationVisual('unknown', 'UNKNOWN')).toEqual({ icon: 'bell', tone: 'neutral' });
    expect(notificationVisual('COMUNIDAD', null)).toEqual({ icon: 'users', tone: 'info' });
    expect(notificationVisual('', '')).toEqual({ icon: 'bell', tone: 'neutral' });
  });

  it('never picks an icon the kit hides in the sober appearance', () => {
    // trophy, chest, coin, fire, medal and scroll are decorative: the tile would be left empty.
    const decorative = ['trophy', 'chest', 'coin', 'fire', 'medal', 'scroll'];
    const categories = [
      'GRADES',
      'CHALLENGES',
      'COURSES',
      'CHAT',
      'MARKET',
      'SUBASTAS',
      'AUCTIONS',
      'COMMUNITY',
      'BIENESTAR',
      'WELLBEING',
      'ACCOUNT',
      'ALERTS',
      'SYSTEM',
      'UNKNOWN',
    ];
    for (const category of categories) {
      expect(decorative).not.toContain(notificationVisual(category).icon);
    }
  });
});
