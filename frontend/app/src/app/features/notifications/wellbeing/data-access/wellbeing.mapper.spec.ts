import { describe, expect, it } from 'vitest';

import {
  WELLBEING_CURRENT,
  WELLBEING_CURRENT_DTO,
  WELLBEING_FIGMA,
  WELLBEING_FIGMA_DTO,
  WELLBEING_NO_DATA,
  WELLBEING_NO_DATA_DTO,
  WELLBEING_SAD_EXCLUDED,
  WELLBEING_SAD_EXCLUDED_DTO,
} from './wellbeing.fixtures';
import { toWellbeing } from './wellbeing.mapper';

describe('toWellbeing', () => {
  it('maps the full dashboard payload', () => {
    const wellbeing = toWellbeing(WELLBEING_FIGMA_DTO);

    expect(wellbeing.score).toBe(84);
    expect(wellbeing.state).toBe('feliz');
    expect(wellbeing.components).toHaveLength(4);
    expect(wellbeing.weakest).toBe('IA');
    expect(wellbeing.weeklySummary?.xpEarned).toBe(340);
    expect(wellbeing.weeklySummary?.attendance?.percentage).toBe(92);
    expect(wellbeing.evolution?.days).toHaveLength(7);
    expect(wellbeing.evolution?.variationPercentage).toBe(236);
    expect(wellbeing.pillarBalance?.average).toBe(80);
    expect(wellbeing.strengths[0]?.title).toBe('Tu constancia está marcando la diferencia');
    expect(wellbeing.improvements[0]?.action?.type).toBe('ir_al_tutor');
  });

  it('keeps the extended blocks null for the current backend payload', () => {
    const wellbeing = toWellbeing(WELLBEING_CURRENT_DTO);

    expect(wellbeing.score).toBe(64);
    expect(wellbeing.weeklySummary).toBeNull();
    expect(wellbeing.evolution).toBeNull();
    expect(wellbeing.pillarBalance).toBeNull();
    expect(wellbeing.components).toHaveLength(4);
  });

  it('maps an excluded component without note or contribution', () => {
    const component = toWellbeing(WELLBEING_SAD_EXCLUDED_DTO).components.find(
      item => item.key === 'IA',
    );

    expect(component?.excluded).toBe(true);
    expect(component?.note).toBeNull();
    expect(component?.contribution).toBeNull();
    expect(component?.detail.quality).toBeNull();
  });

  it('maps the no-data response', () => {
    const wellbeing = toWellbeing(WELLBEING_NO_DATA_DTO);

    expect(wellbeing.score).toBeNull();
    expect(wellbeing.state).toBeNull();
    expect(wellbeing.reason).toBe('SIN_DATOS_SUFICIENTES');
    expect(wellbeing.components).toEqual([]);
  });

  it('does not throw on a malformed payload', () => {
    const wellbeing = toWellbeing(null);

    expect(wellbeing.score).toBeNull();
    expect(wellbeing.components).toEqual([]);
    expect(wellbeing.strengths).toEqual([]);
  });

  it('exposes the parsed fixtures as domain models', () => {
    expect(WELLBEING_FIGMA.score).toBe(84);
    expect(WELLBEING_CURRENT.score).toBe(64);
    expect(WELLBEING_SAD_EXCLUDED.state).toBe('triste');
    expect(WELLBEING_NO_DATA.reason).toBe('SIN_DATOS_SUFICIENTES');
  });
});
