import { ComponentFixture, TestBed } from '@angular/core/testing';

import {
  englishI18n,
  provideSpanishI18n,
  spanishI18n,
} from '../../../../../../core/i18n/i18n-testing';
import { SourceIngestionStats } from '../../data-access/ingestion-event.model';
import {
  FreshnessHeaderBadgeComponent,
  summarizeFreshness as summarize,
} from './freshness-header-badge.component';
import { tooltipOf } from '../../../../../../testing/tooltip.testing';

const spanish = spanishI18n();

/** The summary in Spanish, the language the assertions below read. */
function summarizeFreshness(
  stats: SourceIngestionStats[],
  refreshFailed = false,
): ReturnType<typeof summarize> {
  return summarize(stats, spanish, refreshFailed);
}

function buildStats(overrides: Partial<SourceIngestionStats> = {}): SourceIngestionStats {
  return {
    sourceTeam: 'T03',
    lastEventAt: '2026-09-26T10:00:00Z',
    eventsProcessed: 12,
    duplicatesDiscarded: 2,
    deadLettered: 1,
    stale: false,
    minutesSinceLastEvent: 15,
    thresholdMinutes: 15,
    ...overrides,
  };
}

describe('summarizeFreshness', () => {
  it('summarizeFreshness_everySourceUpToDate_returnsSyncedGreenStatus', () => {
    // GIVEN
    const stats = [buildStats({ sourceTeam: 'T03' }), buildStats({ sourceTeam: 'T02' })];

    // WHEN
    const status = summarizeFreshness(stats);

    // THEN
    expect(status).toEqual({
      tone: 'success',
      label: '✓ Datos sincronizados',
      detail: 'Todas las fuentes recibieron eventos en los últimos 15 min.',
    });
  });

  it('summarizeFreshness_oneSourceStale_returnsYellowStatusWithItsDelay', () => {
    // GIVEN
    const stats = [
      buildStats({ sourceTeam: 'T03' }),
      buildStats({ sourceTeam: 'T02', minutesSinceLastEvent: 16, stale: true }),
    ];

    // WHEN
    const status = summarizeFreshness(stats);

    // THEN
    expect(status).toEqual({
      tone: 'gold',
      label: '⚠ Datos desactualizados: hace 16 min',
      detail: 'Sin datos recientes de Cursos (hace 16 min). Umbral: 15 min.',
    });
  });

  it('summarizeFreshness_severalSourcesStale_showsTheLargestDelayAndListsThemAll', () => {
    // GIVEN
    const stats = [
      buildStats({ sourceTeam: 'T03', minutesSinceLastEvent: 20, stale: true }),
      buildStats({ sourceTeam: 'T02', minutesSinceLastEvent: 45, stale: true }),
      buildStats({
        sourceTeam: 'T05',
        lastEventAt: null,
        minutesSinceLastEvent: null,
        stale: true,
      }),
    ];

    // WHEN
    const status = summarizeFreshness(stats);

    // THEN
    expect(status.label).toBe('⚠ Datos desactualizados: hace 45 min');
    expect(status.detail).toBe(
      'Sin datos recientes de Desafíos (hace 20 min), Cursos (hace 45 min), Prácticos (sin eventos). Umbral: 15 min.',
    );
  });

  it('summarizeFreshness_onlyNeverPublishedSources_saysNoEventsReceived', () => {
    // GIVEN
    const stats = [buildStats({ lastEventAt: null, minutesSinceLastEvent: null, stale: true })];

    // WHEN
    const status = summarizeFreshness(stats);

    // THEN
    expect(status.tone).toBe('gold');
    expect(status.label).toBe('⚠ Datos desactualizados: sin eventos recibidos');
  });

  it('summarizeFreshness_noSources_returnsNeutralStatus', () => {
    // GIVEN / WHEN
    const status = summarizeFreshness([]);

    // THEN
    expect(status).toEqual({
      tone: 'neutral',
      label: 'Sin datos de frescura',
      detail: 'Todavía no hay fuentes de ingesta registradas.',
    });
  });

  it('summarizeFreshness_partialPayloadWithoutMinutes_neverShowsNaNOrUndefined', () => {
    // GIVEN: a payload that omits minutesSinceLastEvent or carries NaN
    const withoutMinutes = {
      ...buildStats({ sourceTeam: 'T02', stale: true }),
    } as Partial<SourceIngestionStats>;
    delete withoutMinutes.minutesSinceLastEvent;
    const stats = [
      withoutMinutes as SourceIngestionStats,
      buildStats({ sourceTeam: 'T05', minutesSinceLastEvent: Number.NaN, stale: true }),
      buildStats({ sourceTeam: 'T03', minutesSinceLastEvent: 20, stale: true }),
    ];

    // WHEN
    const status = summarizeFreshness(stats);

    // THEN
    expect(status.label).toBe('⚠ Datos desactualizados: hace 20 min');
    expect(status.detail).toBe(
      'Sin datos recientes de Cursos (sin eventos), Prácticos (sin eventos), Desafíos (hace 20 min). Umbral: 15 min.',
    );
  });

  it('summarizeFreshness_moreThanThreeStaleSources_listsThreeAndCountsTheRest', () => {
    // GIVEN: T99 is not a team with a name yet, so its code is shown as it arrives
    const stats = ['T99', 'T02', 'T03', 'T05', 'T07'].map((sourceTeam, index) =>
      buildStats({ sourceTeam, minutesSinceLastEvent: 20 + index, stale: true }),
    );

    // WHEN
    const status = summarizeFreshness(stats);

    // THEN
    expect(status.label).toBe('⚠ Datos desactualizados: hace 24 min');
    expect(status.detail).toBe(
      'Sin datos recientes de T99 (hace 20 min), Cursos (hace 21 min), Desafíos (hace 22 min) y 2 más. Umbral: 15 min.',
    );
  });

  it('summarizeFreshness_missingThreshold_fallsBackToFifteenMinutes', () => {
    // GIVEN
    const withoutThreshold = { ...buildStats() } as Partial<SourceIngestionStats>;
    delete withoutThreshold.thresholdMinutes;

    // WHEN
    const status = summarizeFreshness([withoutThreshold as SourceIngestionStats]);

    // THEN
    expect(status.detail).toBe('Todas las fuentes recibieron eventos en los últimos 15 min.');
  });

  it('summarizeFreshness_refreshFailedWithSyncedData_returnsNeutralStatusNotGreen', () => {
    // GIVEN: the last data that loaded was up to date
    const stats = [buildStats()];

    // WHEN
    const status = summarizeFreshness(stats, true);

    // THEN
    expect(status).toEqual({
      tone: 'neutral',
      label: 'Sin actualizar',
      detail: 'No se pudo actualizar la frescura. Último estado conocido: ✓ Datos sincronizados.',
    });
  });

  it('summarizeFreshness_refreshFailedWithStaleData_keepsTheLastKnownDelayInTheDetail', () => {
    // GIVEN
    const stats = [buildStats({ minutesSinceLastEvent: 30, stale: true })];

    // WHEN
    const status = summarizeFreshness(stats, true);

    // THEN
    expect(status.tone).toBe('neutral');
    expect(status.label).toBe('Sin actualizar');
    expect(status.detail).toBe(
      'No se pudo actualizar la frescura. Último estado conocido: ⚠ Datos desactualizados: hace 30 min.',
    );
  });
});

