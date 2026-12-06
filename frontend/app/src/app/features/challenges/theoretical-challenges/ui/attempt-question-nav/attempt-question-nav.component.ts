import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericButtonStyle, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

/** One question of the side grid: its number and where the student stands on it. */
export interface AttemptNavItem {
  readonly answered: boolean;
  /** The answer is fixed for good (`FORWARD_ONLY`, already passed). */
  readonly fixed: boolean;
}

/**
 * The questions of the attempt as numbered squares: a fixed rail on a wide screen and a strip
 * above the question on a narrow one. In a free navigation each square takes the student to its
 * question; in a sequential one the squares only show the progress. Presentational: the page owns
 * the position and the answers.
 *
 * Every square has the same size and the same border width in every state (current, answered,
 * pending, fixed): the state shows in color and in the border's style, so nothing moves when the
 * student answers or when the mouse passes over.
 */
@Component({
  selector: 'app-attempt-question-nav',
  imports: [GenericButtonStyle, GenericIcon, TPipe],
  template: `
    <nav class="question-nav" [attr.aria-label]="'theoretical.attempt.nav.label' | t">
      <h2 class="nav-title">{{ 'theoretical.attempt.nav.title' | t }}</h2>
      <ol class="grid">
        @for (item of items(); track $index) {
          <li>
            @if (free()) {
              <button
                genericButton
                variant="quiet"
                size="sm"
                type="button"
                class="cell"
                [class.is-current]="$index === current()"
                [class.is-answered]="item.answered"
                [attr.aria-current]="$index === current() ? 'step' : null"
                [attr.aria-label]="label($index, item) | t: { position: $index + 1 }"
                (click)="go.emit($index)"
              >
                {{ $index + 1 }}
                @if (item.answered) {
                  <span class="answered-mark"><generic-icon name="check" [size]="10" /></span>
                }
              </button>
            } @else {
              <span
                class="cell"
                role="img"
                [class.is-current]="$index === current()"
                [class.is-answered]="item.answered"
                [class.is-fixed]="item.fixed"
                [attr.aria-current]="$index === current() ? 'step' : null"
                [attr.aria-label]="label($index, item) | t: { position: $index + 1 }"
              >
                {{ $index + 1 }}
                @if (item.answered) {
                  <span class="answered-mark"><generic-icon name="check" [size]="10" /></span>
                }
              </span>
            }
          </li>
        }
      </ol>
      <p class="nav-count">
        {{
          'theoretical.attempt.nav.progress' | t: { answered: answered(), total: items().length }
        }}
      </p>
      @if (!free()) {
        <p class="nav-hint">{{ 'theoretical.attempt.nav.sequentialHint' | t }}</p>
      }
    </nav>
  `,
  styles: `
    :host {
      display: block;
    }

    /* No frame of its own: the page sets it beside the question. */
    .question-nav {
      display: grid;
      gap: 0.75rem;
    }

    .nav-title {
      margin: 0;
      color: var(--tpi-text);
      font-size: var(--fs-small);
      font-weight: 700;
      letter-spacing: 0.06em;
      text-transform: uppercase;
    }

    .nav-count,
    .nav-hint {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }

    .grid {
      display: grid;
      grid-template-columns: repeat(4, minmax(0, 1fr));
      gap: 0.4rem;
      margin: 0;
      padding: 0;
      list-style: none;
    }

    /*
     * The same box in every state: the border is always 2px and only its color (and, for a fixed
     * answer, its style) changes. The kit button's own padding, height and press transform are
     * taken off so a press does not move the square either.
     */
    .cell {
      position: relative;
      display: grid;
      place-items: center;
      box-sizing: border-box;
      width: 100%;
      height: auto;
      min-height: 0;
      aspect-ratio: 1;
      padding: 0;
      border: 2px solid var(--tpi-border);
      border-radius: var(--tpi-radius-md, 8px);
      background: var(--tpi-bg);
      color: var(--tpi-text);
      font: inherit;
      font-weight: 600;
      transform: none;
    }

    button.cell {
      cursor: pointer;
    }

    button.cell:hover {
      border-color: var(--tpi-primary);
    }

    button.cell:active {
      transform: none;
    }

    button.cell:focus-visible {
      outline: 2px solid var(--tpi-primary);
      outline-offset: 2px;
    }

    .cell.is-answered {
      border-color: var(--tpi-success);
      background: color-mix(in srgb, var(--tpi-success) 14%, var(--tpi-surface));
    }

    /* Second cue besides the color, so answered and pending differ without perceiving it. */
    .answered-mark {
      position: absolute;
      top: 1px;
      right: 1px;
      display: flex;
      color: var(--tpi-success);
    }

    /* Passed in a sequential navigation: the same box, with a dashed border, and no way back. */
    .cell.is-fixed {
      border-style: dashed;
      color: var(--tpi-text-secondary);
    }

    /* Where the student is: a blue outline on a light blue fill, not a solid block. */
    .cell.is-current {
      border-color: var(--tpi-primary);
      background: color-mix(in srgb, var(--tpi-primary) 12%, var(--tpi-surface));
      color: var(--tpi-primary);
    }

    /* Narrow screens: the squares go in one strip above the question. */
    @media (width < 768px) {
      .question-nav {
        grid-template-columns: auto minmax(0, 1fr) auto;
        align-items: center;
        gap: 0.5rem 0.75rem;
      }

      .grid {
        grid-auto-columns: 2.5rem;
        grid-auto-flow: column;
        grid-template-columns: none;
        overflow-x: auto;
        padding-block: 2px;
      }

      .nav-hint {
        display: none;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttemptQuestionNavComponent {
  readonly items = input.required<readonly AttemptNavItem[]>();
  /** The question on screen, from 0. */
  readonly current = input.required<number>();
  /** Whether the student can jump to any question. */
  readonly free = input(true);

  readonly go = output<number>();

  /** How many questions have their whole answer, for the count under the grid. */
  readonly answered = computed(() => this.items().filter(item => item.answered).length);

  protected label(index: number, item: AttemptNavItem): string {
    if (index === this.current()) return 'theoretical.attempt.nav.current';
    if (item.fixed) return 'theoretical.attempt.nav.fixed';
    return item.answered ? 'theoretical.attempt.nav.answered' : 'theoretical.attempt.nav.pending';
  }
}
