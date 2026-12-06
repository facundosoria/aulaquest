import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Directive,
  ElementRef,
  TemplateRef,
  afterNextRender,
  booleanAttribute,
  computed,
  contentChild,
  inject,
  input,
  model,
  output,
  viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { GenericIcon } from '../icon/icon';
import { GenericTooltip } from '../tooltip/tooltip';
import { unreadCountText } from '../topbar/unread-count';
import { GenericShellItem } from './app-shell.models';

/**
 * Custom icon for every rail item of `generic-app-shell`. Put it on an `ng-template` inside the
 * shell; the item is the implicit context. It replaces the kit icon in primary and secondary items,
 * collapsed and expanded. The shell hides it from assistive technology: the label names the item.
 *
 * ```html
 * <ng-template genericShellItemIcon let-item>
 *   <svg width="20" height="20"><use [attr.href]="'#nav-' + item.icon" /></svg>
 * </ng-template>
 * ```
 */
@Directive({ selector: 'ng-template[genericShellItemIcon]' })
export class GenericShellItemIcon {
  readonly template = inject<TemplateRef<{ $implicit: GenericShellItem }>>(TemplateRef);
}

/**
 * Application frame: a 64px navigation rail and a full-height content panel, with the header
 * floating over the panel's top edge (`--shell-header-height`, `56px`).
 * The rail expands into a floating 224px panel above the content (it never pushes it) and closes
 * with the fold button, Escape or a click outside. Roles are not variants: pass a different
 * `items` list per role.
 *
 * The header places `[shellHeader]` (for example a breadcrumb or page title) beside the actions,
 * and shows a messages button (when `messages` is not `null`), a notifications bell with unread
 * counters, and a default account button (hidden with `[account]="false"`). Project
 * `[shellActions]` / `[shellAccount]` to replace the default buttons, for example with a
 * `generic-account-menu`.
 */
@Component({
  selector: 'generic-app-shell',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, GenericTooltip, NgTemplateOutlet],
  templateUrl: './app-shell.html',
  styleUrl: './app-shell.css',
  host: {
    '(document:keydown.escape)': 'onEscape($event)',
    '(document:pointerdown)': 'onOutsidePointer($event)',
  },
})
export class GenericAppShell {
  /** Primary navigation destinations. */
  readonly items = input<GenericShellItem[]>([]);
  /** Destinations pinned to the bottom of the rail, such as help. */
  readonly secondaryItems = input<GenericShellItem[]>([]);
  /** ID of the destination representing the current page. */
  readonly activeId = input<string | null>(null);
  /** Whether the rail is expanded into the floating panel (two-way). */
  readonly expanded = model(false);
  /** Accessible name of the navigation landmark. */
  readonly navLabel = input('Navegación principal');
  /** Accessible name of the fold button while collapsed. */
  readonly expandLabel = input('Expandir navegación');
  /** Accessible name of the fold button while expanded. */
  readonly collapseLabel = input('Plegar navegación');
  /**
   * Unread notifications on the default bell. The bell is always shown: `null` and `0` leave the
   * counter out, counts above 99 read "99+".
   */
  readonly notifications = input<number | null>(null);
  /** Unread messages. `null` hides the messages button, `0` shows it without a counter. */
  readonly messages = input<number | null>(null);
  /** Accessible name of the default notifications button. */
  readonly notificationsLabel = input('Notificaciones');
  /** Accessible name of the default messages button. */
  readonly messagesLabel = input('Mensajes');
  /** Text appended to a button's name when it has unread items, e.g. "Mensajes, 3 sin leer". */
  readonly unreadLabel = input('sin leer');
  /** Accessible name of the default account button. */
  readonly accountLabel = input('Cuenta');
  /** Initials shown in the default account button; empty shows a user icon. */
  readonly accountInitials = input('');
  /**
   * Whether to show the default account button when `[shellAccount]` is not projected.
   * When `false` (or when `[shellAccount]` is projected), `accountLabel`, `accountInitials` and
   * `accountClick` have no effect.
   */
  readonly account = input(true, { transform: booleanAttribute });
  /** Follow native links unless the consumer handles routing through `itemSelected`. */
  readonly nativeNavigation = input(true, { transform: booleanAttribute });

