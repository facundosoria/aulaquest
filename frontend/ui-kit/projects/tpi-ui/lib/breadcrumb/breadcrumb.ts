import { ConnectedPosition, Overlay, OverlayModule, ScrollStrategy } from '@angular/cdk/overlay';
import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DOCUMENT,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { Params, Router, RouterLink, UrlTree } from '@angular/router';
import { uniqueId } from '../a11y/ids';
import { GenericIcon } from '../icon/icon';
import { GenericBreadcrumbItem, GenericBreadcrumbMenuItem } from './breadcrumb.models';

/** A trail item with its router targets resolved ahead of rendering. */
interface ResolvedCrumb {
  item: GenericBreadcrumbItem;
  target: string | UrlTree | undefined;
  query: Params | undefined;
  menu: {
    entry: GenericBreadcrumbMenuItem;
    target: string | UrlTree | undefined;
    query: Params | undefined;
  }[];
}

/**
 * Trail of ancestor pages. The last item is rendered as the current page and is not clickable.
 * An item with `menu` also gets a chevron button that opens a menu of sibling destinations; the
 * crumb itself stays a link. Menu keyboard: opening moves focus to the first entry; arrows, Home
 * and End move between entries; Escape and Tab close and return focus to the chevron.
 *
 * @example
 * ```html
 * <generic-breadcrumb [items]="trail" showHome (itemClick)="go($event)" />
 * ```
 */
@Component({
  selector: 'generic-breadcrumb',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, OverlayModule, RouterLink],
  templateUrl: './breadcrumb.html',
  styleUrl: './breadcrumb.css',
})
export class GenericBreadcrumb {
  private readonly document = inject(DOCUMENT);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly uid = uniqueId('generic-breadcrumb');
  private readonly overlay = inject(Overlay);
  private readonly scrollStrategies = new WeakMap<GenericBreadcrumbItem, ScrollStrategy>();
  private readonly router = inject(Router);

  /**
   * Scroll strategy of the menu of `item`: closes the menu when its chevron scrolls out of view.
   * Each menu overlay needs its own instance, because a strategy can be attached to a single
   * overlay and the trail can hold several menus. The overlay reads it once, when it first opens.
   */
  scrollStrategyFor(item: GenericBreadcrumbItem): ScrollStrategy {
    let strategy = this.scrollStrategies.get(item);
    if (!strategy) {
      strategy = this.overlay.scrollStrategies.reposition({ autoClose: true });
      this.scrollStrategies.set(item, strategy);
    }
    return strategy;
  }

  /**
   * The menu opens below the chevron, flips above when there is no room, and lines up with the
   * chevron's other edge near the end of the viewport (a narrow screen would cut it otherwise).
   */
  readonly positions: ConnectedPosition[] = [
    { originX: 'start', originY: 'bottom', overlayX: 'start', overlayY: 'top', offsetY: 6 },
    { originX: 'start', originY: 'top', overlayX: 'start', overlayY: 'bottom', offsetY: -6 },
    { originX: 'end', originY: 'bottom', overlayX: 'end', overlayY: 'top', offsetY: 6 },
    { originX: 'end', originY: 'top', overlayX: 'end', overlayY: 'bottom', offsetY: -6 },
  ];

  /** Index of the item whose menu is open, if any. Indexes keep ids valid for any `item.id`. */
  readonly openMenuIndex = signal<number | null>(null);
  /** `id` of the item whose menu is open, to follow it when the trail is replaced. */
  private openItemId: string | null = null;
  /** Which item with that `id` is open (0 for the first), since ids may repeat in a trail. */
  private openOccurrence = 0;

  /** Trail from the outermost ancestor to the current page. */
  readonly items = input<GenericBreadcrumbItem[]>([]);
  /** Prepends a home shortcut before the first item. */
  readonly showHome = input(false);
  /** In-app destination rendered with `routerLink` for the home shortcut. */
  readonly homeLink = input<string | UrlTree>();
  /** Query parameters added to `homeLink`. */
  readonly homeQueryParams = input<Params>();
  /** Accessible label of the breadcrumb landmark. */
  readonly navLabel = input('Miga de pan');
  /** Visible text of the home shortcut. */
  readonly homeLabel = input('Inicio');
  /**
   * Prefix of the accessible name of a menu whose item has no `menuLabel`: the name becomes
   * "<prefix> <item label>", so the chevron never repeats the crumb's own name.
   */
  readonly menuLabelPrefix = input('Destinos de');

