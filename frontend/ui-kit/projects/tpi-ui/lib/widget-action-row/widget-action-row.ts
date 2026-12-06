import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { GenericButtonStyle } from '../button/button-style';

/**
 * Three-column bento widget row: `[leading metric] [title + subtitle] [right-aligned action]`.
 *
 * Matches the Aula Quest professor and list-widget row structure (`Corr21`, `Res11`, `Riesgo21`).
 * Long titles and subtitles truncate cleanly with `title` tooltips; the action sits on the right.
 *
 * @example
 * ```html
 * <generic-widget-action-row
 *   title="TP 3 · Normalización"
 *   subtitle="Base de Datos I · K2051"
 *   actionLabel="Corregir"
 *   (actionClicked)="grade()"
 * >
 *   <generic-stat-number rowLead [value]="4" unit="entregas" size="md" unitPosition="below" />
 * </generic-widget-action-row>
 * ```
 */
@Component({
  selector: 'generic-widget-action-row',
  imports: [GenericButtonStyle],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="war-row">
      <div class="war-lead">
        <ng-content select="[rowLead]" />
      </div>

      <div class="war-main">
        <span class="war-title t-item-title" [attr.title]="title()">{{ title() }}</span>
        <div class="war-sub">
          @if (subtitle()) {
            <span class="war-subtitle t-meta" [attr.title]="subtitle()">{{ subtitle() }}</span>
          }
          <ng-content select="[rowSub]" />
        </div>
      </div>

      <div class="war-action">
        @if (actionLabel()) {
          <button
            type="button"
            genericButton
            variant="secondary"
            class="t-button"
            [attr.aria-label]="actionAriaLabel() || actionLabel() + ' ' + title()"
            (click)="actionClicked.emit()"
          >
            {{ actionLabel() }}
          </button>
        }
        <ng-content select="[rowAction]" />
      </div>
    </div>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }

    .war-row {
      display: grid;
      grid-template-columns: auto minmax(0, 1fr) auto;
      align-items: center;
      column-gap: var(--space-4, 16px);
      padding: 10px 0;
      border-top: 1px solid var(--line);
    }

    :host(:first-child) .war-row {
      border-top: 0;
    }

    .war-lead:empty {
      display: none;
    }

    .war-main {
      display: flex;
      flex-direction: column;
      gap: 2px;
      min-width: 0;
    }

    .war-title {
      color: var(--text);
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .war-sub {
      display: flex;
      align-items: center;
      gap: var(--space-2, 8px);
      min-width: 0;
      overflow: hidden;
      font-size: 13px;
      line-height: 18px;
    }

    .war-sub ::ng-deep generic-status-label {
      flex: none;
      white-space: nowrap;
      font-size: 13px;
      line-height: 18px;
    }

    .war-subtitle {
      color: var(--muted);
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .war-action {
      display: flex;
      align-items: center;
      gap: var(--space-2, 8px);
      flex: none;
    }
  `,
})
export class GenericWidgetActionRow {
  /** Primary title of the row. */
  readonly title = input.required<string>();
  /** Optional muted subtitle text. Additional inline elements can be projected via `[rowSub]`. */
  readonly subtitle = input('');
  /** Optional secondary action button text rendered on the right. */
  readonly actionLabel = input('');
  /** Optional explicit accessible name for the action button. */
  readonly actionAriaLabel = input('');

  /** Emits when the built-in right action button is clicked. */
  readonly actionClicked = output<void>();
}
