import type { HelpTopic } from '../../../core/ui/help-hint/help-hint.models';

/**
 * Help of the challenge lives policy, shared by the node editor and the creation wizard (K-06):
 * when a life is consumed, how a recovery challenge gives it back and what happens with no lives.
 * The texts live in the `entityEditor.livesHelp.*` dictionaries.
 */
export const LIVES_POLICY_HELP: HelpTopic = {
  id: 'livesPolicy',
  titleKey: 'entityEditor.livesHelp.title',
  stepKeys: [
    'entityEditor.livesHelp.step1',
    'entityEditor.livesHelp.step2',
    'entityEditor.livesHelp.step3',
  ],
};
