import { TestBed } from '@angular/core/testing';

import { I18nPort } from '../../../../../core/i18n';
import {
  provideEnglishI18n,
  providePortugueseI18n,
  provideSpanishI18n,
} from '../../../../../core/i18n/i18n-testing';
import {
  AdminErrorNotificationService,
  MAX_NOTIFICATIONS,
} from './admin-error-notification.service';
import { ErrorApi } from './error-api.model';

const testBadRequest: ErrorApi = {
  timestamp: '2026-09-22T00:00:00Z',
  status: 400,
  error: 'Bad Request',
  message: 'Invalid parameter value',
};

const testNotFound: ErrorApi = {
  timestamp: '2026-09-22T00:00:00Z',
  status: 404,
  error: 'Not Found',
  message: 'Parameter key does not exist',
};

describe('AdminErrorNotificationService', () => {
  let service: AdminErrorNotificationService;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    service = TestBed.inject(AdminErrorNotificationService);
  });

  it('initializes with empty notifications and null activeError', () => {
    expect(service.notifications()).toEqual([]);
    expect(service.activeError()).toBeNull();
  });

  it('adds an error notification from an ErrorApi object and updates activeError', () => {
    service.showError(testBadRequest);

    const notifications = service.notifications();
    expect(notifications.length).toBe(1);
    expect(notifications[0]?.type).toBe('error');
    expect(notifications[0]?.title).toBe('Bad Request');
    expect(notifications[0]?.message).toBe(testBadRequest.message);
    expect(notifications[0]?.status).toBe(400);
    expect(service.activeError()).toBe(notifications[0] ?? null);
  });

  it('allows overriding the title when showing an ErrorApi', () => {
    service.showError(testNotFound, 'Custom Not Found Title');

    const notif = service.notifications()[0];
    expect(notif?.title).toBe('Custom Not Found Title');
    expect(notif?.status).toBe(404);
  });

  it('adds an error notification from a string message', () => {
    service.showError('Something went wrong');

    const notifications = service.notifications();
    expect(notifications.length).toBe(1);
    expect(notifications[0]?.type).toBe('error');
    expect(notifications[0]?.title).toBe('Error');
    expect(notifications[0]?.message).toBe('Something went wrong');
    expect(notifications[0]?.status).toBeUndefined();
    expect(service.activeError()).toBe(notifications[0] ?? null);
  });

  it('dismisses a notification by ID and updates activeError accordingly', () => {
    service.showError(testBadRequest);
    service.showError(testNotFound);

    const notFoundId = service.notifications()[1]?.id ?? '';
    service.dismiss(notFoundId);

    expect(service.notifications().length).toBe(1);
    expect(service.activeError()?.title).toBe('Bad Request');
  });

  it('projects the most recent error in activeError when multiple errors are present (LIFO)', () => {
    service.showError(testBadRequest);
    service.showError(testNotFound);

    expect(service.notifications().length).toBe(2);
    expect(service.activeError()?.title).toBe('Not Found');
    expect(service.activeError()?.status).toBe(404);
  });

  it('keeps a single entry when the same error is shown repeatedly', () => {
    service.showError(testBadRequest);
    service.showError(testBadRequest);
    service.showError(testBadRequest);

    expect(service.notifications().length).toBe(1);
  });

  it('moves a repeated error to the most recent position instead of duplicating it', () => {
    service.showError(testBadRequest);
    service.showError(testNotFound);
    service.showError(testBadRequest);

    const notifications = service.notifications();
    expect(notifications.length).toBe(2);
    expect(notifications[0]?.title).toBe('Not Found');
    expect(notifications[1]?.title).toBe('Bad Request');
    expect(service.activeError()?.title).toBe('Bad Request');
  });

  it('does not evict a distinct unseen error when another error keeps repeating', () => {
    service.showError(testNotFound);
    for (let i = 0; i < MAX_NOTIFICATIONS + 3; i++) {
      service.showError(testBadRequest);
    }

    const titles = service.notifications().map(notification => notification.title);
    expect(titles).toEqual(['Not Found', 'Bad Request']);
  });

  it('caps distinct notifications to the MAX_NOTIFICATIONS buffer limit', () => {
    for (let i = 1; i <= MAX_NOTIFICATIONS + 3; i++) {
      service.showError(`Error ${i}`);
    }

    const notifications = service.notifications();
    expect(notifications.length).toBe(MAX_NOTIFICATIONS);
    expect(notifications[0]?.message).toBe('Error 4');
    expect(notifications[MAX_NOTIFICATIONS - 1]?.message).toBe('Error 8');
  });

  it('clears all active notifications', () => {
    service.showError(testBadRequest);
    service.showError(testNotFound);

    service.clear();

    expect(service.notifications()).toEqual([]);
    expect(service.activeError()).toBeNull();
  });
});

describe('AdminErrorNotificationService copy', () => {
  afterEach(() => {
    TestBed.resetTestingModule();
  });

  function englishService(): AdminErrorNotificationService {
    TestBed.configureTestingModule({ providers: [provideEnglishI18n()] });
    return TestBed.inject(AdminErrorNotificationService);
  }

  it('titles a plain message in the active language', () => {
    // GIVEN: Portuguese, the language whose word differs from the Spanish "Error"
    TestBed.configureTestingModule({ providers: [providePortugueseI18n()] });
    const service = TestBed.inject(AdminErrorNotificationService);

    // WHEN
    service.showError('The export could not start.');

    // THEN
    expect(service.notifications()[0]?.title).toBe('Erro');
  });

  it('replaces a message that was only a technical id with the unexpected-error text of the active language', () => {
    // GIVEN
    const service = englishService();
    const i18n = TestBed.inject(I18nPort);

    // WHEN
    service.showError('3fa85f64-5717-4562-b3fc-2c963f66afa6');

    // THEN
    expect(service.notifications()[0]?.message).toBe(i18n.t('errors.unexpected'));
  });
});
