import { ConnectedPosition, Overlay, OverlayModule } from '@angular/cdk/overlay';
import {
  afterNextRender,
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  DOCUMENT,
  ElementRef,
  effect,
  inject,
  Injector,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { uniqueId } from '../a11y/ids';
import { GenericIcon } from '../icon/icon';
import { GenericIconName } from '../icon/icon-names';

/** Visual variant of the dropdown trigger button. */
export type DropdownVariant = 'primary' | 'secondary' | 'ghost' | 'quiet';

/** Size of the dropdown trigger button. */
export type DropdownSize = 'sm' | 'md';

/** One entry of a dropdown menu. */
export interface GenericMenuItem {
  id: string;
  label: string;
  disabled?: boolean;
  danger?: boolean;
  /**
   * Entries of a second-level menu. An entry with `children` shows a › and opens them beside it
   * instead of emitting `itemSelect`.
   */
  children?: GenericMenuItem[];
  /**
   * Marks the entry as a choice among its siblings (`menuitemradio`): `true` shows a tick,
   * `false` leaves room for it. Leave it out for a plain action.
   */
  checked?: boolean;
}

/**
 * Menu button with a list of actions. Closes after a pick and on any click outside.
 * Keyboard: opening moves focus to the first entry; arrows, Home and End move between
 * entries; Escape and Tab close and return focus to the trigger.
 *
 * @example
 * ```html
 * <generic-dropdown label="Acciones" [items]="menu" (itemSelect)="run($event)" />
 * <generic-dropdown iconOnly label="Acciones de Ana Torres" [items]="menu" (itemSelect)="run($event)" />
 * ```
 */
@Component({
  selector: 'generic-dropdown',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, OverlayModule],
  templateUrl: './dropdown.html',
  styleUrl: './dropdown.css',
})
export class GenericDropdown {
  private readonly document = inject(DOCUMENT);
  private readonly injector = inject(Injector);
  /** Id of the menu, referenced by the trigger's `aria-controls`. */
  readonly menuId = uniqueId('generic-dropdown-menu');
  private readonly trigger = viewChild.required<ElementRef<HTMLButtonElement>>('trigger');
  private readonly menu = viewChild<ElementRef<HTMLElement>>('menu');
  private readonly submenuEl = viewChild<ElementRef<HTMLElement>>('submenuList');

  /** Closes the menu when the trigger scrolls out of view. */
  readonly scrollStrategy = inject(Overlay).scrollStrategies.reposition({ autoClose: true });

  /** A strategy instance attaches to one overlay only, so the second-level menu has its own. */
  readonly submenuScrollStrategy = inject(Overlay).scrollStrategies.reposition({ autoClose: true });

  /** Visual variant of the trigger button. */
  readonly variant = input<DropdownVariant>('ghost');
  /** Size of the trigger button. */
  readonly size = input<DropdownSize>('sm');
  /** Text of the trigger button; with `iconOnly` it is the trigger's accessible name. */
  readonly label = input('Menú');
  /** Accessible name of the menu panel; falls back to `label` when empty. */
  readonly menuLabel = input('');
  /** Entries listed in the menu. */
  readonly items = input<GenericMenuItem[]>([]);
  /** Which edge of the trigger the panel lines up with. */
  readonly align = input<'left' | 'right'>('left');
  /** Shows only the ⋮ icon (row and card actions). Give `label` a specific name, e.g. "Acciones de Ana". */
  readonly iconOnly = input(false, { transform: booleanAttribute });
  /** Icon of an `iconOnly` trigger: the vertical ⋮ by default, or the horizontal ⋯. */
  readonly iconOnlyIcon =
    input<Extract<GenericIconName, 'more-vertical' | 'more-horizontal'>>('more-vertical');
  /** Enlarges an icon-only trigger to a 44px touch target without changing its visual icon size. */
  readonly iconOnlyTouchTarget = input(false, { transform: booleanAttribute });
  /** Keeps the trigger focusable so its disabled reason remains available to keyboard users. */
  readonly disabled = input(false, { transform: booleanAttribute });
  /** Id of visible explanatory text supplied by the consumer, especially for read-only actions. */
  readonly ariaDescribedBy = input('');
  /**
   * Makes the menu exactly as wide as the trigger (measured when it opens and on window resize)
   * instead of the 220px minimum. Long entry labels wrap inside that width.
   */
  readonly matchTriggerWidth = input(false, { transform: booleanAttribute });
  /**
   * Lets a long trigger label shrink to its container and end in an ellipsis instead of
   * overflowing. The full label remains the accessible name and the native `title`.
   */
  readonly truncate = input(false, { transform: booleanAttribute });

