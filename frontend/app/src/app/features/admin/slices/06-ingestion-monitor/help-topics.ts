import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/**
 * Help of the data monitor: one beside the page heading (what the screen counts and how often it
 * reloads) and one beside the "Fuentes de eventos" heading (the state of each source). The texts
 * live in the `admin.backoffice.ingestion.help.*` dictionaries. The evidence behind each text is in
 * `help-sources.ts`, which only the spec reads, so it does not travel in the bundle.
 */
export const INGESTION_MONITOR_HELP_TOPICS: Readonly<
  Record<'dataMonitor' | 'sourceStates', HelpTopic>
> = {
  dataMonitor: {
    id: 'dataMonitor',
    titleKey: 'admin.backoffice.ingestion.help.dataMonitor.title',
    stepKeys: [
      'admin.backoffice.ingestion.help.dataMonitor.step1',
      'admin.backoffice.ingestion.help.dataMonitor.step2',
      'admin.backoffice.ingestion.help.dataMonitor.step3',
    ],
    staffKey: 'admin.backoffice.ingestion.help.dataMonitor.staff',
  },
  sourceStates: {
    id: 'sourceStates',
    titleKey: 'admin.backoffice.ingestion.help.sourceStates.title',
    stepKeys: [
      'admin.backoffice.ingestion.help.sourceStates.step1',
      'admin.backoffice.ingestion.help.sourceStates.step2',
      'admin.backoffice.ingestion.help.sourceStates.step3',
    ],
    staffKey: 'admin.backoffice.ingestion.help.sourceStates.staff',
  },
};
