import { describe, expect, it } from 'vitest';

import { camelToSnake, snakeToCamel, transformKeys } from '../../../core/utils/case-converter.util';
import { normalizeRankingSettings, sameRankingSettings } from './ranking-settings.transport';

describe('ranking settings HTTP contract', () => {
  const requested = {
    rules: { maxLostLives: 1, promotionPct: 80, riskPct: 40 },
    visibility: 'FULL' as const,
    order: 'XP' as const,
    compactHiddenFields: ['NAME' as const],
    fullHiddenFields: ['XP' as const, 'STATE' as const],
  };

  it('uses the global interceptor to send snake_case and receive camelCase', () => {
    const wire = transformKeys(requested, camelToSnake);
    expect(wire).toEqual({
      rules: { max_lost_lives: 1, promotion_pct: 80, risk_pct: 40 },
      visibility: 'FULL',
      order: 'XP',
      compact_hidden_fields: ['NAME'],
      full_hidden_fields: ['XP', 'STATE'],
    });
    expect(normalizeRankingSettings(transformKeys(wire, snakeToCamel) as typeof requested)).toEqual(
      requested,
    );
  });

  it('does not confirm a save when an older backend drops the hidden fields', () => {
    const response = normalizeRankingSettings({ visibility: 'FULL', order: 'XP' });
    expect(sameRankingSettings(response, requested)).toBe(false);
    expect(sameRankingSettings(normalizeRankingSettings(requested), requested)).toBe(true);
  });
});
