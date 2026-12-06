import {
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  input,
  linkedSignal,
  output,
} from '@angular/core';
import { GenericTooltip, GenericTooltipContent } from '@2026-p4-fe/ui';
import { TPipe } from '../../../../../core/i18n';
import { TheoryItemType } from '../../data-access/theory-bank.models';
import { QuestionTypeIconComponent } from '../question-type-icon/question-type-icon.component';

let nextPickerId = 0;

/** One type of question the professor can pick: its name and what it asks for, in a line. */
export interface QuestionTypeChoice {
  type: TheoryItemType;
  title: string;
  description: string;
}

/**
 * The types in the order a professor is likely to use them (HU122): the first six are the ones
 * of every theory exam ("most used"), the rest follow. A type not listed goes last.
 */
export const QUESTION_TYPE_PRIORITY: readonly TheoryItemType[] = [
  'TRUE_FALSE',
  'MULTIPLE_CHOICE',
  'SHORT_ANSWER',
  'MATCHING',
  'OPEN_ANSWER',
  'MISSING_WORD',
  'NUMERIC',
  'ORDERING',
  'CLOZE',
  'CALCULATED',
  'CALCULATED_SIMPLE',
  'CALCULATED_MULTIPLE_CHOICE',
];

/** How many types of the priority list go under "most used". */
export const QUESTION_TYPE_POPULAR_COUNT = 6;

const priorityOf = (type: TheoryItemType): number => {
  const at = QUESTION_TYPE_PRIORITY.indexOf(type);
  return at < 0 ? QUESTION_TYPE_PRIORITY.length : at;
};

const ARROW_STEP: Readonly<Record<string, number>> = {
  ArrowDown: 1,
  ArrowRight: 1,
  ArrowUp: -1,
  ArrowLeft: -1,
};

/**
 * Picks the type of a question (HU122): one radio per type, all of them in one scrolling list,
 * "most used" first. Expanded, each row has its icon, name and a line of description; collapsed
 * (the rail), only the icon stays and the kit tooltip gives the name. The chosen type stays
 * checked while the professor writes it; the arrow keys move and pick within the group.
 */
