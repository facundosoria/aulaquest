import type { HelpSources } from '../../../../core/ui/help-hint/help-hint.models';
import type { PARAMETER_CATALOG_HELP_TOPICS } from './help-topics';

/** The Backoffice owns every global parameter, the other modules read them, changes go forward. */
const OWNERSHIP = 'tpi-backoffice@d3b04d89:AGENTS.md';

/** Keys and names of the parameters, and the optional validation rules of a definition. */
const DEFINITIONS =
  'tpi-backoffice@d3b04d89:src/main/resources/db/migration/V35__parameter_definitions.sql';

/** First table of the parameters, with one row per key. */
const PARAMETER_TABLE =
  'tpi-backoffice@d3b04d89:src/main/resources/db/migration/V2__global_parameter.sql';

/** Minimum and maximum for numbers, JSON rules for structures, nothing for the other types. */
const CREATE_DRAWER =
  '2026-PIV-TPI-FE@6396c24b:src/app/features/admin/slices/01-parameters-catalog/ui/parameter-create-drawer/parameter-create-drawer.component.html';

/** Backend implementation enforcing platform scope overrides */
const SERVICE_IMPL =
  'tpi-backoffice@d3b04d89:src/main/java/ar/edu/utn/frc/tpi/backoffice/services/impl/GlobalParameterServiceImpl.java';

/** Dynamic parameter contract definition §6.4 */
const DYNAMIC_CONTRACT = 'tpi-backoffice@d3b04d89:CONTRATOS_PARAMETROS_DINAMICOS.md';

/** The definitions were written and approved by the owner of the screen. */
const OWNER = 'defined by the module team (Group 06, Backoffice), 2026-10-22';
const SYSTEM_OWNER =
  'defined by the module team (Group 06, Backoffice), 2026-11-04';

/**
 * Evidence behind the text of each help. Only the spec and the documentation read this file, so
 * nothing here travels in the bundle. The type asks for one entry per topic of
 * `PARAMETER_CATALOG_HELP_TOPICS` and each entry for at least one source: a help without evidence
 * does not compile.
 */
export const PARAMETER_CATALOG_HELP_SOURCES: Readonly<
  Record<keyof typeof PARAMETER_CATALOG_HELP_TOPICS, HelpSources>
> = {
  catalog: [`${OWNERSHIP} (L149-164)`, PARAMETER_TABLE, `${DEFINITIONS} (L42-76)`, OWNER],
  systemCatalog: [`${SERVICE_IMPL} (L541-544)`, `${DYNAMIC_CONTRACT} (§6.4)`, SYSTEM_OWNER],
  validationRules: [`${CREATE_DRAWER} (L114-153)`, `${DEFINITIONS} (L20)`, OWNER],
};
