import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericButton } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { SaveStatus } from '../../data-access/review-edit';

/**
 * The bar at the foot of an editable section: where it stands (sin guardar, guardando, guardado,
 * con error) said in words and announced to screen readers, and the actions: save (Ctrl+S), undo
 * the last change and discard (Esc). The section owns the work; this only shows and asks.
 */
@Component({
  selector: 'app-review-save-bar',
  imports: [GenericButton, TPipe],
  templateUrl: './save-bar.component.html',
  styleUrl: './save-bar.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReviewSaveBarComponent {
  readonly status = input.required<SaveStatus>();
  /** Why the save is not possible yet, as an i18n key, shown next to "sin guardar". */
  readonly reason = input<string | null>(null);
  readonly canUndo = input(false);
  readonly valid = input(true);
  readonly save = output<void>();
  readonly discard = output<void>();
  readonly undo = output<void>();

  protected readonly dirty = computed(() => this.status() === 'dirty' || this.status() === 'error');
  protected readonly canSave = computed(() => this.dirty() && this.valid());
}
