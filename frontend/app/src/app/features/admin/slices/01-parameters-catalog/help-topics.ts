import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/**
 * Help of the parameter catalog (HC-05): one beside the page heading (catalog or systemCatalog)
 * and one beside the validation rules of the creation drawer. The difficulties and levels of the
 * edit drawer have their own help in slice 02, which owns that drawer. The texts live in the
 * `admin.backoffice.parameters.help.*` dictionaries. The evidence behind each text is in
 * `help-sources.ts`, which only the spec reads, so it does not travel in the bundle.
 */
export const PARAMETER_CATALOG_HELP_TOPICS: Readonly<
  Record<'catalog' | 'systemCatalog' | 'validationRules', HelpTopic>
> = {
  catalog: {
    id: 'catalog',
    titleKey: 'admin.backoffice.parameters.help.catalog.title',
    stepKeys: [
      'admin.backoffice.parameters.help.catalog.step1',
      'admin.backoffice.parameters.help.catalog.step2',
      'admin.backoffice.parameters.help.catalog.step3',
    ],
    staffKey: 'admin.backoffice.parameters.help.catalog.staff',
  },
  systemCatalog: {
    id: 'systemCatalog',
    titleKey: 'admin.backoffice.parameters.help.systemCatalog.title',
    stepKeys: [
      'admin.backoffice.parameters.help.systemCatalog.step1',
      'admin.backoffice.parameters.help.systemCatalog.step2',
    ],
    staffKey: 'admin.backoffice.parameters.help.systemCatalog.staff',
  },
  validationRules: {
    id: 'validationRules',
    titleKey: 'admin.backoffice.parameters.help.validationRules.title',
    stepKeys: [
      'admin.backoffice.parameters.help.validationRules.step1',
      'admin.backoffice.parameters.help.validationRules.step2',
    ],
    staffKey: 'admin.backoffice.parameters.help.validationRules.staff',
  },
};
