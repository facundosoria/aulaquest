import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  booleanAttribute,
  computed,
  effect,
  inject,
  input,
  isDevMode,
  model,
  signal,
  untracked,
} from '@angular/core';
import { GenericButton } from '../button/button';
import { GenericCheckbox } from '../checkbox/checkbox';
import { GenericIcon } from '../icon/icon';
import { GenericPopover } from '../popover/popover';
import { AppearanceService } from '../theme/appearance.service';

/** One choice inside a filter group. */
export interface GenericFilterOption {
  /** Value compared with the item field. */
  value: string;
  /** Visible option name. */
  label: string;
  /** Keeps the option visible without letting it be selected. */
  disabled?: boolean;
}

/** A named set of options. An item matches the group when its field hits any selected value. */
export interface GenericFilterGroup {
  /** Field key read from each item, and the key stored in the selection. */
  key: string;
  /** Heading shown above the options. */
  label: string;
  /** Options in display order. Values must be unique inside the group. */
  options: readonly GenericFilterOption[];
}

/** Selected option values keyed by group. A missing or empty entry means that group is off. */
export type GenericFilterSelection = Readonly<Record<string, readonly string[]>>;

/** Reads the field a group compares. Return a list when the item can match any of several values. */
export type GenericFilterReader<T> = (
  item: T,
  key: string,
) => string | readonly string[] | null | undefined;

/**
 * Reads a string, number, boolean, or list of those from an item's own property.
 * Anything else (including nested objects) does not match an active group.
 */
const unreadFields = new Set<string>();

export function readFilterField(item: unknown, key: string): string | readonly string[] | null {
  if (item === null || typeof item !== 'object') return null;
  const value = (item as Record<string, unknown>)[key];
  if (isFilterScalar(value)) return String(value);
  if (Array.isArray(value) && value.every(isFilterScalar)) return value.map(String);
  if (value != null) warnUnreadableField(key);
  return null;
}

/**
 * Keeps items that match every active group. Inside a group, any selected value is enough.
 * Groups with no selection are ignored, and an empty selection returns the same list.
 */
export function applyGenericFilters<T>(
  items: readonly T[],
  selection: GenericFilterSelection,
  read: GenericFilterReader<T> = readFilterField as GenericFilterReader<T>,
): readonly T[] {
  const active = Object.entries(selection).filter(
    (entry): entry is [string, readonly string[]] => (entry[1]?.length ?? 0) > 0,
  );
  if (active.length === 0) return items;
  return items.filter(item =>
    active.every(([key, selected]) => {
      const field = read(item, key);
      if (field == null) return false;
      const values = typeof field === 'string' ? [field] : field;
      return values.some(value => selected.includes(value));
    }),
  );
}

/** Whether the default reader can compare this value: a scalar or a list of scalars. */
function isReadableValue(value: unknown): boolean {
  return isFilterScalar(value) || (Array.isArray(value) && value.every(isFilterScalar));
}

function isFilterScalar(value: unknown): value is string | number | boolean {
  if (typeof value === 'number') return !Number.isNaN(value);
  return typeof value === 'string' || typeof value === 'boolean';
}

function warnUnreadableField(key: string): void {
  if (!isDevMode() || unreadFields.has(key)) return;
  unreadFields.add(key);
  console.warn(
    `generic-filter: "${key}" is not text, a number, a boolean, or a list of those. Pass [read] to compare it.`,
  );
}

/** Look of the trigger. `button` is the labelled "Filtros" button with the count inside it. */
export type GenericFilterVariant = 'default' | 'button';

/** Opens downward when the viewport has at least as much room below the trigger as above it. */
function panelPlacement(
  trigger: Pick<DOMRect, 'top' | 'bottom'>,
  viewportHeight: number,
): 'bottom' | 'top' {
  const above = Math.max(0, trigger.top);
  const below = Math.max(0, viewportHeight - trigger.bottom);
  return below >= above ? 'bottom' : 'top';
}

/**
 * Filter button that opens a filter panel and narrows a list.
 * The badge counts selected options. Bind `[(value)]` and pass `[items]`; read `filtered` for the result.
 *
 * @example
 * ```html
 * <generic-filter #roster label="Filtros" [groups]="groups" [items]="people" [(value)]="filters" />
 * @for (person of roster.filtered(); track person.id) {
 *   <p>{{ person.name }}</p>
 * }
 * ```
 */
@Component({
  selector: 'generic-filter',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButton, GenericCheckbox, GenericIcon, GenericPopover],
  templateUrl: './filter.html',
  styleUrl: './filter.css',
})
export class GenericFilter<T = unknown> {
  private readonly host = inject(ElementRef<HTMLElement>);
  private readonly destroyRef = inject(DestroyRef);
  private readonly appearance = inject(AppearanceService);
  /** True once this open cycle already picked a side, including a press that opened it. */
  private sideChosen = false;
  /** Stops a rejected checkbox from emitting `checkedChange` again while it reverts. */
  private syncing = false;

