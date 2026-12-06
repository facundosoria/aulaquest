import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericRadioGroup,
  GenericRadioOption,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import {
  EXECUTION_FUNCTION_QUESTION,
  ExecutionFunction,
  SelectionQuestion,
  SelectionResolution,
  TechnologyOption,
} from '../../data-access/technology-selection.models';
import { SelectionState } from '../../data-access/technology-selection.store';

const FUNCTIONS: readonly ExecutionFunction[] = ['BACKEND', 'FRONTEND'];

/**
 * What the backend answered for the picked technologies: the composition it resolved (each
 * technology with the function it executes as), the question it asks, the reason it refuses, or a
 * retryable failure. Everything shown comes from the answer; nothing is deduced here. Only the
 * status region is live, so a screen reader hears the answer change after each tick; the controls
 * that answer a question sit outside it, so choosing one is never announced as a change of the
 * region (nor read again on every answer).
 */
@Component({
  selector: 'app-technology-composition-summary',
  imports: [GenericBadge, GenericButton, GenericCallout, GenericRadioGroup, GenericSpinner, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="summary">
      <section
        class="status"
        aria-live="polite"
        [attr.aria-busy]="state() === 'loading'"
        [attr.aria-label]="'technologySelector.summary.title' | t"
      >
        @switch (state()) {
          @case ('idle') {
            <p class="title">{{ 'technologySelector.summary.resolved' | t }}</p>
            <p class="muted">{{ 'technologySelector.summary.idle' | t }}</p>
          }
          @case ('loading') {
            <generic-spinner size="sm" [label]="'technologySelector.summary.loading' | t" />
          }
          @case ('error') {
            <generic-callout tone="danger" [title]="'technologySelector.summary.failed' | t">
              <p>{{ 'technologySelector.summary.failedHint' | t }}</p>
              <generic-button
                action
                variant="secondary"
                size="sm"
                type="button"
                (click)="retry.emit()"
              >
                {{ 'technologySelector.summary.retry' | t }}
              </generic-button>
            </generic-callout>
          }
          @case ('answered') {
            @if (result(); as answer) {
              @switch (answer.status) {
                @case ('RESOLVED') {
                  <p class="title">{{ 'technologySelector.summary.resolved' | t }}</p>
                  <ul class="components">
                    @for (component of answer.components; track component.technology) {
                      <li>
                        <span class="name">{{ nameOf(component.technology) }}</span>
                        <generic-badge tone="neutral" appearance="solid" size="sm">
                          {{ roleLabel(component.role) }}
                        </generic-badge>
                        <span class="muted">{{ component.runtime }}</span>
                      </li>
                    }
                  </ul>
                }
                @case ('NEEDS_CLARIFICATION') {
                  <generic-callout
                    tone="info"
                    [title]="'technologySelector.summary.needsTitle' | t"
                  >
                    @for (question of questions(); track question.id) {
                      <p>{{ questionText(question, answer) }}</p>
                    }
                  </generic-callout>
                }
                @default {
                  <generic-callout
                    tone="warning"
                    [title]="'technologySelector.summary.unsupportedTitle' | t"
                  >
                    <p>{{ unsupportedText(answer) }}</p>
                  </generic-callout>
                }
              }
            }
          }
        }
      </section>
      @for (question of technologyQuestions(); track question.id) {
        <div class="answers" role="group" [attr.aria-label]="questionText(question)">
          @for (id of question.options; track id) {
            <generic-button
              variant="secondary"
              size="sm"
              type="button"
              (click)="technologyChosen.emit(id)"
            >
              {{ 'technologySelector.question.add' | t: { name: nameOf(id) } }}
            </generic-button>
          }
        </div>
      }
      @if (asksFunction()) {
        <generic-radio-group
          name="execution-function"
          [label]="'technologySelector.function.label' | t"
          [options]="functionOptions()"
          [value]="shownFunction()"
          (valueChange)="chooseFunction($event)"
        />
      }
    </div>
  `,
  styles: `
    .summary,
    .status {
      display: grid;
      gap: 0.5rem;
      overflow-wrap: anywhere;
    }
    .summary {
      padding: var(--space-3);
      border: 1px solid var(--tpi-border);
      border-radius: var(--radius-md);
      background: var(--tpi-surface-2);
    }
    .answers {
      display: flex;
      flex-wrap: wrap;
      gap: 0.5rem;
    }
    .title {
      margin: 0;
      font-weight: 600;
    }
    .muted {
      margin: 0;
      color: var(--tpi-text-secondary);
    }
    .components {
      display: flex;
      flex-wrap: wrap;
      gap: 0.25rem 1.5rem;
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .components li {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.5rem;
      padding: var(--space-1) var(--space-2);
      border: 1px solid var(--tpi-border);
      border-radius: var(--radius-md);
      background: var(--tpi-surface);
    }
    .name {
      font-weight: 600;
    }
  `,
})
export class TechnologyCompositionSummaryComponent {
  private readonly i18n = inject(I18nPort);

  readonly state = input.required<SelectionState>();
  readonly result = input<SelectionResolution | undefined>(undefined);
  /** Catalog entries, to name each component. */
  readonly options = input<readonly TechnologyOption[]>([]);
  /** Every question the backend asked, in its order. */
  readonly questions = input<readonly SelectionQuestion[]>([]);
  /** Whether the execution function picker is shown (the backend asked for it or resolved with one). */
  readonly asksFunction = input(false);
  /** The function the author chose; the backend's own answer shows while there is none. */
  readonly chosenFunction = input<ExecutionFunction | null>(null);
  /** Functions the pick or the challenge type cannot take; their radios are disabled. */
  readonly blockedFunctions = input<readonly ExecutionFunction[]>([]);
  /** An inline challenge is solved in the browser, never run: each component says so instead of its role. */
  readonly inline = input(false);

  readonly functionChosen = output<ExecutionFunction>();
  /** A catalog technology the author picked to answer a question (the backend that hosts a pick). */
  readonly technologyChosen = output<string>();
  readonly retry = output<void>();

  protected readonly shownFunction = computed(
    () => this.chosenFunction() ?? this.result()?.executionFunction ?? undefined,
  );

  protected readonly functionOptions = computed<GenericRadioOption[]>(() => {
    this.i18n.lang();
    const offered =
      this.questions()
        .find(question => question.id === EXECUTION_FUNCTION_QUESTION)
        ?.options.filter(isFunction) ?? FUNCTIONS;
    const blocked = this.blockedFunctions();
    return offered.map(value => ({
      value,
      label: this.i18n.t(`technologySelector.function.${value}`),
      disabled: blocked.includes(value),
    }));
  });

  /**
   * Questions answered by ticking a catalog technology: every option the backend offers is an id of
   * the catalog. Any other question is only explained; the client never guesses its answer.
   */
  protected readonly technologyQuestions = computed(() => {
    if (this.state() !== 'answered') return [];
    const known = new Set(this.options().map(option => option.id));
    return this.questions().filter(
      question =>
        question.id !== EXECUTION_FUNCTION_QUESTION &&
        question.options.length > 0 &&
        question.options.every(id => known.has(id)),
    );
  });

  protected nameOf(id: string): string {
    return this.options().find(option => option.id === id)?.name ?? id;
  }

  protected roleLabel(role: string): string {
    this.i18n.lang();
    if (this.inline()) return this.i18n.t('technologySelector.role.INLINE');
    const key = `technologySelector.role.${role}`;
    return this.i18n.has(key) ? this.i18n.t(key) : role;
  }

  /** The screen's own text for a question id, else the question's reason, else the answer's message. */
  protected questionText(question: SelectionQuestion, answer?: SelectionResolution): string {
    this.i18n.lang();
    const key = `technologySelector.question.${question.id}`;
    if (this.i18n.has(key)) return this.i18n.t(key);
    return question.reason || (answer?.message ?? '');
  }

  protected unsupportedText(answer: SelectionResolution): string {
    this.i18n.lang();
    const key = `technologySelector.unsupported.${answer.unsupportedReason}`;
    return answer.unsupportedReason && this.i18n.has(key)
      ? this.i18n.t(key)
      : (answer.message ?? this.i18n.t('technologySelector.unsupported.generic'));
  }

  protected chooseFunction(value: string | undefined): void {
    if (isFunction(value)) this.functionChosen.emit(value);
  }
}

function isFunction(value: unknown): value is ExecutionFunction {
  return value === 'BACKEND' || value === 'FRONTEND';
}
