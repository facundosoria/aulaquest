import type { HelpSources } from '../../../../core/ui/help-hint/help-hint.models';
import type { ADMIN_DASHBOARD_HELP_TOPICS } from './help-topics';

/** Slice path of the dashboard shell. */
const SLICE = '2026-PIV-TPI-FE:src/app/features/admin/slices/07-admin-dashboard-shell';

/** Admin dashboard home template. */
const DASHBOARD_HOME = `${SLICE}/admin-dashboard-home.component.html`;

/** Teacher panel service for student academic risk. */
const TEACHER_SERVICE =
  '2026-PIV-TPI-FE:src/app/features/admin/slices/16-teacher-panel/data-access/teacher-panel.service.ts';

/** Attention items builder. */
const ATTENTION_QUEUE = `${SLICE}/data-access/attention.ts`;

/** Admin audit service. */
const AUDIT_SERVICE =
  '2026-PIV-TPI-FE:src/app/features/admin/slices/11-admin-audit/data-access/admin-audit.service.ts';

/** KPI dashboard service for CSAT metrics. */
const KPI_SERVICE =
  '2026-PIV-TPI-FE:src/app/features/admin/slices/15-kpi-dashboard/data-access/kpi-dashboard.service.ts';

/** Backoffice ingestion status service. */
const STATUS_SERVICE = `${SLICE}/data-access/backoffice-status.service.ts`;

/** Approved reviewer following backoffice guide. */
const OWNER = 'defined by the module team (Group 06, Backoffice), 2026-10-24';

export const ADMIN_DASHBOARD_HELP_SOURCES: Readonly<
  Record<keyof typeof ADMIN_DASHBOARD_HELP_TOPICS, HelpSources>
> = {
  academicRisk: [`${TEACHER_SERVICE} (L85-90)`, `${DASHBOARD_HOME} (L42-59, L154-278)`, OWNER],
  attentionQueue: [`${ATTENTION_QUEUE} (L80-140)`, `${DASHBOARD_HOME} (L87-111)`, OWNER],
  recentChanges: [`${AUDIT_SERVICE} (L69-77)`, `${DASHBOARD_HOME} (L113-149)`, OWNER],
  courseSatisfaction: [`${KPI_SERVICE} (L76-89)`, `${DASHBOARD_HOME} (L283-330)`, OWNER],
  dataFreshness: [
    `${STATUS_SERVICE} (sources, sourcesNeedingAttention)`,
    '2026-PIV-TPI-FE:src/app/features/admin/slices/06-ingestion-monitor/data-access/ingestion-guidance.ts (SOURCE_STATUS_GUIDE, sourceNeedsAttention)',
    `${DASHBOARD_HOME} (freshness block)`,
    'rewritten with the sync fix of 2026-11-06: the overview reads the data monitor overview',
  ],
};
