import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { MockInstance, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import { ALL_HISTORY_FROM } from '../../data-access/ingestion-monitor.model';
import { IngestionMonitorService } from '../../data-access/ingestion-monitor.service';
import {
  failure,
  MonitorFakes,
  monitorFakes,
  overview,
  page,
  sourceOverview,
} from '../../testing/ingestion-monitor.testing';
import {
  IngestionMonitorPageComponent,
  MONITOR_REFRESH_MS,
  viewOf,
} from './ingestion-monitor-page.component';

describe('IngestionMonitorPageComponent', () => {
  let fixture: ComponentFixture<IngestionMonitorPageComponent>;
  let fakes: MonitorFakes;
  let navigate: MockInstance<Router['navigate']>;

  /** Opens the page with the given route inputs (`view`, `source`, `period` and the old `team`). */
  async function createFixture(inputs: Record<string, string> = {}): Promise<void> {
    fakes = monitorFakes();
    await TestBed.configureTestingModule({
      imports: [IngestionMonitorPageComponent],
      providers: [
        { provide: IngestionMonitorService, useValue: fakes.service },
        provideRouter([]),
        provideSpanishI18n(),
      ],
    })
      .overrideComponent(IngestionMonitorPageComponent, {
        set: {
          providers: [
            {
              provide: CourseLookupService,
              useValue: { names: signal<ReadonlyMap<string, string>>(new Map()), request: vi.fn() },
            },
          ],
        },
      })
      .compileComponents();
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(IngestionMonitorPageComponent);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  function element(selector: string): Element | null {
    return (fixture.nativeElement as HTMLElement).querySelector(selector);
  }

  afterEach(() => vi.useRealTimers());

  it('init_overviewLoading_showsBusyStatus', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fakes.overview.set({ isLoading: true });
    fixture.detectChanges();

    // THEN
    const busy = element('[aria-busy="true"]');
    expect(busy).not.toBeNull();
  });

  it('overview_loaded_showsEverySourceEvenDisabledOnes', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fakes.overview.set({
      value: overview([
        sourceOverview({ sourceTeam: 'T03', status: 'FAILING', openFailures: 4, failures: 4 }),
        sourceOverview({
          sourceTeam: 'T07',
          topic: 'llm.events',
          status: 'DISABLED',
          enabled: false,
          disabledReason: 'FLAG_OFF',
          connection: 'NO_LISTENER',
          lastEventAt: null,
        }),
      ]),
    });
    fixture.detectChanges();

    // THEN
    expect(text()).toContain('Con errores');
    expect(text()).toContain('Apagada');
    expect(text()).toContain('La recepción de eventos de esta fuente está apagada');
    expect(text()).toContain('Nunca envió eventos');
    expect(text()).toContain('1 de 2');
  });

  it('noView_showsOnlyTheSourcesUnderTheSummary', async () => {
    // GIVEN / WHEN
    await createFixture();
    fakes.overview.set({ value: overview([sourceOverview()]) });
    fixture.detectChanges();

    // THEN: the lists are views of their own, not panels under the sources
    expect(element('app-ingestion-sources-table')).not.toBeNull();
    expect(element('app-ingestion-failures-panel')).toBeNull();
    expect(element('app-ingestion-history-panel')).toBeNull();
  });

  it('viewErrors_showsTheErrorsAloneWithTheWholeWidth', async () => {
    // GIVEN / WHEN
    await createFixture({ view: 'errors' });
    fakes.overview.set({ value: overview([sourceOverview()]) });
    fakes.failures.set({ value: page([failure()]) });
    fixture.detectChanges();

    // THEN
    expect(element('app-ingestion-failures-panel')).not.toBeNull();
    expect(element('app-ingestion-sources-table')).toBeNull();
    expect(element('a[aria-current="page"]')?.textContent?.trim()).toBe('Errores');
  });

  it('viewEvents_showsTheReceivedEvents', async () => {
    // GIVEN / WHEN
    await createFixture({ view: 'events' });
    fakes.overview.set({ value: overview([sourceOverview()]) });
    fixture.detectChanges();

    // THEN
    expect(element('app-ingestion-history-panel')).not.toBeNull();
    expect(element('app-ingestion-sources-table')).toBeNull();
  });

  it('viewOf_unknownValue_isTheSources', () => {
    expect(viewOf('errors')).toBe('failures');
    expect(viewOf('events')).toBe('history');
    expect(viewOf('')).toBe('sources');
    expect(viewOf('anything')).toBe('sources');
  });

  it('views_carryThePeriodAndTheSourceInTheirLinks', async () => {
    // GIVEN
    await createFixture({ period: '7d', source: 'T03' });
    fakes.overview.set({ value: overview([sourceOverview()]) });
    fixture.detectChanges();

    // WHEN
    const links = [...(fixture.nativeElement as HTMLElement).querySelectorAll('a.tpi-tab')].map(
      link => link.getAttribute('href'),
    );

    // THEN
    expect(links).toEqual([
      '/?period=7d&source=T03',
      '/?view=errors&period=7d&source=T03',
      '/?view=events&period=7d&source=T03',
    ]);
  });

  /** Runs the action the menu of a source asks for, as the sources table emits it. */
  function sourceAction(sourceTeam: string, action: 'failures' | 'history'): void {
    (
      fixture.componentInstance as unknown as {
        onSourceAction: (event: { sourceTeam: string; action: 'failures' | 'history' }) => void;
      }
    ).onSourceAction({ sourceTeam, action });
  }

  it('sourceAction_opensThatViewFilteredBySource', async () => {
    // GIVEN
    await createFixture();
    fakes.overview.set({ value: overview([sourceOverview({ sourceTeam: 'T03' })]) });
    fixture.detectChanges();
    navigate.mockClear();

    // WHEN
    sourceAction('T03', 'failures');

    // THEN: a new entry of the history, so the back button returns to the sources
    const extras = navigate.mock.calls.at(-1)?.[1];
    expect(extras?.queryParams).toEqual({ view: 'errors', period: null, source: 'T03' });
    expect(extras?.replaceUrl).toBeUndefined();
  });

  it('sourceAction_renderBeforeTheNavigationLands_doesNotSendTheAdminBackToTheSources', async () => {
    // GIVEN
    await createFixture();
    fakes.overview.set({ value: overview([sourceOverview({ sourceTeam: 'T03' })]) });
    fixture.detectChanges();
    navigate.mockClear();

    // WHEN: the page renders again while the navigation to the events is on its way
    sourceAction('T03', 'history');
    fixture.detectChanges();

    // THEN: no navigation to the sources view replaces (and cancels) the one to the events
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate.mock.calls[0][1]?.queryParams).toEqual({
      view: 'events',
      period: null,
      source: 'T03',
    });
  });

  it('sourceActionLands_focusesTheHeadingOfTheViewThatNamesTheSource', async () => {
    // GIVEN: a source without any error
    await createFixture();
    fakes.overview.set({ value: overview([sourceOverview({ sourceTeam: 'T03' })]) });
    fakes.failures.set({ value: page([]) });
    fixture.detectChanges();
    navigate.mockClear();

    // WHEN: the menu asks for its errors and the navigation lands
    sourceAction('T03', 'failures');
    fixture.componentRef.setInput('view', 'errors');
    fixture.componentRef.setInput('source', 'T03');
    await navigate.mock.results[0].value;
    fixture.detectChanges();
    // The focus moves after the next render, as in the browser.
    TestBed.tick();

    // THEN: the errors of that source, the focus on their heading and an empty list that says so
    const heading = element('#ingestion-view-title [role="heading"]');
    expect(element('app-ingestion-failures-panel')).not.toBeNull();
    expect(fixture.componentInstance.sourceTeam()).toBe('T03');
    expect(document.activeElement).toBe(heading);
    expect(heading?.textContent?.replace(/\s+/g, ' ').trim()).toBe('Errores de Desafíos');
    expect(text()).toContain('Desafíos no tiene errores con estos filtros en el período.');
  });

  it('sourceChange_isWrittenToTheUrlWithoutANewHistoryEntry', async () => {
    // GIVEN
    await createFixture({ view: 'events' });
    navigate.mockClear();

    // WHEN
    fixture.componentInstance.sourceTeam.set('T05');
    fixture.detectChanges();

    // THEN
    const extras = navigate.mock.calls.at(-1)?.[1];
    expect(extras?.queryParams).toEqual({ view: 'events', period: null, source: 'T05' });
    expect(extras?.replaceUrl).toBe(true);
  });

  it('refresh_isAutomaticWithoutAnUpdateButton', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fakes.overview.set({ value: overview([sourceOverview()]) });
    fixture.detectChanges();

    // THEN
    expect(text()).toMatch(/Actualizado a las \d{2}:\d{2}/);
    expect(text()).not.toContain('se actualiza solo');
    expect(text()).not.toContain('Actualizar');
  });

  it('overview_withoutRecords_showsNoDataInsteadOfZeroPercent', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fakes.overview.set({ value: overview([sourceOverview()], { errorRate: null }) });
    fixture.detectChanges();

    // THEN
    expect(text()).toContain('Sin datos');
    expect(text()).not.toContain('0 %');
  });

  it('reloadFails_keepsTheLastOverviewAndSaysItIsStale', async () => {
    // GIVEN
    await createFixture();
    fakes.overview.set({ value: overview([sourceOverview({ status: 'ACTIVE' })]) });
    fixture.detectChanges();

    // WHEN
    fakes.overview.set({ error: new Error('down') });
    fixture.detectChanges();

    // THEN
    expect(text()).toContain('Funcionando');
    expect(text()).toContain('No se pudo actualizar');
  });

  it('periodChangeThenReadFails_showsNoFigureOfThePreviousPeriod', async () => {
    // GIVEN the figures of the whole history on screen
    await createFixture();
    fakes.overview.set({ value: overview([sourceOverview({ status: 'ACTIVE' })]) });
    fixture.detectChanges();

    // WHEN the admin picks 7 days and that read fails
    fixture.componentInstance.selectedPeriod.set('7d');
    fixture.detectChanges();
    expect(text()).not.toContain('Funcionando');
    fakes.overview.set({ error: new Error('down') });
    fixture.detectChanges();

    // THEN nothing of the previous period stays under "7 days": the error is the one of a first read
    expect(text()).not.toContain('Funcionando');
    expect(text()).toContain('No se pudo cargar el estado de los eventos');
  });

  it('overviewNeverLoads_showsTheErrorWithRetry', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fakes.overview.set({ error: new Error('down') });
    fixture.detectChanges();

    // THEN
    expect(text()).toContain('No se pudo cargar el estado de los eventos');
  });

  it('routeTeam_opensTheReceivedEventsFilteredBySource', async () => {
    // GIVEN / WHEN: the old `ingestion/:team` link
    await createFixture({ team: 'T02' });
    fakes.overview.set({ value: overview([sourceOverview({ sourceTeam: 'T02' })]) });
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.activeView()).toBe('history');
    expect(fixture.componentInstance.sourceTeam()).toBe('T02');
  });

  it('noPeriod_opensTheWholeHistory', async () => {
    // GIVEN / WHEN
    await createFixture();

    // THEN: the "Todo" option is the first one and the one chosen
    expect(fixture.componentInstance.selectedPeriod()).toBe('all');
    expect(fakes.overviewFrom[0]()).toBe(ALL_HISTORY_FROM);
  });

  it('unknownPeriod_opensTheWholeHistory', async () => {
    // GIVEN / WHEN
    await createFixture({ period: '3y' });

    // THEN
    expect(fixture.componentInstance.selectedPeriod()).toBe('all');
  });

  it('period_isTheChosenWindowEndingNow', async () => {
    // GIVEN
    vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
    vi.setSystemTime(new Date('2026-10-28T12:00:00.500Z'));
    await createFixture({ period: '24h' });

    // WHEN
    const from = fakes.overviewFrom[0]();

    // THEN
    expect(from).toBe('2026-10-27T12:00:00.000Z');
  });

  it('polling_movesThePeriodToNowWhileVisible', async () => {
    // GIVEN
    vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
    vi.setSystemTime(new Date('2026-10-28T12:00:00Z'));
    await createFixture({ period: '24h' });
    const before = fakes.overviewFrom[0]();

    // WHEN
    vi.setSystemTime(new Date('2026-10-28T12:00:10Z'));
    vi.advanceTimersByTime(MONITOR_REFRESH_MS);

    // THEN
    expect(fakes.overviewFrom[0]()).not.toBe(before);
  });

  it('polling_overTheWholeHistory_readsTheOverviewAgain', async () => {
    // GIVEN: its start never moves, so the request alone would not change
    vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
    vi.setSystemTime(new Date('2026-10-28T12:00:00Z'));
    await createFixture();

    // WHEN
    vi.setSystemTime(new Date('2026-10-28T12:00:10Z'));
    vi.advanceTimersByTime(MONITOR_REFRESH_MS);

    // THEN
    expect(fakes.overview.reloadCalls).toBe(1);
  });

  it('refreshTwiceInTheSameSecond_reloadsAnyway', async () => {
    // GIVEN
    vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
    vi.setSystemTime(new Date('2026-10-28T12:00:00Z'));
    await createFixture({ period: '24h' });

    // WHEN
    fixture.componentInstance.refresh();

    // THEN
    expect(fakes.overview.reloadCalls).toBe(1);
  });

  it('presetPeriod_updatesOverviewWindow', async () => {
    // GIVEN
    vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
    vi.setSystemTime(new Date('2026-10-28T12:00:00Z'));
    await createFixture({ period: '24h' });

    // WHEN selecting 7d preset
    (fixture.componentInstance as unknown as { setPeriod: (val: string) => void }).setPeriod('7d');
    fixture.detectChanges();

    // THEN preset and overview query window are updated
    expect(fixture.componentInstance.selectedPeriod()).toBe('7d');
    expect(fixture.componentInstance.from()).toBe('2026-10-21T12:00:00.000Z');
    expect(fixture.componentInstance.to()).toBe('2026-10-28T12:00:00.000Z');
    expect(fakes.overviewFrom[0]()).toBe('2026-10-21T12:00:00.000Z');
  });

  it('summaryCards_renderSemanticTonesWithoutHintDescriptions', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fakes.overview.set({
      value: overview([
        sourceOverview({
          sourceTeam: 'T03',
          status: 'FAILING',
          eventsProcessed: 120,
          failures: 4,
          openFailures: 2,
          recoveredFailures: 2,
        }),
      ]),
    });
    fixture.detectChanges();

    // THEN
    const statHints = (fixture.nativeElement as HTMLElement).querySelectorAll('.tpi-sub');
    expect(statHints.length).toBe(0);
    const statValues = (fixture.nativeElement as HTMLElement).querySelectorAll('.tpi-v');
    expect(statValues.length).toBe(5);
    expect(statValues[0].classList.contains('tone-danger')).toBe(true);
    expect(statValues[1].classList.contains('tone-primary')).toBe(true);
    expect(statValues[2].classList.contains('tone-danger')).toBe(true);
  });
});
