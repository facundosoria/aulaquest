import { Signal, effect, linkedSignal, untracked } from '@angular/core';

import { cohortParticipantName } from '../../../courses/data-access/cohort-groups.models';
import { CohortGroupsService } from '../../../courses/data-access/cohort-groups.service';

/** Upper bound of roster pages walked for one cohort, so a wrong `totalPages` cannot loop. */
export const MAX_ROSTER_PAGES = 50;

/**
 * Names of every student of a cohort, by user id. Roadmap answers the progress with student ids
 * and Courses pages its roster, so one page is not an index of the cohort: this walks all the
 * pages, one after the other, and the map grows as they arrive. Call it in an injection context.
 */
export function cohortRosterNames(
  courses: CohortGroupsService,
  cohortId: () => string | undefined,
): Signal<ReadonlyMap<string, string>> {
  const page = linkedSignal({ source: cohortId, computation: () => 0 });
  const names = linkedSignal({
    source: cohortId,
    computation: (): ReadonlyMap<string, string> => new Map(),
  });
  const roster = courses.listStudents(cohortId, page, () => '');

  effect(() => {
    const response = roster.hasValue() ? roster.value() : undefined;
    if (!response) return;

    const merged = new Map(untracked(names));
    for (const participant of response.content ?? []) {
      if (participant.userId) merged.set(participant.userId, cohortParticipantName(participant));
    }
    names.set(merged);

    const next = untracked(page) + 1;
    if (next < (response.totalPages ?? 1) && next < MAX_ROSTER_PAGES) page.set(next);
  });

  return names.asReadonly();
}
