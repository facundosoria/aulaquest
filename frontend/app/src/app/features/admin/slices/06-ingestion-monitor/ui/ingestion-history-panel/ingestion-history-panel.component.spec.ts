import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { GenericPagination, GenericTable, GenericTableRow } from '@2026-p4-fe/ui';

import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import {
  INGESTION_PAGE_SIZE,
  IngestionHistoryFilters,
  NO_SEARCH,
} from '../../data-access/ingestion-monitor.model';
import { IngestionMonitorService, PagedQuery } from '../../data-access/ingestion-monitor.service';
import { SEARCH_DEBOUNCE_MS } from '../../data-access/ingestion-search';
import {
  acceptedEvent,
  failure,
  MonitorFakes,
  monitorFakes,
  page,
  sourceOverview,
} from '../../testing/ingestion-monitor.testing';
import { IngestionHistoryPanelComponent } from './ingestion-history-panel.component';

const FROM = '2026-10-27T12:00:00.000Z';
const TO = '2026-10-28T12:00:00.000Z';

describe('IngestionHistoryPanelComponent', () => {
  let fixture: ComponentFixture<IngestionHistoryPanelComponent>;
  let fakes: MonitorFakes;
  let requestCourses: ReturnType<typeof vi.fn>;

  async function createFixture(): Promise<void> {
    fakes = monitorFakes();
    requestCourses = vi.fn();
    await TestBed.configureTestingModule({
      imports: [IngestionHistoryPanelComponent],
      providers: [
        { provide: IngestionMonitorService, useValue: fakes.service },
        {
          provide: CourseLookupService,
          useValue: {
            names: signal<ReadonlyMap<string, string>>(new Map([['c-1', 'Programación IV']])),
            request: requestCourses,
          },
        },
        provideSpanishI18n(),
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(IngestionHistoryPanelComponent);
    fixture.componentRef.setInput('period', '24h');
    fixture.componentRef.setInput('from', FROM);
    fixture.componentRef.setInput('to', TO);
    fixture.componentRef.setInput('sources', [
      sourceOverview({
        sourceTeam: 'T03',
        eventTypes: [
          { eventType: 'CHALLENGE_COMPLETED', events: 90 },
          { eventType: 'CHALLENGE_ABORTED', events: 5 },
        ],
      }),
      sourceOverview({
        sourceTeam: 'T02',
        eventTypes: [{ eventType: 'COURSE_CREATED', events: 1 }],
      }),
    ]);
    fixture.detectChanges();
  }

  function query(): PagedQuery<IngestionHistoryFilters> {
    return fakes.historyQuery[0]() as PagedQuery<IngestionHistoryFilters>;
  }

  /** The label and value pairs of the drawer of the open event, wherever the drawer renders. */
  function drawerFields(): { label: string; value: string }[] {
    const host = fixture.nativeElement as HTMLElement;
    const list = host.querySelector('dl.fields') ?? document.querySelector('dl.fields');
    const labels = Array.from(list?.querySelectorAll('dt') ?? []);
    return labels.map(dt => ({
      label: dt.textContent?.trim() ?? '',
      value: dt.nextElementSibling?.textContent?.trim() ?? '',
    }));
  }

  /** A refresh of the page; the real resource reads its request on every change. */
  function moveWindow(from: string, to: string): void {
    fixture.componentRef.setInput('from', from);
    fixture.componentRef.setInput('to', to);
    query();
  }

  function goToPage(index: number): void {
    fixture.componentInstance.page.set(index);
    query();
  }

  function windowOf(q: { from: string; to: string; page: number }): object {
    return { from: q.from, to: q.to, page: q.page };
  }

  function open(row: GenericTableRow): void {
    (fixture.componentInstance as unknown as { open: (r: GenericTableRow) => void }).open(row);
  }

  it('init_requestsNewestFirstWithoutFilters', async () => {
    // GIVEN / WHEN
    await createFixture();

    // THEN
    expect(query()).toEqual({
      from: FROM,
      to: TO,
      page: 0,
      size: INGESTION_PAGE_SIZE,
      filters: { sourceTeam: '', eventType: '', search: NO_SEARCH },
    });
  });

  it('headerArrow_sortsByTheColumnInsteadOfAnOrderSelect', async () => {
    // GIVEN
    await createFixture();
    const toolbar = (fixture.nativeElement as HTMLElement).querySelector('.toolbar');
    expect(toolbar?.querySelectorAll('generic-select').length).toBe(2);

    // WHEN: the arrow of "Recibido", oldest first
    (
      fixture.componentInstance as unknown as {
        setSort: (event: { key: string; direction: 'asc' | 'desc' }) => void;
      }
    ).setSort({ key: 'receivedAt', direction: 'asc' });
    fixture.detectChanges();

    // THEN: the scope is a name only this screen knows, so it has no arrow
    expect(query().sort).toEqual({ column: 'receivedAt', direction: 'ASC' });
    expect(
      fixture.componentInstance
        .columns()
        .filter(column => column.sortable)
        .map(column => column.key),
    ).toEqual(['receivedAt', 'sourceTeam', 'eventType']);
  });

  it('search_sendsTheEventsAndSourcesItMatched', async () => {
    // GIVEN
    vi.useFakeTimers();
    await createFixture();

    // WHEN: "Desafío completado" is the name of an event T03 had
    fixture.componentInstance.searchText.set('completado');
    fixture.detectChanges();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);
    fixture.detectChanges();

    // THEN
    expect(query().filters.search.eventTypes).toEqual(['CHALLENGE_COMPLETED']);
    expect(query().filters.search.text).toBe('completado');
    vi.useRealTimers();
  });

  it('pageSize_isSentWithTheRequest', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fixture.componentInstance.pageSize.set(10);
    fixture.detectChanges();
    // The answer to the new query arrives after it was asked
    fakes.history.set({ value: page([acceptedEvent()]) });
    fixture.detectChanges();

    // THEN
    expect(query().size).toBe(10);
    const pager = fixture.debugElement.query(By.directive(GenericPagination))
      .componentInstance as GenericPagination;
    expect(pager.pageSizeLabel()).toBe('Filas por página');
  });

  it('nextPage_keepsTheWindowOfTheFirstPageSoInsertedRowsDoNotShiftTheOffsets', async () => {
    // GIVEN
    await createFixture();
    moveWindow('2026-10-27T12:00:10.000Z', '2026-10-28T12:00:10.000Z');

    // WHEN
    goToPage(1);
    moveWindow('2026-10-27T12:00:20.000Z', '2026-10-28T12:00:20.000Z');

    // THEN
    expect(windowOf(query())).toEqual({
      from: '2026-10-27T12:00:10.000Z',
      to: '2026-10-28T12:00:10.000Z',
      page: 1,
    });
  });

  it('periodChangeOnALaterPage_goesBackToTheFirstPageOfTheNewPeriod', async () => {
    // GIVEN
    await createFixture();
    goToPage(1);

    // WHEN
    fixture.componentRef.setInput('period', '7d');
    moveWindow('2026-10-21T12:00:00.000Z', TO);

    // THEN
    expect(windowOf(query())).toEqual({ from: '2026-10-21T12:00:00.000Z', to: TO, page: 0 });
  });

  it('sourceChangeThenRequestFails_showsNoRowOfThePreviousSource', async () => {
    // GIVEN: the events of T03 on screen
    await createFixture();
    fakes.history.set({ value: page([acceptedEvent()]) });
    fixture.detectChanges();

    // WHEN: the admin picks T02 and that request fails
    fixture.componentRef.setInput('sourceTeam', 'T02');
    fakes.history.set({ error: new Error('down') });
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.rows()).toEqual([]);
    expect(fixture.componentInstance.hasPage()).toBe(false);
  });

  it('sourceWithoutEvents_saysNoneArrivedFromItByItsName', async () => {
    // GIVEN: opened from the menu of a source
    await createFixture();
    fixture.componentRef.setInput('sourceTeam', 'T02');

    // WHEN
    fakes.history.set({ value: page([]) });
    fixture.detectChanges();

    // THEN
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'No llegaron eventos de Cursos con estos filtros en el período.',
    );
  });

  it('reloadOfTheSameQueryFails_keepsTheRows', async () => {
    // GIVEN
    await createFixture();
    fakes.history.set({ value: page([acceptedEvent()]) });
    fixture.detectChanges();

    // WHEN
    fakes.history.set({ error: new Error('down') });
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.rows().length).toBe(1);
    expect(fixture.componentInstance.reloadFailed()).toBe(true);
  });

  it('typeOptions_onlyOfferTheTypesSeenForTheFilteredSource', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fixture.componentRef.setInput('sourceTeam', 'T02');
    fixture.detectChanges();

    // THEN
    const values = fixture.componentInstance.typeOptions().map(option => option.value);
    expect(values).toEqual(['', 'COURSE_CREATED']);
  });

  it('rows_showTheCourseByNameAndAskForTheCourses', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fakes.history.set({ value: page([acceptedEvent({ scope: 'COURSE', courseId: 'c-1' })]) });
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.rows()[0]['scope']).toBe('Programación IV');
    expect(requestCourses).toHaveBeenCalledWith(new Set(['c-1']));
  });

  it('row_opensTheDetailByItsRowId', async () => {
    // GIVEN
    await createFixture();
    fakes.history.set({ value: page([acceptedEvent()]) });
    fixture.detectChanges();

    // WHEN
    open(fixture.componentInstance.rows()[0]);

    // THEN
    expect(fakes.detailId[0]()).toBe('5b0e7c1a-uuid');
  });

  it('rowMenu_offersViewDetailAndOpensTheSameDetailAsTheRow', async () => {
    // GIVEN
    await createFixture();
    fakes.history.set({ value: page([acceptedEvent()]) });
    fixture.detectChanges();
    const table = fixture.debugElement.query(By.directive(GenericTable))
      .componentInstance as GenericTable;

    // THEN: the ⋮ menu of every row, named after its event, offers the detail
    expect(table.actionsMode()).toBe('menu');
    expect(table.actionsHeader()).toBe('Acciones');
    expect(table.actionsLabelKey()).toBe('actionsLabel');
    expect(table.actions()).toEqual([{ id: 'view-detail', label: 'Ver detalle' }]);
    // Named after the event and its moment, so the menus of rows of one event stay apart
    const label = String(fixture.componentInstance.rows()[0]['actionsLabel']);
    expect(label).toContain(' · ');
    expect(label.startsWith(String(fixture.componentInstance.rows()[0]['eventLabel']))).toBe(true);

    // WHEN another action of the menu is picked, nothing opens
    table.actionClick.emit({
      row: fixture.componentInstance.rows()[0],
      action: { id: 'other', label: 'Otra' },
    });
    expect(fakes.detailId[0]()).toBe('');

    // WHEN
    table.actionClick.emit({
      row: fixture.componentInstance.rows()[0],
      action: table.actions()[0],
    });

    // THEN
    expect(fakes.detailId[0]()).toBe('5b0e7c1a-uuid');
  });

  it('rowOfAnOlderBackendWithoutId_doesNotOpenADetail', async () => {
    // GIVEN
    await createFixture();
    fakes.history.set({ value: page([acceptedEvent({ id: undefined })]) });
    fixture.detectChanges();

    // WHEN
    open(fixture.componentInstance.rows()[0]);

    // THEN
    expect(fakes.detailId[0]()).toBe('');
  });

  it('detail_showsTheTraceOfEarlierFailures', async () => {
    // GIVEN
    await createFixture();
    fixture.componentInstance.selectedId.set('5b0e7c1a-uuid');

    // WHEN
    fakes.detail.set({
      value: {
        event: acceptedEvent(),
        failures: [failure({ status: 'RECOVERED', recoveredAt: '2026-10-28T11:00:00Z' })],
      },
    });
    fixture.detectChanges();

    // THEN
    const detail = fixture.componentInstance.detail();
    expect(detail?.failures.length).toBe(1);
    expect(detail?.failures[0].status).toBe('Resuelto');
    expect(detail?.failures[0].reason).toBe('Falló: Datos con formato incorrecto');
  });

  it('detail_withChallenge_showsItsIdentifier', async () => {
    // GIVEN
    await createFixture();
    fixture.componentInstance.selectedId.set('5b0e7c1a-uuid');

    // WHEN
    fakes.detail.set({
      value: { event: acceptedEvent({ challengeId: ' ch-9 ' }), failures: [] },
    });
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.detail()?.challengeId).toBe('ch-9');
    const challenge = drawerFields().find(field => field.label === 'Desafío');
    expect(challenge?.value).toBe('ch-9');
  });

  it('detail_withoutChallenge_hidesTheField', async () => {
    // GIVEN
    await createFixture();
    fixture.componentInstance.selectedId.set('5b0e7c1a-uuid');

    // WHEN: a newer backend sends null; an older one does not send it at all
    fakes.detail.set({ value: { event: acceptedEvent({ challengeId: null }), failures: [] } });
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.detail()?.challengeId).toBe('');
    const labels = drawerFields().map(field => field.label);
    expect(labels).toContain('Evento');
    expect(labels).not.toContain('Desafío');
  });

  it('detailOfAnotherEvent_isNotShownForTheSelectedOne', async () => {
    // GIVEN
    await createFixture();
    fixture.componentInstance.selectedId.set('other');

    // WHEN
    fakes.detail.set({ value: { event: acceptedEvent(), failures: [] } });

    // THEN
    expect(fixture.componentInstance.detail()).toBeNull();
  });

  it('dateRangeFilters_resolveCivilDayBoundariesInPlatformTimezone', async () => {
    // GIVEN: default platform zone is America/Argentina/Cordoba (UTC-3)
    await createFixture();

    // WHEN: the admin filters from 2026-10-15 to 2026-10-16
    fixture.componentInstance.dateFrom.set('2026-10-15');
    fixture.componentInstance.dateTo.set('2026-10-16');
    fixture.detectChanges();

    // THEN: 15/10 00:00 in Córdoba is 15/10 03:00 UTC, and exclusive end is 17/10 03:00 UTC
    expect(windowOf(query())).toEqual({
      from: '2026-10-15T03:00:00.000Z',
      to: '2026-10-17T03:00:00.000Z',
      page: 0,
    });
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Mostrando el rango de fechas elegido en lugar del período general.',
    );
  });

  it('dateChangeOnLaterPage_resetsPageToZero', async () => {
    // GIVEN
    await createFixture();
    goToPage(2);

    // WHEN
    fixture.componentInstance.dateFrom.set('2026-10-20');
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.page()).toBe(0);
    expect(query().page).toBe(0);
  });

  it('clearFilters_clearsBothCustomDatesAndRestoresPeriodWindow', async () => {
    // GIVEN
    await createFixture();
    fixture.componentInstance.dateFrom.set('2026-10-15');
    fixture.componentInstance.dateTo.set('2026-10-16');
    fixture.detectChanges();
    expect(fixture.componentInstance.hasFilters()).toBe(true);

    // WHEN
    (fixture.componentInstance as unknown as { clearFilters: () => void }).clearFilters();
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.dateFrom()).toBe('');
    expect(fixture.componentInstance.dateTo()).toBe('');
    expect(windowOf(query())).toEqual({ from: FROM, to: TO, page: 0 });
  });

  it('invalidDateRange_whenInvertedOrExceeding31Days_showsFieldErrorAndKeepsLastValidQuery', async () => {
    // GIVEN
    await createFixture();

    // WHEN: inverted range (from > to)
    fixture.componentInstance.dateFrom.set('2026-10-20');
    fixture.componentInstance.dateTo.set('2026-10-15');
    fixture.detectChanges();

    // THEN: error exposed on the `to` field and request window unchanged
    expect(fixture.componentInstance.dateToError()).toBe(
      'La fecha de inicio tiene que ser anterior o igual a la de fin.',
    );
    expect(windowOf(query())).toEqual({ from: FROM, to: TO, page: 0 });

    // WHEN: range exceeds 31 days (e.g. Oct 1 to Nov 5 = 36 days)
    fixture.componentInstance.dateFrom.set('2026-10-01');
    fixture.componentInstance.dateTo.set('2026-11-05');
    fixture.detectChanges();

    // THEN: error exposed and request window still unchanged
    expect(fixture.componentInstance.dateToError()).toBe('El período puede abarcar hasta 31 días.');
    expect(windowOf(query())).toEqual({ from: FROM, to: TO, page: 0 });
  });
});
