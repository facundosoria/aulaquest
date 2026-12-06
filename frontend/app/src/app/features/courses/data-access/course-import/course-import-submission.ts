import type { CreateCourseCohortRequest } from '../course-cohort.models';

import type { CourseImportDocument, ImportSubject } from './course-import.schema';

/**
 * What the cohort modal emits when a teacher creates a course from an imported document: the
 * document, the subject (an existing course base, or the document's subject to create) and the
 * cohort payload the form's submit built, with the reviewed edits.
 */
export interface CourseImportSubmission {
  readonly document: CourseImportDocument;
  /** Existing course base picked by the user, or the document's subject to be created with the course. */
  readonly subject: { readonly id: string } | { readonly create: ImportSubject };
  /**
   * The cohort the form built. When `subject` is `create`, `courseBaseId` is empty and must not be
   * sent: `buildCourseImportRequest` leaves it out.
   */
  readonly cohort: CreateCourseCohortRequest;
  /**
   * Whether the challenges are published and their nodes enabled when the import runs (the review
   * switch, on by default). Left out means yes.
   */
  readonly publishChallenges?: boolean;
  /**
   * Files delivered with the document, uploaded to their pending sections once the import stops.
   * Left out or empty means none.
   */
  readonly files?: readonly File[];
}
