import { I18nPort } from '../../../../core/i18n';
import { VpcrBranchRole, VpcrPrPart, VpcrTargetType } from '../data-access/review-challenge.models';

/**
 * What the location line of a comment reads from. The draft the student writes and the comment the
 * service returns differ in nullability only, so both fit this shape.
 */
export interface VpcrCommentLocationSource {
  readonly targetType: VpcrTargetType | null;
  readonly filePath: string | null;
  readonly startLine: number | null;
  readonly endLine: number | null;
  readonly prPart: VpcrPrPart | null;
  readonly branchRole: VpcrBranchRole | null;
}

/**
 * Where a comment points, in words: the file and the range on the modified side, or the part of the
 * pull request it talks about. One definition for the screens that show a review, so the same
 * comment reads the same before and after the student sends it.
 */
export const vpcrCommentLocation = (i18n: I18nPort, comment: VpcrCommentLocationSource): string => {
  if (comment.targetType === 'PR_MESSAGE') {
    const part = comment.prPart
      ? i18n.t(`vpcr.prPart${capitalize(comment.prPart)}`)
      : i18n.t('vpcr.pullRequest');
    const role = comment.branchRole
      ? ` / ${i18n.t(`vpcr.branchRole${capitalize(comment.branchRole)}`)}`
      : '';
    return `${part}${role}`;
  }
  const start = comment.startLine;
  const end = comment.endLine;
  const file = comment.filePath ?? '';
  if (start === null || end === null) return file;
  const range =
    start === end
      ? i18n.t('vpcr.commentLine', { line: start })
      : i18n.t('vpcr.commentRange', { start, end });
  return file ? `${file} · ${range}` : range;
};

// ui-review: capitalize() builds the severity and branch translation keys, not avatar initials
function capitalize(value: string): string {
  return value.charAt(0) + value.slice(1).toLowerCase();
}
