import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericBadge, GenericButtonStyle, GenericDisclosure, GenericIcon } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format';
import { TPipe } from '../../../../../core/i18n';

import { trackingState } from '../../../data-access/submission-tracking.models';
import { ChallengeAttempt } from '../../data-access/attempt-feedback.models';

interface TimelineEntry {
  attempt: ChallengeAttempt;
  current: boolean;
  stateKey: string;
  score: string | null;
  date: string | null;
}

/**
 * Timeline of the student's attempts at the challenge. Every other attempt is a plain link,
 * including pending ones, so the address bar always holds the attempt being read. It never marks which
 * attempt counts: Motor does not expose that.
 */
@Component({
  selector: 'app-attempt-timeline',
  imports: [
    NgTemplateOutlet,
    RouterLink,
    GenericBadge,
    GenericButtonStyle,
    GenericDisclosure,
    GenericIcon,
    TPipe,
  ],
  templateUrl: './attempt-timeline.component.html',
  styleUrl: './attempt-timeline.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttemptTimelineComponent {
  private readonly regional = inject(RegionalFormatService);

  readonly attempts = input.required<readonly ChallengeAttempt[]>();
  readonly currentId = input.required<string>();
  readonly challengeId = input.required<string>();
  readonly courseId = input<string>();
  readonly currentIndex = computed(() => this.entries().findIndex(entry => entry.current));
  readonly selectedEntry = computed<TimelineEntry | undefined>(
    () => this.entries()[this.currentIndex()],
  );
  readonly previousEntry = computed<TimelineEntry | undefined>(
    () => this.entries()[this.currentIndex() - 1],
  );
  readonly nextEntry = computed<TimelineEntry | undefined>(() =>
    this.currentIndex() < 0 ? undefined : this.entries()[this.currentIndex() + 1],
  );

  readonly entries = computed<TimelineEntry[]>(() => {
    return this.attempts().map(attempt => {
      const reference = attempt.completedAt ?? attempt.startedAt;
      const parsed = reference ? new Date(reference) : null;
      return {
        attempt,
        current: attempt.attemptId === this.currentId(),
        stateKey: `submissionTracking.states.${trackingState({
          ...attempt,
          challengeId: this.challengeId(),
          courseId: '',
          studentId: '',
          submittedAt: null,
        })}`,
        score:
          attempt.effectiveScore === null
            ? null
            : this.regional.number(attempt.effectiveScore, '1.0-2'),
        date: parsed && !Number.isNaN(parsed.getTime()) ? this.regional.dateTime(parsed) : null,
      };
    });
  });
}
