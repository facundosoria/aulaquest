import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';

import { GenericButton, GenericCheckbox, GenericModal } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../core/i18n';
import { PARTICIPANT_CSV_COLUMNS, ParticipantCsvColumn } from '../../data-access/participants-csv';

/**
 * Dialog where the professor picks the columns of the participants CSV before downloading it.
 * Every column starts checked; the file needs at least one.
 */
@Component({
  selector: 'app-participants-export-modal',
  standalone: true,
  imports: [OverlayFocusDirective, GenericButton, GenericCheckbox, GenericModal, TPipe],
  template: `
    <generic-modal
      [closeLabel]="'common.actions.close' | t"
      [open]="true"
      [title]="'courses.participants.exportModal.title' | t"
      [subtitle]="'courses.participants.exportModal.subtitle' | t: { count: count() }"
      size="sm"
      (closed)="cancelled.emit()"
    >
      <form class="export-form" novalidate (submit)="submit($event)">
        <fieldset class="columns" aria-describedby="export-columns-hint">
          <legend>{{ 'courses.participants.exportModal.columns' | t }}</legend>
          <div class="bulk-actions">
            <generic-button type="button" variant="ghost" size="sm" (click)="selectAll()">
              {{ 'courses.participants.exportModal.selectAll' | t }}
            </generic-button>
            <generic-button type="button" variant="ghost" size="sm" (click)="selectNone()">
              {{ 'courses.participants.exportModal.selectNone' | t }}
            </generic-button>
          </div>
          @for (column of columns; track column) {
            <generic-checkbox
              [label]="'courses.participants.exportModal.column.' + column | t"
              [checked]="isSelected(column)"
              (checkedChange)="toggle(column, $event)"
            />
          }
          <p id="export-columns-hint" class="hint" [class.hint-error]="!canExport()">
            {{
              (canExport()
                ? 'courses.participants.exportModal.hint'
                : 'courses.participants.exportModal.noneSelected'
              ) | t
            }}
          </p>
        </fieldset>

        <div class="modal-actions">
          <generic-button type="button" variant="ghost" (click)="cancelled.emit()">
            {{ 'courses.common.cancel' | t }}
          </generic-button>
          <generic-button type="submit" variant="primary" [disabled]="!canExport()">
            {{ 'courses.participants.exportModal.submit' | t }}
          </generic-button>
        </div>
      </form>
    </generic-modal>
  `,
  styles: `
    .export-form {
      display: grid;
      gap: var(--space-4);
    }

    .columns {
      display: grid;
      gap: var(--space-2);
      margin: 0;
      padding: 0;
      border: 0;
      min-width: 0;
    }

    legend {
      margin-bottom: var(--space-1);
      padding: 0;
      font-weight: 700;
      color: var(--tpi-text);
    }

    .bulk-actions {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2);
    }

    .hint {
      margin: 0;
      font-size: var(--fs-small);
      color: var(--tpi-text-secondary);
    }

    .hint-error {
      color: var(--tpi-danger);
    }

    .modal-actions {
      display: flex;
      justify-content: flex-end;
      gap: var(--space-3);
    }

    @media (max-width: 32rem) {
      .modal-actions {
        flex-direction: column-reverse;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ParticipantsExportModalComponent {
  /** How many participants the file will hold: the ones of the current filters. */
  readonly count = input.required<number>();
  /** The professor confirmed: the chosen columns, in the order of the file. */
  readonly exported = output<ParticipantCsvColumn[]>();
  readonly cancelled = output<void>();

  protected readonly columns = PARTICIPANT_CSV_COLUMNS;

  private readonly selected = signal<ReadonlySet<ParticipantCsvColumn>>(
    new Set(PARTICIPANT_CSV_COLUMNS),
  );

  protected readonly canExport = computed(() => this.selected().size > 0);

  protected isSelected(column: ParticipantCsvColumn): boolean {
    return this.selected().has(column);
  }

  protected toggle(column: ParticipantCsvColumn, checked: boolean): void {
    const next = new Set(this.selected());
    if (checked) {
      next.add(column);
    } else {
      next.delete(column);
    }
    this.selected.set(next);
  }

  protected selectAll(): void {
    this.selected.set(new Set(PARTICIPANT_CSV_COLUMNS));
  }

  protected selectNone(): void {
    this.selected.set(new Set());
  }

  protected submit(event: Event): void {
    event.preventDefault();
    if (!this.canExport()) {
      return;
    }
    this.exported.emit(PARTICIPANT_CSV_COLUMNS.filter(column => this.selected().has(column)));
  }
}
