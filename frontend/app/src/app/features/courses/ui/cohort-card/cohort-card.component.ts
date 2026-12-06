import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericBadge, GenericButton, GenericIcon, ViewMode } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { VisionColorPipe } from '../../../../core/a11y/vision-color.pipe';

import { cohortDisplayName, readCohortSettings } from '../../data-access/cohort-settings.models';
import { CurrentUserIdentity } from '../../data-access/cohort-tutors.util';
import { CohortRole, CohortStatus, CourseCohortItem } from '../../data-access/course-cohort.models';
import { courseTermLabel } from '../../data-access/course-term';

export type CohortCardView = ViewMode | 'summary';

/** Shared with the Vitrinas card, so both screens show the same status badge. */
export interface StatusConfig {
  /** i18n key of the status label. */
  label: string;
  tone: 'success' | 'gold' | 'neutral';
  icon: 'check' | 'clock' | 'folder';
}

export const STATUS_CONFIGS: Record<CohortStatus, StatusConfig> = {
  ACTIVE: {
    label: 'courses.status.ACTIVE',
    tone: 'success',
    icon: 'check',
  },
  DRAFT: {
    label: 'courses.status.DRAFT',
    tone: 'gold',
    icon: 'clock',
  },
  ARCHIVED: {
    label: 'courses.status.ARCHIVED',
    tone: 'neutral',
    icon: 'folder',
  },
};

/**
 * Presentational card component representing a course cohort.
 * Accessible via Tab navigation, screen-reader ready, with semantic status representation.
 */
@Component({
  selector: 'app-cohort-card',
  standalone: true,
  imports: [GenericBadge, GenericButton, GenericIcon, TPipe, VisionColorPipe],
  templateUrl: './cohort-card.component.html',
  styleUrl: './cohort-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortCardComponent {
  private readonly i18n = inject(I18nPort);

  readonly cohort = input.required<CourseCohortItem>();
  readonly currentUser = input<CurrentUserIdentity | null>(null);
  readonly view = input<CohortCardView>('cards');
  /** Whether the card opens Adventure Mode (true) or the course detail (false). */
  readonly opensAdventure = input(false);
  /** Whether the person may create courses, so the card offers to clone this one. */
  readonly canClone = input(false);
  /**
   * Whether the person may clone courses it is not assigned to (an ADMIN with a cohort scope).
   * Courses clones a course only for someone who can write it.
   */
  readonly canCloneAnyCohort = input(false);

  readonly viewCohort = output<CourseCohortItem>();
  readonly manageCohort = output<CourseCohortItem>();
  readonly cloneCohort = output<CourseCohortItem>();
  readonly deleteCohort = output<CourseCohortItem>();
  /** The student/teacher opens this course in Adventure Mode (the 3D roadmap). */
  readonly openRoadmap = output<CourseCohortItem>();

  readonly settings = computed(() => readCohortSettings(this.cohort().settings));
  readonly displayName = computed(() => cohortDisplayName(this.cohort()));
  readonly color = computed(() => this.settings().color);
  readonly period = computed(() =>
    courseTermLabel(this.cohort().startDate, this.cohort().endDate, this.i18n),
  );
  readonly shortDescription = computed<string>(() => {
    return (
      this.cohort().shortDescription ??
      this.settings().shortDescription ??
      this.cohort().courseBaseShortDescription ??
      this.settings().description ??
      ''
    );
  });

  readonly statusInfo = computed<StatusConfig>(() => {
    return STATUS_CONFIGS[this.cohort().status] ?? STATUS_CONFIGS.DRAFT;
  });

  readonly isWriteRole = computed<boolean>(() => {
    const role = this.cohort().professorRole;
    return role === CohortRole.Professor || role === CohortRole.Manager;
  });

  readonly canMutate = this.isWriteRole;

  /** Clone needs both the course creation permission and write access to this course. */
  readonly showClone = computed<boolean>(
    () => this.canClone() && (this.canMutate() || this.canCloneAnyCohort()),
  );

  onCardEnter(event: Event): void {
    if (event.target === event.currentTarget) {
      this.openChosenMode();
    }
  }

  /** The whole card opens the chosen mode, except clicks on its own controls. */
  onCardClick(event: MouseEvent): void {
    const target = event.target as Element | null;
    if (target?.closest('a, button, generic-button, input, select, textarea, [role="dialog"]')) {
      return;
    }
    this.openChosenMode();
  }

  private openChosenMode(): void {
    if (this.opensAdventure()) {
      this.openRoadmap.emit(this.cohort());
    } else {
      this.onViewCohort();
    }
  }

  onViewCohort(): void {
    this.viewCohort.emit(this.cohort());
  }

  onManageCohort(): void {
    if (this.canMutate()) {
      this.manageCohort.emit(this.cohort());
    }
  }

  onCloneCohort(event?: Event): void {
    event?.stopPropagation();
    if (this.showClone()) {
      this.cloneCohort.emit(this.cohort());
    }
  }

  onDeleteCohort(): void {
    if (this.canMutate()) {
      this.deleteCohort.emit(this.cohort());
    }
  }
}
