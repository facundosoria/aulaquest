import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/** General capture guidance complements, rather than replaces, the per-event explanations. */
export const EVIDENCE_HELP_TOPICS: Readonly<Record<'capture' | 'reviewMarks', HelpTopic>> = {
  capture: {
    id: 'attemptEvidenceCapture',
    titleKey: 'evidencePanel.help.capture.title',
    stepKeys: [
      'evidencePanel.help.capture.step1',
      'evidencePanel.help.capture.step2',
      'evidencePanel.help.capture.step3',
    ],
    staffKey: 'evidencePanel.help.capture.staff',
  },
  reviewMarks: {
    id: 'attemptReviewMarks',
    titleKey: 'evidencePanel.review.marks.title',
    stepKeys: ['evidencePanel.help.reviewMarks.step1', 'evidencePanel.help.reviewMarks.step2'],
    staffKey: 'evidencePanel.help.reviewMarks.staff',
  },
};

/** Approved one-panel field explanations; these deliberately have no step navigation. */
export const EVIDENCE_REVIEW_FIELD_HELP = {
  motive: {
    titleKey: 'evidencePanel.review.marks.motive',
    bodyKey: 'evidencePanel.help.reviewFields.motive',
  },
  severity: {
    titleKey: 'evidencePanel.review.marks.severity',
    bodyKey: 'evidencePanel.help.reviewFields.severity',
  },
  rationale: {
    titleKey: 'evidencePanel.review.marks.rationale',
    bodyKey: 'evidencePanel.help.reviewFields.rationale',
  },
} as const;