@Component({
  selector: 'app-question-type-picker',
  imports: [GenericTooltip, GenericTooltipContent, QuestionTypeIconComponent, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class.collapsed]': 'collapsed()' },
  template: `
    <div
      class="type-list"
      role="radiogroup"
      [attr.aria-label]="label()"
      (pointerleave)="tipsArmed.set(true)"
    >
      @for (group of groups(); track group.key) {
        <div class="group" role="presentation">
          <div class="group-label" role="presentation">{{ group.labelKey | t }}</div>
          @for (choice of group.choices; track choice.type) {
            <generic-tooltip
              class="type-tip"
              position="left"
              appearance="surface"
              [text]="choice.title"
              [disabled]="!tipsOn()"
            >
              <!-- The rail shows the name and, under it, what the type is for. -->
              <ng-template genericTooltipContent>
                <span class="tip-title">{{ choice.title }}</span>
                <span class="tip-description">{{ choice.description }}</span>
              </ng-template>
              <!-- ui-kit#223: GenericListItem has no slot for our own icons nor a selected state yet. -->
              <button
                type="button"
                role="radio"
                class="type-row"
                [class.selected]="choice.type === value()"
                [attr.aria-checked]="choice.type === value()"
                [attr.aria-label]="choice.title"
                [attr.aria-describedby]="collapsed() ? null : describedBy(choice.type)"
                [attr.tabindex]="choice.type === tabStop() ? 0 : -1"
                [disabled]="locked() && choice.type !== value()"
                (click)="picked.emit(choice.type)"
                (keydown)="onKeydown($event)"
              >
                <span class="type-icon" aria-hidden="true">
                  <app-question-type-icon [type]="choice.type" [size]="20" />
                </span>
                @if (!collapsed()) {
                  <span class="type-text">
                    <span class="type-title">{{ choice.title }}</span>
                    <span class="type-description" [id]="describedBy(choice.type)">
                      {{ choice.description }}
                    </span>
                  </span>
                }
              </button>
            </generic-tooltip>
          }
        </div>
      }
    </div>
  `,
  styles: `
    /* The tooltip of the rail: the name in bold and, under it, one line of what the type is for. */
    .tip-title {
      display: block;
      font-weight: 700;
    }

    .tip-description {
      display: block;
      margin-block-start: 2px;
      font-weight: 400;
      color: var(--tpi-text-secondary);
    }

    :host {
      display: flex;
      flex-direction: column;
      min-height: 0;
    }

    /* The list scrolls inside the sidebar when it is taller than the window. */
    .type-list {
      flex: 1;
      min-height: 0;
      display: flex;
      flex-direction: column;
      overflow-x: hidden;
      overflow-y: auto;
      padding: 0 var(--space-3) var(--space-4);
      scrollbar-width: thin;
      scrollbar-color: var(--border-highlight) transparent;
    }

    .group {
      display: flex;
      flex-direction: column;
      gap: 2px;
    }

    .group-label {
      padding: var(--space-3) var(--space-2) var(--space-1);
      font-size: var(--fs-micro);
      font-weight: 700;
      color: var(--text-muted);
      white-space: nowrap;
    }

    .group:first-child .group-label {
      padding-top: 0;
    }

    .type-tip {
      display: flex;
    }

    .type-row {
      flex: 1;
      min-width: 0;
      display: flex;
      align-items: flex-start;
      gap: var(--space-3);
      padding: var(--space-2) var(--space-3);
      border: var(--border-width) solid transparent;
      border-radius: var(--radius-control);
      background: transparent;
      color: var(--text-secondary);
      font: inherit;
      text-align: left;
      cursor: pointer;
      transition:
        background var(--duration-fast) var(--ease-out),
        border-color var(--duration-fast) var(--ease-out);
    }

    .type-row:disabled {
      opacity: 0.45;
      cursor: not-allowed;
    }

    .type-row:hover:not(:disabled) {
      background: var(--bg-surface-subtle);
      color: var(--text-primary);
    }

    /* The type being written: a full border and a surface, never a colored edge. */
    .type-row.selected {
      background: var(--bg-surface);
      border-color: var(--border-highlight);
      color: var(--text-primary);
    }

    .type-row:focus-visible {
      outline: var(--focus-ring-width) solid var(--focus-ring-color);
      outline-offset: var(--focus-ring-offset);
    }

    .type-icon {
      flex: none;
      display: inline-grid;
      place-items: center;
      width: 24px;
      height: 24px;
      color: var(--text-muted);
    }

    .type-row.selected .type-icon {
      color: var(--accent-primary-text);
    }

    .type-text {
      display: flex;
      flex-direction: column;
      min-width: 0;
    }

    .type-title {
      font-size: var(--fs-ui);
      font-weight: 600;
    }

    .type-description {
      font-size: var(--fs-small);
      font-weight: 400;
      line-height: 1.35;
      color: var(--text-muted);
    }

    /* The rail: icon-only 44px targets, and the group label turns into a thin divider. */
    :host(.collapsed) .type-list {
      align-items: center;
      padding-inline: var(--space-2);
    }

    :host(.collapsed) .group {
      align-items: center;
    }

    :host(.collapsed) .group-label {
      width: 24px;
      margin: var(--space-2) var(--space-1);
      padding: 0;
      border-top: var(--border-width) solid var(--border-subtle);
      font-size: 0;
    }

    :host(.collapsed) .group:first-child .group-label {
      display: none;
    }

    :host(.collapsed) .type-row {
      width: 44px;
      height: 44px;
      padding: 0;
      justify-content: center;
      align-items: center;
    }

    @media (prefers-reduced-motion: reduce) {
      .type-row {
        transition: none;
      }
    }
  `,
})
export class QuestionTypePickerComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly uid = nextPickerId++;

  readonly choices = input.required<readonly QuestionTypeChoice[]>();
  /** The type being written, checked in the list. */
  readonly value = input<TheoryItemType | null>(null);
  readonly label = input('');
  /** An existing question keeps its type: the others show but cannot be picked. */
  readonly locked = input(false);
  /** The rail: icons only, the name comes from the tooltip. */
  readonly collapsed = input(false);
  readonly picked = output<TheoryItemType>();

  readonly ordered = computed(() =>
    [...this.choices()].sort((a, b) => priorityOf(a.type) - priorityOf(b.type)),
  );

  /** "Most used" and "other types"; a group with no type is left out. */
  readonly groups = computed(() =>
    [
      {
        key: 'popular',
        labelKey: 'theoryForm.workspace.popular',
        choices: this.ordered().slice(0, QUESTION_TYPE_POPULAR_COUNT),
      },
      {
        key: 'others',
        labelKey: 'theoryForm.workspace.others',
        choices: this.ordered().slice(QUESTION_TYPE_POPULAR_COUNT),
      },
    ].filter(group => group.choices.length > 0),
  );

  /** The id of the description of a type, unique per picker, for `aria-describedby`. */
  protected describedBy(type: TheoryItemType): string {
    return `question-type-desc-${this.uid}-${type}`;
  }

  /**
   * Workaround: whether the rail may show its tooltips. The kit `GenericTooltip` keeps the position
   * where it opened and does not follow its origin during a layout animation, so folding the panel
   * under the pointer would open the tooltip of the row just clicked while the panel is still
   * shrinking, at a place the row has left. After folding they wait until the pointer leaves the
   * list or the keyboard is used; a rail that opens already folded shows them.
   * TODO(ui-kit): drop when GenericTooltip repositions on layout changes.
   */
  protected readonly tipsArmed = linkedSignal<boolean, boolean>({
    source: this.collapsed,
    computation: (collapsed, previous) => !collapsed || previous === undefined,
  });

  /**
   * Tooltips show on the rail once armed. Both signals are read every time: reading `tipsArmed`
   * only while folded would compute it for the first time at the fold and take it for a rail that
   * opened folded.
   */
  protected readonly tipsOn = computed(() => {
    const armed = this.tipsArmed();
    return this.collapsed() && armed;
  });

  /** The one radio in the tab order: the checked one, or the first when none is. */
  readonly tabStop = computed(() => {
    const value = this.value();
    return this.ordered().some(choice => choice.type === value) ? value : this.ordered()[0]?.type;
  });

  /** Arrow keys move to the next enabled radio, wrapping around, and pick it. */
  onKeydown(event: KeyboardEvent): void {
    this.tipsArmed.set(true);
    const step = ARROW_STEP[event.key];
    if (!step) return;
    const radios = Array.from(
      this.host.nativeElement.querySelectorAll<HTMLButtonElement>('[role="radio"]:not(:disabled)'),
    );
    const at = radios.indexOf(event.target as HTMLButtonElement);
    if (at < 0 || radios.length < 2) return;
    event.preventDefault();
    const next = radios[(at + step + radios.length) % radios.length];
    next.focus();
    next.click();
  }
}
