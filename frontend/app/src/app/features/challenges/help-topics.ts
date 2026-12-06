import type { HelpTopic } from '../../core/ui/help-hint/help-hint.models';

/**
 * Help of each concept on the creation/edition form. The texts live in the `challenges.help.*` dictionaries. The evidence behind each
 * text is in `help-sources.ts`, which only the spec reads, so it does not travel in the bundle.
 */
export const CHALLENGES_HELP_TOPICS: Readonly<
  Record<'challengeForm' | 'challengeTitle' | 'advancedSettings', HelpTopic>
> = {
  challengeForm: {
    id: 'challengeForm',
    titleKey: 'challenges.help.challengeForm.title',
    stepKeys: [
      'challenges.help.challengeForm.step1',
      'challenges.help.challengeForm.step2',
      'challenges.help.challengeForm.step3',
    ],
    staffKey: 'challenges.help.challengeForm.staff',
  },
  challengeTitle: {
    id: 'challengeTitle',
    titleKey: 'challenges.help.challengeTitle.title',
    stepKeys: [
      'challenges.help.challengeTitle.step1',
      'challenges.help.challengeTitle.step2',
      'challenges.help.challengeTitle.step3',
    ],
    staffKey: 'challenges.help.challengeTitle.staff',
  },
  advancedSettings: {
    id: 'advancedSettings',
    titleKey: 'challenges.help.advancedSettings.title',
    stepKeys: [
      'challenges.help.advancedSettings.step1',
      'challenges.help.advancedSettings.step2',
      'challenges.help.advancedSettings.step3',
    ],
    staffKey: 'challenges.help.advancedSettings.staff',
  },
};
