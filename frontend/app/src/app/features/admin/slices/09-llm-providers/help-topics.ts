import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/**
 * Help topics of Administración › LLM › Proveedores, behind the "i" beside the title (one per
 * scope, the platform, a course or the teacher's own keys) and beside the protected keys status.
 */
export const LLM_PROVIDERS_HELP_TOPICS = {
  global: {
    id: 'providers-global',
    titleKey: 'admin.llm.providers.title',
    stepKeys: [
      'admin.llm.providers.help.global.step1',
      'admin.llm.providers.help.global.step2',
      'admin.llm.providers.help.global.step3',
    ],
    staffKey: 'admin.llm.providers.help.global.staff',
  },
  course: {
    id: 'providers-course',
    titleKey: 'admin.llm.providers.courseTitle',
    stepKeys: ['admin.llm.providers.courseLede', 'admin.llm.providers.courseBudget'],
    staffKey: 'admin.llm.providers.courseStaff',
  },
  mine: {
    id: 'providers-mine',
    titleKey: 'admin.llm.providers.mineTitle',
    stepKeys: ['admin.llm.providers.mineLede', 'admin.llm.providers.mineNote'],
    staffKey: 'admin.llm.providers.mineStaff',
  },
  vault: {
    id: 'providers-vault',
    titleKey: 'admin.llm.providers.secure.label',
    stepKeys: [
      'admin.llm.providers.help.vault.step1',
      'admin.llm.providers.help.vault.step2',
      'admin.llm.providers.help.vault.step3',
    ],
    staffKey: 'admin.llm.providers.help.vault.staff',
  },
} as const satisfies Record<string, HelpTopic>;
