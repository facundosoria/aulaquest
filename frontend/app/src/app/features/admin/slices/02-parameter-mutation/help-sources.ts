import type { HelpSources } from '../../../../core/ui/help-hint/help-hint.models';
import type { PARAMETER_MUTATION_HELP_TOPICS } from './help-topics';

/** Parameters whose options grow with the + button, and the level curve among them. */
const VALUE_DRAFT =
  '2026-PIV-TPI-FE@6396c24b:src/app/features/admin/slices/02-parameter-mutation/data-access/parameter-value-draft.ts';

/** Base difficulties of PAR-01 and PAR-02, and the ten levels of the curve. */
const VALUE_VALIDATOR =
  '2026-PIV-TPI-FE@6396c24b:src/app/features/admin/slices/02-parameter-mutation/data-access/parameter-value.validator.ts';

/** A new difficulty that grants less XP than a base one asks for confirmation before saving. */
const CHANGE_REVIEW =
  '2026-PIV-TPI-FE@6396c24b:src/app/features/admin/slices/02-parameter-mutation/data-access/parameter-change-review.ts';

/** Names of PAR-01, PAR-02 and PAR-09. */
const DEFINITIONS =
  'tpi-backoffice@d3b04d89:src/main/resources/db/migration/V35__parameter_definitions.sql';

/** The definitions were written and approved by the owner of the screen. */
const OWNER = 'defined by the module team (Group 06, Backoffice), 2026-10-22';

/**
 * Evidence behind the text of each help. Only the spec and the documentation read this file, so
 * nothing here travels in the bundle. The type asks for one entry per topic of
 * `PARAMETER_MUTATION_HELP_TOPICS` and each entry for at least one source: a help without evidence
 * does not compile.
 */
export const PARAMETER_MUTATION_HELP_SOURCES: Readonly<
  Record<keyof typeof PARAMETER_MUTATION_HELP_TOPICS, HelpSources>
> = {
  difficultiesAndLevels: [
    `${VALUE_DRAFT} (L18-21)`,
    `${VALUE_VALIDATOR} (L35-42)`,
    `${CHANGE_REVIEW} (L34)`,
    `${DEFINITIONS} (L42-76)`,
    OWNER,
  ],
};
