import { englishI18n } from '../../../../../core/i18n/i18n-testing';

import { DataFreshness, SourceFreshness } from '../../../data-access/reports.models';

import {
  METRICS_PENDING_TITLE,
  NEVER_PUBLISHED_TEXT,
  STALE_TITLE,
  ElapsedParts,
  buildFreshnessNotice,
  delayedSourcesSentence,
  elapsedParts,
  formatCutoff,
  humanDuration,
  sourcesNeedingAttention,
} from './freshness';

const source = (overrides: Partial<SourceFreshness> = {}): SourceFreshness => ({
  sourceTeam: 'T03',
  status: 'STALE',
  lastEventAt: null,
  minutesSinceLastEvent: 90,
  ...overrides,
});

const freshness = (overrides: Partial<DataFreshness> = {}): DataFreshness => ({
  asOf: '2026-10-01T12:00:00Z',
  stale: false,
  thresholdMinutes: 15,
  sources: [],
  ...overrides,
});

describe('elapsedParts', () => {
  it('buildFreshnessNotice_english_translatesSourcesAndMissingMetrics', () => {
    // GIVEN
    const value = freshness({ stale: true, sources: [source()] });

    // WHEN
    const notice = buildFreshnessNotice(value, ['Pass rate'], englishI18n());

    // THEN
    expect(notice?.title).toBe('Data may be out of date');
    expect(notice?.paragraphs.join(' ')).toContain('Delayed sources: Challenges (2 h ago).');
    expect(notice?.paragraphs.join(' ')).toContain('Pass rate');
    expect(humanDuration(null, englishI18n())).toBe('no events');
  });

  const CASES: readonly (readonly [number | null, ElapsedParts | null])[] = [
    [null, null],
    [Number.NaN, null],
    [0, { value: 0, unit: 'minutes' }],
    [5, { value: 5, unit: 'minutes' }],
    [59, { value: 59, unit: 'minutes' }],
    [1, { value: 1, unit: 'minutes' }],
    [-30, { value: 0, unit: 'minutes' }],
    [60, { value: 1, unit: 'hours' }],
    [90, { value: 2, unit: 'hours' }],
    [23.6 * 60, { value: 24, unit: 'hours' }],
    [24 * 60, { value: 1, unit: 'days' }],
    [2 * 24 * 60, { value: 2, unit: 'days' }],
    [3.4 * 24 * 60, { value: 3, unit: 'days' }],
  ];

  for (const [minutes, expected] of CASES) {
    it(`parts_${String(minutes)}_resolveTo_${expected ? expected.value + expected.unit : 'null'}`, () => {
      expect(elapsedParts(minutes)).toEqual(expected);
    });
  }
});

describe('humanDuration', () => {
  it('keeps the active language after delegating elapsed units to core', () => {
    const i18n = englishI18n();

    expect(humanDuration(5, i18n)).toBe('5 min ago');
    expect(humanDuration(90, i18n)).toBe('2 h ago');
    expect(humanDuration(24 * 60, i18n)).toBe('1 day ago');
    expect(humanDuration(3 * 24 * 60, i18n)).toBe('3 days ago');
    expect(humanDuration(Number.POSITIVE_INFINITY, i18n)).toBe('no events');
  });

  it('says "sin eventos" when no duration exists', () => {
    expect(humanDuration(null)).toBe(NEVER_PUBLISHED_TEXT);
    expect(humanDuration(Number.NaN)).toBe(NEVER_PUBLISHED_TEXT);
  });

  it('speaks minutes, hours and days in Spanish', () => {
    expect(humanDuration(5)).toBe('hace 5 min');
    expect(humanDuration(90)).toBe('hace 2 h');
    expect(humanDuration(24 * 60)).toBe('hace 1 día');
    expect(humanDuration(3 * 24 * 60)).toBe('hace 3 días');
  });
});

describe('formatCutoff', () => {
  it('returns null when the instant is absent or broken', () => {
    expect(formatCutoff(null)).toBeNull();
    expect(formatCutoff('not-a-date')).toBeNull();
  });

  it('usesTheRegionalFormatterForAValidInstant', () => {
    const formatter = { dateTime: (): string => '01/10/2026 09:00' };

    expect(formatCutoff('2026-10-01T12:00:00Z', formatter)).toBe('01/10/2026 09:00');
  });

  it('usesTheCentralDefaultWhenNoFormatterIsSupplied', () => {
    expect(formatCutoff('2026-10-01T12:00:00Z')).toBe('01/10/2026 09:00');
  });
});