  /** Emits the clicked item. Never emits for the last one. */
  readonly itemClick = output<GenericBreadcrumbItem>();
  /** Emits when the home shortcut is clicked. */
  readonly homeClick = output<void>();
  /** Emits the picked entry of an item's menu, with the item it belongs to. */
  readonly menuItemClick = output<{
    item: GenericBreadcrumbItem;
    entry: GenericBreadcrumbMenuItem;
  }>();

  /** Trail with each link target resolved once per `items` change, not on every change detection. */
  protected readonly crumbs = computed<ResolvedCrumb[]>(() =>
    this.items().map(item => ({
      item,
      target: item.link === undefined ? undefined : this.target(item.link, item.queryParams),
      query: item.link === undefined ? undefined : this.queryOf(item.link, item.queryParams),
      menu: (item.menu ?? []).map(entry => ({
        entry,
        target: entry.link === undefined ? undefined : this.target(entry.link, entry.queryParams),
        query: entry.link === undefined ? undefined : this.queryOf(entry.link, entry.queryParams),
      })),
    })),
  );

  /** Home shortcut target, resolved once per input change. */
  protected readonly homeTarget = computed(() => {
    const link = this.homeLink();
    return link === undefined ? undefined : this.target(link, this.homeQueryParams());
  });
  /** Home shortcut query params, `undefined` for a `UrlTree` target. */
  protected readonly homeQuery = computed(() => {
    const link = this.homeLink();
    return link === undefined ? undefined : this.queryOf(link, this.homeQueryParams());
  });

  /** Whether the item at `index` is the current page. */
  isLast(index: number): boolean {
    return index === this.items().length - 1;
  }

  /** Emits `itemClick` unless the item is the current page. */
  select(item: GenericBreadcrumbItem, index: number): void {
    if (this.isLast(index)) return;
    this.itemClick.emit(item);
  }

  constructor() {
    // A new array is not a new trail (a getter or a `.map()` makes one on every refresh): the menu
    // follows its item by `id`, and closes only when that item is gone.
    effect(() => {
      const items = this.items();
      untracked(() => {
        const open = this.openMenuIndex();
        if (open === null) return;
        const moved = this.indexOfOccurrence(items, this.openItemId, this.openOccurrence);
        if (moved === open) return;
        if (moved >= 0) this.openMenuIndex.set(moved);
        else this.closeMenu(open, false);
      });
    });
  }

  /** Accessible name of the chevron and the panel of `item`: its `menuLabel` or the fallback. */
  menuName(item: GenericBreadcrumbItem): string {
    return item.menuLabel || `${this.menuLabelPrefix()} ${item.label}`;
  }

  /** Id of the menu panel of the item at `index`, referenced by its chevron's `aria-controls`. */
  menuId(index: number): string {
    return `${this.uid}-menu-${index}`;
  }

  /** Opens or closes the menu of `item`; opening focuses its first entry. */
  toggleMenu(index: number): void {
    if (this.openMenuIndex() === index) {
      this.closeMenu(index, true);
      return;
    }
    this.openMenu(index);
    this.focusEntry(index, 0);
  }

  /** Emits `menuItemClick` and closes the menu, returning focus to the chevron. */
  pick(index: number, entry: GenericBreadcrumbMenuItem): void {
    this.menuItemClick.emit({ item: this.items()[index], entry });
    this.closeMenu(index, true);
  }

  /** `routerLink` rejects query params next to a UrlTree, so those are merged into the tree. */
  protected target(link: string | UrlTree, queryParams?: Params): string | UrlTree {
    if (typeof link === 'string' || !queryParams) return link;
    const tree = this.router.parseUrl(this.router.serializeUrl(link));
    tree.queryParams = { ...tree.queryParams, ...queryParams };
    return tree;
  }