describe('FreshnessHeaderBadgeComponent', () => {
  let fixture: ComponentFixture<FreshnessHeaderBadgeComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [FreshnessHeaderBadgeComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(FreshnessHeaderBadgeComponent);
  });

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  it('render_staleSource_showsTextBadgeAndAccessibleDetail', () => {
    // GIVEN
    fixture.componentRef.setInput('stats', [
      buildStats({ sourceTeam: 'T02', minutesSinceLastEvent: 30, stale: true }),
    ]);

    // WHEN
    fixture.detectChanges();

    // THEN
    const trigger = element().querySelector('button.trigger');
    expect(trigger?.getAttribute('type')).toBe('button');
    expect(trigger?.getAttribute('aria-label')).toBeNull();
    expect(trigger?.getAttribute('role')).toBeNull();
    expect(trigger?.textContent).toContain('⚠ Datos desactualizados: hace 30 min');
    const detailId = trigger?.getAttribute('aria-describedby') ?? '';
    expect(element().querySelector(`#${detailId}`)?.textContent).toBe(
      'Sin datos recientes de Cursos (hace 30 min). Umbral: 15 min.',
    );
  });

  it('tooltip_escapePressed_hidesItUntilFocusedAgain', () => {
    // GIVEN
    fixture.componentRef.setInput('stats', [buildStats()]);
    fixture.detectChanges();
    const trigger = element().querySelector('button.trigger');
    trigger?.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
    fixture.detectChanges();
    expect(tooltipOf(trigger)).not.toBeNull();

    // WHEN
    trigger?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();

    // THEN: it stays hidden until the focus leaves and comes back, as it does with a real Tab
    expect(document.querySelector('[role="tooltip"]')).toBeNull();
    trigger?.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    trigger?.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
    fixture.detectChanges();
    expect(tooltipOf(trigger)).not.toBeNull();
  });

  it('tooltip_triggerFocused_showsTheDetail', () => {
    // GIVEN
    fixture.componentRef.setInput('stats', [buildStats()]);
    fixture.detectChanges();
    expect(document.querySelector('[role="tooltip"]')).toBeNull();

    // WHEN
    element()
      .querySelector('.trigger')
      ?.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
    fixture.detectChanges();

    // THEN
    expect(tooltipOf(element().querySelector('.trigger'))?.textContent).toContain(
      'Todas las fuentes recibieron eventos en los últimos 15 min.',
    );
  });

  it('render_statsChange_updatesTheBadge', () => {
    // GIVEN
    fixture.componentRef.setInput('stats', [
      buildStats({ minutesSinceLastEvent: 40, stale: true }),
    ]);
    fixture.detectChanges();

    // WHEN
    fixture.componentRef.setInput('stats', [buildStats({ minutesSinceLastEvent: 1 })]);
    fixture.detectChanges();

    // THEN
    expect(element().querySelector('generic-badge')?.textContent).toContain(
      '✓ Datos sincronizados',
    );
  });

  it('render_refreshFailed_showsNotUpdatedInsteadOfSynced', () => {
    // GIVEN
    fixture.componentRef.setInput('stats', [buildStats()]);
    fixture.detectChanges();

    // WHEN
    fixture.componentRef.setInput('refreshFailed', true);
    fixture.detectChanges();

    // THEN
    const trigger = element().querySelector('button.trigger');
    expect(trigger?.textContent).toContain('Sin actualizar');
    expect(trigger?.textContent).not.toContain('Datos sincronizados');
    const detailId = trigger?.getAttribute('aria-describedby') ?? '';
    expect(element().querySelector(`#${detailId}`)?.textContent).toBe(
      'No se pudo actualizar la frescura. Último estado conocido: ✓ Datos sincronizados.',
    );
  });
});

describe('summarizeFreshness in English', () => {
  it('words the status and the delayed sources in English', () => {
    const status = summarize(
      [buildStats({ stale: true, minutesSinceLastEvent: 40 })],
      englishI18n(),
    );

    expect(status.label).toBe('⚠ Outdated data: 40 min ago');
    expect(status.detail).toBe('No recent data from Challenges (40 min ago). Threshold: 15 min.');
  });
});
