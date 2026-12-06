import type { HelpSources } from '../../../../core/ui/help-hint/help-hint.models';
import type { INGESTION_MONITOR_HELP_TOPICS } from './help-topics';

/** Backend service that computes the period counts, the error rate and the state of each source. */
const MONITOR_SERVICE =
  'tpi-backoffice@feature/tema-12-ingestion-monitor-observability:src/main/java/ar/edu/utn/frc/tup/p4/reporting/services/impl/IngestionMonitorServiceImpl.java';

/** States and their order of precedence, as the backend documents them. */
const SOURCE_STATUS =
  'tpi-backoffice@feature/tema-12-ingestion-monitor-observability:src/main/java/ar/edu/utn/frc/tup/p4/reporting/dtos/ingestion/IngestionSourceStatus.java';

/** Failures table and the rule that recovers a failure (V57). */
const FAILURE_MIGRATION =
  'tpi-backoffice@feature/tema-12-ingestion-monitor-observability:src/main/resources/db/migration/V57__reporting_ingestion_failure.sql';

/** Page of the screen: the refresh every 10 seconds, skipped while the tab is hidden. */
const PAGE =
  '2026-PIV-TPI-FE@feature/tema-12-ingestion-monitor-observability:src/app/features/admin/slices/06-ingestion-monitor/pages/ingestion-monitor-page/ingestion-monitor-page.component.ts';

/**
 * The first definitions were approved by the module team (2026-10-22); these texts replace them
 * for the period monitor and need the same review before they merge.
 */
const OWNER =
  'rewritten for the period monitor (V57), 2026-10-28; pending review by the screen owner';

/**
 * Evidence behind the text of each help. Only the spec and the documentation read this file, so
 * nothing here travels in the bundle. The type asks for one entry per topic of
 * `INGESTION_MONITOR_HELP_TOPICS` and each entry for at least one source: a help without evidence
 * does not compile.
 */
export const INGESTION_MONITOR_HELP_SOURCES: Readonly<
  Record<keyof typeof INGESTION_MONITOR_HELP_TOPICS, HelpSources>
> = {
  dataMonitor: [
    `${MONITOR_SERVICE} (overview, errorRate)`,
    FAILURE_MIGRATION,
    `${PAGE} (MONITOR_REFRESH_MS, startPolling)`,
    OWNER,
  ],
  sourceStates: [`${MONITOR_SERVICE} (status)`, SOURCE_STATUS, OWNER],
};
