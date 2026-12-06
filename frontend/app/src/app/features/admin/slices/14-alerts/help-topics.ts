import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/**
 * Help of the alerts screen, beside the page heading: what a threshold is, how often the enabled
 * ones are measured, how the optional duration delays an alert, and when an alert is Activa or
 * Inactiva. It replaces the line under the heading. The texts live in the `admin.alerts.help.*`
 * dictionaries. The evidence behind the text is in `help-sources.ts`, which only the spec reads,
 * so it does not travel in the bundle.
 */
export const ALERTS_HELP_TOPICS: Readonly<Record<'alertsAndThresholds', HelpTopic>> = {
  alertsAndThresholds: {
    id: 'alertsAndThresholds',
    titleKey: 'admin.alerts.help.alertsAndThresholds.title',
    stepKeys: [
      'admin.alerts.help.alertsAndThresholds.step1',
      'admin.alerts.help.alertsAndThresholds.step2',
      'admin.alerts.help.alertsAndThresholds.step3',
    ],
    staffKey: 'admin.alerts.help.alertsAndThresholds.staff',
  },
};
