import type { HelpSources } from '../../../core/ui/help-hint/help-hint.models';

import type { PRACTICAL_REVIEW_HELP_TOPICS } from './help-topics';

const ROOT = '2026-PIV-TPI-FE@f547d95c8:src/app/features/challenges/practical-review';
const OWNER = 'defined by the requesting user, 2026-10-19; Spanish and English explicitly approved';

/** Sources checked in the working tree based on the cited commit; never imported by UI code. */
export const PRACTICAL_REVIEW_HELP_SOURCES: Readonly<
  Record<keyof typeof PRACTICAL_REVIEW_HELP_TOPICS, HelpSources>
> = {
  grade: [
    `${ROOT}/ui/review-metrics/review-metrics.component.ts (Metric inputs and metrics; working tree)`,
    `${ROOT}/data-access/attempt-feedback.rules.ts (qualityOf and dimensionRows)`,
    OWNER,
  ],
  review: [
    `${ROOT}/pages/practical-review-page/practical-review-page.component.html (ready, hidden and notCorrected views; working tree)`,
    `${ROOT}/data-access/attempt-feedback.rules.ts (resultGate)`,
    OWNER,
  ],
  technicalRubric: [
    '2026-PIV-TPI-FE@2f5f9e1e8:src/app/features/challenges/practical-review/ui/rubric-used/rubric-used.component.html (lines 11–50; verified in code)',
    'defined by the requesting user, 2026-10-19; Spanish explicitly approved and English translation authorized',
  ],
  aiEvaluation: [
    'tpi-practical-challenge@9c5b42c:docs/app_doc/student-ai-evaluation.md (lines 29–45; verified in doc)',
    '2026-PIV-TPI-FE@2f5f9e1e8:src/app/features/challenges/practical-review/ui/ai-evaluation/ai-evaluation.component.html (working tree; verified in code)',
    'defined by the requesting user, 2026-10-19; Spanish explicitly approved and English translation authorized',
  ],
};
