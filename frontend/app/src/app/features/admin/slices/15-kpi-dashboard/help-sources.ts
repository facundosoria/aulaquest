import type { HelpSources } from '../../../../core/ui/help-hint/help-hint.models';
import type { KPI_DASHBOARD_HELP_TOPICS } from './help-topics';

/** Document that explains the CSAT formulas, the states and the PAR-18 threshold. */
const CSAT_DOC = 'tpi-backoffice@d3b04d894:docs/Privacy/CSAT-PRIVACIDAD-Y-FORMULAS.md';

/** Seed of PAR-18, the minimum number of answers to show the percentages (5 by default). */
const PAR18_SEED =
  'tpi-backoffice@d3b04d894:src/main/resources/db/migration/V2__global_parameter.sql';

/** Backend rule that adds up the platform view: only the courses whose values are shown. */
const PLATFORM_AGGREGATOR =
  'tpi-backoffice@d3b04d894:src/main/java/ar/edu/utn/frc/tup/p4/reporting/services/kpi/PlatformCsatAggregator.java';

/** Screen the definitions were checked against, at the commit they were read from. */
const SCREEN = '2026-PIV-TPI-FE@2bbec9659:src/app/features/admin/slices/15-kpi-dashboard';

/** Template of the page: labels of the four cards and the distribution with the condition that hides it. */
const PAGE_HTML = `${SCREEN}/pages/kpi-dashboard-page/kpi-dashboard-page.component.html`;

/** Format of the values: a hidden value is drawn as a dash. */
const KPI_FORMAT = '2026-PIV-TPI-FE@2bbec9659:src/app/features/admin/utils/kpi-format.util.ts';

/** The definitions were written and approved by the owner of the screen. */
const OWNER = 'defined by the module team (Group 06, Backoffice), 2026-10-21, revised 2026-10-22';

/** The anonymity wording of the third step replaced the notice that sat above the cards. */
const ANONYMITY_OWNER =
  'anonymity wording defined by the module team (Group 06, Backoffice), 2026-10-28';

/** Backend NPS calculation and privacy rules for counts, PAR-18 threshold, and platform rollup. */
const NPS_BE =
  'tpi-backoffice@7ca6bb96aa:src/main/java/ar/edu/utn/frc/tup/p4/reporting/services/kpi';

/** Frontend NPS model and chart points builder. */
const NPS_FE = '2026-PIV-TPI-FE@1c0dc17687:src/app/features/admin/slices/15-kpi-dashboard';

/** Approval record for the NPS distribution help text. */
const NPS_OWNER = 'defined by the module team (Group 06, Architect), 2026-11-16';

/**
 * Evidence behind the text of each help. Only the spec and the documentation read this file, so
 * nothing here travels in the bundle. The type asks for one entry per topic of
 * `KPI_DASHBOARD_HELP_TOPICS` and each entry for at least one source: a help without evidence
 * does not compile.
 */
export const KPI_DASHBOARD_HELP_SOURCES: Readonly<
  Record<keyof typeof KPI_DASHBOARD_HELP_TOPICS, HelpSources>
> = {
  satisfactionKpis: [
    `${CSAT_DOC} (L13-17, L23-31, L58-71, L94-104, L124, L135-137)`,
    `${PAR18_SEED} (L37)`,
    `${PLATFORM_AGGREGATOR} (L19-23, L41-44)`,
    `${PAGE_HTML} (L134-152)`,
    `${KPI_FORMAT} (L1-12)`,
    OWNER,
    ANONYMITY_OWNER,
  ],
  starDistribution: [`${CSAT_DOC} (L104)`, `${PAGE_HTML} (L155-176)`, OWNER],
  npsDistribution: [
    `${NPS_BE}/NpsCounts.java (L41-66)`,
    `${NPS_BE}/CsatKpiCalculator.java (L58-72, L143-165)`,
    `${NPS_BE}/PlatformCsatAggregator.java (L39-56)`,
    `${NPS_FE}/data-access/csat-kpi.models.ts (L32-50)`,
    `${NPS_FE}/pages/kpi-dashboard-page/kpi-dashboard-page.component.ts (L69-73, L212-238)`,
    `${NPS_FE}/pages/kpi-dashboard-page/kpi-dashboard-page.component.html (L211-224)`,
    NPS_OWNER,
  ],
};
