import type { HelpSources } from '../../../../core/ui/help-hint/help-hint.models';
import type { PARAMETER_HISTORY_HELP_TOPICS } from './help-topics';

/** Each version on screen: its number, "Vigente" on the newest, when, the reason, who and the change. */
const HISTORY_LIST =
  '2026-PIV-TPI-FE@1b357741:src/app/features/admin/slices/04-parameter-history/ui/parameter-history-list/parameter-history-list.component.html';

/** One row per saved version of a parameter. */
const HISTORY_TABLE =
  'tpi-backoffice@d3b04d89:src/main/resources/db/migration/V7__global_parameter_history.sql';

/** Data is never hard deleted, and every seeded parameter starts its history. */
const NO_HARD_DELETE = 'tpi-backoffice@d3b04d89:AGENTS.md';

/** The definitions were written and approved by the owner of the screen. */
const OWNER = 'defined by the module team (Group 06, Backoffice), 2026-10-22';

/**
 * Evidence behind the text of each help. Only the spec and the documentation read this file, so
 * nothing here travels in the bundle. The type asks for one entry per topic of
 * `PARAMETER_HISTORY_HELP_TOPICS` and each entry for at least one source: a help without evidence
 * does not compile.
 */
export const PARAMETER_HISTORY_HELP_SOURCES: Readonly<
  Record<keyof typeof PARAMETER_HISTORY_HELP_TOPICS, HelpSources>
> = {
  versionHistory: [
    `${HISTORY_LIST} (L6-20, L37-38)`,
    `${HISTORY_TABLE} (L5)`,
    `${NO_HARD_DELETE} (L255-257)`,
    OWNER,
  ],
};