describe('sourcesNeedingAttention', () => {
  it('keeps stale and never-published sources, drops fresh ones', () => {
    const sources: SourceFreshness[] = [
      source({ status: 'STALE' }),
      source({ status: 'NO_EVENTS' }),
      source({ status: 'FRESH' }),
    ];

    expect(sourcesNeedingAttention(sources).map(entry => entry.status)).toEqual([
      'STALE',
      'NO_EVENTS',
    ]);
  });

  it('returns an empty list when every source is fresh', () => {
    expect(sourcesNeedingAttention([source({ status: 'FRESH' })])).toEqual([]);
  });
});

describe('delayedSourcesSentence', () => {
  it('names every late source with how long it has been silent', () => {
    const sentence = delayedSourcesSentence([
      source({ sourceTeam: 'T03', minutesSinceLastEvent: 90 }),
      source({ sourceTeam: 'T05', status: 'NO_EVENTS', minutesSinceLastEvent: null }),
    ]);

    expect(sentence).toBe('Fuentes atrasadas: Desafíos (hace 2 h), Prácticos (sin eventos).');
  });

  it('returns empty when there are no late sources', () => {
    expect(delayedSourcesSentence([])).toBe('');
  });
});

describe('buildFreshnessNotice', () => {
  it('returns null when the backend reports no freshness and no metric is pending', () => {
    expect(buildFreshnessNotice(null, [])).toBeNull();
  });

  it('still warns about pending metrics when the backend reports no freshness', () => {
    const notice = buildFreshnessNotice(null, ['Tasa de aprobación']);

    expect(notice?.tone).toBe('warning');
    expect(notice?.title).toBe('Métricas sin datos todavía');
    expect(notice?.paragraphs.length).toBe(1);
  });

  it('returns null when the data is fresh and complete', () => {
    expect(
      buildFreshnessNotice(
        freshness({
          stale: false,
          asOf: '2026-10-01T12:00:00Z',
          sources: [source({ status: 'FRESH' })],
        }),
        [],
      ),
    ).toBeNull();
  });

  it('warns as stale with the cutoff, the threshold and the late sources', () => {
    const notice = buildFreshnessNotice(
      freshness({
        stale: true,
        asOf: '2026-10-01T12:00:00Z',
        thresholdMinutes: 15,
        sources: [
          source({ sourceTeam: 'T03', minutesSinceLastEvent: 90 }),
          source({ sourceTeam: 'T05', status: 'NO_EVENTS', minutesSinceLastEvent: null }),
        ],
      }),
      [],
    );

    expect(notice).not.toBeNull();
    expect(notice?.tone).toBe('warning');
    expect(notice?.title).toBe(STALE_TITLE);
    expect(notice?.paragraphs[0]).toContain('01/10/2026');
    expect(notice?.paragraphs[1]).toBe('Alguna fuente superó los 15 minutos sin novedades.');
    expect(notice?.paragraphs[2]).toContain('Desafíos (hace 2 h)');
    expect(notice?.paragraphs[2]).toContain('Prácticos (sin eventos)');
  });

  it('says no source published when stale and there is no cut-off instant', () => {
    const notice = buildFreshnessNotice(
      freshness({ stale: true, asOf: null, sources: [source({ status: 'NO_EVENTS' })] }),
      [],
    );

    expect(notice?.paragraphs[0]).toBe('Ninguna de las fuentes publicó eventos todavía.');
  });

  it('uses the plain pending title when only metrics are unavailable', () => {
    const notice = buildFreshnessNotice(freshness({ stale: false }), ['Tasa de abandono']);

    expect(notice).not.toBeNull();
    expect(notice?.tone).toBe('warning');
    expect(notice?.title).toBe(METRICS_PENDING_TITLE);
    expect(notice?.paragraphs[0]).toContain('Tasa de abandono');
  });

  it('merges the stale warning and the unavailable metrics into one notice', () => {
    const notice = buildFreshnessNotice(
      freshness({
        stale: true,
        asOf: '2026-10-01T12:00:00Z',
        sources: [source({ status: 'STALE' })],
      }),
      ['Entregas tardías'],
    );

    expect(notice?.paragraphs.length).toBe(4);
    expect(notice?.title).toBe(STALE_TITLE);
    expect(notice?.paragraphs.join(' ')).toContain('Entregas tardías');
  });

  it('stays stale-title-first even when stale and metrics mix', () => {
    const notice = buildFreshnessNotice(freshness({ stale: true, asOf: null }), [
      'Tasa de abandono',
    ]);

    expect(notice?.title).toBe(STALE_TITLE);
    expect(notice?.paragraphs[notice.paragraphs.length - 1]).toContain('Tasa de abandono');
  });
});
