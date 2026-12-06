import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/**
 * Help of the history of a parameter (HC-06): one beside the page heading, in place of the line
 * that described the screen. The side panel of the catalog shows the same list, but the kit draws
 * its title, so it gets no help. The texts live in the `admin.backoffice.parameters.history.help.*`
 * dictionaries. The evidence behind each text is in `help-sources.ts`, which only the spec reads,
 * so it does not travel in the bundle.
 */
export const PARAMETER_HISTORY_HELP_TOPICS: Readonly<Record<'versionHistory', HelpTopic>> = {
  versionHistory: {
    id: 'versionHistory',
    titleKey: 'admin.backoffice.parameters.history.help.versionHistory.title',
    stepKeys: [
      'admin.backoffice.parameters.history.help.versionHistory.step1',
      'admin.backoffice.parameters.history.help.versionHistory.step2',
      'admin.backoffice.parameters.history.help.versionHistory.step3',
    ],
    staffKey: 'admin.backoffice.parameters.history.help.versionHistory.staff',
  },
};
