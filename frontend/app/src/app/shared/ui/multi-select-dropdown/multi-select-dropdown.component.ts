import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  HostListener,
  computed,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

import { TPipe } from '../../../core/i18n';
import type { MultiSelectGroup, MultiSelectOption } from './multi-select-dropdown.models';

/** Static counter gives every instance its own `id`, so the two Usuarios filters never collide. */
let nextInstanceId = 0;

/**
 * Presentational multi-select filter of the Backoffice. Renders a labelled button
 * that opens a checkbox popover (flat options or grouped categories), with the
 * kit's `comboboxFadeIn` motion so every filter dropdown animates identically.
 * The parent owns the selected values; this component only reports changes.
 *
 * The popover is a disclosure, not a `listbox`: its options are plain checkboxes
 * with a "Seleccionar todos" and a "Limpiar" action, so `role="listbox"` would
 * be a lie. It closes on Escape (returning focus to the trigger), on any click
 * outside (the trigger's own click is inside the host, so `contains` suffices),
 * and on `focusout` when the focus leaves the whole component.
 *
 * Shared until the kit has a multi-select; filter bars should prefer
 * `GenericFilterChips [multiple]` when the options fit on screen.
 * TODO(ui-kit#K8): replace with the kit multi-select once it ships.
 */
@Component({
  selector: 'app-multi-select-dropdown',
  imports: [TPipe],
  templateUrl: './multi-select-dropdown.component.html',
  styleUrl: './multi-select-dropdown.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MultiSelectDropdownComponent {
  private readonly elementRef = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly trigger = viewChild<ElementRef<HTMLButtonElement>>('trigger');

  /** Visible label of the control. */
  readonly label = input.required<string>();

  /** Grouped categories (e.g. audit event types); the group name is shown as a heading. */
  readonly groups = input<MultiSelectGroup[]>([]);

  /** Flat options (e.g. roles/status); rendered under a single unnamed group. */
  readonly options = input<MultiSelectOption[]>([]);

  /** Values currently selected, owned by the parent. */
  readonly selected = input<string[]>([]);

  /** Text of the trigger when nothing is selected. */
  readonly emptyLabel = input('Todos');

  /**
   * The trigger names what is chosen instead of counting it, for a form field where the choice
   * itself is the value (a filter keeps the count).
   */
  readonly showNames = input(false);

  /**
   * One choice instead of many: the options are radios without "select all" or "clear", picking
   * one closes the popover, and the trigger shows its label. Lets a single-choice filter (a
   * period) look like the multi-select ones beside it.
   */
  readonly single = input(false);

  /** Emitted with the full selection every time a checkbox changes. */
  readonly selectionChange = output<string[]>();

  readonly isOpen = signal(false);
  /** `id` of the trigger and the label/panel: unique per instance. */
  readonly instanceId = `multi-select-${nextInstanceId++}`;

  /** All selectable values, whether the source is flat or grouped. */
  readonly allValues = computed<string[]>(() => {
    const groups = this.groups();
    if (groups.length > 0) {
      return groups.flatMap(group => group.options.map(option => option.value));
    }
    return this.options().map(option => option.value);
  });

  readonly isAllSelected = computed(
    () => this.allValues().length > 0 && this.allValues().every(v => this.selected().includes(v)),
  );

  readonly triggerLabel = computed(() => {
    const count = this.selected().length;
    if (count === 0) {
      return this.emptyLabel();
    }
    if (this.showNames() || this.single()) {
      const labels = new Map(
        this.viewGroups().flatMap(group =>
          group.options.map(option => [option.value, option.label]),
        ),
      );
      return this.selected()
        .map(value => labels.get(value) ?? value)
        .join(', ');
    }
    return `${count} seleccionado${count === 1 ? '' : 's'} de ${this.allValues().length}`;
  });

  /** Flat options are rendered inside a single headerless group. */
  readonly viewGroups = computed<MultiSelectGroup[]>(() => {
    if (this.groups().length > 0) {
      return this.groups();
    }
    return [{ name: '', options: this.options() }];
  });

  readonly isGrouped = computed(() => this.groups().length > 0);

  @HostListener('document:click', ['$event'])
  onDocumentClick(event: MouseEvent): void {
    const target = event.target as Node | null;
    if (target && !this.elementRef.nativeElement.contains(target)) {
      this.isOpen.set(false);
    }
  }

  @HostListener('document:keydown.escape')
  onEscape(): void {
    if (this.isOpen()) {
      this.isOpen.set(false);
      this.trigger()?.nativeElement.focus();
    }
  }

  /**
   * Closes when the focus moves to another control. A press inside the panel never moves it there
   * (see `keepFocus`), so only leaving the dropdown closes it.
   */
  @HostListener('focusout', ['$event'])
  onFocusOut(event: FocusEvent): void {
    const next = event.relatedTarget as Node | null;
    if (next && !this.elementRef.nativeElement.contains(next)) {
      this.isOpen.set(false);
    }
  }

  /**
   * A press on what takes no focus inside the panel (the text of an option, a heading, the gaps)
   * keeps the focus where it is. Otherwise the browser sends it to the nearest focusable ancestor
   * (the panel of a popover around the dropdown), the focusout closes the dropdown, and the click
   * on the text never checks its box. A press on a checkbox or a button focuses it as usual.
   */
  keepFocus(event: MouseEvent): void {
    const target = event.target as Element | null;
    if (!target?.closest('input, button')) event.preventDefault();
  }

  toggleMenu(): void {
    this.isOpen.update(open => !open);
  }

  toggle(value: string): void {
    if (this.single()) {
      this.selectionChange.emit([value]);
      this.isOpen.set(false);
      this.trigger()?.nativeElement.focus();
      return;
    }
    const current = this.selected();
    this.selectionChange.emit(
      current.includes(value) ? current.filter(v => v !== value) : [...current, value],
    );
  }

  toggleAll(): void {
    if (this.isAllSelected()) {
      this.selectionChange.emit([]);
    } else {
      this.selectionChange.emit([...this.allValues()]);
    }
  }

  clear(): void {
    if (this.selected().length > 0) {
      this.selectionChange.emit([]);
    }
  }
}
