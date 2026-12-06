import { ApiError } from '../../../../core/models/problem-details.model';
import type { I18nPort } from '../../../../core/i18n';

export type CatalogAddKind = 'provider' | 'model';

const norm = (field: string): string => field.replace(/[-_]/g, '').toLowerCase();

/**
 * Specific text of a 409/422 from adding a provider or a model to the catalog, from the status,
 * `params.max` and the `errors[].field` the backend sends; `null` leaves the generic text.
 */
export function catalogErrorMessage(
  error: unknown,
  i18n: I18nPort,
  kind: CatalogAddKind,
): string | null {
  if (!(error instanceof ApiError)) return null;
  const { status } = error.problem;
  const fields = error.errors.map(e => norm(e.field));
  const t = (key: string, params?: Record<string, string | number>): string =>
    i18n.t(`studentKeys.catalog.error.${key}`, params);

  if (status === 409 && error.code === 'CONFLICT') {
    if (kind === 'provider') return t('providerHost');
    // tpi-llm 4.133.0: `params.scope` says where the repeated model already lives.
    const scope = error.params['scope'];
    if (scope === 'ORGANIZATION') return t('modelDuplicateOrganization');
    if (scope === 'COURSE') return t('modelDuplicateCourse');
    return t('modelDuplicate');
  }
  if (status !== 422) return null;
  const max = error.params['max'];
  if (typeof max === 'number' || typeof max === 'string') return t('limit', { max: String(max) });
  if (fields.includes('baseurl')) return t('providerUrl');
  if (fields.includes('label')) return t('providerLabel');
  if (fields.includes('knownid')) return t('providerKnown');
  if (fields.some(f => f.includes('retention'))) return t('modelRetention');
  if (fields.includes('provider')) return t('modelProvider');
  if (fields.includes('modelid')) return i18n.t('studentKeys.catalog.idInvalid');
  return null;
}
