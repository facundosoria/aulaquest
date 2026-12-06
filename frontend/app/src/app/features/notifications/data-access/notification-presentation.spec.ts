import { describe, expect, it } from 'vitest';

import type { UserNotification } from './models/notification.model';
import { presentedCategory } from './notification-presentation';

function notice(partial: Partial<UserNotification>): UserNotification {
  return {
    id: 'n',
    userId: 'u',
    title: 'Aviso',
    body: '',
    isRead: false,
    createdAt: '2026-10-25T12:00:00Z',
    targetUrl: null,
    ...partial,
  };
}

describe('presentedCategory', () => {
  it('keeps a stored category that is already specific', () => {
    expect(
      presentedCategory(notice({ category: 'CHAT', notificationType: 'CHAT_MESSAGE_SENT' })),
    ).toBe('CHAT');
    expect(presentedCategory(notice({ category: 'CHALLENGES' }))).toBe('CHALLENGES');
  });

  it('reads an inactivity alert out of the shared grades bucket', () => {
    expect(
      presentedCategory(
        notice({
          category: 'NOTAS',
          notificationType: 'STUDENT_INACTIVITY',
          title: 'Alerta de inactividad en la campaña',
        }),
      ),
    ).toBe('ALERTS');
  });

  it('reads a grade out of the same bucket', () => {
    expect(
      presentedCategory(
        notice({
          category: 'NOTAS',
          notificationType: 'GRADE_PUBLISHED',
          title: 'Nueva calificación',
        }),
      ),
    ).toBe('GRADES');
  });

  it('treats a notice with an action as an alert', () => {
    expect(
      presentedCategory(
        notice({ category: 'OTHER', actionType: 'NOTIFY_INACTIVE_STUDENTS', title: 'Aviso' }),
      ),
    ).toBe('ALERTS');
  });

  it('shows manual coin grants as market/economy notices', () => {
    expect(presentedCategory(notice({ notificationType: 'MANUAL_GRANT_CREDIT' }))).toBe('MARKET');
    expect(presentedCategory(notice({ notificationType: 'MANUAL_GRANT_DEBIT' }))).toBe('MARKET');
  });

  it('shows wellbeing state changes under bienestar', () => {
    expect(presentedCategory(notice({ notificationType: 'WELLBEING_STATE_CHANGED' }))).toBe(
      'BIENESTAR',
    );
    expect(
      presentedCategory(
        notice({ category: 'BIENESTAR', notificationType: 'WELLBEING_STATE_CHANGED' }),
      ),
    ).toBe('BIENESTAR');
  });
});
