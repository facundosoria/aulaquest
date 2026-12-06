import { HttpContext } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService, SKIP_ERROR_TOAST } from '../../../../core/http';
import { NotificationSoundEngineService } from '../../../../core/services/notification-sound-engine.service';
import {
  NotificationPreferencesResponse,
  UpdateNotificationPreferencesPayload,
} from '../models/notification-preferences.model';
import { NotificationPreferencesService } from './notification-preferences.service';

describe('NotificationPreferencesService (HU2/29)', () => {
  let service: NotificationPreferencesService;
  let httpMock: {
    get: ReturnType<typeof vi.fn>;
    put: ReturnType<typeof vi.fn>;
  };
  let soundEngineMock: {
    setUserSoundEnabled: ReturnType<typeof vi.fn>;
  };

  const MOCK_RESPONSE: NotificationPreferencesResponse = {
    categories: {
      MENSAJES: true,
      DESAFIOS: true,
      NOTAS: false,
      SUBASTAS: true,
      COMUNIDAD: true,
      SISTEMA: true,
    },
    sound_enabled: false,
  };

  beforeEach(() => {
    httpMock = {
      get: vi.fn(() => of(MOCK_RESPONSE)),
      put: vi.fn((_url: string, payload: UpdateNotificationPreferencesPayload) =>
        of({
          categories: payload.categories ?? MOCK_RESPONSE.categories,
          sound_enabled: payload.sound_enabled ?? MOCK_RESPONSE.sound_enabled,
        }),
      ),
    };
    soundEngineMock = {
      setUserSoundEnabled: vi.fn(),
    };

    TestBed.configureTestingModule({
      providers: [
        NotificationPreferencesService,
        { provide: HttpGenericService, useValue: httpMock },
        { provide: NotificationSoundEngineService, useValue: soundEngineMock },
      ],
    });

    service = TestBed.inject(NotificationPreferencesService);
  });

  it('initializes with default 6 categories enabled and sound enabled (CA2)', () => {
    expect(service.soundEnabled()).toBe(true);
    expect(service.isCategoryEnabled('MENSAJES')).toBe(true);
    expect(service.isCategoryEnabled('DESAFIOS')).toBe(true);
    expect(service.isCategoryEnabled('NOTAS')).toBe(true);
    expect(service.isCategoryEnabled('SUBASTAS')).toBe(true);
    expect(service.isCategoryEnabled('COMUNIDAD')).toBe(true);
    expect(service.isCategoryEnabled('SISTEMA')).toBe(true);
  });

  it('loads preferences from backend and syncs soundEngine (CA5)', () => {
    service.loadPreferences().subscribe(response => {
      expect(response).toEqual(MOCK_RESPONSE);
    });

    expect(httpMock.get).toHaveBeenCalledWith('/notifications/preferences', expect.anything());
    expect(service.soundEnabled()).toBe(false);
    expect(service.isCategoryEnabled('NOTAS')).toBe(false);
    expect(service.isCategoryEnabled('DESAFIOS')).toBe(true);
    expect(soundEngineMock.setUserSoundEnabled).toHaveBeenCalledWith(false);
    expect(service.isLoaded()).toBe(true);
  });

  it('resolves category aliases correctly', () => {
    service.setCategoryEnabled('MENSAJES', false);
    expect(service.isCategoryEnabled('CHAT')).toBe(false);
    expect(service.isCategoryEnabled('MESSAGES')).toBe(false);

    service.setCategoryEnabled('NOTAS', false);
    expect(service.isCategoryEnabled('COURSES')).toBe(false);
    expect(service.isCategoryEnabled('GRADES')).toBe(false);
    expect(service.isCategoryEnabled('ALERTS')).toBe(false);
  });

  it('reads community notices from COMUNIDAD, not from SISTEMA (issue #379)', () => {
    service.setCategoryEnabled('SISTEMA', false);
    expect(service.isCategoryEnabled('SYSTEM')).toBe(false);
    expect(service.isCategoryEnabled('COMMUNITY')).toBe(true);

    service.setCategoryEnabled('COMUNIDAD', false);
    expect(service.isCategoryEnabled('COMMUNITY')).toBe(false);
    expect(service.isCategoryEnabled('community')).toBe(false);
  });

  it('optimistically updates sound and notifies sound engine (CA4 / BR-02)', () => {
    service.setSoundEnabled(false);
    expect(service.soundEnabled()).toBe(false);
    expect(soundEngineMock.setUserSoundEnabled).toHaveBeenCalledWith(false);

    service.setSoundEnabled(true);
    expect(service.soundEnabled()).toBe(true);
    expect(soundEngineMock.setUserSoundEnabled).toHaveBeenCalledWith(true);
  });

  it('updates preferences via PUT to backend', () => {
    const updatePayload = { sound_enabled: true };
    service.updatePreferences(updatePayload).subscribe(res => {
      expect(res.sound_enabled).toBe(true);
    });

    expect(httpMock.put).toHaveBeenCalledWith(
      '/notifications/preferences',
      updatePayload,
      expect.anything(),
    );
    // A caller that does not report the failure itself keeps the global toast.
    const [, , options] = httpMock.put.mock.calls[0] as [string, unknown, { context: HttpContext }];
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(false);
  });

  it('skips the global toast for a caller that reports the failure itself', () => {
    service.updatePreferences({ sound_enabled: false }, { quiet: true }).subscribe();

    const [, , options] = httpMock.put.mock.calls[0] as [string, unknown, { context: HttpContext }];
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('reads the preferences without the global toast, since the screen says the failure', () => {
    service.loadPreferences().subscribe();

    const [, options] = httpMock.get.mock.calls[0] as [string, { context: HttpContext }];
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('handles HTTP error during load gracefully', () => {
    httpMock.get.mockReturnValueOnce(throwError(() => new Error('Network error')));

    service.loadPreferences().subscribe({
      next: () => expect.fail('should error'),
      error: err => {
        expect(err).toBeDefined();
        expect(service.isLoading()).toBe(false);
      },
    });
  });
});
