import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  inject,
  input,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { GenericSpinner } from '@2026-p4-fe/ui';
import { TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { CourseAccountingService } from '../../../accounting/data-access/course-accounting.service';
import { AccountingApiService } from '../../../accounting/data-access/accounting-http/accounting-api.service';
import { BackendEquipSelectionItem } from '../../../accounting/data-access/accounting-http/backend-accounting.dto';
import {
  equipmentRejectionKey,
  equipmentSaveErrorKey,
} from '../../../accounting/data-access/accounting-error';
import { EconomyInventoryComponent } from '../../../accounting/ui/economy-inventory/economy-inventory.component';

/** Uses the same accounting resource and suitcase as the course equipment page. */
@Component({
  selector: 'app-menu-equipment',
  imports: [ErrorStateComponent, TPipe, GenericSpinner, EconomyInventoryComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (!courseId()) {
      <p>{{ 'worldMenu.noCourse' | t }}</p>
    } @else if (accounting.isLoading() && !accounting.value()) {
      <!-- Only the first load: a reload keeps the inventory, with its filters and picked item. -->
      <generic-spinner [label]="'worldMenu.loading' | t" />
    } @else if (accounting.error()) {
      <app-error-state
        [title]="'worldMenu.equipment' | t"
        [description]="'worldMenu.loadError' | t"
        [retryLabel]="'worldMenu.retry' | t"
        (retry)="accounting.reload()"
      />
    } @else if (accounting.noCourse()) {
      <p>{{ 'worldMenu.notEnrolled' | t }}</p>
    } @else if (accounting.value(); as course) {
      <app-economy-inventory
        [course]="course"
        [menuLayout]="true"
        [saving]="saving()"
        [saveError]="saveError()"
        (selectionChange)="save($event)"
      />
    }
  `,
})
export class MenuEquipmentComponent {
  readonly courseId = input('');
  protected readonly accounting = inject(CourseAccountingService).courseAccounting(
    () => this.courseId() || undefined,
  );
  private readonly api = inject(AccountingApiService);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly saving = signal(false);
  protected readonly saveError = signal<string | null>(null);

  /**
   * Saves the whole selection, each instance with its row. Applies only the server's accepted
   * equipment and ignores replies for a previous course.
   */
  protected save(items: BackendEquipSelectionItem[]): void {
    const course = this.courseId();
    if (!course || this.saving()) return;
    this.saving.set(true);
    this.saveError.set(null);
    this.api
      .replaceMyEquipment(course, items)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: result => {
          this.saving.set(false);
          if (this.courseId() !== course) return;
          this.saveError.set(
            result.rejected.length ? equipmentRejectionKey(result.rejected) : null,
          );
          this.accounting.applyEquipped(result.items);
          // A rejected unit means this screen was behind: a challenge may have spent it.
          if (result.rejected.length) this.accounting.reloadItems();
        },
        error: (error: unknown) => {
          this.saving.set(false);
          if (this.courseId() !== course) return;
          this.saveError.set(equipmentSaveErrorKey(error));
          this.accounting.reloadItems();
        },
      });
  }
}
