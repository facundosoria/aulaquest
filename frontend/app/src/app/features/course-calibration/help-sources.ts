import type { HelpSources } from '../../core/ui/help-hint/help-hint.models';
import type { CalibrationHelpId } from './help-topics';

/** The prototype the flow was designed with, where each help text was drafted. */
const PROTOTYPE =
  'defined by the module team (Servicio de LLM / Inteligencia Artificial), prototype https://claude.ai/artifact/5g8nhYGYzmgsgymxGQU7yE, 2026-10-31';

/** The backend rules each text describes. */
const CONTRACT = 'tpi-llm@b29079ed7:docs/contracts/llm-service.openapi.yaml (rubric-authoring)';
const CALIBRATION = 'tpi-llm:docs/contracts/llm-service.openapi.yaml (calibrations, PAR-14)';

/**
 * Evidence behind the text of each help. Only the spec reads this file, so nothing here travels in
 * the bundle. One entry per topic: a help without a source does not compile.
 */
export const CALIBRATION_HELP_SOURCES: Readonly<Record<CalibrationHelpId, HelpSources>> = {
  calibration: [PROTOTYPE, CALIBRATION],
  criteria: [PROTOTYPE, CONTRACT],
  caseCount: [PROTOTYPE, CONTRACT],
  weight: [PROTOTYPE, CONTRACT],
  description: [PROTOTYPE, CONTRACT],
  template: [PROTOTYPE],
  start: [PROTOTYPE],
  prompt: [PROTOTYPE, CONTRACT],
  external: [PROTOTYPE, CONTRACT],
  levels: [PROTOTYPE, CONTRACT],
  score: [PROTOTYPE],
  cases: [PROTOTYPE, CONTRACT],
  launch: [PROTOTYPE],
  history: [PROTOTYPE, CALIBRATION],
  newCases: [PROTOTYPE],
  maxToPass: [CALIBRATION],
  maxError: [CALIBRATION],
};
