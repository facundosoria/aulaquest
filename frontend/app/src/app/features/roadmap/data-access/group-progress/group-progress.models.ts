/** Group (commission) of a course cohort whose progress is shown. */
export interface ProgressGroup {
  id: string;
  name: string;
}

/** Progress of one student inside a group (HU-45, T-45.3). */
export interface GroupStudentProgress {
  studentId: string;
  /** XP of the cohort: the same in every group of the student. */
  xpTotal: number;
  /** Available nodes the student passed, among the ones they see in this group. */
  completedNodes: number;
  /**
   * Available nodes the student sees in this group. It belongs to the student, not to the group:
   * a unit that requires several groups is only seen by the students who are in all of them.
   */
  totalNodes: number;
}

/** Progress of every student of a group, for the teacher. */
export interface GroupProgress {
  group: ProgressGroup;
  totalStudents: number;
  /** Group-wide aggregates; present on Roadmap versions that support paged comparisons. */
  averageProgress?: number;
  averageXp?: number;
  studentsWithoutProgress?: number;
  /** One row per student of the requested page, ordered by XP descending by the server. */
  students: GroupStudentProgress[];
  /** Zero-based page the server returned; absent on an older backend that ignores `page`/`size`. */
  page?: number;
  /** Effective page size; absent on an older backend. */
  size?: number;
  /** Total students of the group across all pages; absent on an older backend. */
  totalElements?: number;
  /** Total pages for the requested size; absent on an older backend. */
  totalPages?: number;
}

/** Successful result of fetching group progress for comparison (HU-45, T-45.10). */
export interface GroupProgressSuccess extends GroupProgress {
  error?: false;
}

/** Failed result of fetching group progress for comparison (HU-45, T-45.10). */
export interface GroupProgressFailure {
  group: ProgressGroup;
  error: true;
}

/** Result of fetching progress for a group in a cohort comparison (HU-45, T-45.10). */
export type GroupProgressResult = GroupProgressSuccess | GroupProgressFailure;
