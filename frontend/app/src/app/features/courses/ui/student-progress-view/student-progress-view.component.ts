import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCoinCounter,
  GenericEmptyState,
  GenericGradeBadge,
  GenericProgress,
  GenericSectionCard,
  GenericSkeleton,
  GenericTitle,
  GenericXpBar,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';

/** One number of a summary line: its name and its value, already formatted. */
export interface ProgressFact {
  readonly key: string;
  readonly label: string;
  readonly value: string | number;
}

import { CourseGradeStatus } from '../../data-access/cohort-grades.models';
import { StudentProgressView } from '../../data-access/student-progress.view';
import { Zone } from '../../../ranking/data-access/ranking.models';
import { StudentGradeChallengesComponent } from '../student-grade-challenges/student-grade-challenges.component';

/** Prefix of the texts of this screen in the dictionaries. */
const KEYS = 'dashboard.studentProgress';

/**
 * Read-only "Mi progreso" screen, ordered by what a student asks first: the state of their game
 * (level, XP, streak and map), how the last weeks went (the weekly XP the page projects) and where
 * they stand to pass (grade, attendance and ranking in one card, each with the way to its own
 * tab). Coins and lives are left to the course header for a student; staff, whose header shows
 * their own, see the student's here. Every block keeps its own loading, error and empty state. The
 * page owns the data; this component only draws it and asks for a retry.
 */
