import { signal } from '@angular/core';
import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { type Observable, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { NotificationSoundEngineService } from '../../../../core/services/notification-sound-engine.service';
import { ToastService } from '../../../../core/services/toast.service';
import {
  ALL_NOTIFICATION_CATEGORIES,
  type TelegramBindCodeResponse,
  type UpdatePersonalPreferencesRequest,
  type UserExternalAccountView,
} from '../../data-access/models/personal-preferences.model';
import { NotificationPreferencesService } from '../../data-access/services/notification-preferences.service';
import { PersonalPreferencesService } from '../../data-access/services/personal-preferences.service';
import {
  NotificationChannelsComponent,
  VOLUME_PREVIEW_DELAY_MS,
} from './notification-channels.component';

const LINKED: UserExternalAccountView = {
  user_id: 'user-123',
  telegram_linked: true,
  telegram_chat_id_masked: '123***789',
  discord_linked: false,
  available_categories: ALL_NOTIFICATION_CATEGORIES,
  telegram_categories: ['GRADES', 'CHALLENGES'],
  discord_categories: [],
  linked_at: '2026-10-01T10:00:00Z',
  updated_at: '2026-10-15T15:00:00Z',
};

const UNLINKED: UserExternalAccountView = {
  ...LINKED,
  telegram_linked: false,
  telegram_chat_id_masked: null,
  telegram_categories: [],
};

describe('NotificationChannelsComponent', () => {
  let fixture: ComponentFixture<NotificationChannelsComponent>;
  let component: NotificationChannelsComponent;
  let preferences = signal<UserExternalAccountView | undefined>(LINKED);
  let loadError = signal<unknown>(undefined);
  let lastUpdate: UpdatePersonalPreferencesRequest | null;
  let reloads: number;
  const service = {
    /** Like `httpResource`, `value()` throws while `error()` is set. */
    createPreferencesResource: (): Record<string, unknown> => ({
      value: (): UserExternalAccountView | undefined => {
        if (loadError()) throw new Error('Resource is in an error state');
        return preferences();
      },
      hasValue: (): boolean => !loadError() && preferences() !== undefined,
      isLoading: (): boolean => false,
      error: loadError,
      reload: (): void => {
        reloads++;
      },
    }),
    generateTelegramBindCode: (): Observable<TelegramBindCodeResponse> =>
      of({ deep_link: 'https://t.me/tpi_bot?start=code', expires_at: '2026-10-20T12:00:00Z' }),
    updatePreferences: (
      request: UpdatePersonalPreferencesRequest,
    ): Observable<UserExternalAccountView> => {
      lastUpdate = request;
      return of(LINKED);
    },
    unlinkTelegram: vi.fn((): Observable<void> => of(undefined)),
  };
  const toast = { info: vi.fn(), success: vi.fn(), error: vi.fn() };
  const volume = signal(100);
  const soundEngine = {
    volume: volume.asReadonly(),
    setVolume: vi.fn((value: number) => volume.set(value)),
    previewVolume: vi.fn(() => true),
  };
  let mockWebPreferences: {
    loadPreferences: ReturnType<typeof vi.fn>;
    updatePreferences: ReturnType<typeof vi.fn>;
    isCategoryEnabled: ReturnType<typeof vi.fn>;
    setCategoryEnabled: ReturnType<typeof vi.fn>;
    soundEnabled: ReturnType<typeof vi.fn>;
    setSoundEnabled: ReturnType<typeof vi.fn>;
    chatSoundEnabled: ReturnType<typeof vi.fn>;
    setChatSoundEnabled: ReturnType<typeof vi.fn>;
    categories: ReturnType<typeof signal<Record<string, boolean>>>;
  };

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => {
    preferences = signal<UserExternalAccountView | undefined>(LINKED);
    loadError = signal<unknown>(undefined);
    lastUpdate = null;
    reloads = 0;
    service.unlinkTelegram.mockClear();
    toast.info.mockClear();
    toast.success.mockClear();
    toast.error.mockClear();
    volume.set(100);
    soundEngine.setVolume.mockClear();
    soundEngine.previewVolume.mockClear();

    mockWebPreferences = {
      loadPreferences: vi.fn().mockReturnValue(of({})),
      updatePreferences: vi.fn().mockReturnValue(of({})),
      isCategoryEnabled: vi.fn().mockReturnValue(true),
      setCategoryEnabled: vi.fn(),
      soundEnabled: vi.fn().mockReturnValue(true),
      setSoundEnabled: vi.fn(),
      chatSoundEnabled: vi.fn().mockReturnValue(true),
      setChatSoundEnabled: vi.fn(),
      categories: signal({}),
    };

    TestBed.configureTestingModule({
      imports: [NotificationChannelsComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: PersonalPreferencesService, useValue: service },
        { provide: NotificationPreferencesService, useValue: mockWebPreferences },
        { provide: ToastService, useValue: toast },
        { provide: NotificationSoundEngineService, useValue: soundEngine },
      ],
    });

    fixture = TestBed.createComponent(NotificationChannelsComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('shows telegram channel and sound alerts with one row per category', () => {
    expect(host().querySelectorAll('.integration-card').length).toBe(2);
    expect(host().textContent).toContain('Vinculado');
    // The technical chat id is intentionally not shown in the integration card.
    expect(host().textContent).not.toContain('123***789');
    expect(host().textContent).toContain('Alertas Sonoras');
    expect(host().textContent).toContain('Sonidos habilitados');
    expect(host().querySelectorAll('.prefs-row:not(.prefs-head)').length).toBe(
      ALL_NOTIFICATION_CATEGORIES.length,
    );
    expect(component.isSelected('telegram', 'GRADES')).toBe(true);
  });

  it('shows the load error with a retry when the channels cannot be read', () => {
    loadError.set(new Error('down'));
    fixture.detectChanges();

    const callout = host().querySelector('generic-callout');
    expect(callout?.textContent).toContain('Reintentar');
    expect(host().querySelector('.integration-grid')).toBeNull();
    expect(component.isDirty()).toBe(false);
  });

  it('offers to save only after a change, and saves the categories', () => {
    expect(host().querySelector('.save-bar')).toBeNull();

    component.setCategory('telegram', 'SYSTEM', true);
    fixture.detectChanges();
    expect(host().querySelector('.save-bar')?.textContent).toContain('Tenés cambios sin guardar');

    component.onSavePreferences();

    expect(lastUpdate?.telegram_categories).toEqual(['GRADES', 'CHALLENGES', 'SYSTEM']);
    expect(reloads).toBe(1);
  });

  describe('discarding the unsaved changes from the save bar', () => {
    const dialog = (): Element | null =>
      host().querySelector('generic-confirm-modal [role="alertdialog"]');
    const press = (): void => {
      host().querySelector<HTMLElement>('.save-bar generic-button')!.click();
      fixture.detectChanges();
    };

    it('asks first and drops the changes only on confirm', () => {
      component.setCategory('telegram', 'SYSTEM', true);
      fixture.detectChanges();

      press();

      expect(dialog()).not.toBeNull();
      expect(dialog()!.textContent).toContain('Descartar cambios');
      expect(component.isDirty()).toBe(true);

      const buttons = Array.from(dialog()!.querySelectorAll<HTMLButtonElement>('button'));
      buttons[buttons.length - 1].click();
      fixture.detectChanges();

      expect(component.isDirty()).toBe(false);
      expect(dialog()).toBeNull();
    });

    it('keeps the changes when the discard is cancelled', () => {
      component.setCategory('telegram', 'SYSTEM', true);
      fixture.detectChanges();

      press();
      dialog()!.querySelector<HTMLButtonElement>('button')!.click();
      fixture.detectChanges();

      expect(component.isDirty()).toBe(true);
      expect(dialog()).toBeNull();
    });
  });

  it('discards the local changes', () => {
    component.setCategory('telegram', 'SYSTEM', true);
    component.discardChanges();
    fixture.detectChanges();

    expect(component.isDirty()).toBe(false);
    expect(host().querySelector('.save-bar')).toBeNull();
  });

  it('does not change a category of a channel that is not linked', () => {
    preferences.set(UNLINKED);
    fixture.detectChanges();

    component.setCategory('telegram', 'GRADES', true);

    expect(component.isSelected('telegram', 'GRADES')).toBe(false);
    expect(host().textContent).toContain('Vinculá un canal');
  });

  it('generates the Telegram link and shows it', () => {
    preferences.set(UNLINKED);
    fixture.detectChanges();

    component.onGenerateTelegramCode();
    fixture.detectChanges();

    expect(host().querySelector('a[href="tg://resolve?domain=tpi_bot&start=code"]')).not.toBeNull();
  });

  it('asks before unlinking and unlinks on confirm', () => {
    component.askUnlink('telegram');
    expect(component.unlinkConfirmOpen()).toBe(true);
    expect(component.unlinkModalTitle()).toBe('¿Desvincular cuenta de Telegram?');

    component.onConfirmUnlink();

    expect(service.unlinkTelegram).toHaveBeenCalledTimes(1);
    expect(reloads).toBe(1);
  });

  describe('when the sound preferences could not be read', () => {
    function renderFailing(): void {
      mockWebPreferences.loadPreferences.mockReturnValue(
        throwError(() => new Error('Network error')),
      );
      fixture = TestBed.createComponent(NotificationChannelsComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
    }

    const notice = (): Element | null => host().querySelector('.web-preferences-failed');

    it('says so, blocks the sound switch and reads them again, instead of showing defaults as saved', () => {
      renderFailing();

      expect(notice()?.textContent).toContain('No pudimos leer tus preferencias de sonido');
      const soundSwitch = Array.from(
        host().querySelectorAll('.sound-control generic-switch input'),
      );
      expect(soundSwitch.length).toBeGreaterThan(0);
      expect(soundSwitch.every(input => (input as HTMLInputElement).disabled)).toBe(true);

      mockWebPreferences.loadPreferences.mockReturnValue(of({}));
      notice()?.querySelector('button')?.click();
      fixture.detectChanges();

      expect(mockWebPreferences.loadPreferences).toHaveBeenCalledTimes(3);
      expect(notice()).toBeNull();
    });

    it('says nothing when they were read', () => {
      expect(notice()).toBeNull();
    });
  });

  describe('HU2/29 Web Preferences & Sound Alert Toggles', () => {
    it('renders the web column as always active, Mensajes on the chat button', () => {
      const alwaysActiveCells = [...host().querySelectorAll('.prefs-always')];
      expect(alwaysActiveCells.length).toBe(ALL_NOTIFICATION_CATEGORIES.length);
      ALL_NOTIFICATION_CATEGORIES.forEach((category, index) => {
        expect(alwaysActiveCells[index]?.textContent?.trim()).toBe(
          category === 'CHAT' ? 'En el botón del chat' : 'Siempre activa',
        );
      });
    });

    it('offers no bell mute switch on the Mensajes row, which never reaches the bell', () => {
      const rows = [...host().querySelectorAll('.prefs-row:not(.prefs-head)')];
      ALL_NOTIFICATION_CATEGORIES.forEach((category, index) => {
        expect(rows[index]?.querySelector('app-notification-mute') === null).toBe(
          category === 'CHAT',
        );
      });
    });

    it('calls updatePreferences on sound toggle and notifies success (CA4)', () => {
      mockWebPreferences.updatePreferences.mockReturnValue(of({}));
      component.setSoundEnabled(false);
      expect(mockWebPreferences.setSoundEnabled).toHaveBeenCalledWith(false);
      expect(mockWebPreferences.updatePreferences).toHaveBeenCalledWith(
        { sound_enabled: false },
        { quiet: true },
      );
      expect(toast.success).toHaveBeenCalled();
    });

    describe('the volume slider', () => {
      afterEach(() => {
        vi.useRealTimers();
      });

      const slider = (): HTMLInputElement | null =>
        host().querySelector('.sound-control generic-slider input');

      it('shows the volume of this device as a percentage', () => {
        volume.set(40);
        fixture.detectChanges();

        expect(slider()?.value).toBe('40');
        expect(host().querySelector('.sound-control generic-slider')?.textContent).toContain(
          '40 %',
        );
        expect(host().querySelector('.sound-volume-hint')?.textContent).toContain(
          'solo en este dispositivo',
        );
      });

      it('applies the volume at once and plays one sample after the slider rests', () => {
        vi.useFakeTimers();

        component.setVolume(60);
        component.setVolume(55);
        expect(soundEngine.setVolume).toHaveBeenLastCalledWith(55);
        expect(soundEngine.previewVolume).not.toHaveBeenCalled();

        vi.advanceTimersByTime(VOLUME_PREVIEW_DELAY_MS);
        expect(soundEngine.previewVolume).toHaveBeenCalledTimes(1);
      });

      it('leaves the account preferences alone: the volume is not sent to the server', () => {
        component.setVolume(30);
        expect(mockWebPreferences.updatePreferences).not.toHaveBeenCalled();
      });

      it('drops a pending sample when the screen closes', () => {
        vi.useFakeTimers();

        component.setVolume(70);
        fixture.destroy();
        vi.advanceTimersByTime(VOLUME_PREVIEW_DELAY_MS);

        expect(soundEngine.previewVolume).not.toHaveBeenCalled();
      });
    });

    it('reverts sound toggle and shows error toast when API fails (CA6 / BR-01)', () => {
      mockWebPreferences.soundEnabled.mockReturnValue(true);
      mockWebPreferences.updatePreferences.mockReturnValue(
        throwError(() => new Error('Network error')),
      );
      component.setSoundEnabled(false);
      expect(mockWebPreferences.setSoundEnabled).toHaveBeenCalledWith(true);
      expect(toast.error).toHaveBeenCalled();
    });
  });
});
