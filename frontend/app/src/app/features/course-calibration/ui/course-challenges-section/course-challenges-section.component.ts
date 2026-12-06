import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { Router } from '@angular/router';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericEmptyState,
  GenericIcon,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { AppDateTimePipe } from '../../../../core/format';
import { TOrPipe, TPipe } from '../../../../core/i18n';
import { CourseChallengesCalibrationService } from '../../data-access/course-challenges-api';
import { CourseChallengeRow, toChallengeRows } from '../../data-access/course-challenges.models';

/**
 * "Desafíos del curso" of the calibration hub: each challenge with whose calibration grades it
 * (the course's, its own, or frozen since the first attempt), the notice that the course rubric is
 * newer (KD7) and the way in to the assistant for that challenge. It only reads and navigates: it
 * never changes a calibration by itself.
 */
@Component({
  selector: 'app-course-challenges-section',
  imports: [
    GenericBadge,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericEmptyState,
    GenericIcon,
    GenericSkeleton,
    AppDateTimePipe,
    TOrPipe,
    TPipe,
  ],
  templateUrl: './course-challenges-section.component.html',
  styleUrl: './course-challenges-section.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseChallengesSectionComponent {
  private readonly router = inject(Router);
  private readonly api = inject(CourseChallengesCalibrationService);

  readonly courseId = input.required<string>();
  /** The hub of the course: the assistant lives under it. */
  readonly hubLink = input.required<readonly string[]>();
  /** Without write access the entry is shown but not offered. */
  readonly canAuthor = input(true);

  private readonly calibrations = this.api.challengesResource(() => this.courseId());
  private readonly titles = this.api.titlesResource(() => this.courseId());

  readonly loading = computed(() => !this.calibrations.value() && !this.calibrations.error());
  readonly failed = computed(() => !!this.calibrations.error() && !this.calibrations.value());
  readonly rows = computed<CourseChallengeRow[]>(() =>
    toChallengeRows(this.calibrations.value()?.challenges ?? [], this.titles.value() ?? new Map()),
  );

  /** Asks the server again after a failure. */
  retry(): void {
    this.calibrations.reload();
  }

  /** @param row the challenge to calibrate: opens the assistant on it */
  openAssistant(row: CourseChallengeRow): void {
    void this.router.navigate([...this.hubLink(), 'assistant'], {
      queryParams: { challengeId: row.challengeId },
    });
  }
}