  /** Accessible name of the filter button and the panel. */
  readonly label = input('Filtros');
  /**
   * Shows `label` next to the icon, at the height of the other form controls (38px).
   * The accessible name is unchanged: it already matches the visible text.
   * Ignored with `variant="button"`, which always shows the label.
   */
  readonly showLabel = input(false, { transform: booleanAttribute });
  /**
   * Look of the trigger. `default` keeps the icon button (with its badge in the corner).
   * `button` is a labelled button: transparent, with the control border, a chevron that turns
   * when the panel opens, and the applied count in a circle inside it. It always shows `label`.
   * The transparent look and the 1.67px icon stroke are Sober only; Arcade keeps the labelled look.
   */
  readonly variant = input<GenericFilterVariant>('default');
  /**
   * Class or classes put on the filter panel. The panel hangs from `<body>`, so this is how a
   * screen styles it without touching the other filters of the app: the class can set the
   * `--tpi-popover-shadow`, `--tpi-menu-surface` and `--tpi-filter-*` variables, or restyle the
   * parts of the panel with plain selectors. Define the class in a global stylesheet (or a
   * component with `ViewEncapsulation.None`): in the CSS of a component with the default
   * encapsulation the rule does not match, because the panel is created by the popover template.
   */
  readonly panelClass = input<string | readonly string[]>('');
  /** Filter groups, in display order. */
  readonly groups = input<readonly GenericFilterGroup[]>([]);
  /** Selected values, keyed by group. Two-way. */
  readonly value = model<GenericFilterSelection>({});
  /** Items to narrow. Leave empty and call `applyGenericFilters` when the list lives elsewhere. */
  readonly items = input<readonly T[]>([]);
  /**
   * Reads the field a group compares. Defaults to the item's own property of the same key.
   */
  readonly read = input<GenericFilterReader<T>>(readFilterField as GenericFilterReader<T>);
  /** Label of the button that clears the selection. */
  readonly clearLabel = input('Limpiar');
  /** Text shown under a group whose field the default reader cannot compare. */
  readonly unreadableLabel = input(
    'No se pudo aplicar este filtro: los datos no tienen un formato compatible.',
  );
  /** Text shown when there are no groups. */
  readonly emptyLabel = input('No hay filtros');
  /** Disables the filter button and every option. */
  readonly disabled = input(false, { transform: booleanAttribute });
  /** Whether the panel is open. Two-way. */
  readonly open = model(false);

  /**
   * Side chosen when the filter button is pressed, from the room visible at that moment.
   * It stays put until the panel closes, so scrolling cannot jump it under the pointer.
   */
  protected readonly placement = signal<'bottom' | 'top'>('bottom');

  /** Declared options that are actually selected. Hidden values stay in `value` but do not count. */
  private readonly visibleSelection = computed<GenericFilterSelection>(() => {
    const value = this.value();
    const visible: Record<string, readonly string[]> = {};
    for (const group of this.groups()) {
      const known = new Set(group.options.map(option => option.value));
      const picked = (value[group.key] ?? []).filter(option => known.has(option));
      if (picked.length > 0) visible[group.key] = picked;
    }
    return visible;
  });

  constructor() {
    afterNextRender(() => {
      const element = this.host.nativeElement;
      const place = () => {
        if (this.open()) return;
        this.chooseSide();
        this.sideChosen = true;
        // A key that does not open the panel must not block a later open.set(true).
        queueMicrotask(() => {
          if (!this.open()) this.sideChosen = false;
        });
      };
      element.addEventListener('pointerdown', place, true);
      element.addEventListener('keydown', place, true);
      this.destroyRef.onDestroy(() => {
        element.removeEventListener('pointerdown', place, true);
        element.removeEventListener('keydown', place, true);
      });
    });

    // A parent can open the panel with `open.set(true)` and never hit the host.
    effect(() => {
      const isOpen = this.open();
      if (!isOpen) {
        this.sideChosen = false;
        return;
      }
      if (this.sideChosen) return;
      this.sideChosen = true;
      untracked(() => this.chooseSide());
    });
  }

  /** Whether the trigger uses the `button` variant. */
  protected readonly isButton = computed(() => this.variant() === 'button');

  /** Icon size: the `button` variant draws it at 20px in Sober, as the design does. */
  protected readonly iconSize = computed(() =>
    this.isButton() && this.appearance.appearance() === 'sober' ? 20 : 18,
  );

  /** Whether the text next to the icon is visible. */
  protected readonly labelVisible = computed(() => this.showLabel() || this.isButton());

  /** How many declared options are selected. */
  readonly appliedCount = computed(() =>
    Object.values(this.visibleSelection()).reduce((total, values) => total + values.length, 0),
  );