@Component({
  selector: 'app-student-progress-view',
  imports: [
    NgTemplateOutlet,
    RouterLink,
    ErrorStateComponent,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCoinCounter,
    GenericEmptyState,
    GenericGradeBadge,
    GenericProgress,
    GenericSectionCard,
    GenericSkeleton,
    GenericTitle,
    GenericXpBar,
    StudentGradeChallengesComponent,
    TPipe,
  ],
  templateUrl: './student-progress-view.component.html',
  styleUrl: './student-progress-view.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StudentProgressViewComponent {
  private readonly i18n = inject(I18nPort);

  /** Accessible XP amount in the current language. */
  readonly xpLabel = (current: number, required: number): string => {
    this.i18n.lang();
    return this.i18n.t(`${KEYS}.level.progress`, { current, required });
  };

  /** Screen model built by the page. */
  readonly view = input.required<StudentProgressView>();

  /** Cohort id used by the links back to the course. */
  readonly cohortId = input.required<string>();

  /**
   * Who is reading. `student` is the own "Mi progreso"; `staff` is a professor reading one
   * student, so the copy is in the third person and the links to the student-only screens go away.
   */
  readonly audience = input<'student' | 'staff'>('student');

  /** Whether the roadmap section is waiting for the user to pick a group. */
  readonly awaitingGroup = input<boolean>(false);

  /** XP of the current week, from the weekly series; `null` while it is unknown. */
  readonly weekXp = input<number | null>(null);

  /** Whether the progress is read by staff about someone else. */
  protected readonly isStaff = computed<boolean>(() => this.audience() === 'staff');

  /** Asks the page to reload every failed section. */
  readonly retry = output<void>();

  /** BCP 47 tag of the active language, for the numbers the kit formats. */
  protected readonly locale = computed<string>(() => this.i18n.locale());

  /**
   * The numbers of the game under the level bar: total XP, the XP of this week when the weekly series
   * has it, and the streak with the best one. Each is left out while its source is not ready.
   */
  protected readonly levelFacts = computed<ProgressFact[]>(() => {
    this.i18n.lang();
    const { level, roadmap, states } = this.view();
    const days = (count: number): string =>
      `${count} ${this.i18n.t(count === 1 ? `${KEYS}.activity.day` : `${KEYS}.activity.days`)}`;
    const items: ProgressFact[] = [];
    if (states.level === 'ready' && level) {
      items.push({
        key: 'totalXp',
        label: this.i18n.t(`${KEYS}.roadmap.xp`),
        value: level.totalXp,
      });
    }
    const weekXp = this.weekXp();
    if (weekXp !== null) {
      items.push({ key: 'weekXp', label: this.i18n.t(`${KEYS}.activity.weekXp`), value: weekXp });
    }
    if (states.roadmap === 'ready' && roadmap) {
      items.push(
        {
          key: 'streak',
          label: this.i18n.t(`${KEYS}.roadmap.streak`),
          value: days(roadmap.currentStreak),
        },
        {
          key: 'bestStreak',
          label: this.i18n.t(`${KEYS}.activity.bestStreak`),
          value: days(roadmap.maxStreak),
        },
      );
    }
    return items;
  });

  /** Grade in numbers: the current score and, once there are challenges, how they went. */
  protected readonly gradeFacts = computed<ProgressFact[]>(() => {
    this.i18n.lang();
    const grade = this.view().grade;
    if (!grade) {
      return [];
    }
    const facts: ProgressFact[] = [];
    if (grade.finalScore !== null) {
      facts.push({
        key: 'score',
        label: this.i18n.t(`${KEYS}.grade.current`),
        value: `${this.decimal().format(grade.finalScore)}%`,
      });
    }
    if (grade.challenges.length > 0) {
      facts.push(
        { key: 'passed', label: this.i18n.t(`${KEYS}.grade.passed`), value: grade.passed },
        { key: 'failed', label: this.i18n.t(`${KEYS}.grade.failed`), value: grade.failed },
        { key: 'pending', label: this.i18n.t(`${KEYS}.grade.pending`), value: grade.pending },
      );
      if (grade.pendingCorrection > 0) {
        facts.push({
          key: 'inCorrection',
          label: this.i18n.t(`${KEYS}.grade.inCorrection`),
          value: grade.pendingCorrection,
        });
      }
    }
    return facts;
  });

  /** Attendance in numbers: the share of classes attended, the absences and the classes held. */
  protected readonly attendanceFacts = computed<ProgressFact[]>(() => {
    this.i18n.lang();
    const attendance = this.view().attendance;
    if (!attendance) {
      return [];
    }
    const facts: ProgressFact[] = [];
    if (attendance.percent !== null) {
      facts.push({
        key: 'percent',
        label: this.i18n.t(`${KEYS}.attendance.percent`),
        value: `${Math.round(attendance.percent)}%`,
      });
    }
    facts.push(
      {
        key: 'absences',
        label: this.i18n.t(`${KEYS}.attendance.absences`),
        value: attendance.absences,
      },
      {
        key: 'classes',
        label: this.i18n.t(`${KEYS}.attendance.classes`),
        value: attendance.classesGiven,
      },
    );
    return facts;
  });

  /** Ranking in numbers: the place, and for staff the percentile they read it by. */
  protected readonly rankingFacts = computed<ProgressFact[]>(() => {
    this.i18n.lang();
    const ranking = this.view().ranking;
    if (!ranking) {
      return [];
    }
    const facts: ProgressFact[] = [
      {
        key: 'position',
        label: this.i18n.t(`${KEYS}.ranking.position`),
        value: this.i18n.t(`${KEYS}.ranking.ofTotal`, {
          position: ranking.position,
          total: ranking.totalEnrolled,
        }),
      },
    ];
    if (this.isStaff()) {
      facts.push({
        key: 'percentile',
        label: this.i18n.t(`${KEYS}.ranking.percentile`),
        value: ranking.percentile,
      });
    }
    return facts;
  });

  /** Numbers with at most one decimal, in the active language. */
  private readonly decimal = computed<Intl.NumberFormat>(
    () => new Intl.NumberFormat(this.i18n.locale(), { maximumFractionDigits: 1 }),
  );

  /** Accessible name of the lives meter. */
  protected readonly livesLabel = computed<string>(() => {
    this.i18n.lang();
    const account = this.view().account;
    return account
      ? this.i18n.t(`${KEYS}.account.livesOf`, { lives: account.lives, max: account.maxLives })
      : '';
  });

  /** i18n key of the grade status. */
  protected gradeStatusKey(status: CourseGradeStatus): string {
    switch (status) {
      case 'APPROVED':
        return `${KEYS}.grade.statusApproved`;
      case 'FAILED':
        return `${KEYS}.grade.statusFailed`;
      case 'IN_PROGRESS':
        return `${KEYS}.grade.statusInProgress`;
      case 'NOT_STARTED':
        return `${KEYS}.grade.statusNotStarted`;
    }
  }

  /** Badge tone of the grade status, from the status family map of the kit. */
  protected gradeStatusTone(
    status: CourseGradeStatus,
  ): 'success' | 'danger' | 'primary' | 'neutral' {
    switch (status) {
      case 'APPROVED':
        return 'success';
      case 'FAILED':
        return 'danger';
      case 'IN_PROGRESS':
        return 'primary';
      case 'NOT_STARTED':
        return 'neutral';
    }
  }

  /** i18n key of the ranking zone. */
  protected zoneKey(zone: Zone): string {
    switch (zone) {
      case 'p90':
        return `${KEYS}.ranking.zoneP90`;
      case 'p10':
        return `${KEYS}.ranking.zoneP10`;
      case 'none':
        return `${KEYS}.ranking.zoneNone`;
    }
  }

  /** Badge tone of the ranking zone: the top is good news, the bottom asks for attention. */
  protected zoneTone(zone: Zone): 'success' | 'gold' | 'neutral' {
    switch (zone) {
      case 'p90':
        return 'success';
      case 'p10':
        return 'gold';
      case 'none':
        return 'neutral';
    }
  }
}
