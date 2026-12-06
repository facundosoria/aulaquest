import { describe, expect, it } from 'vitest';

import { FakeI18nPort } from '../../../core/i18n/i18n-testing';
import type { UserNotification } from './models/notification.model';
import {
  formatParams,
  resolveNotificationBody,
  resolveNotificationTitle,
} from './notification-localization';

function makeNotification(partial: Partial<UserNotification>): UserNotification {
  return {
    id: 'notif-1',
    userId: 'user-1',
    title: 'Titulo original',
    body: 'Cuerpo original',
    isRead: false,
    createdAt: '2026-10-30T19:40:00Z',
    targetUrl: null,
    ...partial,
  };
}

describe('notification-localization', () => {
  const dictionary: Record<string, string> = {
    'notifications.chat.someone': 'Alguien',
    'notifications.untitled': 'Sin título',
    'notifications.codes.CHAT_MESSAGE_SENT.direct': '{{ name }} te envió un mensaje',
    'notifications.codes.CHAT_MESSAGE_SENT.group': '{{ name }} publicó en el canal grupal',
    'notifications.codes.CHALLENGE_COMPLETED.title': 'Desafío completado',
    'notifications.codes.CHALLENGE_COMPLETED.body': 'Completaste un desafío con éxito.',
    'notifications.codes.RANKING_PERCENTILE_REACHED.title': 'Alerta de ranking',
    'notifications.codes.RANKING_PERCENTILE_REACHED.body': 'Percentil alcanzado: {{ percentile }}',
  };

  const i18n = new FakeI18nPort(dictionary);

  describe('resolveNotificationTitle', () => {
    it('resolves direct chat message with authorName from params', () => {
      const item = makeNotification({
        notificationType: 'CHAT_MESSAGE_SENT',
        textSource: 'SYSTEM',
        params: { authorName: 'Ana Alumno', group: false },
      });

      expect(resolveNotificationTitle(item, i18n)).toBe('Ana Alumno te envió un mensaje');
    });

    it('resolves group chat message with authorName from params', () => {
      const item = makeNotification({
        notificationType: 'CHAT_MESSAGE_SENT',
        textSource: 'SYSTEM',
        params: { authorName: 'Profesor2 Tpi', group: true },
      });

      expect(resolveNotificationTitle(item, i18n)).toBe('Profesor2 Tpi publicó en el canal grupal');
    });

    it('resolves system event title using template parameters', () => {
      const item = makeNotification({
        notificationType: 'CHALLENGE_COMPLETED',
        textSource: 'SYSTEM',
      });

      expect(resolveNotificationTitle(item, i18n)).toBe('Desafío completado');
    });

    it('preserves raw title when textSource is CUSTOM', () => {
      const item = makeNotification({
        title: 'Mensaje especial de prueba',
        notificationType: 'CHALLENGE_COMPLETED',
        textSource: 'CUSTOM',
      });

      expect(resolveNotificationTitle(item, i18n)).toBe('Mensaje especial de prueba');
    });

    it('falls back to item.title when code is not in dictionary', () => {
      const item = makeNotification({
        title: 'Aviso desconocido',
        notificationType: 'SOME_UNKNOWN_CODE',
        textSource: 'SYSTEM',
      });

      expect(resolveNotificationTitle(item, i18n)).toBe('Aviso desconocido');
    });
  });

  describe('resolveNotificationBody', () => {
    it('resolves system event body with params', () => {
      const item = makeNotification({
        notificationType: 'RANKING_PERCENTILE_REACHED',
        textSource: 'SYSTEM',
        params: { percentile: 90 },
      });

      expect(resolveNotificationBody(item, i18n)).toBe('Percentil alcanzado: 90');
    });

    it('preserves raw body when textSource is CUSTOM', () => {
      const item = makeNotification({
        body: 'Texto personalizado por el admin',
        notificationType: 'RANKING_PERCENTILE_REACHED',
        textSource: 'CUSTOM',
      });

      expect(resolveNotificationBody(item, i18n)).toBe('Texto personalizado por el admin');
    });

    it('falls back to detailFallback when body is empty and not in dictionary', () => {
      const item = makeNotification({
        body: '',
        notificationType: 'UNKNOWN_CODE',
        textSource: 'SYSTEM',
      });

      expect(resolveNotificationBody(item, i18n, 'Detalle de chat')).toBe('Detalle de chat');
    });
  });

  describe('formatParams', () => {
    it('safely converts params to string and number record', () => {
      expect(formatParams(null)).toEqual({});
      expect(formatParams(undefined)).toEqual({});
      expect(
        formatParams({
          name: 'Lucas',
          count: 5,
          active: true,
          skipped: null,
        }),
      ).toEqual({
        name: 'Lucas',
        count: 5,
        active: 'true',
      });
    });

    it('also offers camelCase keys in snake_case, as the dictionary writes its placeholders', () => {
      expect(formatParams({ courseName: 'Programación 3' })).toEqual({
        courseName: 'Programación 3',
        course_name: 'Programación 3',
      });
    });

    it('fills the course name of a wellbeing notice that arrived in camelCase', () => {
      const wellbeing = new FakeI18nPort({
        'notifications.codes.WELLBEING_STATE_CHANGED.body':
          'Tu estado de bienestar cambió en {{ course_name }}.',
      });
      const item = makeNotification({
        category: 'WELLBEING',
        notificationType: 'WELLBEING_STATE_CHANGED',
        params: { courseName: 'Programación 3' },
      });
      expect(resolveNotificationBody(item, wellbeing)).toBe(
        'Tu estado de bienestar cambió en Programación 3.',
      );
    });
  });
});
