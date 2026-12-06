import {
  afterRenderEffect,
  ChangeDetectionStrategy,
  DOCUMENT,
  Component,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  model,
  output,
  untracked,
} from '@angular/core';
import { uniqueId } from '../a11y/ids';
import { GenericLiveAnnouncer } from '../a11y/live-announcer';
import { GenericModal } from '../modal/modal';
import { fuzzyScore } from './command-palette.utils';

/** One command of a `generic-command-palette`. */
export interface GenericCommand {
  /** Unique id of the command. */
  id: string;
  /** Text shown and searched. */
  label: string;
  /** Group heading the command is listed under. Commands without one share an unnamed group. */
  group?: string;
  /** Secondary line under the label. Also searched. */
  description?: string;
  /** Extra search terms that are not shown. */
  keywords?: string[];
  /** Keyboard shortcut hint shown at the end of the row, e.g. `Ctrl+K`. Display only. */
  shortcut?: string;
  /** Shows the command but cannot be run, and skips it when moving with the arrow keys. */
  disabled?: boolean;
}

/** One option of the results list, with its place in the flat keyboard order. */
interface PaletteOption {
  command: GenericCommand;
  index: number;
  id: string;
}

/** A group heading with its options. */
interface PaletteGroup {
  key: string;
  label: string;
  labelId: string;
  options: PaletteOption[];
}

/**
 * Keyboard-first search-and-run surface in a modal dialog. Type to fuzzy-filter the `commands`,
 * move with the arrow keys and press `Enter` to run one: the palette emits `commandSelected` with the
 * command and (by default) closes. It never runs anything itself.
 *
 * It follows the combobox + listbox pattern: the search field keeps focus and points at the
 * highlighted option with `aria-activedescendant`. The modal traps focus, closes on `Escape` and
 * returns focus to what opened it. Opening it with a shortcut is up to the host, e.g. a
 * `(window:keydown)` handler that sets `open`.
 *
 * @example
 * ```html
 * <generic-command-palette [(open)]="paletteOpen" [commands]="commands" (commandSelected)="run($event)" />
 * ```
 */
@Component({
  selector: 'generic-command-palette',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericModal],
  templateUrl: './command-palette.html',
  styleUrl: './command-palette.css',
})
export class GenericCommandPalette {
  private readonly uid = uniqueId('generic-command-palette');
  private readonly announcer = inject(GenericLiveAnnouncer);
  private readonly document = inject(DOCUMENT);

  protected readonly listId = `${this.uid}-list`;

  /** Whether the palette is open. Two-way. */
  readonly open = model(false);
  /** The text typed in the search field. Two-way; reset to `''` when the palette closes. */
  readonly query = model('');
  /** Commands to list, in the order they show when nothing is typed. */
  readonly commands = input<GenericCommand[]>([]);
  /** Closes the palette after a command is selected. */
  readonly closeOnSelect = input(true);
  /** Accessible name of the dialog and the search field. */
  readonly ariaLabel = input('Paleta de comandos');
  /** Placeholder of the search field. */
  readonly placeholder = input('Escribí un comando…');
  /** Message shown when nothing matches. */
  readonly emptyLabel = input('Sin resultados');
  /** Accessible name of the close button. */
  readonly closeLabel = input('Cerrar');
  /** Builds the live announcement of the result count. */
  readonly resultsLabel = input((count: number) =>
    count === 0 ? 'Sin resultados' : count === 1 ? '1 resultado' : `${count} resultados`,
  );

  /** Emits the command the user ran. Disabled commands never emit. */
  readonly commandSelected = output<GenericCommand>();

  /** Commands matching the query, best match first; every command while the query is empty. */
  readonly results = computed(() => {
    const query = this.query().trim();
    const all = this.commands();
    if (!query) return all;
    const scored: { command: GenericCommand; score: number; order: number }[] = [];
    all.forEach((command, order) => {
      const own = fuzzyScore(query, command.label);
      const extra = fuzzyScore(
        query,
        [command.description, ...(command.keywords ?? [])].filter(Boolean).join(' '),
      );
      const score = own !== null ? own : extra !== null ? extra * 0.5 : null;
      if (score !== null) scored.push({ command, score, order });
    });
    return scored.sort((a, b) => b.score - a.score || a.order - b.order).map(s => s.command);
  });

