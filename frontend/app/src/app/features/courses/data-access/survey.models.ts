/**
 * Types of questions supported by the academic evaluation survey.
 */
export type SurveyQuestionType =
  'SCALE_UTN_STANDARD' | 'SCALE_NPS_1_10' | 'SCALE_IMPORTANCE' | 'SCALE_FREQUENCY' | 'TEXT';

/**
 * Types of sections in the survey form.
 */
export type SurveySectionType =
  'GENERAL' | 'PER_PROFESSOR' | 'STUDENT_SELF_ASSESSMENT' | 'COMMENTS';

/**
 * Summary of a pending survey blocking student progression.
 */
export interface PendingSurvey {
  surveyId: string;
  cohortId: string;
  subjectName: string;
  title: string;
  description: string;
  /** Instant the cohort was archived; the backend can send it empty. */
  archivedAt?: string | null;
}

/**
 * Professor summary assigned to the cohort for per-professor evaluations.
 */
export interface ProfessorSummary {
  professorId: string;
  role: string;
  institutionalEmail: string;
}

/**
 * Question representation within a section.
 */
export interface FormQuestion {
  questionId: string;
  questionText: string;
  questionType: SurveyQuestionType;
  required: boolean;
  orderIndex: number;
  availableOptions: string[];
}

/**
 * Section grouping questions in the evaluation form.
 */
export interface FormSection {
  sectionId: string;
  title: string;
  description: string;
  sectionType: SurveySectionType;
  orderIndex: number;
  questions: FormQuestion[];
}

/**
 * Complete academic evaluation form response ready for rendering.
 */
export interface EvaluationFormResponse {
  surveyId: string;
  cohortId: string;
  subjectName: string;
  title: string;
  description: string;
  professors: ProfessorSummary[];
  sections: FormSection[];
}

/**
 * Individual answer submitted by the student.
 */
export interface AnswerSubmission {
  questionId: string;
  targetProfessorId?: string | null;
  selectedOption?: string | null;
  numericValue?: number | null;
  textValue?: string | null;
}

/**
 * Payload submitted by the student to complete the survey.
 */
export interface SubmitSurveyRequest {
  answers: AnswerSubmission[];
}