  /** Emits when a destination is selected. */
  readonly itemSelected = output<GenericShellItem>();
  /** Emits when the default notifications button is pressed. */
  readonly notificationsClick = output<void>();
  /** Emits when the default messages button is pressed. */
  readonly messagesClick = output<void>();
  /** Emits when the default account button is pressed. */
  readonly accountClick = output<void>();

  /** Badge text of the notifications bell; empty when there is nothing to show. */
  protected readonly notificationsCount = computed(() => unreadCountText(this.notifications()));
  /** Badge text of the messages button; empty when there is nothing to show. */
  protected readonly messagesCount = computed(() => unreadCountText(this.messages()));
  protected readonly notificationsName = computed(() =>
    this.name(this.notificationsLabel(), this.notificationsCount()),
  );
  protected readonly messagesName = computed(() =>
    this.name(this.messagesLabel(), this.messagesCount()),
  );

  /** Projected `genericShellItemIcon` template that replaces the kit icon of every item. */
  protected readonly itemIcon = contentChild(GenericShellItemIcon);

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly rail = viewChild.required<ElementRef<HTMLElement>>('rail');
  private readonly header = viewChild.required<ElementRef<HTMLElement>>('header');
  private readonly actions = viewChild.required<ElementRef<HTMLElement>>('actions');
  private readonly foldButton = viewChild.required<ElementRef<HTMLButtonElement>>('foldButton');

  constructor() {
    const destroyRef = inject(DestroyRef);
    afterNextRender(() => {
      if (typeof ResizeObserver === 'undefined') return;
      // Measure only the actions/account cluster so projecting [shellHeader] does not inflate the
      // inset reserved by a generic-page-header in the panel.
      const observer = new ResizeObserver(() => this.publishHeaderInset());
      observer.observe(this.actions().nativeElement);
      destroyRef.onDestroy(() => observer.disconnect());
      this.publishHeaderInset();
    });
  }

  /** Announces a selected destination and folds the floating panel. */
  select(item: GenericShellItem, event?: MouseEvent): void {
    // Let the browser open Ctrl/Cmd/Shift-clicks on links in a new tab or window.
    if (item.href && event && (event.ctrlKey || event.metaKey || event.shiftKey)) return;
    if (!this.nativeNavigation()) event?.preventDefault();
    this.itemSelected.emit(item);
    this.collapse();
  }

  /** Flips between the collapsed rail and the floating panel. */
  toggle(): void {
    this.expanded.update(open => !open);
  }

  /** Folds the floating panel. */
  collapse(): void {
    if (this.expanded()) this.expanded.set(false);
  }

  protected onEscape(event: Event): void {
    if (!this.expanded()) return;
    // Escape meant for something else (e.g. a projected account menu in the header) is not ours.
    if (event.defaultPrevented || event.composedPath().includes(this.header().nativeElement))
      return;
    const rail = this.rail().nativeElement;
    const focusInside = rail.contains(document.activeElement);
    this.collapse();
    if (focusInside) this.foldButton().nativeElement.focus();
  }

  /**
   * Pointerdown (not click) so a control that opens the rail on click is not mistaken for an
   * outside interaction. The path is captured at dispatch time, so a target re-rendered away before
   * the event reaches `document` still counts as inside the rail.
   */
  protected onOutsidePointer(event: Event): void {
    if (!this.expanded()) return;
    if (!event.composedPath().includes(this.rail().nativeElement)) this.collapse();
  }

  private publishHeaderInset(): void {
    const width = this.actions().nativeElement.offsetWidth;
    this.host.nativeElement.style.setProperty('--shell-header-inset', `${width}px`);
  }

  private name(label: string, count: string): string {
    return count ? `${label}, ${count} ${this.unreadLabel()}` : label;
  }
}
