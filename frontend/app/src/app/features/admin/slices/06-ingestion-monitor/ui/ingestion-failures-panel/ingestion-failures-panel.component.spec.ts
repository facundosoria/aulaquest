import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { GenericPagination, GenericTable } from '@2026-p4-fe/ui';

import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import {
  INGESTION_PAGE_SIZE,
  IngestionFailureFilters,
  NO_SEARCH,
} from '../../data-access/ingestion-monitor.model';
import { IngestionMonitorService, PagedQuery } from '../../data-access/ingestion-monitor.service';
import { SEARCH_DEBOUNCE_MS } from '../../data-access/ingestion-search';
import {
  failure,
  MonitorFakes,
  monitorFakes,
  page,
  sourceOverview,
} from '../../testing/ingestion-monitor.testing';
import { IngestionFailuresPanelComponent } from './ingestion-failures-panel.component';

const FROM = '2026-10-27T12:00:00.000Z';
const TO = '2026-10-28T12:00:00.000Z';

describe('IngestionFailuresPanelComponent', () => {
  let fixture: ComponentFixture<IngestionFailuresPanelComponent>;
  let fakes: MonitorFakes;

  async function createFixture(): Promise<void> {
    fakes = monitorFakes();
    await TestBed.configureTestingModule({
      imports: [IngestionFailuresPanelComponent],
      providers: [
        { provide: IngestionMonitorService, useValue: fakes.service },
        provideSpanishI18n(),
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(IngestionFailuresPanelComponent);
    fixture.componentRef.setInput('period', '24h');
    fixture.componentRef.setInput('from', FROM);
    fixture.componentRef.setInput('to', TO);
    fixture.componentRef.setInput('sources', [
      sourceOverview({ sourceTeam: 'T03', deadLetteredWithoutDetail: 57 }),
      sourceOverview({ sourceTeam: 'T02', topic: 'courses.events', deadLetteredWithoutDetail: 0 }),
    ]);
    fixture.detectChanges();
  }

  function query(): PagedQuery<IngestionFailureFilters> {
    return fakes.failuresQuery[0]() as PagedQuery<IngestionFailureFilters>;
  }

  /**
   * What the page does on every refresh: both ends of the period move. The real resource reads its
   * request on every change, so the fake query is read here as well.
   */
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

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  it('init_opensOnTheUnresolvedErrors', async () => {
    // GIVEN / WHEN
    await createFixture();

    // THEN
    expect(query()).toEqual({
      from: FROM,
      to: TO,
      page: 0,
      size: INGESTION_PAGE_SIZE,
      filters: { sourceTeam: '', status: 'FAILED', stage: '', search: NO_SEARCH },
    });
  });

  it('toolbar_isTheSearchAndTheFiltersOfTheOtherLists', async () => {
    // GIVEN / WHEN
    await createFixture();

    // THEN: the rows per page belong to the pager, not to the toolbar
    const toolbar = (fixture.nativeElement as HTMLElement).querySelector('.toolbar');
    expect(toolbar?.querySelector('generic-search-field')).not.toBeNull();
    expect(toolbar?.querySelectorAll('generic-select').length).toBe(3);
    expect(toolbar?.textContent).not.toContain('Filas por página');
  });

  it('clearFilters_appearsOnceSomethingNarrowsTheListAndGoesBack', async () => {
    // GIVEN
    await createFixture();
    expect(text()).not.toContain('Limpiar filtros');
    fixture.componentRef.setInput('sourceTeam', 'T02');
    fixture.componentInstance.stage.set('PAYLOAD');
    fixture.detectChanges();
    expect(text()).toContain('Limpiar filtros');

    // WHEN
    (fixture.componentInstance as unknown as { clearFilters: () => void }).clearFilters();
    fixture.detectChanges();

    // THEN: back to the unresolved errors of every source
    expect(query().filters).toEqual({
      sourceTeam: '',
      status: 'FAILED',
      stage: '',
      search: NO_SEARCH,
    });
    expect(text()).not.toContain('Limpiar filtros');
  });

  it('rows_showThePagerWithTheRowsPerPage', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fakes.failures.set({ value: page([failure()]) });
    fixture.detectChanges();

    // THEN
    const pager = fixture.debugElement.query(By.directive(GenericPagination))
      .componentInstance as GenericPagination;
    expect(pager.pageSizeLabel()).toBe('Filas por página');
    expect(pager.sizeOptions().map(option => option.value)).toEqual(['20', '50', '100', 'custom']);
  });

  it('headerArrow_sortsTheWholeListOnTheBackendAndStartsOver', async () => {
    // GIVEN
    await createFixture();
    fixture.componentInstance.page.set(2);

    // WHEN: the arrow of "Motivo", as the kit table emits it
    (
      fixture.componentInstance as unknown as {
        setSort: (event: { key: string; direction: 'asc' | 'desc' }) => void;
      }
    ).setSort({ key: 'reasonCode', direction: 'asc' });
    fixture.detectChanges();

    // THEN
    expect(query().sort).toEqual({ column: 'reasonCode', direction: 'ASC' });
    expect(query().page).toBe(0);
    expect(fixture.componentInstance.columns().every(column => column.sortable)).toBe(true);
  });

  it('search_sendsTheNamesItMatchedNeverAnIdentifier', async () => {
    // GIVEN
    vi.useFakeTimers();
    await createFixture();
    fixture.componentInstance.page.set(2);

    // WHEN: "Desafíos" is the name of T03 on screen
    fixture.componentInstance.searchText.set('desafios');
    fixture.detectChanges();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);
    fixture.detectChanges();

    // THEN: a new search starts on the first page
    expect(query().filters.search).toEqual({
      text: 'desafios',
      sourceTeams: ['T03'],
      eventTypes: [],
      reasons: [],
    });
    expect(query().page).toBe(0);
    vi.useRealTimers();
  });

  it('searchWithoutRows_saysNothingMatchesWhatWasTyped', async () => {
    // GIVEN
    vi.useFakeTimers();
    await createFixture();
    fixture.componentInstance.searchText.set('zzz');
    fixture.detectChanges();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);

    // WHEN
    fakes.failures.set({ value: page([]) });
    fixture.detectChanges();

    // THEN
    expect(text()).toContain('Ninguna fila del período coincide con «zzz»');
    vi.useRealTimers();
  });

  it('sourceWithoutErrors_saysThatSourceHasNoneByItsName', async () => {
    // GIVEN: opened from the menu of a source
    await createFixture();
    fixture.componentInstance.sourceTeam.set('T03');

    // WHEN
    fakes.failures.set({ value: page([]) });
    fixture.detectChanges();

    // THEN
    expect(text()).toContain('Desafíos no tiene errores con estos filtros en el período.');
  });

  it('sourceWithoutUnresolvedErrors_opensOnAllItsErrorsNotOnAnEmptyList', async () => {
    // GIVEN: a source that has solved errors but none unresolved
    await createFixture();
    fixture.componentRef.setInput('sources', [
      sourceOverview({ sourceTeam: 'T03', openFailures: 0 }),
      sourceOverview({ sourceTeam: 'T02', topic: 'courses.events', openFailures: 4 }),
    ]);

    // WHEN: it is opened from its menu
    fixture.componentInstance.sourceTeam.set('T03');
    fixture.detectChanges();

    // THEN: the list asks for every status, so its solved errors show
    expect(query().filters.sourceTeam).toBe('T03');
    expect(query().filters.status).toBe('');
    expect(fixture.componentInstance.hasFilters()).toBe(true);
  });

  it('sourceWithUnresolvedErrors_opensOnTheUnresolvedOnes', async () => {
    // GIVEN
    await createFixture();
    fixture.componentRef.setInput('sources', [
      sourceOverview({ sourceTeam: 'T03', openFailures: 3 }),
      sourceOverview({ sourceTeam: 'T02', topic: 'courses.events', openFailures: 0 }),
    ]);

    // WHEN
    fixture.componentInstance.sourceTeam.set('T03');
    fixture.detectChanges();

    // THEN
    expect(query().filters.sourceTeam).toBe('T03');
    expect(query().filters.status).toBe('FAILED');
    expect(fixture.componentInstance.hasFilters()).toBe(true);
  });

  it('statusChosenByHand_isKeptWhenTheSourcesRefresh', async () => {
    // GIVEN: a source with unresolved errors, and the admin looking at the solved ones
    await createFixture();
    fixture.componentRef.setInput('sources', [
      sourceOverview({ sourceTeam: 'T03', openFailures: 3 }),
    ]);
    fixture.componentInstance.sourceTeam.set('T03');
    fixture.componentInstance.status.set('RECOVERED');
    fixture.detectChanges();

    // WHEN: the page polls and that source has no unresolved errors any more
    fixture.componentRef.setInput('sources', [
      sourceOverview({ sourceTeam: 'T03', openFailures: 0 }),
    ]);
    fixture.detectChanges();

    // THEN: what the admin chose stays
    expect(query().filters.sourceTeam).toBe('T03');
    expect(query().filters.status).toBe('RECOVERED');
  });

  it('sourceChange_worksOutTheOpeningStatusAgainForTheNewSource', async () => {
    // GIVEN: one source with unresolved errors and one without
    await createFixture();
    fixture.componentRef.setInput('sources', [
      sourceOverview({ sourceTeam: 'T03', openFailures: 3 }),
      sourceOverview({ sourceTeam: 'T02', topic: 'courses.events', openFailures: 0 }),
    ]);
    fixture.componentInstance.sourceTeam.set('T03');
    fixture.detectChanges();
    expect(query().filters.status).toBe('FAILED');

    // WHEN: the admin picks the other one, and then goes back to every source
    fixture.componentInstance.sourceTeam.set('T02');
    fixture.detectChanges();
    expect(query().filters.status).toBe('');
    fixture.componentInstance.sourceTeam.set('');
    fixture.detectChanges();

    // THEN: every source opens on the unresolved errors again
    expect(query().filters.status).toBe('FAILED');
  });

  it('everySourceWithoutErrors_keepsTheGeneralMessage', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fakes.failures.set({ value: page([]) });
    fixture.detectChanges();

    // THEN
    expect(text()).toContain('No hay errores con estos filtros en el período.');
  });

  it('pageSize_isSentAndStartsOver', async () => {
    // GIVEN
    await createFixture();
    fixture.componentInstance.page.set(3);

    // WHEN
    fixture.componentInstance.pageSize.set(50);
    fixture.detectChanges();

    // THEN
    expect(query().size).toBe(50);
    expect(query().page).toBe(0);
  });

  it('sourcesRefresh_keepsALaterPageOfTheSameSearch', async () => {
    // GIVEN: page 2 of a search
    vi.useFakeTimers();
    await createFixture();
    fixture.componentInstance.searchText.set('desafios');
    fixture.detectChanges();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);
    fixture.componentInstance.page.set(2);
    query();

    // WHEN: the page polls and hands the same sources again
    fixture.componentRef.setInput('sources', [
      sourceOverview({ sourceTeam: 'T03', deadLetteredWithoutDetail: 57 }),
      sourceOverview({ sourceTeam: 'T02', topic: 'courses.events', deadLetteredWithoutDetail: 0 }),
    ]);
    fixture.detectChanges();

    // THEN
    expect(query().page).toBe(2);
    vi.useRealTimers();
  });

  it('errorsBeforeV57_areCountedNeverListed', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fakes.failures.set({ value: page([]) });
    fixture.detectChanges();

    // THEN
    expect(text()).toContain('Hay 57 errores anteriores');
    expect(text()).toContain('Sin errores');
  });

  it('sourceFilter_onlyCountsTheErrorsWithoutDetailOfThatSource', async () => {
    // GIVEN
    await createFixture();
    fakes.failures.set({ value: page([]) });

    // WHEN
    fixture.componentRef.setInput('sourceTeam', 'T02');
    fixture.detectChanges();

    // THEN
    expect(text()).not.toContain('errores anteriores');
    expect(query().filters.sourceTeam).toBe('T02');
  });

  it('laterPage_keepsThePeriodItWasOpenedWith', async () => {
    // GIVEN
    await createFixture();
    fixture.componentInstance.page.set(1);
    expect(query().from).toBe(FROM);

    // WHEN
    moveWindow('2026-10-27T12:00:10.000Z', '2026-10-28T12:00:10.000Z');

    // THEN
    expect(windowOf(query())).toEqual({ from: FROM, to: TO, page: 1 });
  });

  it('nextPage_keepsTheWindowOfTheFirstPageSoInsertedRowsDoNotShiftTheOffsets', async () => {
    // GIVEN: the polling moved the first page twice
    await createFixture();
    moveWindow('2026-10-27T12:00:10.000Z', '2026-10-28T12:00:10.000Z');
    moveWindow('2026-10-27T12:00:20.000Z', '2026-10-28T12:00:20.000Z');

    // WHEN: the reader goes to page 2 and then 3 while the polling keeps moving
    goToPage(1);
    moveWindow('2026-10-27T12:00:30.000Z', '2026-10-28T12:00:30.000Z');
    goToPage(2);

    // THEN: both pages read the window the first page last showed, end included
    expect(windowOf(query())).toEqual({
      from: '2026-10-27T12:00:20.000Z',
      to: '2026-10-28T12:00:20.000Z',
      page: 2,
    });
  });

  it('periodChangeOnALaterPage_goesBackToTheFirstPageOfTheNewPeriod', async () => {
    // GIVEN
    await createFixture();
    fixture.componentInstance.page.set(1);

    // WHEN: 24 h to 7 d, as the page does it
    fixture.componentRef.setInput('period', '7d');
    moveWindow('2026-10-21T12:00:00.000Z', TO);

    // THEN
    expect(fixture.componentInstance.page()).toBe(0);
    expect(windowOf(query())).toEqual({ from: '2026-10-21T12:00:00.000Z', to: TO, page: 0 });
  });

  it('sourceChangeFromTheSourcesTable_goesBackToTheFirstPage', async () => {
    // GIVEN
    await createFixture();
    fixture.componentInstance.page.set(2);

    // WHEN
    fixture.componentRef.setInput('sourceTeam', 'T02');

    // THEN
    expect(query().page).toBe(0);
    expect(query().filters.sourceTeam).toBe('T02');
  });

  it('filterChangeThenRequestFails_showsNoRowOfThePreviousFilter', async () => {
    // GIVEN: the errors of T03 on screen
    await createFixture();
    fakes.failures.set({ value: page([failure()]) });
    fixture.detectChanges();

    // WHEN: the admin picks T02 and that request fails
    fixture.componentRef.setInput('sourceTeam', 'T02');
    fakes.failures.set({ error: new Error('down') });
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.rows()).toEqual([]);
    expect(fixture.componentInstance.hasPage()).toBe(false);
    expect(fixture.componentInstance.reloadFailed()).toBe(false);
  });

  it('filterChangeWhileLoading_doesNotShowTheOldResponseUnderTheNewFilter', async () => {
    // GIVEN
    await createFixture();
    const t03 = page([failure()]);
    fakes.failures.set({ value: t03 });
    fixture.detectChanges();

    // WHEN: the filter changes and the resource still holds the T03 answer
    fixture.componentRef.setInput('sourceTeam', 'T02');
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.rows()).toEqual([]);

    // WHEN: the T02 answer arrives
    fakes.failures.set({ value: page([failure({ id: 'f-2', sourceTeam: 'T02' })]) });
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.rows().map(row => row['id'])).toEqual(['f-2']);
  });

  it('filterChange_closesTheDrawerOfTheOldList', async () => {
    // GIVEN
    await createFixture();
    fixture.componentInstance.selected.set(failure());

    // WHEN
    fixture.componentInstance.status.set('RECOVERED');

    // THEN
    expect(fixture.componentInstance.selected()).toBeNull();
  });

  it('rows_speakInPlainWordsAndShowNoIdentifier', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fakes.failures.set({ value: page([failure()]) });
    fixture.detectChanges();

    // THEN
    // Each cell keeps the code the backend sorts by, and shows its words
    const row = fixture.componentInstance.rows()[0];
    expect(row['reasonLabel']).toBe('Datos con formato incorrecto');
    expect(row['statusLabel']).toBe('Sin resolver');
    expect(text()).toContain('Datos con formato incorrecto');
    expect(text()).not.toContain('INVALID_PAYLOAD');
    expect(Object.values(row)).not.toContain('evt-1');
    expect(text()).not.toContain('evt-1');
    expect(fixture.componentInstance.columns().map(column => column.key)).toEqual([
      'failedAt',
      'sourceTeam',
      'eventType',
      'reasonCode',
      'status',
    ]);
  });

  it('rowMenu_offersViewDetailAndOpensTheFailure', async () => {
    // GIVEN
    await createFixture();
    fakes.failures.set({ value: page([failure()]) });
    fixture.detectChanges();
    const table = fixture.debugElement.query(By.directive(GenericTable))
      .componentInstance as GenericTable;

    // THEN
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
    expect(fixture.componentInstance.selected()).toBeNull();

    // WHEN
    table.actionClick.emit({
      row: fixture.componentInstance.rows()[0],
      action: table.actions()[0],
    });

    // THEN
    expect(fixture.componentInstance.selected()?.id).toBe(failure().id);
  });

  it('row_opensWhatHappenedAndWhatToDoForTheSource', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fixture.componentInstance.selected.set(failure());
    fixture.detectChanges();

    // THEN
    const detail = fixture.componentInstance.detail();
    expect(detail?.causeKnown).toBe(true);
    expect(detail?.cause).toContain('no tienen el formato acordado');
    expect(detail?.action).toContain('equipo de Desafíos');
    expect(detail?.problem).toBe('Datos del evento');
    expect(detail?.attempts).toBeNull();
    expect(detail?.copy).toBe('Guardada en challenges.events.DLT');
  });

  it('drawer_keepsTheTechnicalDetailFoldedAndWithoutIdentifiers', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fixture.componentInstance.selected.set(failure());
    fixture.detectChanges();

    // THEN
    const drawer = (fixture.nativeElement as HTMLElement).ownerDocument.body;
    expect(drawer.querySelector('generic-disclosure')).not.toBeNull();
    expect(drawer.textContent).not.toContain('evt-1');
    expect(drawer.textContent).not.toContain('tema-03-desafios');
    expect(drawer.textContent).not.toContain('challenges-results-consumer');
  });

  it('processingError_saysTheCauseCouldNotBeDeterminedAndHowManyTries', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fixture.componentInstance.selected.set(
      failure({
        reasonCode: 'PROCESSING_ERROR',
        stage: 'PROCESSING',
        deadLettered: false,
        attempts: 10,
      }),
    );

    // THEN
    const detail = fixture.componentInstance.detail();
    expect(detail?.causeKnown).toBe(false);
    expect(detail?.attempts).toBe('Se intentó 10 veces antes de descartarlo.');
    expect(detail?.copy).toContain('No se guardó copia');
  });

  it('reloadFails_keepsTheRowsAndWarns', async () => {
    // GIVEN
    await createFixture();
    fakes.failures.set({ value: page([failure()]) });
    fixture.detectChanges();

    // WHEN
    fakes.failures.set({ error: new Error('down') });
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.rows().length).toBe(1);
    expect(text()).toContain('No se pudo actualizar la lista');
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
    expect(text()).toContain('Mostrando el rango de fechas elegido en lugar del período general.');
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
