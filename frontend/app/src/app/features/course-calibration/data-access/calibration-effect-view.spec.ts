import { describe, expect, it } from 'vitest';

import { effectViewOf } from './calibration-effect-view';
import { RunEffect } from './calibration.models';

const effect = (overrides: Partial<RunEffect> = {}): RunEffect => ({
  with: { distance: 3, level_agreement: 0.75 },
  without: { distance: 8.5, level_agreement: 0.5 },
  difference: -5.5,
  verdict: 'ACERCA',
  ...overrides,
});

describe('effectViewOf', () => {
  it('is null when the run did not measure the effect', () => {
    expect(effectViewOf(undefined)).toBeNull();
    expect(effectViewOf(null)).toBeNull();
  });

  it('reads a package that gets closer to the teacher without warning', () => {
    const view = effectViewOf(effect());
    expect(view?.verdict).toBe('ACERCA');
    expect(view?.warns).toBe(false);
    expect(view?.gain).toBe(5.5);
    expect(view?.withPackage).toEqual({ distance: 3, agreementPercent: 75 });
    expect(view?.withoutPackage).toEqual({ distance: 8.5, agreementPercent: 50 });
  });

  it('warns when the package changes nothing', () => {
    const view = effectViewOf(effect({ verdict: 'SIN_EFECTO', difference: 0.2 }));
    expect(view?.warns).toBe(true);
    expect(view?.gain).toBeCloseTo(-0.2);
  });

  it('warns when the package moves the evaluator away', () => {
    const view = effectViewOf(effect({ verdict: 'ALEJA', difference: 4 }));
    expect(view?.warns).toBe(true);
    expect(view?.gain).toBe(-4);
  });

  it('leaves the agreement empty when the rubric has no anchors to compare', () => {
    const view = effectViewOf(
      effect({ with: { distance: 3 }, without: { distance: 4, level_agreement: null } }),
    );
    expect(view?.withPackage.agreementPercent).toBeNull();
    expect(view?.withoutPackage.agreementPercent).toBeNull();
  });
});
