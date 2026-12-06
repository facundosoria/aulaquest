import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/**
 * Help of the edit drawer (HC-05): beside "New value to apply", only for the parameters whose
 * options the admin can grow (PAR-01, PAR-02 and the level curve PAR-09). The texts live in the
 * `admin.backoffice.parameters.help.*` dictionaries, next to the ones of the catalog. The evidence
 * behind each text is in `help-sources.ts`, which only the spec reads, so it does not travel in
 * the bundle.
 */
export const PARAMETER_MUTATION_HELP_TOPICS: Readonly<Record<'difficultiesAndLevels', HelpTopic>> =
  {
    difficultiesAndLevels: {
      id: 'difficultiesAndLevels',
      titleKey: 'admin.backoffice.parameters.help.difficultiesAndLevels.title',
      stepKeys: [
        'admin.backoffice.parameters.help.difficultiesAndLevels.step1',
        'admin.backoffice.parameters.help.difficultiesAndLevels.step2',
        'admin.backoffice.parameters.help.difficultiesAndLevels.step3',
      ],
      staffKey: 'admin.backoffice.parameters.help.difficultiesAndLevels.staff',
    },
  };
