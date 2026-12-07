import type { HelpSources } from '../../../../core/ui/help-hint/help-hint.models';
import type { AUTO_GRADING_HELP_TOPICS } from './help-topics';

/** Document the definitions rest on, at the commit they were checked against. */
const DOC = 'tpi-sandbox@77b60bd5:doc-sandbox/arquitectura/11-frontend-configuracion-desafios.md';

/** The same document at the commit the test card helps (HU-8.4) were checked against. */
const CARDS_DOC =
  'tpi-sandbox@8b54b7ca:doc-sandbox/arquitectura/11-frontend-configuracion-desafios.md';

/** Sandbox API sources of the test card helps (HU-8.4). */
const API = 'tpi-sandbox@8b54b7ca:api/src/main/java/ar/edu/utn/frc/tup/p4';

/** The definitions were reviewed and approved by the owner of the topic. */
const OWNER = 'defined by the module team (el equipo del módulo), 2026-10-19';

/** Owner of the test card helps (HU-8.4). */
const CARDS_OWNER = 'defined by the module team (el equipo del módulo), 2026-10-22';
/** The same owner asked for these two on 2026-10-21. */
const OWNER_LATER = 'requested by the module team (el equipo del módulo), 2026-10-21';

/**
 * Evidence behind the text of each help. Only the spec and the documentation read this file, so
 * nothing here travels in the bundle. The type asks for one entry per topic and each entry for at
 * least one source: a help without evidence does not compile.
 */
export const AUTO_GRADING_HELP_SOURCES: Readonly<
  Record<keyof typeof AUTO_GRADING_HELP_TOPICS, HelpSources>
> = {
  profile: [`${DOC} (L258, section 4, row "Perfil")`, OWNER],
  tests: [
    `${CARDS_DOC} (L95-99, section 2.3)`,
    `${API}/grading/domain/config/GradingConfigValidator.java (L14, L46)`,
    CARDS_OWNER,
  ],
  scoring: [
    `${API}/grading/domain/scoring/ScoreCalculator.java (L287-297)`,
    `${API}/grading/domain/config/ScoringMode.java (L8-12)`,
    CARDS_OWNER,
  ],
  visibility: [
    `${CARDS_DOC} (L110-116, section 2.5)`,
    `${API}/executions/adapter/controller/SuiteVisibilityIndex.java`,
    CARDS_OWNER,
  ],
  id: [
    `${API}/grading/domain/config/GradingSuite.java (L15, L143)`,
    `${API}/grading/domain/config/GradingSuiteListChecker.java (L61)`,
    `${API}/executions/adapter/controller/SuiteResponse.java (L16)`,
    CARDS_OWNER,
  ],
  classMethods: [
    `${CARDS_DOC} (L97-98, section 2.3)`,
    '2026-PIV-TPI-FE@6fc4d54f4:src/app/features/challenges/practical-challenges/auto-grading/ui/class-methods-selector/class-methods-selector.component.html',
    CARDS_OWNER,
  ],
  importFile: [
    '2026-PIV-TPI-FE@85369af0af:src/app/features/challenges/practical-challenges/auto-grading/data-access/import/parse-import.ts (fields per row, optional id, ref updates instead of duplicating)',
    'moved from the import panel text (autoGrading.listTools.importModal.help) as written before this change',
  ],
  limits: [`${DOC} (section 4, row "Límites de Ejecución")`, OWNER_LATER],
  target: [
    `${DOC} (section 3.3 and section 4, row "Destino de Ejecución (CI)": the assignment locks once real student submissions exist)`,
    OWNER_LATER,
  ],
};
