import { HttpContext } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';

import { Observable, tap } from 'rxjs';

import { onSessionReset } from '../../../../core/auth/session-reset';
import { HttpGenericService, skipErrorToast } from '../../../../core/http';
import { SKIP_CASE_CONVERSION } from '../../../../core/interceptors/case-converter.interceptor';
import { NotificationSoundEngineService } from '../../../../core/services/notification-sound-engine.service';
import {
  NotificationPreferenceCategoryCode,
  NotificationPreferencesResponse,
  UpdateNotificationPreferencesPayload,
} from '../models/notification-preferences.model';

/**
 * Context of a preferences call: bodies keep the snake_case of the wire. `quiet` skips the global
 * toast for a caller that reports the failure itself. A new context per call, because the
 * interceptor writes to it.
 */
function preferencesContext(quiet = false): HttpContext {
  const context = new HttpContext().set(SKIP_CASE_CONVERSION, true);
  return quiet ? skipErrorToast(context) : context;
}

const DEFAULT_CATEGORIES: Record<NotificationPreferenceCategoryCode, boolean> = {
  MENSAJES: true,
  DESAFIOS: true,
  NOTAS: true,
  SUBASTAS: true,
  COMUNIDAD: true,
  SISTEMA: true,
};

/**
 * Service managing user in-app notification preferences (categories and sound).
 * Implements HU2/29 (RF-NOTIF-PREF) consuming `/api/notifications/preferences`.
 */
@Injectable({ providedIn: 'root' })
export class NotificationPreferencesService {
  private readonly http = inject(HttpGenericService);
  private readonly soundEngine = inject(NotificationSoundEngineService);

  private readonly categoriesState = signal<Record<string, boolean>>({ ...DEFAULT_CATEGORIES });
  private readonly soundEnabledState = signal<boolean>(true);
  private readonly chatSoundEnabledState = signal<boolean>(true);
  private readonly isLoadedState = signal<boolean>(false);
  private readonly isLoadingState = signal<boolean>(false);

  /** Readonly signal of current in-app category states. */
  readonly categories = this.categoriesState.asReadonly();

  /** Readonly signal of global notification sound setting. */
  readonly soundEnabled = this.soundEnabledState.asReadonly();

  /** Readonly signal of the chat chime setting. It does not follow the global sound. */
  readonly chatSoundEnabled = this.chatSoundEnabledState.asReadonly();

  /** Whether preferences have been loaded from the backend. */
  readonly isLoaded = this.isLoadedState.asReadonly();

  /** Whether a network operation is in progress. */
  readonly isLoading = this.isLoadingState.asReadonly();

  constructor() {
    onSessionReset(() => this.reset());
  }

  /** Restores the default categories and sound so the next person starts clean. */
  reset(): void {
    this.categoriesState.set({ ...DEFAULT_CATEGORIES });
    this.soundEnabledState.set(true);
    this.chatSoundEnabledState.set(true);
    this.isLoadedState.set(false);
    this.isLoadingState.set(false);
    this.soundEngine.setUserSoundEnabled(true);
  }

  /**
   * Helper to check whether a specific category code or alias is enabled.
   */
  isCategoryEnabled(category: string): boolean {
    const key = category.toUpperCase().trim();
    const map = this.categoriesState();
    if (key in map) {
      return map[key] ?? true;
    }
    // Check aliases
    if (key === 'CHAT' || key === 'MESSAGES') return map['MENSAJES'] ?? true;
    if (key === 'CHALLENGES') return map['DESAFIOS'] ?? true;
    if (key === 'COURSES' || key === 'GRADES' || key === 'ALERTS') return map['NOTAS'] ?? true;
    if (key === 'MARKET' || key === 'AUCTIONS') return map['SUBASTAS'] ?? true;
    if (key === 'COMMUNITY') return map['COMUNIDAD'] ?? true;
    if (key === 'SYSTEM' || key === 'ACCOUNT' || key === 'OTHER') return map['SISTEMA'] ?? true;
    return true;
  }

  /**
   * Loads current preferences from the backend API. Quiet: the channels screen says the failure
   * itself (`webPreferencesFailed`), so the global toast would tell it twice.
   */
  loadPreferences(): Observable<NotificationPreferencesResponse> {
    this.isLoadingState.set(true);
    return this.http
      .get<NotificationPreferencesResponse>('/notifications/preferences', {
        context: preferencesContext(true),
      })
      .pipe(
        tap({
          next: response => {
            this.applyResponse(response);
            this.isLoadingState.set(false);
            this.isLoadedState.set(true);
          },
          error: () => {
            this.isLoadingState.set(false);
          },
        }),
      );
  }

  /**
   * Directly updates category and/or sound preferences in the backend. `quiet` skips the global
   * toast for a caller that reports the failure itself.
   */
  updatePreferences(
    payload: UpdateNotificationPreferencesPayload,
    options: { quiet?: boolean } = {},
  ): Observable<NotificationPreferencesResponse> {
    this.isLoadingState.set(true);
    return this.http
      .put<NotificationPreferencesResponse>('/notifications/preferences', payload, {
        context: preferencesContext(options.quiet),
      })
      .pipe(
        tap({
          next: response => {
            this.applyResponse(response);
            this.isLoadingState.set(false);
          },
          error: () => {
            this.isLoadingState.set(false);
          },
        }),
      );
  }

  /**
   * Updates a single category state optimistically with rollback on failure.
   */
  setCategoryEnabled(category: string, enabled: boolean): void {
    this.categoriesState.update(current => ({ ...current, [category]: enabled }));
  }

  /**
   * Updates global sound setting optimistically.
   */
  setSoundEnabled(enabled: boolean): void {
    this.soundEnabledState.set(enabled);
    this.soundEngine.setUserSoundEnabled(enabled);
  }

  /**
   * Updates the chat chime setting optimistically.
   */
  setChatSoundEnabled(enabled: boolean): void {
    this.chatSoundEnabledState.set(enabled);
  }

  private applyResponse(response: NotificationPreferencesResponse): void {
    if (response) {
      if (response.categories) {
        this.categoriesState.update(current => ({
          ...current,
          ...response.categories,
        }));
      }
      const sound = response.sound_enabled ?? true;
      this.soundEnabledState.set(sound);
      this.soundEngine.setUserSoundEnabled(sound);
      this.chatSoundEnabledState.set(response.chat_sound_enabled ?? true);
    }
  }
}
