import { I18nPort } from '../../../core/i18n';

/**
 * Number of prizes of a chest with the right plural ("1 premio", "3 premios").
 * Shared by the list card and row, and by the step editor.
 */
export function chestPrizeCountText(count: number, i18n: I18nPort): string {
  return count === 1
    ? i18n.t('marketplace.chests.manage.list.prizesCountOne')
    : i18n.t('marketplace.chests.manage.list.prizesCountMany', { count });
}

/** Number of chests in the professor listing with the right plural ("1 cofre", "3 cofres"). */
export function chestCountText(count: number, i18n: I18nPort): string {
  return count === 1
    ? i18n.t('marketplace.chests.manage.list.countOne')
    : i18n.t('marketplace.chests.manage.list.countMany', { count });
}
