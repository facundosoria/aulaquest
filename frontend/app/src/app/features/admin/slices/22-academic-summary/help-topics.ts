import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/**
 * Help topics for the academic summary screen.
 * Texts live in `admin.academicSummary.help.*` dictionaries.
 */
export const ACADEMIC_SUMMARY_HELP_TOPICS: Readonly<Record<'academicSummary', HelpTopic>> = {
  academicSummary: {
    id: 'academicSummary',
    titleKey: 'admin.academicSummary.help.summary.title',
    stepKeys: [
      'admin.academicSummary.help.summary.step1',
      'admin.academicSummary.help.summary.step2',
      'admin.academicSummary.help.summary.step3',
    ],
    staffKey: 'admin.academicSummary.help.summary.staff',
  },
};
