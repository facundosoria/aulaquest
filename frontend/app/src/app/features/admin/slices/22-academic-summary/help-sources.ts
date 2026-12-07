import type { HelpSources } from '../../../../core/ui/help-hint/help-hint.models';
import type { ACADEMIC_SUMMARY_HELP_TOPICS } from './help-topics';

/**
 * Sources verifying the help definitions for Academic Summary.
 */
export const ACADEMIC_SUMMARY_HELP_SOURCES: Readonly<
  Record<keyof typeof ACADEMIC_SUMMARY_HELP_TOPICS, HelpSources>
> = {
  academicSummary: [
    'docs/plans/admin-academic-summary-plan.md',
    'src/app/features/admin/slices/22-academic-summary/pages/academic-summary-page/academic-summary-page.component.html',
    'defined for el equipo del módulo Admin Backoffice Academic Summary, 2026-11-01',
  ],
};
