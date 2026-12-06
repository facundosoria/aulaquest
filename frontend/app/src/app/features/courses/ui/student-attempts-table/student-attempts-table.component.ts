import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericCard,
  GenericIcon,
  GenericIconName,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  CourseGradeChallenge,
  GRADE_SCALE_MAX,
  GradeCellState,
} from '../../data-access/cohort-grades.models';
import { formatGradeScore, gradeCellState } from '../../data-access/cohort-grades.view';

/** Table rows hold primitives only, so pagination is done by the page, never by the table. */
const SINGLE_PAGE = 10_000;

/** One challenge of the student's history, already in words, shared by the table and the cards. */
export interface StudentAttemptsRow {
  id: string;
  title: string;
  icon: GenericIconName | null;
  /** Modality and whether the challenge is mandatory, e.g. "Teórico · Obligatorio". */
  meta: string;
  /** Counted score out of the scale, e.g. "75 / 100", or null while nothing counts. */
  scoreLabel: string | null;
  /** Bare counted score, used to sort the table. */
  score: number | null;
  scoreState: 'passed' | 'failed' | 'neutral';
  state: GradeCellState;
  stateLabel: string;
  /** Attempts used out of the allowed ones, e.g. "2 de 3". */
  attemptsLabel: string;
  /** Experience earned in the challenge, or null when it gave none. */
  xp: number | null;
  /** Coins earned in the challenge, or null when it gave none. */
  coins: number | null;
}

/**
 * The student's challenges laid out like the professor gradebook (G09, row 85 of the pending
 * tasks): one row (or card) per challenge with its counted score, state and attempts, and a
 * detail action that asks the page to open that challenge's attempts in a drawer.
 */
@Component({
  selector: 'app-student-attempts-table',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButtonStyle,
    GenericCard,
    GenericIcon,
    GenericTable,
    GenericTableCell,
    TPipe,
  ],
  templateUrl: './student-attempts-table.component.html',
  styleUrl: './student-attempts-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StudentAttemptsTableComponent {
  private readonly i18n = inject(I18nPort);

  /** Challenges of the current page. */
  readonly challenges = input.required<CourseGradeChallenge[]>();
  /** Cards instead of the table, the same switch the gradebook offers. */
  readonly cards = input(false);
  /** Challenge whose attempts are open in the drawer, or null. */
  readonly selectedChallengeId = input<string | null>(null);

  /** The challenge whose attempts the page must open in the drawer. */
  readonly selectionChange = output<string>();

  protected readonly singlePage = SINGLE_PAGE;

  /** Same rhythm as the gradebook: the name first, the numbers next, the detail action last. */
  protected readonly tableColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      {
        key: 'title',
        header: this.i18n.t('courses.attempts.table.challenge'),
        sortable: true,
        width: '24%',
      },
      { key: 'meta', header: this.i18n.t('courses.attempts.table.type'), width: '18%' },
      {
        key: 'score',
        header: this.i18n.t('courses.attempts.table.score'),
        sortable: true,
        width: '12%',
      },
      { key: 'state', header: this.i18n.t('courses.attempts.table.state'), width: '14%' },
      {
        key: 'xp',
        header: this.i18n.t('courses.attempts.table.xp'),
        sortable: true,
        align: 'center',
        width: '8%',
      },
      {
        key: 'coins',
        header: this.i18n.t('courses.attempts.table.coins'),
        sortable: true,
        align: 'center',
        width: '8%',
      },
      {
        key: 'attempts',
        header: this.i18n.t('courses.attempts.table.attempts'),
        align: 'center',
        width: '16%',
      },
    ];
  });

  /** Every challenge in words, computed once for both layouts. */
  readonly rows = computed<StudentAttemptsRow[]>(() => {
    this.i18n.lang();
    const locale = this.i18n.locale();
    return this.challenges().map(challenge => this.rowOf(challenge, locale));
  });

  protected readonly tableRows = computed<GenericTableRow[]>(() =>
    this.rows().map(row => ({
      id: row.id,
      title: row.title,
      meta: row.meta,
      score: row.score,
      scoreLabel: row.scoreLabel,
      scoreState: row.scoreState,
      state: row.state,
      stateLabel: row.stateLabel,
      attempts: row.attemptsLabel,
      xp: row.xp,
      coins: row.coins,
      icon: row.icon,
    })),
  );

  select(row: GenericTableRow | StudentAttemptsRow): void {
    const id = row['id' as keyof typeof row];
    if (typeof id === 'string' && id) {
      this.selectionChange.emit(id);
    }
  }

  private rowOf(challenge: CourseGradeChallenge, locale: string): StudentAttemptsRow {
    const contentType = challenge.contentType ?? null;
    const state = gradeCellState(challenge);
    const typeLabel = contentType
      ? this.i18n.t('courses.grades.breakdown.type.' + contentType)
      : null;
    const kindLabel =
      challenge.mandatory === null || challenge.mandatory === undefined
        ? null
        : this.i18n.t(
            challenge.mandatory
              ? 'courses.grades.breakdown.mandatory'
              : 'courses.grades.breakdown.optional',
          );
    const formatted = formatGradeScore(challenge.countedScore, locale);
    const xp = challenge.xpReward ?? challenge.xp ?? null;
    const coins = challenge.coinsReward ?? challenge.coins ?? null;
    const extra = challenge.attempts.filter(
      attempt => attempt.category === 'RECOVERY' || attempt.category === 'LLM',
    ).length;
    const used = challenge.attemptsUsed ?? challenge.attempts.length - extra;
    const total = used + (challenge.attemptsLeft ?? 0);
    const extraLabel = extra
      ? this.i18n.t(
          extra === 1
            ? 'courses.attempts.table.extraShortOne'
            : 'courses.attempts.table.extraShortMany',
          { count: extra },
        )
      : null;
    const normalLabel =
      total > 0 ? this.i18n.t('courses.attempts.table.attemptsOf', { used, total }) : String(used);
    return {
      id: challenge.challengeId,
      title: this.titleOf(challenge),
      icon: contentType === 'PRACTICAL' ? 'swords' : contentType === 'THEORETICAL' ? 'book' : null,
      meta: [typeLabel, kindLabel].filter((part): part is string => !!part).join(' · '),
      scoreLabel:
        formatted === null
          ? null
          : this.i18n.t('courses.grades.breakdown.scoreOutOf', {
              score: formatted,
              max: GRADE_SCALE_MAX,
            }),
      score: challenge.countedScore,
      scoreState: state === 'passed' ? 'passed' : state === 'failed' ? 'failed' : 'neutral',
      state,
      stateLabel: this.i18n.t('courses.grades.cell.' + state),
      attemptsLabel: extraLabel
        ? used > 0
          ? `${normalLabel} · ${extraLabel}`
          : extraLabel
        : normalLabel,
      xp: xp !== null && xp > 0 ? xp : null,
      coins: coins !== null && coins > 0 ? coins : null,
    };
  }

  private titleOf(challenge: CourseGradeChallenge): string {
    const title = challenge.title?.trim();
    if (title) return title;
    return this.i18n.t('myAttempts.unknownTitle');
  }
}
