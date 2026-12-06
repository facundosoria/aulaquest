import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  output,
  viewChildren,
} from '@angular/core';

import { GenericIcon, GenericTooltip, type GenericIconName } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../core/i18n';
import { WebStackOption } from '../../data-access/technology-selection.models';
import {
  ARROW_STEPS,
  DEFAULT_STACK_GLYPH,
  NO_STACK_GLYPH,
  brandOf,
  codeOf,
  stackFullNameOf,
} from '../web-stack-shared/web-stack-shared';

/** Value of the chip that clears the choice; the backend never publishes an id shaped like this. */
const NO_STACK_VALUE = '__no_stack__';

/** Short mark of the database a stack carries, by persistence code. */
const DATABASE_BADGE_KEYS: Readonly<Record<string, string>> = {
  jpa_h2: 'webStackChips.badge.jpaH2',
  efcore_sqlite: 'webStackChips.badge.efcoreSqlite',
};

/** One chip of the group: a stack, or the chip that clears the choice. */
interface WebStackChip {
  readonly value: string;
  /** Full name: the accessible name of the radio and the text of the tooltip. */
  readonly name: string;
  readonly brand: string | null;
  readonly glyph: GenericIconName | null;
  /** Short database mark drawn over the corner, or null when the stack carries no database. */
  readonly badge: string | null;
}

/** Distinguishes the groups of one page; two of them would share radio names. */
let nextInstance = 0;

/**
 * Compact, icon-only choice of the backend stack: one square chip per stack with the brand mark of
 * its framework (and a small badge when it ships a database), plus a first chip that clears the
 * choice. It sits inside the row of the technology it belongs to, so it is one line high; the name
 * of the chosen stack is written next to the chips so nobody needs to hover to read it.
 *
 * The host filters the stacks: the chips render every stack they receive and never decide validity.
 * It is a native radio group with the semantics of `WebStackSelectorComponent`: a labelled group,
 * a roving tab stop on the checked (or first) chip, and arrow keys that move and wrap.
 * Presentational: the host owns the choice.
 */
