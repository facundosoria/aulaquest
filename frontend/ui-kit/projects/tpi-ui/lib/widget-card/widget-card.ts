import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  output,
} from '@angular/core';
import { uniqueId } from '../a11y/ids';
import { bentoSpanOf, GenericWidgetLayout } from '../widget/widget.models';

/**
 * Base bento widget container for Aula Quest.
 *
 * Renders the header (title, optional muted counter, optional "Ver…" link shown only from 2
 * columns wide, and 32px ⋮ menu button), handles the height-preserving loading skeleton, and
 * projects either `[widgetEmpty]` (when `empty` is true) or the default body content. Never
 * scrolls internally.
 *
 * @example
 * ```html
 * <generic-widget-card
 *   title="Desafíos pendientes"
 *   [count]="3"
 *   size="2x1"
 *   actionLabel="Ver desafíos"
 *   (actionClicked)="openAll()"
 *   (menuClicked)="openMenu()"
 * >
 *   …body…
 * </generic-widget-card>
 * ```
 */
@Component({
  selector: 'generic-widget-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './widget-card.html',
  styleUrl: './widget-card.css',
  host: {
    '[attr.data-size]': 'size()',
    '[attr.data-rows]': 'span().rows',
    '[attr.data-cols]': 'span().cols',
  },
})
export class GenericWidgetCard {
  /** Visible widget title. */
  readonly title = input.required<string>();
  /** Optional counter appended to the title in muted style (e.g. `3` or `'10 entregas'`). */
  readonly count = input<string | number | null>(null);
  /** Bento footprint (`1x1`, `2x1`, `1x2`, `2x2`, `4x1`). Defaults to `'2x1'`. */
  readonly size = input<GenericWidgetLayout>('2x1');
  /** Optional header link text ("Ver…"). Only displayed when `cols >= 2`. */
  readonly actionLabel = input('');
  /** Optional href for the header link. When omitted, renders a button. */
  readonly actionHref = input<string | null>(null);
  /** Shows the 32×32px ⋮ menu button in the header. */
  readonly showMenu = input(true, { transform: booleanAttribute });
  /** Accessible name of the ⋮ menu button. Defaults to `"Opciones de <title>"`. */
  readonly menuLabel = input('');
  /** Replaces the body with a height-preserving skeleton while data loads. */
  readonly loading = input(false, { transform: booleanAttribute });
  /** Accessible label announced during loading. */
  readonly loadingLabel = input('Cargando');
  /** Displays the `[widgetEmpty]` slot instead of the default body content. */
  readonly empty = input(false, { transform: booleanAttribute });
  /** Heading level for the title. Defaults to `2`. */
  readonly headingLevel = input<2 | 3 | 4>(2);

  /** Emits when the user clicks the "Ver…" header link or button. */
  readonly actionClicked = output<void>();
  /** Emits when the user clicks the ⋮ menu button. */
  readonly menuClicked = output<void>();

  protected readonly headingId = uniqueId('widget-card-title');
  protected readonly span = computed(() => bentoSpanOf(this.size()));
  protected readonly showHeaderAction = computed(
    () => this.actionLabel().trim().length > 0 && this.span().cols >= 2,
  );
  protected readonly resolvedMenuLabel = computed(
    () => this.menuLabel().trim() || `Opciones de ${this.title()}`,
  );
  protected readonly hasCount = computed(() => {
    const value = this.count();
    return value !== null && value !== undefined && `${value}`.trim().length > 0;
  });

  protected onActionLinkClick(event: MouseEvent): void {
    if (!this.actionHref()) {
      event.preventDefault();
    }
    this.actionClicked.emit();
  }
}
