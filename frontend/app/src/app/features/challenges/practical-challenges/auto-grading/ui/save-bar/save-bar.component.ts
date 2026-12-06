import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericButton, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n/t.pipe';

export type SaveBarStatus = 'none' | 'ready' | 'blocked' | 'saving' | 'saved';

/**
 * Fixed bottom save bar for the auto-grading screen (HU-8.1/HU-8.3).
 *
 * Displays the current save state ("Sin cambios", "Guardando...", "Guardado",
 * "Cambios sin guardar - Listo para guardar", or blocker reason with a review action).
 * Also renders the floating "Volver arriba" button when scrolled past 500 px.
 */
@Component({
  selector: 'app-save-bar',
  standalone: true,
  imports: [GenericButton, GenericIcon, TPipe],
  templateUrl: './save-bar.component.html',
  styleUrl: './save-bar.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SaveBarComponent {
  readonly status = input.required<SaveBarStatus>();
  readonly dirty = input(false);
  readonly blockerKey = input<string | null>(null);
  readonly blockerText = input<string | null>(null);
  readonly showToTop = input(false);
  /** False when the host saves elsewhere: only the floating to-top button is rendered. */
  readonly barVisible = input(true);

  readonly save = output<void>();
  readonly blockedSave = output<void>();
  readonly review = output<void>();
  readonly toTop = output<void>();

  readonly isSaving = computed(() => this.status() === 'saving');
  readonly isSaved = computed(() => this.status() === 'saved');
  readonly isBlocked = computed(() => this.status() === 'blocked');
  readonly hasReviewLink = computed(
    () =>
      this.isBlocked() && (this.blockerKey() === 'errors' || this.blockerKey() === 'cardErrors'),
  );

  readonly ariaDisabled = computed(() => !this.dirty() || this.isBlocked() || this.isSaving());

  onSaveClick(): void {
    if (this.isSaving()) {
      return;
    }
    if (this.isBlocked()) {
      this.blockedSave.emit();
      return;
    }
    if (!this.dirty()) {
      return;
    }
    this.save.emit();
  }
}