@Component({
  selector: 'app-web-stack-chips',
  imports: [GenericIcon, GenericTooltip],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <fieldset class="chips" [attr.aria-disabled]="disabled() ? 'true' : null">
      <legend class="tpi-sr-only">{{ label() }}</legend>
      @for (chip of chips(); track chip.value) {
        <generic-tooltip [text]="chip.name">
          <span class="chip">
            <!-- ui-kit#355: GenericRadioOption has no icon-only chip with a brand mark yet. -->
            <input
              #radio
              type="radio"
              [name]="groupName"
              [value]="chip.value"
              [checked]="chip.value === selectedValue()"
              [attr.aria-label]="chip.name"
              [attr.aria-disabled]="disabled() ? 'true' : null"
              [tabindex]="chip.value === tabStop() ? 0 : -1"
              (click)="guardClick($event)"
              (keydown)="onKeydown($event, chip)"
              (change)="pick(chip)"
            />
            <span class="face">
              @if (chip.brand) {
                <img [src]="chip.brand" alt="" aria-hidden="true" width="22" height="22" />
              } @else if (chip.glyph) {
                <generic-icon [name]="chip.glyph" [size]="18" />
              }
            </span>
            @if (chip.badge) {
              <span class="badge" aria-hidden="true">{{ chip.badge }}</span>
            }
          </span>
        </generic-tooltip>
      }
      <span class="chosen-name">{{ chosenName() }}</span>
    </fieldset>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
    .chips {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2);
      margin: 0;
      padding: 0;
      border: 0;
      min-width: 0;
    }
    .chip {
      position: relative;
      display: inline-block;
    }
    /* The native radio covers the face, so the whole square is the target and keeps keyboard focus. */
    .chip input {
      position: absolute;
      inset: 0;
      margin: 0;
      opacity: 0;
      cursor: pointer;
    }
    .chips[aria-disabled='true'] .chip input {
      cursor: not-allowed;
    }
    .face {
      display: grid;
      place-items: center;
      width: 36px;
      height: 36px;
      color: var(--tpi-text-secondary);
      border: 1px solid var(--tpi-border);
      border-radius: var(--radius-control);
      background: var(--tpi-surface);
    }
    .face img {
      display: block;
      width: 22px;
      height: 22px;
      object-fit: contain;
    }
    .chip input:checked + .face {
      color: var(--tpi-primary);
      border-color: var(--tpi-primary);
      background: color-mix(in srgb, var(--tpi-primary) 12%, var(--tpi-surface));
      box-shadow: inset 0 0 0 1px var(--tpi-primary);
    }
    .chip input:focus-visible + .face {
      outline: var(--focus-ring-width) solid var(--focus-ring-color);
      outline-offset: 2px;
    }
    .chips[aria-disabled='true'] .face {
      opacity: 0.6;
    }
    .badge {
      position: absolute;
      right: -5px;
      bottom: -5px;
      padding: 1px var(--space-1);
      border-radius: var(--radius-control);
      background: var(--tpi-primary);
      color: var(--tpi-surface);
      font-size: var(--fs-micro);
      font-weight: 700;
      line-height: 1.2;
      pointer-events: none;
    }
    .chosen-name {
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
      min-width: 0;
    }
  `,
})
export class WebStackChipsComponent {
  /** Stacks to draw, already filtered by the host; every one of them is offered. */
  readonly stacks = input.required<readonly WebStackOption[]>();
  /** Id of the stack currently chosen, or null when none is. */
  readonly value = input<string | null>(null);
  readonly disabled = input(false);
  /** Accessible name of the group. */
  readonly label = input.required<string>();
  /** The chosen stack id, or null when the author picked the "no specific stack" chip. */
  readonly chosen = output<string | null>();

  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);
  private readonly radios = viewChildren('radio', { read: ElementRef });
  private readonly instance = nextInstance++;
  protected readonly groupName = `web-stack-chips-${this.instance}`;
  protected readonly selectedValue = computed(() => this.value() ?? NO_STACK_VALUE);

  protected readonly chips = computed((): WebStackChip[] => {
    this.i18n.lang();
    return [
      {
        value: NO_STACK_VALUE,
        name: this.i18n.t('webStackChips.withDescription', {
          name: this.i18n.t('webStackSelector.noStack'),
          description: this.i18n.t('webStackSelector.noStackDescription'),
        }),
        brand: null,
        glyph: NO_STACK_GLYPH,
        badge: null,
      },
      ...this.stacks().map(stack => {
        const brand = brandOf(stack);
        const badgeKey = DATABASE_BADGE_KEYS[codeOf(stack.persistence)];
        return {
          value: stack.id,
          name: stackFullNameOf(this.i18n, stack),
          brand,
          glyph: brand ? null : DEFAULT_STACK_GLYPH,
          badge: badgeKey ? this.i18n.t(badgeKey) : null,
        };
      }),
    ];
  });

  /** Text next to the chips: the name of the chosen stack, or the default wording. */
  protected readonly chosenName = computed(() => {
    this.i18n.lang();
    const stack = this.stacks().find(candidate => candidate.id === this.value());
    return stack ? stackFullNameOf(this.i18n, stack) : this.i18n.t('webStackChips.default');
  });

  /** Value that owns the tab stop: the checked chip, else the first one. */
  protected readonly tabStop = computed(() => {
    const chips = this.chips();
    return (chips.find(chip => chip.value === this.selectedValue()) ?? chips[0])?.value;
  });

  protected pick(chip: WebStackChip): void {
    if (this.disabled()) return;
    this.chosen.emit(chip.value === NO_STACK_VALUE ? null : chip.value);
    // The browser already checked the radio. A host that does not take the pick leaves `value` as it
    // was, so `[checked]` never changes and would not undo it: once the view settles, every radio is
    // put back to the value the host holds.
    afterNextRender(() => this.syncRadios(), { injector: this.injector });
  }

  /** Checks exactly the radio of the value the host holds. */
  private syncRadios(): void {
    const selected = this.selectedValue();
    for (const ref of this.radios()) {
      const radio = ref.nativeElement as HTMLInputElement;
      radio.checked = radio.value === selected;
    }
  }

  /** Keeps a click on a disabled group from checking a radio. */
  protected guardClick(event: Event): void {
    if (this.disabled()) event.preventDefault();
  }

  /** Arrow keys move to the next chip, wrapping around the ends. */
  protected onKeydown(event: KeyboardEvent, chip: WebStackChip): void {
    const step = ARROW_STEPS[event.key];
    if (!step || event.altKey || event.ctrlKey || event.metaKey || event.shiftKey) return;
    const chips = this.chips();
    const index = chips.indexOf(chip);
    if (index < 0) return;
    event.preventDefault();
    if (this.disabled()) return;
    const next = (index + step + chips.length) % chips.length;
    const target = chips[next];
    if (!target) return;
    this.pick(target);
    (this.radios()[next]?.nativeElement as HTMLInputElement | undefined)?.focus();
  }
}
