import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/**
 * Help topics for concepts explained in the chest editor wizard.
 * Texts live in `marketplace.chests.editor.help.*` translation dictionaries.
 */
export const CHEST_EDITOR_HELP_TOPICS = {
  showProbabilities: {
    id: 'showProbabilities',
    titleKey: 'marketplace.chests.editor.help.showProbabilities.title',
    stepKeys: [
      'marketplace.chests.editor.help.showProbabilities.step1',
      'marketplace.chests.editor.help.showProbabilities.step2',
    ],
  },
  purchaseLimit: {
    id: 'purchaseLimit',
    titleKey: 'marketplace.chests.editor.help.purchaseLimit.title',
    stepKeys: [
      'marketplace.chests.editor.help.purchaseLimit.step1',
      'marketplace.chests.editor.help.purchaseLimit.step2',
      'marketplace.chests.editor.help.purchaseLimit.step3',
    ],
  },
  prizes: {
    id: 'prizes',
    titleKey: 'marketplace.chests.editor.help.prizes.title',
    stepKeys: [
      'marketplace.chests.editor.help.prizes.step1',
      'marketplace.chests.editor.help.prizes.step2',
      'marketplace.chests.editor.help.prizes.step3',
    ],
  },
  rarities: {
    id: 'rarities',
    titleKey: 'marketplace.chests.editor.help.rarities.title',
    stepKeys: [
      'marketplace.chests.editor.help.rarities.step1',
      'marketplace.chests.editor.help.rarities.step2',
      'marketplace.chests.editor.help.rarities.step3',
    ],
  },
} as const satisfies Record<string, HelpTopic>;
