import { EffectVerdict, RunEffect } from './calibration.models';

/** One side of the comparison, ready to print. */
export interface EffectSide {
  /** The mean error against the teacher's reference, in points. */
  distance: number;
  /** The share of scores at the level of the reference, 0 to 100; null without anchors. */
  agreementPercent: number | null;
}

/** What the package did to the evaluator, as the teacher reads it. */
export interface EffectView {
  verdict: EffectVerdict;
  /** The package is not changing the evaluator (no effect, or it moves it away). Warns, never blocks. */
  warns: boolean;
  withPackage: EffectSide;
  withoutPackage: EffectSide;
  /** Points of distance the package won (positive: closer to the teacher) or lost (negative). */
  gain: number;
}

/**
 * @param effect the effect the server measured for a run, when it did
 * @returns the effect ready for the screen, or null when the run did not measure it (older runs,
 *   institutional runs, or the measurement turned off)
 */
export function effectViewOf(effect: RunEffect | null | undefined): EffectView | null {
  if (!effect) return null;
  return {
    verdict: effect.verdict,
    warns: effect.verdict !== 'ACERCA',
    withPackage: sideOf(effect.with),
    withoutPackage: sideOf(effect.without),
    gain: -effect.difference,
  };
}

function sideOf(measurement: RunEffect['with']): EffectSide {
  const agreement = measurement.level_agreement;
  return {
    distance: measurement.distance,
    agreementPercent:
      agreement === undefined || agreement === null ? null : Math.round(agreement * 100),
  };
}