  protected queryOf(link: string | UrlTree, queryParams?: Params): Params | undefined {
    return typeof link === 'string' ? queryParams : undefined;
  }

  /** Arrow, Home/End, Escape and Tab handling for the chevron and its open menu. */
  onMenuKeydown(event: KeyboardEvent, index: number): void {
    const open = this.openMenuIndex() === index;
    if (!open) {
      if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
        event.preventDefault();
        this.openMenu(index);
        this.focusEntry(index, event.key === 'ArrowDown' ? 0 : -1);
      }
      return;
    }
    const entries = this.entries(index);
    const current = entries.indexOf(this.document.activeElement as HTMLElement);
    switch (event.key) {
      case 'ArrowDown':
        event.preventDefault();
        entries[(current + 1) % entries.length]?.focus();
        break;
      case 'ArrowUp':
        event.preventDefault();
        entries[(current - 1 + entries.length) % entries.length]?.focus();
        break;
      case 'Home':
        event.preventDefault();
        entries[0]?.focus();
        break;
      case 'End':
        event.preventDefault();
        entries.at(-1)?.focus();
        break;
      case 'Escape':
        // Keep a surrounding drawer or modal open: they close on document Escape.
        event.preventDefault();
        event.stopPropagation();
        this.closeMenu(index, true);
        break;
      case 'Tab':
        // Focus the chevron without cancelling Tab: the browser then moves on from it.
        this.closeMenu(index, true);
        break;
    }
  }

  /** Overlay detached by the scroll strategy (a normal close already cleared the state). */
  onMenuDetach(index: number): void {
    if (this.openMenuIndex() !== index) return;
    // The CDK removes the pane before emitting, so focus is already on <body> if the menu had it.
    this.closeMenu(index, this.document.activeElement === this.document.body);
  }

  /**
   * Closes the menu after a click outside it. The CDK also reports clicks on the chevron, in the
   * capture phase: those are left to `toggleMenu`, which would otherwise see the menu already
   * closed and reopen it.
   */
  onMenuOutsideClick(index: number, event: MouseEvent): void {
    if (this.trigger(index)?.contains(event.target as Node)) return;
    if (this.openMenuIndex() === index) {
      this.openMenuIndex.set(null);
      this.openItemId = null;
    }
  }

  /** Index of the `occurrence`-th item with `id`, or -1 when there are not that many. */
  private indexOfOccurrence(items: GenericBreadcrumbItem[], id: string | null, occurrence: number) {
    let seen = 0;
    for (let i = 0; i < items.length; i++) {
      if (items[i].id === id && seen++ === occurrence) return i;
    }
    return -1;
  }

  private openMenu(index: number): void {
    const items = this.items();
    this.openItemId = items[index]?.id ?? null;
    this.openOccurrence = items.slice(0, index).filter(item => item.id === this.openItemId).length;
    this.openMenuIndex.set(index);
  }

  private closeMenu(index: number, returnFocus: boolean): void {
    if (this.openMenuIndex() === index) {
      this.openMenuIndex.set(null);
      this.openItemId = null;
    }
    if (!returnFocus) return;
    this.trigger(index)?.focus();
  }

  private trigger(index: number): HTMLButtonElement | null {
    return this.host.nativeElement.querySelector<HTMLButtonElement>(
      `[data-menu-trigger="${index}"]`,
    );
  }

  private entries(index: number): HTMLElement[] {
    const menu = this.document.getElementById(this.menuId(index));
    return menu ? Array.from(menu.querySelectorAll<HTMLElement>('[role="menuitem"]')) : [];
  }

  /** Focuses the entry at `entry` (negative counts from the end) once the menu renders. */
  private focusEntry(index: number, entry: number): void {
    afterNextRender(() => this.entries(index).at(entry)?.focus(), { injector: this.injector });
  }

  /** Emits `homeClick`. */
  selectHome(): void {
    this.homeClick.emit();
  }
}
