import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  output,
} from '@angular/core';
import { GenericCard } from '../card/card';
import { GenericDropdown, GenericMenuItem } from '../dropdown/dropdown';

/**
 * One card for every listing: colour band, title, subtitle, an optional detail
 * (one or more badges, or a single metric, never both) and a ⋮ menu. Project the detail with
 * `<span detail>` and a single main action with `<div footer>`.
 *
 * In `card` layout the card keeps a minimum height and pins the detail to the bottom, so cards
 * in a grid line up and are not stretched into wide, flat strips.
 *
 * With `href` the whole card is the link (the title is its accessible name) and the
 * ⋮ menu and footer stay outside it. Use `layout="row"` for list views.
 *
 * @example
 * ```html
 * <generic-content-card
 *   title="Programación III"
 *   subtitle="Comisión A · 1.er cuatrimestre"
 *   color="#2563eb"
 *   href="/courses/12"
 *   [actions]="menu"
 *   (actionSelect)="run($event)"
 * >
 *   <generic-progress detail [value]="40" />
 * </generic-content-card>
 * ```
 */
@Component({
  selector: 'generic-content-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericCard, GenericDropdown],
  templateUrl: './content-card.html',
  styleUrl: './content-card.css',
  host: {
    '[class.is-row]': "layout() === 'row'",
    '[class.is-muted]': 'muted()',
    '[class.has-cover]': 'hasCover()',
  },
})
export class GenericContentCard {
  /** Name of the item. */
  readonly title = input.required<string>();
  /** One line under the title, e.g. "Comisión A · 1.er cuatrimestre". */
  readonly subtitle = input('');
  /** Colour of the band (any CSS colour); without it the band uses the border colour. Never use it for status. */
  readonly color = input<string | null>(null);
  /**
   * Draws a cover tinted with `color` under a thicker band, like the cover of a notebook, so items
   * with no picture still read apart in a grid by their colour. Decorative only. Only in `card`
   * layout and with a `color`; without one there is nothing to tint and the card stays plain.
   */
  readonly cover = input(false, { transform: booleanAttribute });
  /**
   * Dims the title for an item that is not active (draft, archived). Always pair it with a status
   * badge in `[detail]`: the dimming alone must not carry the state.
   */
  readonly muted = input(false, { transform: booleanAttribute });
  /** Heading level of the title (aria-level), so it fits the page outline. */
  readonly headingLevel = input<2 | 3 | 4 | 5 | 6>(3);
  /** `card` for grids, `row` for lists. */
  readonly layout = input<'card' | 'row'>('card');
  /** Makes the whole card a link to this URL. */
  readonly href = input<string | null>(null);
  /** Entries of the ⋮ menu; the menu is hidden when empty. */
  readonly actions = input<GenericMenuItem[]>([]);
  /** Accessible name of the ⋮ button; defaults to "Acciones de <title>". */
  readonly actionsLabel = input('');
  /** Emits the picked ⋮ entry. */
  readonly actionSelect = output<GenericMenuItem>();
  /** Emits the click on the card link, so a router can `preventDefault()` and navigate.
   * It also fires on Ctrl/Cmd/Shift/middle clicks: let those through to open a new tab. */
  readonly opened = output<MouseEvent>();

  /** One condition for both the `.cover` element and the `has-cover` host class. */
  protected readonly hasCover = computed(
    () => this.cover() && !!this.color() && this.layout() === 'card',
  );
}
