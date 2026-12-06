import { Signal, computed } from '@angular/core';

import type { I18nPort } from '../../../../../core/i18n';

import { StudentActivitySummary } from '../../../data-access/reports.models';

import {
  ATTENTION_LIST_SIZE,
  AttentionRowView,
  studentsNeedingAttention,
  toAttentionRows,
} from './teacher-panel.attention';
import { StudentIdentity } from './teacher-panel.models';
import { sameIds } from './teacher-panel.view';

/** What the attention state reads from the page that owns it. */
export interface AttentionStateSources<T extends StudentActivitySummary> {
  /** Every student of the panel on screen. */
  students: () => readonly T[];
  /** Accounts looked up so far, by student id. */
  identities: () => ReadonlyMap<string, StudentIdentity>;
  /** Student ids of the page of the table on screen; empty while the table is not drawn. */
  visibleStudentIds: () => readonly string[];
  /**
   * Whether the account of a student is still being looked up: asked for and not answered yet.
   * Read inside a signal, so it may read the signals of the lookup. Nobody looking anything up by
   * default.
   */
  namePending?: (studentId: string) => boolean;
  /** Id of the table row of a student: the student, or on the platform the course and the student. */
  rowIdOf: (student: T) => string;
  /**
   * Course of a student in words, for the panel of the whole platform, where a student has a row
   * per course. Empty (the default) inside one course.
   */
  courseOf?: (student: T) => string;
  i18n: I18nPort;
  /**
   * Current instant in milliseconds, `Date.now()` by default. It is read each time the students
   * change and the list is worked out again; time passing on its own recomputes nothing.
   */
  now?: () => number;
}

/** The students who need attention, as the page and its attention block read them. */
export interface AttentionState {
  /** How many students need attention, listed in the block or not. */
  total: Signal<number>;
  /** Rows of the block: the most urgent students, named once users-service answered. */
  rows: Signal<AttentionRowView[]>;
  /**
   * Ids of the students the block lists that are not on the page of the table on screen, whose
   * accounts the table does not ask for. With no page on screen (the table is not drawn because a
   * filter or the search matches nobody, or it has not been drawn yet) that is every one of them:
   * nobody else would ask for their names.
   */
  idsOffThePage: Signal<string[]>;
  /** True while the account of some student the block lists is still being looked up. */
  namesPending: Signal<boolean>;
}

/**
 * State of the attention block of the teacher panel, kept out of the page: who needs attention
 * (rule in `teacher-panel.attention.ts`), the rows the block lists and the students whose name
 * still has to be looked up. It only derives signals, so it can be built anywhere and tested
 * without a TestBed.
 *
 * @param sources what it reads from the page; every one is read lazily, inside a signal
 */
export function createAttentionState<T extends StudentActivitySummary>(
  sources: AttentionStateSources<T>,
): AttentionState {
  const now = sources.now ?? ((): number => Date.now());
  const namePending = sources.namePending ?? ((): boolean => false);

  const all = computed(() => studentsNeedingAttention(sources.students(), now()));
  const top = computed(() => all().slice(0, ATTENTION_LIST_SIZE));

  return {
    total: computed(() => all().length),
    rows: computed(() => {
      sources.i18n.lang();
      return toAttentionRows(
        top(),
        sources.identities(),
        sources.i18n,
        sources.rowIdOf,
        sources.courseOf,
      );
    }),
    // Compared by content, like the ids of the page: a refresh that leaves the same students
    // does not run the lookup again.
    idsOffThePage: computed(
      () => {
        const onThePage = new Set(sources.visibleStudentIds());
        return top()
          .map(item => item.student.studentId)
          .filter(id => !onThePage.has(id));
      },
      { equal: sameIds },
    ),
    namesPending: computed(() => top().some(item => namePending(item.student.studentId))),
  };
}
