import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButton } from '@2026-p4-fe/ui';

/**
 * Bar pinned to the bottom of the permission screens: how many changes are waiting, with the
 * actions to drop or save them. Extra actions can be projected before the two buttons.
 */
@Component({
  selector: 'app-save-bar',
  standalone: true,
  imports: [GenericButton],
  template: `
    <div class="savebar" role="region" [attr.aria-label]="label()">
      <span aria-live="polite">{{ label() }}</span>
      <span class="actions">
        <ng-content />
        <generic-button variant="ghost" [disabled]="busy()" (click)="discarded.emit()">
          {{ discardLabel() }}
        </generic-button>
        <generic-button
          variant="primary"
          [disabled]="busy() || saveDisabled()"
          (click)="saved.emit()"
        >
          {{ saveLabel() }}
        </generic-button>
      </span>
    </div>
  `,
  styles: `
    :host {
      position: sticky;
      bottom: 0;
      display: block;
    }

    .savebar {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-3);
      padding: var(--space-3) var(--space-4);
      border: 1px solid var(--tpi-border);
      border-radius: var(--radius-card);
      background: var(--tpi-surface);
    }

    .actions {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SaveBarComponent {
  readonly label = input.required<string>();
  readonly discardLabel = input.required<string>();
  readonly saveLabel = input.required<string>();
  readonly busy = input(false);
  readonly saveDisabled = input(false);

  readonly discarded = output<void>();
  readonly saved = output<void>();
}
