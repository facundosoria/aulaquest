import type { HelpSources } from '../../../../core/ui/help-hint/help-hint.models';
import type { ADMIN_DASHBOARDS_HELP_TOPICS } from './help-topics';

/** Service coordinating course metrics, user metrics and accounting balances. */
const DASHBOARD_SERVICE =
  '2026-PIV-TPI-FE@develop:src/app/features/admin/slices/15-admin-dashboards/data-access/admin-dashboards.service.ts';

/** Course catalog model and data contracts. */
const COURSE_CATALOG =
  '2026-PIV-TPI-FE@develop:src/app/features/admin/data-access/admin-course-catalog.service.ts';

/** Identity and user management service. */
const USER_SERVICE =
  '2026-PIV-TPI-FE@develop:src/app/features/admin/data-access/admin-users.service.ts';

/** Main template with header title, tabs, and date filters. */
const DASHBOARD_PAGE =
  '2026-PIV-TPI-FE@develop:src/app/features/admin/slices/15-admin-dashboards/pages/admin-dashboards-page/admin-dashboards-page.component.html';

/** Market contract behind the market figures (coins spent, orders, courses with sales). */
const MARKET_SALES_SUMMARY =
  'tpi-market@develop:src/main/java/ar/edu/utn/frc/tup/p4/dtos/sales/PlatformSalesSummaryDto.java';

/** Approved by user in design alignment. */
const OWNER = 'defined by the module team (Group 06, Architect), 2026-10-26';

/**
 * Evidence behind the text of each help topic in Admin Dashboards.
 * Only tests read this file to ensure zero bundle overhead.
 */
export const ADMIN_DASHBOARDS_HELP_SOURCES: Readonly<
  Record<keyof typeof ADMIN_DASHBOARDS_HELP_TOPICS, HelpSources>
> = {
  overview: [`${DASHBOARD_PAGE} (L1-16)`, `${DASHBOARD_SERVICE} (L1-85)`, OWNER],
  coursesOverview: [`${DASHBOARD_PAGE} (L56-105)`, `${COURSE_CATALOG} (L1-60)`, OWNER],
  usersOverview: [`${DASHBOARD_PAGE} (L108-158)`, `${USER_SERVICE} (L1-80)`, OWNER],
  accountingOverview: [`${DASHBOARD_PAGE} (L161-190)`, `${DASHBOARD_SERVICE} (L80-120)`, OWNER],
  marketOverview: [
    `${DASHBOARD_PAGE} (L476-569)`,
    `${DASHBOARD_SERVICE} (L52-102, L274-293)`,
    `${MARKET_SALES_SUMMARY} (L53-93)`,
    OWNER,
  ],
};