  /**
   * Lets the user tick several entries: an entry with `checked` becomes a `menuitemcheckbox`, and
   * picking one emits `itemSelect` but leaves the menu open so the next one can be ticked. Escape,
   * Tab and a click outside close it. Entries with `children` still open their submenu.
   */
  readonly multiple = input(false, { transform: booleanAttribute });

  /** Emits the picked entry. Disabled entries never emit. */
  readonly itemSelect = output<GenericMenuItem>();

  /**
   * The menu renders in a CDK overlay so a scrolling parent (a table wrapper) can't clip it.
   * It opens below the trigger and flips above when there is no room.
   */
  readonly positions = computed<ConnectedPosition[]>(() => {
    const x = this.align() === 'left' ? 'start' : 'end';
    return [
      { originX: x, originY: 'bottom', overlayX: x, overlayY: 'top', offsetY: 6 },
      { originX: x, originY: 'top', overlayX: x, overlayY: 'bottom', offsetY: -6 },
    ];
  });

  /** Whether the panel is visible. */
  readonly open = signal(false);

  /** Entry whose second-level menu is open, with the button it hangs from. */
  readonly submenu = signal<{ item: GenericMenuItem; origin: HTMLElement } | null>(null);

  /** The second-level menu opens to the right of its entry and flips to the left when it does not fit. */
  readonly submenuPositions: ConnectedPosition[] = [
    { originX: 'end', originY: 'top', overlayX: 'start', overlayY: 'top', offsetX: 4 },
    { originX: 'start', originY: 'top', overlayX: 'end', overlayY: 'top', offsetX: -4 },
  ];

  /** Trigger width in px while the menu matches it, or `''` to keep the default menu width. */
  readonly menuWidth = signal<number | ''>('');

  constructor() {
    effect(() => {
      if (!this.open()) this.submenu.set(null);
    });
    effect(() => {
      if (!this.disabled() || !this.open()) return;
      // Focus goes back to the trigger only if it was inside the menu; never pull it from another field.
      const active = this.document.activeElement;
      this.close(!!active && !!this.menu()?.nativeElement.contains(active));
    });
    effect(() => {
      if (this.open() && this.matchTriggerWidth()) this.measureTrigger();
      else this.menuWidth.set('');
    });
    // Listens to the window only while a matched-width menu is open: a table with a dropdown per
    // row would otherwise hold one resize listener (and a change detection run) for each of them.
    effect(onCleanup => {
      const view = this.document.defaultView;
      if (!view || !this.open() || !this.matchTriggerWidth()) return;
      const onResize = () => this.onResize();
      view.addEventListener('resize', onResize);
      onCleanup(() => view.removeEventListener('resize', onResize));
    });
  }

  /** Re-measures the trigger while the menu is open, so the menu follows window resizes. */
  onResize(): void {
    if (this.open() && this.matchTriggerWidth()) this.measureTrigger();
  }

  /** Flips the panel open or closed; opening focuses the first enabled entry. */
  toggle(): void {
    if (this.disabled()) return;
    this.open.update(value => !value);
    if (this.open()) this.focusItem(0);
  }

  /** Emits `itemSelect` and closes the panel, ignoring disabled entries. */
  pick(item: GenericMenuItem, event?: Event): void {
    if (this.disabled() || item.disabled) return;
    if (item.children?.length) {
      const origin = (event?.currentTarget ?? null) as HTMLElement | null;
      if (origin) this.openSubmenu(item, origin);
      return;
    }
    this.itemSelect.emit(item);
    if (!this.multiple()) this.close(true);
  }

