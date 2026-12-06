/** Calibration status of a course, as projected from the calibration engine. */
export type CalibrationStatus = 'NO_CALIBRADA' | 'EN_PROCESO' | 'APROBADA';

/** Projected lifecycle status of a course. */
export type ProjectedCourseStatus = 'DRAFT' | 'ACTIVE' | 'CLOSED';

/**
 * Projected calibration state of a course, as exposed by
 * `GET /api/notifications/admin/courses/{courseId}/calibration-status`.
 */
export interface CourseCalibration {
  /** Affected course. */
  courseId: string;
  /** Calibration status. */
  status: CalibrationStatus;
  /** Last measured deviation percentage; null when never measured. */
  lastDeviationScore: number | null;
  /** Moment the calibration was approved; null while unapproved. */
  approvedAt: string | null;
  /** Docente that approved the calibration; null while unapproved. */
  approvedByDocenteId: string | null;
  /** Projected course lifecycle status. */
  courseStatus: ProjectedCourseStatus;
  /** Projected start date. */
  startsAt: string | null;
  /** Docente titular of the course. */
  titularDocenteId: string | null;
  /** Last projection refresh. */
  updatedAt: string;
}
