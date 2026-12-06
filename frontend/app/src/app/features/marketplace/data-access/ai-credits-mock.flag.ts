import { InjectionToken } from '@angular/core';

import { environment } from '../../../../environments/environment';
import { I18nPort } from '../../../core/i18n';
import { BaseTemplate } from './catalog-manage.models';

/**
 * Whether the publish form offers a mock AI credits template while tpi-market keeps
 * `market.ai-credits.enabled` off and does not list the real one. It reads
 * `environment.aiCreditsMockEnabled`; a spec provides its own value.
 */
export const AI_CREDITS_MOCK_ENABLED = new InjectionToken<boolean>('AI_CREDITS_MOCK_ENABLED', {
  providedIn: 'root',
  factory: (): boolean => environment.aiCreditsMockEnabled,
});

/** Id of `tpl-ai-credits` as tpi-market seeds it (`V36__ai_credits.sql`); the mock reuses it. */
export const AI_CREDITS_MOCK_TEMPLATE_ID = 'tpl-ai-credits';

/**
 * Copy of `tpl-ai-credits` as tpi-market seeds it, with the name and description in the language
 * of the session.
 * @param i18n translator of the page
 * @returns the mock template
 */
export function aiCreditsMockTemplate(i18n: I18nPort): BaseTemplate {
  return {
    templateId: AI_CREDITS_MOCK_TEMPLATE_ID,
    itemType: 'AI_CREDITS',
    name: i18n.t('marketplace.manage.aiCreditsMock.name'),
    description: i18n.t('marketplace.manage.aiCreditsMock.description'),
    icon: 'brain',
    defaultCoinPrice: 250,
    parameters: [],
    defaultConfiguration: { creditsQuantity: 50 },
  };
}

/**
 * Whether the mock is the AI credits template on offer: it is on and tpi-market lists none. A real
 * `tpl-ai-credits` has the same id as the mock, so the id alone cannot tell them apart.
 * @param templates the templates tpi-market answered
 * @param mockEnabled value of `AI_CREDITS_MOCK_ENABLED`
 * @returns true when the form offers the mock
 */
export function aiCreditsMockListed(templates: BaseTemplate[], mockEnabled: boolean): boolean {
  return mockEnabled && !templates.some(template => template.itemType === 'AI_CREDITS');
}

/**
 * Adds the mock AI credits template when the mock is on and tpi-market listed none.
 * @param templates the templates tpi-market answered
 * @param mockEnabled value of `AI_CREDITS_MOCK_ENABLED`
 * @param i18n translator of the page, for the copy of the mock
 * @returns the same list, or the list plus the mock template
 */
export function withAiCreditsMock(
  templates: BaseTemplate[],
  mockEnabled: boolean,
  i18n: I18nPort,
): BaseTemplate[] {
  return aiCreditsMockListed(templates, mockEnabled)
    ? [...templates, aiCreditsMockTemplate(i18n)]
    : templates;
}
