import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  input,
  output,
  viewChild,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericButton, GenericButtonStyle, GenericTitle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

/**
 * What the closing screen says when the time is up with SUBMIT or CLOSE:
 * - `closingSubmit` / `closingClose`: the engine is closing the attempt, nothing to press yet.
 * - `confirming`: the result has not arrived (still open, or the request failed); it can be asked again.
 * - `delivered`: the engine handed the attempt in; `underReview` and `graded` add what is pending.
 * - `noAnswers`: handed in with nothing saved; the notice comes projected.
 * - `closed`: the engine closed the attempt without a submission (CLOSE).
 */
export type DeadlineClosurePhase =
  | 'closingSubmit'
  | 'closingClose'
  | 'confirming'
  | 'delivered'
  | 'underReview'
  | 'graded'
  | 'noAnswers'
  | 'closed';

/** Translation keys of the title and the text of each phase. */
const COPY: Readonly<Record<DeadlineClosurePhase, { title: string; message: string | null }>> = {
  closingSubmit: {
    title: 'theoretical.attempt.deadlineClosure.closingTitle',
    message: 'theoretical.attempt.deadlineClosure.closingSubmit',
  },
  closingClose: {
    title: 'theoretical.attempt.deadlineClosure.closingTitle',
    message: 'theoretical.attempt.deadlineClosure.closingClose',
  },
  confirming: {
    title: 'theoretical.attempt.deadlineClosure.confirmingTitle',
    message: null,
  },
  delivered: {
    title: 'theoretical.attempt.deadlineClosure.deliveredTitle',
    message: null,
  },
  underReview: {
    title: 'theoretical.attempt.deadlineClosure.deliveredTitle',
    message: 'theoretical.attempt.deadlineClosure.underReview',
  },
  graded: {
    title: 'theoretical.attempt.deadlineClosure.deliveredTitle',
    message: null,
  },
  noAnswers: {
    title: 'theoretical.attempt.deadlineClosure.deliveredTitle',
    message: null,
  },
  closed: {
    title: 'theoretical.attempt.deadlineClosure.closedTitle',
    message: 'theoretical.attempt.deadlineClosure.closedText',
  },
};

/**
 * The one screen the student sees when the time is up with SUBMIT or CLOSE: outside the game and
 * the classic questions, with the way out. The page decides the phase and what the screen offers;
 * the content projected in it (the reward, the notice, the summary) comes from the page.
 */
@Component({
  selector: 'app-attempt-deadline-closure',
  imports: [TPipe, RouterLink, GenericButton, GenericButtonStyle, GenericTitle],
  template: `
    <section
      class="closure"
      data-testid="deadline-closure"
      aria-labelledby="deadline-closure-title"
    >
      <generic-title
        #title
        id="deadline-closure-title"
        class="closure-title"
        [level]="1"
        tabindex="-1"
      >
        {{ copy().title | t }}
      </generic-title>
      @if (copy().message; as key) {
        <p class="closure-message" role="status">{{ key | t }}</p>
      }
      <ng-content />
      <div class="closure-actions">
        @if (phase() === 'confirming') {
          <generic-button variant="primary" (click)="retry.emit()">
            {{ 'theoretical.attempt.engineWait.retry' | t }}
          </generic-button>
        }
        @if (canViewResult()) {
          <generic-button variant="primary" (click)="viewResult.emit()">
            {{ 'theoretical.attempt.deadlineClosure.viewResult' | t }}
          </generic-button>
        }
        @if (courseLink(); as link) {
          <a
            genericButton
            [variant]="phase() === 'confirming' || canViewResult() ? 'secondary' : 'primary'"
            [routerLink]="link"
          >
            {{ 'theoretical.attempt.deadlineClosure.backCourse' | t }}
          </a>
        }
        <a
          genericButton
          [variant]="
            courseLink() || phase() === 'confirming' || canViewResult() ? 'secondary' : 'primary'
          "
          [routerLink]="attemptsLink()"
          [queryParams]="attemptsQuery()"
        >
          {{ 'theoretical.attempt.deadlineClosure.backAttempts' | t }}
        </a>
      </div>
    </section>
  `,
  styles: [
    `
      .closure {
        display: grid;
        gap: var(--space-4);
        justify-items: start;
        max-width: 40rem;
        margin: var(--space-6) auto;
        padding: 0 var(--space-4);
      }
      .closure-title:focus {
        outline: none;
      }
      .closure-actions {
        display: flex;
        flex-wrap: wrap;
        gap: var(--space-2);
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttemptDeadlineClosureComponent {
  /** What the screen says now. */
  readonly phase = input.required<DeadlineClosurePhase>();

  /** The course the attempt belongs to, when there is one. */
  readonly courseLink = input<string | null>(null);

  /** The list of the student's attempts (the alternative way out). */
  readonly attemptsLink = input.required<string>();

  /** The query of the list of attempts. */
  readonly attemptsQuery = input<Record<string, string> | null>(null);

  /** Whether "Ver resultado" is offered (a graded attempt whose summary is not open yet). */
  readonly canViewResult = input(false);

  /** Asks the result again, when the wait ran out. */
  readonly retry = output<void>();

  /** Opens the summary of the attempt. */
  readonly viewResult = output<void>();

  private readonly titleBox = viewChild<unknown, ElementRef<HTMLElement>>('title', {
    read: ElementRef,
  });

  protected readonly copy = computed(() => COPY[this.phase()]);

  /** Moves the focus to the title, so a screen reader announces the screen. */
  focus(): void {
    this.titleBox()?.nativeElement.focus();
  }
}
