import type { HelpTopic } from '../../core/ui/help-hint/help-hint.models';

/**
 * Help topics for concepts on the ranking screen (e.g. promotion requirements).
 * The texts live in the `ranking.help.*` translation dictionaries.
 */
export const RANKING_HELP_TOPICS: Readonly<Record<'promo', HelpTopic>> = {
  promo: {
    id: 'promo',
    titleKey: 'ranking.help.promo.title',
    stepKeys: ['ranking.help.promo.step1', 'ranking.help.promo.step2', 'ranking.help.promo.step3'],
    staffKey: 'ranking.help.promo.staff',
  },
};
