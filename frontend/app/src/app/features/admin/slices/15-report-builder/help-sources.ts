import type { HelpSources } from '../../../../core/ui/help-hint/help-hint.models';
import type { REPORT_BUILDER_HELP_TOPICS } from './help-topics';

/** Backend of the dynamic reports, at the commit the definitions were read. */
const BE = 'tpi-backoffice@75412b86:src/main/java/ar/edu/utn/frc/tup/p4/reporting';

/** Survey metrics of the engine, at the commit of the merge that brought them (tpi-backoffice#324). */
const ENGINE =
  'tpi-backoffice@e61be326:src/main/java/ar/edu/utn/frc/tup/p4/reporting/services/dynamic/engine';

/** Limits of the engine: 7 to 180 days, 30 by default, days in the Córdoba time zone. */
const ENGINE_PROPERTIES = `${BE}/services/dynamic/engine/ReportEngineProperties.java`;

/** Period of a run: both ends included, refused when out of the limits. */
const PERIOD_RESOLVER = `${BE}/services/dynamic/engine/ReportPeriodResolver.java`;

/** A saved template is private to its owner. */
const TEMPLATE = `${BE}/entities/ReportTemplate.java`;

/** Endpoints of the templates: only the owner reads or changes one. */
const TEMPLATE_CONTROLLER = `${BE}/controllers/dynamic/ReportTemplateController.java`;

/** Screen code, at the commit the definitions were checked against. */
const FE = '2026-PIV-TPI-FE@76a79545a:src/app/features/admin';

/** Limits the form checks before running, the same as the engine's. */
const DATE_RANGE = `${FE}/utils/date-range.util.ts`;

/** Messages of the form when the period breaks a limit. */
const VALIDATION = `${FE}/slices/15-report-builder/data-access/report-config.validation.ts`;

/** Only an ADMIN may leave the course on every course. */
const PAGE = `${FE}/slices/15-report-builder/pages/report-builder-page/report-builder-page.component.ts`;

/** Names of the dimensions a report can be grouped by. */
const MODELS = `${FE}/slices/15-report-builder/data-access/report-builder.models.ts`;

/** The definitions were written and approved by the person who implements the screen's help. */
const OWNER = 'defined by the module team (Group 06, Backoffice), 2026-10-22';

/**
 * Evidence behind the text of each help. Only the spec and the documentation read this file, so
 * nothing here travels in the bundle. The type asks for one entry per topic of
 * `REPORT_BUILDER_HELP_TOPICS` and each entry for at least one source: a help without evidence
 * does not compile.
 */
export const REPORT_BUILDER_HELP_SOURCES: Readonly<
  Record<keyof typeof REPORT_BUILDER_HELP_TOPICS, HelpSources>
> = {
  reportBuilder: [
    `${ENGINE_PROPERTIES} (L28-38)`,
    `${PERIOD_RESOLVER} (L41-74)`,
    `${TEMPLATE} (L22)`,
    `${TEMPLATE_CONTROLLER} (L127, L165, L197)`,
    `${DATE_RANGE} (L8-15, L49-56)`,
    `${VALIDATION} (L26-28)`,
    `${PAGE} (L85-86)`,
    `${MODELS} (L25, L58-63)`,
    OWNER,
  ],
  surveyMetrics: [
    `${ENGINE}/SurveyQueryStrategy.java (L36-60)`,
    `${ENGINE}/MetricRules.java (L106-107, L122-125)`,
    'drafted from the code above and shown to the person on screen; approved by the module team (Group 06, Backoffice), 2026-11-04',
  ],
};
