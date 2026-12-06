import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  model,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { connectListboxPopup } from '../a11y/listbox-popup';
import { uniqueId } from '../a11y/ids';
import { GenericIcon } from '../icon/icon';
import { GenericIconName } from '../icon/icon-names';
import { Tone } from '../types';
import { focusLeft } from '../forms/field-state';

/** One option of a chip select. */
export interface GenericChipSelectOption {
  value: string;
  label: string;
  /** Optional leading icon, shown in the pill and in the option list. */
  icon?: GenericIconName;
  disabled?: boolean;
}

/** Compact pill-shaped select that opens a listbox with the same behaviour as `GenericSelect`. */
@Component({
  selector: 'generic-chip-select',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './chip-select.html',
  styleUrl: './chip-select.css',
  imports: [GenericIcon],
  host: {
    '(focusout)': 'onFocusout($event); onTouchFocusOut($event)',
  },
})
export class GenericChipSelect {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onTouchFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  private readonly uid = uniqueId('generic-chip-select');
  private readonly injector = inject(Injector);
  private readonly trigger = viewChild<ElementRef<HTMLButtonElement>>('trigger');
  private readonly listbox = viewChild<ElementRef<HTMLElement>>('listbox');

  /** Options to render, in order. */
  readonly options = input<GenericChipSelectOption[]>([]);
  /** Accessible name of the trigger and the list. */
  readonly ariaLabel = input.required<string>();
  readonly disabled = input(false);
  /** Pill scale. */
  readonly size = input<'sm' | 'md'>('sm');
  /** Text shown when `value` matches no option. */
  readonly placeholder = input('');
  /** Text shown inside the list when there are no options. */
  readonly emptyText = input('No hay opciones disponibles');
  /** Optional accent from the kit tokens; omitted keeps the neutral pill. */
  readonly tone = input<Tone | undefined>(undefined);
  /** Selected option value (two-way bindable). */
  readonly value = model('');

  protected readonly open = signal(false);
  protected readonly listboxId = `${this.uid}-listbox`;
  /** Fixed viewport position of the popup, so ancestors with `overflow` cannot clip it. */
  protected readonly position = signal<{ top: number; left: number; minWidth: number } | null>(
    null,
  );
  private readonly activeValue = signal<string | null>(null);
  private typeahead = '';
  private lastTypeahead = 0;

  protected readonly toneClass = computed(() =>
    this.tone() ? `tpi-chip-select-${this.tone()}` : '',
  );
  protected readonly selectedOption = computed(() =>
    this.options().find(option => option.value === this.value()),
  );
  protected readonly activeIndex = computed(() =>
    this.options().findIndex(option => option.value === this.activeValue() && !option.disabled),
  );
  protected readonly activeDescendant = computed(() => {
    const option = this.options()[this.activeIndex()];
    return this.open() && option ? this.optionId(option.value) : null;
  });
  protected readonly onFocusout = connectListboxPopup(this.open, this.activeDescendant, () =>
    this.open.set(false),
  );

  constructor() {
    effect(() => {
      if (this.disabled()) this.open.set(false);
      else if (this.open() && this.activeIndex() < 0) {
        this.activeValue.set(this.options().find(option => !option.disabled)?.value ?? null);
      }
    });
    effect(onCleanup => {
      if (!this.open()) return;
      const close = () => this.open.set(false);
      // Scrolling the list itself must not dismiss it.
      const onScroll = (event: Event) => {
        if (!(event.target as Element | null)?.closest?.('[role="listbox"]')) close();
      };
      window.addEventListener('resize', close);
      window.addEventListener('scroll', onScroll, true);
      onCleanup(() => {
        window.removeEventListener('resize', close);
        window.removeEventListener('scroll', onScroll, true);
      });
    });
  }

  protected optionId(value: string): string {
    return `${this.uid}-option-${encodeURIComponent(value)}`;
  }

  protected activate(value: string): void {
    if (!this.disabled() && this.options().some(o => o.value === value && !o.disabled))
      this.activeValue.set(value);
  }

  /** Opens the list with the selected option active, or the first enabled one. */
  protected show(): void {
    if (this.disabled()) return;
    this.place();
    // Once the list is rendered its size is known, so it can flip above or be clamped.
    afterNextRender(() => this.place(), { injector: this.injector });
    const options = this.options();
    const selected = options.find(o => o.value === this.value() && !o.disabled);
    this.activeValue.set(selected?.value ?? options.find(o => !o.disabled)?.value ?? null);
    this.open.set(true);
  }

