import { Injectable, Signal, signal } from '@angular/core';
import { Observable, of } from 'rxjs';
import { ViewMode } from '@2026-p4-fe/ui';

import {
  persistDefaultViewMode,
  readDefaultViewMode,
} from '../../../../../core/utils/persisted-view-mode.util';

/**
 * Service managing default view mode preferences for lists and cards across the platform.
 *
 * In /admin/settings, the admin chooses whether screens with view toggles default to cards
 * or table view. This service provides reactive state and handles saving the default.
 */
@Injectable({ providedIn: 'root' })
export class ViewModeSettingsService {
  private readonly defaultMode = signal<ViewMode>(readDefaultViewMode());

  /** Current default view mode across the frontend. */
  readonly currentDefaultMode: Signal<ViewMode> = this.defaultMode.asReadonly();

  /**
   * Updates the default view mode preference and notifies the rest of the application.
   *
   * @param mode new default view mode ('cards' | 'list')
   * @returns observable of the saved mode for form pipeline integration
   */
  update(mode: ViewMode): Observable<ViewMode> {
    persistDefaultViewMode(mode);
    this.defaultMode.set(mode);
    return of(mode);
  }
}
