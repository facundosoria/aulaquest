import { I18nPort } from '../../../../core/i18n';

import { PlanIssue } from './grading-plan-draft';

/**
 * The sentence for an issue, in our own words: the backend text never reaches the screen. A backend
 * issue uses the agreed text of its validation code; a client issue its own key.
 */
export function planIssueText(i18n: I18nPort, issue: PlanIssue): string {
  if (issue.key === 'server') {
    const byCode = `errors.validation.byCode.${issue.code}`;
    return i18n.t(
      i18n.has(byCode) ? byCode : 'rubricAuthoring.gradingPlan.validation.server',
      issue.params,
    );
  }
  return i18n.t(`rubricAuthoring.gradingPlan.validation.${issue.key}`, issue.params);
}