  /**
   * Positions the fixed popup under the trigger; when the rendered list does not fit below it
   * flips above (if there is more room there) and it is clamped inside the viewport. Coordinates
   * are made relative to the containing block of fixed elements when an ancestor creates one
   * (`transform`, `filter`, `perspective`, `contain`, `will-change`).
   */
  private place(): void {
    const trigger = this.trigger()?.nativeElement;
    if (!trigger) return;
    const rect = trigger.getBoundingClientRect();
    const list = this.listbox()?.nativeElement;
    const width = list?.offsetWidth ?? 0;
    const height = list?.offsetHeight ?? 0;
    const view = trigger.ownerDocument.documentElement;
    const gap = 4;
    const below = view.clientHeight - rect.bottom - gap;
    const above = rect.top - gap;
    let top = rect.bottom + gap;
    if (view.clientHeight > 0 && height > below && above > below) top = rect.top - gap - height;
    let left = rect.left;
    // Layout-less environments report a 0x0 viewport; there is nothing to clamp against.
    if (view.clientHeight > 0) top = Math.max(gap, Math.min(top, view.clientHeight - height - gap));
    if (view.clientWidth > 0) {
      left = Math.max(gap, Math.min(left, view.clientWidth - Math.max(width, rect.width) - gap));
    }
    const origin = this.fixedOrigin(trigger);
    this.position.set({
      top: top - origin.top,
      left: left - origin.left,
      minWidth: rect.width,
    });
  }

  /** Viewport offset of the nearest ancestor that becomes the containing block of fixed children. */
  private fixedOrigin(from: HTMLElement): { top: number; left: number } {
    const win = from.ownerDocument.defaultView;
    for (let node = from.parentElement; node && win; node = node.parentElement) {
      const style = win.getComputedStyle(node);
      const creates =
        (style.transform && style.transform !== 'none') ||
        (style.filter && style.filter !== 'none') ||
        (style.perspective && style.perspective !== 'none') ||
        /paint|layout|strict|content/.test(style.contain ?? '') ||
        /transform|filter|perspective/.test(style.willChange ?? '');
      if (creates) {
        const box = node.getBoundingClientRect();
        return { top: box.top + node.clientTop, left: box.left + node.clientLeft };
      }
    }
    return { top: 0, left: 0 };
  }

  /** Selects an enabled option and returns focus to the trigger. */
  protected choose(value: string): void {
    if (this.disabled() || !this.open()) return;
    const option = this.options().find(o => o.value === value);
    if (!option || option.disabled) return;
    this.value.set(option.value);
    this.open.set(false);
    this.trigger()?.nativeElement.focus();
  }

  /** Handles navigation, selection, dismissal, and type-ahead from the trigger. */
  protected onKeydown(event: KeyboardEvent): void {
    if (this.disabled()) return;
    if (event.key === 'Tab') {
      this.open.set(false);
      return;
    }
    if (event.key === 'Escape') {
      if (this.open()) {
        event.preventDefault();
        this.open.set(false);
        this.trigger()?.nativeElement.focus();
      }
      return;
    }
    const options = this.options();
    const enabled = options.flatMap((option, index) => (option.disabled ? [] : [index]));
    const typing = Date.now() - this.lastTypeahead < 700 && this.typeahead.length > 0;
    if (event.key === 'Enter' || (event.key === ' ' && !typing)) {
      event.preventDefault();
      if (!this.open()) this.show();
      else {
        const active = options[this.activeIndex()];
        if (active) this.choose(active.value);
      }
      return;
    }
    if (['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key)) {
      event.preventDefault();
      const wasClosed = !this.open();
      if (wasClosed) this.show();
      if (!enabled.length || (wasClosed && event.key.startsWith('Arrow'))) return;
      const current = enabled.indexOf(this.activeIndex());
      const step = event.key === 'ArrowUp' ? enabled.length - 1 : 1;
      const next =
        event.key === 'Home'
          ? enabled[0]
          : event.key === 'End'
            ? enabled.at(-1)!
            : enabled[(current + step) % enabled.length];
      this.activeValue.set(options[next].value);
      return;
    }
    if (event.key.length !== 1 || event.ctrlKey || event.altKey || event.metaKey) return;
    const now = Date.now();
    const previous = now - this.lastTypeahead < 700 ? this.typeahead : '';
    this.typeahead = `${previous}${event.key.toLocaleLowerCase()}`;
    this.lastTypeahead = now;
    const find = (query: string) =>
      enabled.find(index => options[index].label.toLocaleLowerCase().startsWith(query));
    const match =
      find(this.typeahead) ?? (event.key !== ' ' ? find(event.key.toLocaleLowerCase()) : undefined);
    event.preventDefault();
    if (match === undefined) return;
    if (!this.open()) this.show();
    this.activeValue.set(options[match].value);
  }
}
