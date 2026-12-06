import type { HelpSources } from '../../../../core/ui/help-hint/help-hint.models';
import type { TEACHER_PANEL_HELP_TOPICS } from './help-topics';

/** Code of the Backoffice, at the commit it was read from. */
const BACKOFFICE =
  'tpi-backoffice@75412b86:src/main/java/ar/edu/utn/frc/tup/p4/reporting/services/risk';

/** Rules that put a student at high or medium risk, with the evaluation order. */
const RISK_CLASSIFIER = `${BACKOFFICE}/AcademicRiskClassifier.java`;

/** Default thresholds of the rules (days without activity and failure rates). */
const RISK_PROPERTIES = `${BACKOFFICE}/RiskProperties.java`;

/** Screen the definition was checked against, at the commit it was read from. */
const SCREEN = '2026-PIV-TPI-FE@a622626ee:src/app/features/admin/slices/16-teacher-panel';

/** Heading and subtitle of the page, where the help sits. */
const PAGE_HTML = `${SCREEN}/pages/teacher-panel-page/teacher-panel-page.component.html`;

/** Order by urgency, the risk trend and the words it shows ("First measurement"). */
const PANEL_MODELS = `${SCREEN}/data-access/teacher-panel.models.ts`;

/** The definition was written and approved by the owner of the screen. */
const OWNER = 'defined by the module team (Group 06, Backoffice), 2026-10-22';

/**
 * Evidence behind the text of each help. Only the spec and the documentation read this file, so
 * nothing here travels in the bundle. The type asks for one entry per topic of
 * `TEACHER_PANEL_HELP_TOPICS` and each entry for at least one source: a help without evidence does
 * not compile.
 */
export const TEACHER_PANEL_HELP_SOURCES: Readonly<
  Record<keyof typeof TEACHER_PANEL_HELP_TOPICS, HelpSources>
> = {
  teacherPanel: [
    `${RISK_CLASSIFIER} (L96-148)`,
    `${RISK_PROPERTIES} (L21-58)`,
    `${PAGE_HTML} (L1-8, L99-102)`,
    `${PANEL_MODELS} (L185-196, L206-227)`,
    OWNER,
  ],
};
