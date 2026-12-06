import type { HelpTopic } from '../../core/ui/help-hint/help-hint.models';

/** Ids of the calibration help topics, the same as their keys in `calibrationFlow.help`. */
export type CalibrationHelpId =
  | 'calibration'
  | 'criteria'
  | 'caseCount'
  | 'weight'
  | 'description'
  | 'template'
  | 'start'
  | 'prompt'
  | 'external'
  | 'levels'
  | 'score'
  | 'cases'
  | 'launch'
  | 'history'
  | 'newCases'
  | 'maxToPass'
  | 'maxError';

const STEPS: Record<CalibrationHelpId, 1 | 2> = {
  calibration: 2,
  criteria: 2,
  caseCount: 2,
  weight: 2,
  description: 2,
  template: 2,
  start: 2,
  prompt: 2,
  external: 2,
  levels: 2,
  score: 2,
  cases: 2,
  launch: 1,
  history: 2,
  newCases: 2,
  maxToPass: 2,
  maxError: 2,
};

const topic = (id: CalibrationHelpId): HelpTopic => {
  const base = `calibrationFlow.help.${id}`;
  return {
    id,
    titleKey: `${base}.title`,
    stepKeys: STEPS[id] === 1 ? [`${base}.step1`] : [`${base}.step1`, `${base}.step2`],
  };
};

/**
 * Help of each concept of the calibration screens (the "i" beside a title). The texts are the
 * drafts of Lucas Quevedo Jaime's prototype; each one is reviewed and approved by a person (see
 * `docs/skills/help-hint`). The evidence is in `help-sources.ts`, which only the spec reads.
 */
export const CALIBRATION_HELP: Readonly<Record<CalibrationHelpId, HelpTopic>> = Object.fromEntries(
  (Object.keys(STEPS) as CalibrationHelpId[]).map(id => [id, topic(id)]),
) as Record<CalibrationHelpId, HelpTopic>;