  /** ARIA role of an entry: a plain action, or a choice (radio, or checkbox with `multiple`). */
  protected roleOf(item: GenericMenuItem): 'menuitem' | 'menuitemradio' | 'menuitemcheckbox' {
    if (item.checked === undefined) return 'menuitem';
    return this.multiple() ? 'menuitemcheckbox' : 'menuitemradio';
  }

  /** Opens the second-level menu of `item` beside `origin` and focuses its first entry. */
  openSubmenu(item: GenericMenuItem, origin: HTMLElement): void {
    if (this.submenu()?.item === item) {
      this.submenu.set(null);
      return;
    }
    this.submenu.set({ item, origin });
    afterNextRender(() => this.submenuEntries()[0]?.focus(), { injector: this.injector });
  }

  /** Keys of the second-level menu: arrows, Home/End, ← and Escape back to the parent, Tab out. */
  onSubmenuKeydown(event: KeyboardEvent): void {
    const entries = this.submenuEntries();
    const current = entries.indexOf(this.document.activeElement as HTMLButtonElement);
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
      case 'ArrowLeft':
      case 'Escape': {
        // Back to the entry that opened it; the first level stays open. Escape must not reach a
        // surrounding drawer or modal either.
        event.preventDefault();
        event.stopPropagation();
        const origin = this.submenu()?.origin;
        this.submenu.set(null);
        origin?.focus();
        break;
      }
      case 'Tab':
        this.close(true);
        break;
    }
  }

  /** Arrow, Home/End, Escape and Tab handling for the trigger and the open menu. */
  onKeydown(event: KeyboardEvent): void {
    if (this.disabled()) {
      if (['Enter', ' ', 'ArrowDown', 'ArrowUp'].includes(event.key)) event.preventDefault();
      return;
    }
    if (!this.open()) {
      if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
        event.preventDefault();
        this.open.set(true);
        this.focusItem(event.key === 'ArrowDown' ? 0 : -1);
      }
      return;
    }
    const entries = this.enabledEntries();
    const current = entries.indexOf(this.document.activeElement as HTMLButtonElement);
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
      case 'ArrowRight': {
        const active = this.document.activeElement as HTMLElement | null;
        const entry = this.items().find(
          item => item.children?.length && active?.dataset['itemId'] === item.id,
        );
        if (entry && active) {
          event.preventDefault();
          // Already open: move into it instead of toggling it shut.
          if (this.submenu()?.item === entry) this.submenuEntries()[0]?.focus();
          else this.openSubmenu(entry, active);
        }
        break;
      }
      case 'Escape':
        // Keep a surrounding drawer or modal open: they close on document Escape.
        event.preventDefault();
        event.stopPropagation();
        this.close(true);
        break;
      case 'Tab':
        // Focus the trigger without cancelling Tab: the browser then moves on from it, and a
        // modal's focus trap still sees focus inside the dialog.
        this.close(true);
        break;
    }
  }

  /** Overlay detached by the scroll strategy (a normal close already set `open` to false). */
  onDetach(): void {
    if (!this.open()) return;
    // The CDK removes the pane before emitting, so focus is already on <body> if the menu had it.
    this.close(this.document.activeElement === this.document.body);
  }

  private measureTrigger(): void {
    const width = this.trigger().nativeElement.getBoundingClientRect().width;
    this.menuWidth.set(width > 0 ? Math.round(width) : '');
  }

  private close(returnFocus: boolean): void {
    this.open.set(false);
    if (returnFocus) this.trigger().nativeElement.focus();
  }

  private enabledEntries(): HTMLButtonElement[] {
    const menu = this.menu()?.nativeElement;
    return menu ? Array.from(menu.querySelectorAll('[data-item-id]:not(:disabled)')) : [];
  }

  private submenuEntries(): HTMLButtonElement[] {
    const menu = this.submenuEl()?.nativeElement;
    return menu ? Array.from(menu.querySelectorAll('[data-item-id]:not(:disabled)')) : [];
  }

  /** Focuses the enabled entry at `index` (negative counts from the end) once the menu renders. */
  private focusItem(index: number): void {
    afterNextRender(() => this.enabledEntries().at(index)?.focus(), { injector: this.injector });
  }
}