  /** The widest text the count inside the `button` variant shows: from 10 options it reads `9+`. */
  protected readonly countCapText = '9+';

  /** Text of the count inside the `button` variant: the number up to 9, then `9+`. */
  protected readonly countText = computed(() => {
    const count = this.appliedCount();
    return count > 9 ? this.countCapText : String(count);
  });

  /** Accessible name of the filter button, including the applied count when it is not zero. */
  readonly triggerLabel = computed(() => {
    const count = this.appliedCount();
    return count === 0 ? this.label() : `${this.label()}, ${count}`;
  });

  /** Items that match the declared selection. Same reference as `items` while nothing visible is selected. */
  readonly filtered = computed(() =>
    applyGenericFilters(this.items(), this.visibleSelection(), this.read()),
  );

  /**
   * Selected groups whose field holds something the default reader cannot compare (an object, for
   * example), so the filter would silently match nothing. Empty when `read` is custom: that reader
   * owns the comparison.
   */
  protected readonly unreadableKeys = computed<ReadonlySet<string>>(() => {
    const keys = new Set<string>();
    if (this.read() !== (readFilterField as GenericFilterReader<T>)) return keys;
    const items = this.items();
    for (const key of Object.keys(this.visibleSelection())) {
      const unreadable = items.some(item => {
        if (item === null || typeof item !== 'object') return false;
        const raw = (item as Record<string, unknown>)[key];
        return raw != null && !isReadableValue(raw);
      });
      if (unreadable) keys.add(key);
    }
    return keys;
  });

  /** Whether a declared option is part of the current selection. */
  isSelected(key: string, optionValue: string): boolean {
    return (this.value()[key] ?? []).includes(optionValue);
  }

  /**
   * A disabled option can still be turned off when it is already selected.
   * Turning one on, and every option of a disabled filter, stays blocked.
   */
  optionLocked(key: string, option: GenericFilterOption): boolean {
    return this.disabled() || (!!option.disabled && !this.isSelected(key, option.value));
  }

  /**
   * Applies one checkbox. A rejected check is written back, and a box that is about to
   * lock gives the focus to another control so the panel stays open.
   */
  onOption(key: string, option: GenericFilterOption, checked: boolean, box: GenericCheckbox): void {
    if (this.syncing) return;
    this.syncing = true;
    try {
      this.setOption(key, option.value, checked);
      const selected = this.isSelected(key, option.value);
      if (box.checked() !== selected) box.revert(selected);
      if (this.optionLocked(key, option)) box.releaseFocus();
    } finally {
      this.syncing = false;
    }
  }

  /** Adds or removes one option. Values that are not declared options are kept. */
  setOption(key: string, optionValue: string, checked: boolean): void {
    if (this.disabled()) return;
    const group = this.groups().find(item => item.key === key);
    const option = group?.options.find(item => item.value === optionValue);
    if (option?.disabled && checked) return;

    this.value.update(current => {
      const selected = new Set(current[key] ?? []);
      if (checked) selected.add(optionValue);
      else selected.delete(optionValue);
      const declared = group?.options.map(item => item.value) ?? [];
      const extras = [...selected].filter(value => !declared.includes(value));
      const nextValues = [...declared.filter(value => selected.has(value)), ...extras];
      const next: Record<string, readonly string[]> = { ...current };
      if (nextValues.length === 0) delete next[key];
      else next[key] = nextValues;
      return next;
    });
  }

  /** Whether Limpiar has something to remove, including values no group lists. */
  protected hasSelection(): boolean {
    return Object.keys(this.value()).length > 0;
  }

  /** Drops every selected value, including ones no group lists. The panel stays open. */
  clear(event?: Event): void {
    if (this.disabled() || !this.hasSelection()) return;
    this.retainPanelFocus(event?.currentTarget);
    this.value.set({});
  }

  /** Picks the side with more visible room. The caller decides when an open panel may move. */
  private chooseSide(): void {
    const view = this.host.nativeElement.ownerDocument.defaultView;
    const visible = view?.visualViewport?.height;
    const height = visible && visible > 0 ? visible : (view?.innerHeight ?? 0);
    this.placement.set(panelPlacement(this.host.nativeElement.getBoundingClientRect(), height));
  }

  /** Leaves focus inside the panel before Limpiar becomes disabled. */
  private retainPanelFocus(from: EventTarget | null | undefined): void {
    if (!(from instanceof HTMLElement)) return;
    const panel = from.closest('.tpi-popover-panel');
    if (!(panel instanceof HTMLElement)) return;
    const next = panel.querySelector<HTMLInputElement>('input[type="checkbox"]:not(:disabled)');
    if (next) {
      next.focus();
      return;
    }
    panel.tabIndex = -1;
    panel.focus();
  }
}
