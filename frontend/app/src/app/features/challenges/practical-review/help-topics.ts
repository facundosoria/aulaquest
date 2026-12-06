import type { HelpTopic } from '../../../core/ui/help-hint/help-hint.models';

/** Approved review definitions; source metadata stays in the test-only help-sources file. */
export const PRACTICAL_REVIEW_HELP_TOPICS: Readonly<
  Record<'grade' | 'review' | 'technicalRubric' | 'aiEvaluation', HelpTopic>
> = {
  grade: {
    id: 'practicalReviewGrade',
    titleKey: 'practicalReview.help.grade.title',
    stepKeys: [
      'practicalReview.help.grade.step1',
      'practicalReview.help.grade.step2',
      'practicalReview.help.grade.step3',
    ],
    staffKey: 'practicalReview.help.grade.staff',
  },
  review: {
    id: 'practicalReviewContents',
    titleKey: 'practicalReview.help.review.title',
    stepKeys: [
      'practicalReview.help.review.step1',
      'practicalReview.help.review.step2',
      'practicalReview.help.review.step3',
    ],
    staffKey: 'practicalReview.help.review.staff',
  },
  technicalRubric: {
    id: 'practicalReviewTechnicalRubric',
    titleKey: 'practicalReview.help.technicalRubric.title',
    stepKeys: [
      'practicalReview.help.technicalRubric.step1',
      'practicalReview.help.technicalRubric.step2',
    ],
  },
  aiEvaluation: {
    id: 'practicalReviewAiEvaluation',
    titleKey: 'practicalReview.help.aiEvaluation.title',
    stepKeys: [
      'practicalReview.help.aiEvaluation.step1',
      'practicalReview.help.aiEvaluation.step2',
      'practicalReview.help.aiEvaluation.step3',
    ],
    staffKey: 'practicalReview.help.aiEvaluation.staff',
  },
};
