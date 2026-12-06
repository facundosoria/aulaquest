import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/** Concepts of the auto-grading screen that have a help. */
type AutoGradingHelpTopicId =
  | 'profile'
  | 'limits'
  | 'target'
  | 'tests'
  | 'scoring'
  | 'visibility'
  | 'id'
  | 'classMethods'
  | 'importFile';

/**
 * Help of each concept of the auto-grading screen ("Ejecución y límites" and "2. Pruebas"). The
 * texts live in the `autoGrading.help.*` dictionaries. A concept this feature does not own has no
 * help here. The evidence behind each text is in `help-sources.ts`, which only the spec reads, so
 * it does not travel in the bundle.
 */
export const AUTO_GRADING_HELP_TOPICS: Readonly<Record<AutoGradingHelpTopicId, HelpTopic>> = {
  profile: {
    id: 'profile',
    titleKey: 'autoGrading.help.profile.title',
    stepKeys: ['autoGrading.help.profile.step1', 'autoGrading.help.profile.step2'],
    staffKey: 'autoGrading.help.profile.staff',
  },
  tests: {
    id: 'tests',
    titleKey: 'autoGrading.help.tests.title',
    stepKeys: [
      'autoGrading.help.tests.step1',
      'autoGrading.help.tests.step2',
      'autoGrading.help.tests.step3',
    ],
    staffKey: 'autoGrading.help.tests.staff',
  },
  scoring: {
    id: 'scoring',
    titleKey: 'autoGrading.help.scoring.title',
    stepKeys: ['autoGrading.help.scoring.step1', 'autoGrading.help.scoring.step2'],
    staffKey: 'autoGrading.help.scoring.staff',
  },
  visibility: {
    id: 'visibility',
    titleKey: 'autoGrading.help.visibility.title',
    stepKeys: [
      'autoGrading.help.visibility.step1',
      'autoGrading.help.visibility.step2',
      'autoGrading.help.visibility.step3',
    ],
    staffKey: 'autoGrading.help.visibility.staff',
  },
  id: {
    id: 'id',
    titleKey: 'autoGrading.help.id.title',
    stepKeys: ['autoGrading.help.id.step1', 'autoGrading.help.id.step2'],
    staffKey: 'autoGrading.help.id.staff',
  },
  classMethods: {
    id: 'classMethods',
    titleKey: 'autoGrading.help.classMethods.title',
    stepKeys: [
      'autoGrading.help.classMethods.step1',
      'autoGrading.help.classMethods.step2',
      'autoGrading.help.classMethods.step3',
    ],
    staffKey: 'autoGrading.help.classMethods.staff',
  },
  importFile: {
    id: 'importFile',
    titleKey: 'autoGrading.help.importFile.title',
    stepKeys: [
      'autoGrading.help.importFile.step1',
      'autoGrading.help.importFile.step2',
      'autoGrading.help.importFile.step3',
    ],
    staffKey: 'autoGrading.help.importFile.staff',
  },
  limits: {
    id: 'limits',
    titleKey: 'autoGrading.help.limits.title',
    stepKeys: ['autoGrading.help.limits.step1', 'autoGrading.help.limits.step2'],
    staffKey: 'autoGrading.help.limits.staff',
  },
  target: {
    id: 'target',
    titleKey: 'autoGrading.help.target.title',
    stepKeys: [
      'autoGrading.help.target.step1',
      'autoGrading.help.target.step2',
      'autoGrading.help.target.step3',
    ],
    staffKey: 'autoGrading.help.target.staff',
  },
};
