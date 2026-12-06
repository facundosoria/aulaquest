import { HttpResourceRef } from '@angular/common/http';
import { ResourceRef } from '@angular/core';

import { GroupProgress, GroupProgressResult } from './group-progress.models';

/**
 * Data gateway for the progress of a group (HU-45, T-45.3). Only the teacher who owns the cohort
 * and admins can read it; the server answers 403 to anyone else.
 */
export abstract class GroupProgressDataPort {
  /**
   * Progress of every student of the group, as a reactive query: it asks again when the cohort or
   * the group change (cancelling the request in flight) and stays idle while either is missing.
   * The ranking never uses this filter.
   */
  abstract groupProgress(
    courseCohortId: () => string | undefined,
    groupId: () => string | undefined,
    page: () => number,
    pageSize: () => number,
  ): HttpResourceRef<GroupProgress | undefined>;

  /**
   * Progress of every requested group in parallel for the teacher comparison view (HU-45, T-45.10).
   * Queries all specified groups and isolates failures per group so one failure does not break the rest.
   */
  abstract cohortGroupsProgress(
    courseCohortId: () => string | undefined,
    groupIds: () => readonly string[] | undefined,
  ): ResourceRef<GroupProgressResult[] | undefined>;
}
