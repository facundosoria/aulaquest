import type { HelpTopic } from '../../core/ui/help-hint/help-hint.models';

/**
 * Help topics for concepts explained in roadmap screens and dialogs.
 * The texts live in the i18n dictionaries.
 * The evidence behind each text is documented in `help-sources.ts`.
 */
export const ROADMAP_HELP_TOPICS: Readonly<
  Record<'nodeName' | 'requirementsPicker' | 'combineRequirements' | 'multipleRoadmaps', HelpTopic>
> = {
  nodeName: {
    id: 'nodeName',
    titleKey: 'roadmap.help.nodeName.title',
    stepKeys: [
      'roadmap.help.nodeName.step1',
      'roadmap.help.nodeName.step2',
      'roadmap.help.nodeName.step3',
    ],
    staffKey: 'roadmap.help.nodeName.staff',
  },
  requirementsPicker: {
    id: 'requirementsPicker',
    titleKey: 'requirementsPicker.help.requirements.title',
    stepKeys: [
      'requirementsPicker.help.requirements.step1',
      'requirementsPicker.help.requirements.step2',
      'requirementsPicker.help.requirements.step3',
    ],
    staffKey: 'requirementsPicker.help.requirements.staff',
  },
  combineRequirements: {
    id: 'combineRequirements',
    titleKey: 'requirementsPicker.help.combine.title',
    stepKeys: [
      'requirementsPicker.help.combine.step1',
      'requirementsPicker.help.combine.step2',
      'requirementsPicker.help.combine.step3',
    ],
    staffKey: 'requirementsPicker.help.combine.staff',
  },
  multipleRoadmaps: {
    id: 'multipleRoadmaps',
    titleKey: 'courseRoadmaps.help.multiple.title',
    stepKeys: ['courseRoadmaps.help.multiple.step1', 'courseRoadmaps.help.multiple.step2'],
  },
};
