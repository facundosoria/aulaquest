import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/**
 * Help of the audit screen (HC-18): one beside the page heading and one beside the before and
 * after of a change, in its drawer. The texts live in the `admin.backoffice.audit.help.*`
 * dictionaries. Only what the screen shows today is said: the trace and the role always come
 * empty from the parameter history, so they get no help. The evidence behind each text is in
 * `help-sources.ts`, which only the spec reads, so it does not travel in the bundle.
 */
export const ADMIN_AUDIT_HELP_TOPICS: Readonly<Record<'overview' | 'beforeAfter', HelpTopic>> = {
  overview: {
    id: 'overview',
    titleKey: 'admin.backoffice.audit.help.overview.title',
    stepKeys: [
      'admin.backoffice.audit.help.overview.step1',
      'admin.backoffice.audit.help.overview.step2',
      'admin.backoffice.audit.help.overview.step3',
    ],
    staffKey: 'admin.backoffice.audit.help.overview.staff',
  },
  beforeAfter: {
    id: 'beforeAfter',
    titleKey: 'admin.backoffice.audit.help.beforeAfter.title',
    stepKeys: [
      'admin.backoffice.audit.help.beforeAfter.step1',
      'admin.backoffice.audit.help.beforeAfter.step2',
      'admin.backoffice.audit.help.beforeAfter.step3',
    ],
    staffKey: 'admin.backoffice.audit.help.beforeAfter.staff',
  },
};
