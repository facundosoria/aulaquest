import { Injectable, effect, inject, signal } from '@angular/core';

import { onSessionReset } from '../../../core/auth/session-reset';
import type { NotificationPreferenceCategoryCode } from './models/notification-preferences.model';
import { tabForCategory, type NotificationGroupId } from './notification-filter-tabs';
import { NotificationPreferencesService } from './services/notification-preferences.service';

/**
 * Categories whose arrival sound is silenced. The choice follows
 * `NotificationPreferencesService` (`/api/notifications/preferences`) and stays
 * in memory for this visit. Logout clears it with the preferences.
 */
@Injectable({ providedIn: 'root' })
export class NotificationMuteService {
  private readonly preferences = inject(NotificationPreferencesService);
  private readonly mutedState = signal<ReadonlySet<NotificationGroupId>>(new Set());

  readonly muted = this.mutedState.asReadonly();

  constructor() {
    effect(() => {
      const categories = this.preferences.categories();
      const muted = new Set<NotificationGroupId>();
      for (const [code, enabled] of Object.entries(categories)) {
        if (enabled === false) {
          muted.add(tabForCategory(code));
        }
      }
      // NOTAS covers both grades and alerts in backend preferences.
      if (categories['NOTAS'] === false) {
        muted.add('GRADES');
        muted.add('ALERTS');
      }
      // SISTEMA covers both system and bienestar in backend preferences.
      if (categories['SISTEMA'] === false) {
        muted.add('SYSTEM');
        muted.add('BIENESTAR');
      }
      this.mutedState.set(muted);
    });
    onSessionReset(() => this.reset());
  }

  isMuted(category: string | null | undefined): boolean {
    return this.mutedState().has(tabForCategory(category));
  }

  toggle(category: string | null | undefined): void {
    const tab = tabForCategory(category);
    const code = preferenceCode(category);
    const nextEnabled = this.isMuted(category);
    this.mutedState.update(current => {
      const next = new Set(current);
      if (nextEnabled) {
        next.delete(tab);
      } else {
        next.add(tab);
      }
      // GRADES and ALERTS share the same backend preference (NOTAS).
      if (code === 'NOTAS') {
        if (nextEnabled) {
          next.delete('GRADES');
          next.delete('ALERTS');
        } else {
          next.add('GRADES');
          next.add('ALERTS');
        }
      }
      // SYSTEM and BIENESTAR share the same backend preference (SISTEMA).
      if (code === 'SISTEMA') {
        if (nextEnabled) {
          next.delete('SYSTEM');
          next.delete('BIENESTAR');
        } else {
          next.add('SYSTEM');
          next.add('BIENESTAR');
        }
      }
      return next;
    });
    this.preferences.setCategoryEnabled(code, nextEnabled);
    this.preferences.updatePreferences({ categories: { [code]: nextEnabled } }).subscribe({
      error: () => {
        this.preferences.setCategoryEnabled(code, !nextEnabled);
        this.mutedState.update(current => {
          const next = new Set(current);
          if (nextEnabled) {
            next.add(tab);
          } else {
            next.delete(tab);
          }
          if (code === 'NOTAS') {
            if (nextEnabled) {
              next.add('GRADES');
              next.add('ALERTS');
            } else {
              next.delete('GRADES');
              next.delete('ALERTS');
            }
          }
          if (code === 'SISTEMA') {
            if (nextEnabled) {
              next.add('SYSTEM');
              next.add('BIENESTAR');
            } else {
              next.delete('SYSTEM');
              next.delete('BIENESTAR');
            }
          }
          return next;
        });
      },
    });
  }

  /** Drops the in-memory mute set. Preferences reset on their own at logout. */
  reset(): void {
    this.mutedState.set(new Set());
  }
}

function preferenceCode(category: string | null | undefined): NotificationPreferenceCategoryCode {
  switch (tabForCategory(category)) {
    case 'CHALLENGES':
      return 'DESAFIOS';
    case 'GRADES':
    case 'ALERTS':
      return 'NOTAS';
    case 'MARKET':
      return 'SUBASTAS';
    case 'CHAT':
      return 'MENSAJES';
    case 'COMMUNITY':
      return 'COMUNIDAD';
    case 'BIENESTAR':
      return 'SISTEMA';
    default:
      return 'SISTEMA';
  }
}