  /** Results grouped by `group`, groups ordered by their first result. */
  protected readonly groups = computed<PaletteGroup[]>(() => {
    const byKey = new Map<string, PaletteGroup>();
    for (const command of this.results()) {
      const key = command.group ?? '';
      let group = byKey.get(key);
      if (!group) {
        group = { key, label: key, labelId: `${this.uid}-g${byKey.size}`, options: [] };
        byKey.set(key, group);
      }
      group.options.push({ command, index: 0, id: '' });
    }
    // Flat index follows the visual order, group after group.
    let flat = 0;
    for (const group of byKey.values()) {
      for (const option of group.options) {
        option.index = flat;
        option.id = `${this.uid}-opt-${flat}`;
        flat++;
      }
    }
    return [...byKey.values()];
  });

  protected readonly options = computed(() => this.groups().flatMap(group => group.options));

  /** Index of the highlighted option; follows the first enabled one when the results change. */
  protected readonly activeIndex = linkedSignal(() => {
    const options = this.options();
    const first = options.findIndex(option => !option.command.disabled);
    return first === -1 ? -1 : first;
  });

  protected readonly activeId = computed(() => this.options()[this.activeIndex()]?.id ?? null);

  constructor() {
    // Keeps the highlighted option visible while navigating with the arrow keys. The default
    // (instant) behavior is used on purpose, so it never animates for reduced-motion users.
    afterRenderEffect(() => {
      const id = this.activeId();
      if (!id || !this.open()) return;
      this.document.getElementById(id)?.scrollIntoView?.({ block: 'nearest' });
    });
    effect(() => {
      if (!this.open()) untracked(() => this.query.set(''));
    });
  }

  protected onInput(event: Event): void {
    this.query.set((event.target as HTMLInputElement).value);
    this.announcer.announce(this.resultsLabel()(this.results().length));
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (event.isComposing) return;
    switch (event.key) {
      case 'ArrowDown':
        event.preventDefault();
        this.move(1);
        break;
      case 'ArrowUp':
        event.preventDefault();
        this.move(-1);
        break;
      case 'Home':
        if (this.options().length) {
          event.preventDefault();
          this.activeIndex.set(this.step(-1, 1));
        }
        break;
      case 'End':
        if (this.options().length) {
          event.preventDefault();
          this.activeIndex.set(this.step(this.options().length, -1));
        }
        break;
      case 'Enter': {
        const option = this.options()[this.activeIndex()];
        if (option) {
          event.preventDefault();
          this.run(option.command);
        }
        break;
      }
    }
  }

  /** Highlights the option under the pointer. */
  protected onHover(option: PaletteOption): void {
    if (!option.command.disabled) this.activeIndex.set(option.index);
  }

  /** Runs `command`: emits `commandSelected` and closes when `closeOnSelect` is on. */
  run(command: GenericCommand): void {
    if (command.disabled) return;
    this.commandSelected.emit(command);
    if (this.closeOnSelect()) this.open.set(false);
  }

  /** Nearest enabled option from `from` going in `direction`, wrapping around; `-1` if none. */
  private step(from: number, direction: 1 | -1): number {
    const options = this.options();
    const count = options.length;
    for (let i = 1; i <= count; i++) {
      const index = (((from + direction * i) % count) + count) % count;
      if (!options[index].command.disabled) return index;
    }
    return -1;
  }

  private move(direction: 1 | -1): void {
    if (!this.options().length) return;
    const from = this.activeIndex() === -1 ? (direction === 1 ? -1 : 0) : this.activeIndex();
    this.activeIndex.set(this.step(from, direction));
  }
}
