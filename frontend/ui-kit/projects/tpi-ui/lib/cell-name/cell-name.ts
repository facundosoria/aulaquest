import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/**
 * Two-line table cell: a bold name with a muted secondary line (e.g. a student and their email).
 * Use it inside a `genericTableCell` template.
 *
 * @example
 * ```html
 * <ng-template genericTableCell="name" let-row>
 *   <generic-cell-name [name]="row['name']" [sub]="row['email']" />
 * </ng-template>
 * ```
 */
@Component({
  selector: 'generic-cell-name',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<div class="name">{{ name() }}</div>
    @if (sub()) {
      <div class="sub">{{ sub() }}</div>
    }`,
  styles: `
    :host {
      display: block;
    }
    .name {
      font-weight: 600;
      color: var(--text-primary);
    }
    .sub {
      font-size: var(--fs-micro);
      color: var(--text-muted);
    }
  `,
})
export class GenericCellName {
  /** Primary text, shown bold. */
  readonly name = input.required<string>();
  /** Secondary text under the name; the line is omitted when empty. */
  readonly sub = input('');
}
