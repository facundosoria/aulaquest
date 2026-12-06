import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { describe, expect, it } from 'vitest';

registerLocaleData(localeEsAr);

import { WELLBEING_FIGMA } from './wellbeing.fixtures';
import {
  averagePillars,
  chartPoints,
  componentDetailLines,
  componentIsWeak,
  feedbackView,
  localeOf,
  nextStateMessage,
  radarValues,
  relativeTime,
  weakestComponentKey,
} from './wellbeing.view';

describe('wellbeing view helpers', () => {
  it('picks the Intl locale of each supported language', () => {
    expect(localeOf('es')).toBe('es-AR');
    expect(localeOf('en')).toBe('en');
    expect(localeOf('pt')).toBe('pt-BR');
  });

  it('maps the weakest keys to their card', () => {
    expect(weakestComponentKey('VIDAS')).toBe('VIDAS_CONSTANCIA');
    expect(weakestComponentKey('CONSTANCIA')).toBe('VIDAS_CONSTANCIA');
    expect(weakestComponentKey('XP')).toBe('XP');
    expect(weakestComponentKey(null)).toBeNull();
  });

  it('detects the weakest card', () => {
    const component = WELLBEING_FIGMA.components.find(item => item.key === 'IA');

    expect(component).toBeDefined();
    expect(componentIsWeak(component!, 'VIDAS')).toBe(false);
    expect(componentIsWeak(component!, 'IA')).toBe(true);
  });

  it('builds the component detail lines from the available values', () => {
    const avance = WELLBEING_FIGMA.components.find(item => item.key === 'AVANCE');
    const xp = WELLBEING_FIGMA.components.find(item => item.key === 'XP');
    const lives = WELLBEING_FIGMA.components.find(item => item.key === 'VIDAS_CONSTANCIA');
    const ia = WELLBEING_FIGMA.components.find(item => item.key === 'IA');

    expect(componentDetailLines(avance!, 'es-AR', null).map(line => line.key)).toEqual([
      'wellbeing.components.details.progress',
      'wellbeing.components.details.unlocked',
    ]);
    expect(componentDetailLines(xp!, 'es-AR', null).map(line => line.key)).toEqual([
      'wellbeing.components.details.xpPercentile',
      'wellbeing.components.details.xpTotal',
    ]);
    expect(componentDetailLines(lives!, 'es-AR', null).map(line => line.key)).toEqual([
      'wellbeing.components.details.lives',
      'wellbeing.components.details.constancy',
    ]);
    expect(componentDetailLines(ia!, 'es-AR', 'media').map(line => line.key)).toEqual([
      'wellbeing.components.details.aiEvaluations',
      'wellbeing.components.details.aiQuality',
    ]);
  });

  it('builds feedback actions only for known routes and enabled actions', () => {
    const items = WELLBEING_FIGMA.improvements;

    expect(feedbackView(items, true, 'es-AR')[0]?.action).toEqual({
      label: 'Abrir Tutor de IA',
      route: '/ai-tutor',
    });
    expect(feedbackView(items, false, 'es-AR')[0]?.action).toBeNull();
    expect(
      feedbackView(
        [
          {
            ...items[0],
            action: { type: 'ir_a_otro_lado', label: 'Ir' },
          },
        ],
        true,
        'es-AR',
      )[0]?.action,
    ).toBeNull();
  });

  it('builds the next-state message with singular and plural points', () => {
    expect(nextStateMessage('feliz', 0)?.key).toBe('wellbeing.summary.next.happy');
    expect(nextStateMessage('triste', 1)?.key).toBe('wellbeing.summary.next.sadOne');
    expect(nextStateMessage('neutro', 8)?.key).toBe('wellbeing.summary.next.neutral');
    expect(nextStateMessage(null, 8)).toBeNull();
  });

  it('builds chart points and radar values from the domain model', () => {
    expect(chartPoints(WELLBEING_FIGMA.evolution, 'es-AR')).toHaveLength(7);
  });

  it('labels a chart point with its own calendar day, whatever the browser zone is', () => {
    // 2026-10-19 is a Monday; the day is a calendar day, so no zone may move it to Sunday
    const evolution = {
      days: [{ date: '2026-10-19', score: 7, state: null }],
      variation: null,
      variationPercentage: null,
    };

    expect(chartPoints(evolution, 'es-AR').map(point => point.label)).toEqual(['Lun 19']);
    expect(
      chartPoints({ ...evolution, days: [{ date: 'broken', score: 1, state: null }] }, 'es-AR'),
    ).toEqual([{ label: 'Broken', value: 1 }]);
    expect(radarValues(WELLBEING_FIGMA.components)).toHaveLength(4);
    expect(radarValues(WELLBEING_FIGMA.components)[0]?.value).toBe(92);
    expect(averagePillars(WELLBEING_FIGMA.components)).toBe(80);
  });

  it('formats a relative update time', () => {
    const now = new Date('2026-10-20T15:24:00Z');

    expect(relativeTime('2026-10-20T15:12:00Z', 'es-AR', now)).toContain('12');
  });
});
