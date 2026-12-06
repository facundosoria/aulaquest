import type { I18nPort } from '../../../core/i18n';
import { tabForCategory } from './notification-filter-tabs';

/** Dictionary prefix of the category names: `notifications.categories.<CODE>`. */
export const CATEGORY_KEY_PREFIX = 'notifications.categories.';

/**
 * Display name of a notification category in the active language.
 * Categories an admin creates at runtime have no dictionary entry; they show the
 * Spanish label the backend sends. Reads the active language, so a `computed` that
 * calls it re-evaluates when the language changes.
 */
export function categoryLabel(i18n: I18nPort, code: string, defaultLabel: string): string {
  i18n.lang();
  const key = `${CATEGORY_KEY_PREFIX}${code}`;
  return i18n.has(key) ? i18n.t(key) : defaultLabel;
}

/**
 * One of the seven short names: Calificaciones, Desafíos, Alertas, Mensajes, Tienda, Comunidad,
 * Sistema. Mensajes is not a filter tab, but a message request or group invitation still wears it.
 */
export function filterTabLabel(i18n: I18nPort, code: string | null | undefined): string {
  i18n.lang();
  return i18n.t(`notifications.filters.tabs.${tabForCategory(code)}`);
}
