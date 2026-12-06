import {
  ChangeDetectionStrategy,
  Component,
  booleanAttribute,
  ElementRef,
  computed,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { RouterLink } from '@angular/router';
import { GenericIcon } from '../icon/icon';
import { GenericIconName } from '../icon/icon-names';

/**
 * One row of a list: optional icon, title, a muted meta line and trailing content (a badge, a date
 * or an action). With `link` (in-app route) or `href` (plain URL) the row is a link, with `clickable`
 * a button, otherwise plain text.
 * Trailing content sits outside that link or button, so it can hold its own controls; the link or
 * button still covers the whole row, so passive trailing content (a badge, a date) is part of its
 * hover and click area. Passive trailing text is not part of the control's accessible name.
 *
 * Put the items in an element with `role="list"`; consecutive items are separated by a divider.
 */
@Component({
  selector: 'generic-list-item',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, NgTemplateOutlet, RouterLink],
  templateUrl: './list-item.html',
  styleUrl: './list-item.css',
  host: { '[attr.role]': 'selectable() ? "none" : "listitem"' },
})
export class GenericListItem {
  /** Main text of the row. */
  readonly title = input.required<string>();
  /** Muted second line, e.g. a size, a date or who did it. */
  readonly meta = input('');
  /** Optional leading icon. Ignored when content is projected in the `[leading]` (or `[icon]`) slot. */
  readonly icon = input<GenericIconName | null>(null);
  /**
   * How the `icon` is drawn. In the sober appearance a decorative icon (such as `scroll` or
   * `trophy`) is hidden; `line` forces the monochrome outline so the row keeps its icon.
   * `adaptive` follows the appearance, as `generic-icon` does.
   */
  readonly iconRendering = input<'adaptive' | 'line'>('adaptive');
  /** In-app route, with the same values as `routerLink`: a path or a commands array. Wins over `href`. */
  readonly link = input<string | readonly unknown[]>();
  /** Makes the row a link to this plain URL (full page navigation). */
  readonly href = input<string | null>(null);
  /** Makes the row a button that emits `itemClick`. Ignored when `link` or `href` is set. */
  readonly clickable = input(false, { transform: booleanAttribute });
  /**
   * Marks the row as the current one (e.g. the open page in a navigation list). Sets
   * `aria-current` on the link or button (see `current`) and adds an accent bar with bolder text.
   * Has no effect on a plain-text row.
   */
  readonly active = input(false, { transform: booleanAttribute });
  /**
   * Value of `aria-current` when the row is `active`. `page` (default) is for the rows of a
   * navigation list; use `true` when the row is the current item inside the page, such as the open
   * file of a file list.
   */
  readonly current = input<'page' | 'true'>('page');
  /**
   * Makes a `clickable` row a choice of a single-select group: the row gets `role="radio"` and
   * `aria-checked`, and `true` marks it with an accent bar and bolder text. Links and plain rows
   * only get the accent bar, no radio semantics. Leave it unset for a normal list row. Put the rows
   * in an element with `role="radiogroup"` instead of `role="list"`.
   */
  readonly selected = input<boolean | null, boolean | string | null | undefined>(null, {
    transform: value => (value == null ? null : booleanAttribute(value)),
  });
  /**
   * Clamps the title to this many lines with an ellipsis and exposes the full title as a tooltip on
   * the row. The clamp is visual only: the accessible name stays the full title.
   */
  readonly titleLines = input<1 | 2 | null>(null);
  /**
   * Accessible name of the row's control (the link, the button or the radio), set as `aria-label`.
   * It replaces the name computed from the title, so include the title in it. Has no effect on a
   * plain-text row, which has no control.
   */
  readonly ariaLabel = input<string | null>(null);
  /** Emits when a `clickable` row is activated. */
  readonly itemClick = output<void>();

  /** Host element; `GenericRadioList` uses it to find and focus the row's radio. */
  readonly element = inject<ElementRef<HTMLElement>>(ElementRef);
  /** Tab stop of a radio row (`0` or `-1`). Set by `GenericRadioList`; `null` keeps the default. */
  readonly tabStop = signal<number | null>(null);

  /** A radio only on a `clickable` button row: a link or a plain row has no way to choose itself. */
  readonly selectable = computed(
    () => this.selected() !== null && this.clickable() && !this.route() && !this.href(),
  );

  private readonly control = viewChild<ElementRef<HTMLElement>>('control');

  /** Moves focus to the row's control (link, button or radio). Does nothing on a plain-text row. */
  focus(options?: FocusOptions): void {
    this.control()?.nativeElement.focus(options);
  }

  protected readonly route = computed(() => {
    const link = this.link();
    return typeof link === 'string' ? link.trim() || undefined : link?.length ? link : undefined;
  });
}
