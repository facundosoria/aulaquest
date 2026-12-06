import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { GenericPagination } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { sourceOverview } from '../../testing/ingestion-monitor.testing';
import { IngestionSourcesTableComponent, SourceAction } from './ingestion-sources-table.component';

describe('IngestionSourcesTableComponent', () => {
  let fixture: ComponentFixture<IngestionSourcesTableComponent>;
  let emitted: { sourceTeam: string; action: SourceAction }[];

  async function createFixture(): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [IngestionSourcesTableComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(IngestionSourcesTableComponent);
    fixture.componentRef.setInput('generatedAt', '2026-10-28T12:00:00Z');
    fixture.componentRef.setInput('sources', [
      sourceOverview({ sourceTeam: 'T02', topic: 'courses.events', status: 'IDLE' }),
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
    ]);
    emitted = [];
    fixture.componentInstance.sourceAction.subscribe(event => emitted.push(event));
    fixture.detectChanges();
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  it('list_putsTheSourcesThatNeedAttentionFirst', async () => {
    // GIVEN / WHEN
    await createFixture();

    // THEN
    expect(fixture.componentInstance.views().map(view => view.sourceTeam)).toEqual([
      'T03',
      'T02',
      'T07',
    ]);
  });

  it('list_namesTheSourceWithoutItsTechnicalTopic', async () => {
    // GIVEN / WHEN
    await createFixture();

    // THEN
    expect(text()).toContain('Desafíos');
    expect(text()).not.toContain('courses.events');
    expect(text()).not.toContain('challenges.events');
    expect(text()).not.toContain('particiones');
  });

  it('list_explainsAStateInPlainWords', async () => {
    // GIVEN / WHEN
    await createFixture();

    // THEN
    const disabled = fixture.componentInstance.views().find(view => view.sourceTeam === 'T07');
    expect(disabled?.status).toBe('Apagada');
    expect(disabled?.statusDetail).toBe('La recepción de eventos de esta fuente está apagada.');
    expect(disabled?.lastEventLabel).toBe('Nunca envió eventos');
  });

  it('headerArrow_sortsEverySourceBeforeCuttingThePage', async () => {
    // GIVEN: one source per page
    await createFixture();
    fixture.componentInstance.pageSize.set(1);

    // WHEN: the arrow of "Último evento", oldest first (never published goes first)
    (
      fixture.componentInstance as unknown as {
        setSort: (event: { key: string; direction: 'asc' | 'desc' }) => void;
      }
    ).setSort({ key: 'lastEvent', direction: 'asc' });
    fixture.detectChanges();

    // THEN: the first page holds the first of the whole list, not of a page
    expect(fixture.componentInstance.pageViews().map(view => view.sourceTeam)).toEqual(['T07']);
    expect(fixture.componentInstance.columns().every(column => column.sortable)).toBe(true);
  });

  it('pager_offersTheRowsPerPage', async () => {
    // GIVEN / WHEN
    await createFixture();

    // THEN
    const pager = fixture.debugElement.query(By.directive(GenericPagination))
      .componentInstance as GenericPagination;
    expect(pager.pageSizeLabel()).toBe('Filas por página');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.pager-row')?.textContent,
    ).toContain('3');
  });

  it('actions_areBothInsideTheRowMenu', async () => {
    // GIVEN / WHEN
    await createFixture();

    // THEN
    expect(fixture.componentInstance.actions().map(action => action.label)).toEqual([
      'Ver errores',
      'Ver eventos',
    ]);
    const table = (fixture.nativeElement as HTMLElement).querySelector('generic-table');
    expect(table).not.toBeNull();
  });

  it('cardsView_showsOneCardPerSourceWithItsMenu', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fixture.componentInstance.view.set('cards');
    fixture.detectChanges();

    // THEN
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-table')).toBeNull();
    expect(host.querySelectorAll('.source-card').length).toBe(3);
    expect(host.querySelectorAll('generic-dropdown').length).toBe(3);
  });

  it('card_putsTheStateBesideTheNameAndOneFigurePerLine', async () => {
    // GIVEN
    await createFixture();
    fixture.componentRef.setInput('sources', [
      sourceOverview({
        sourceTeam: 'T03',
        status: 'FAILING',
        eventsProcessed: 8,
        failures: 5,
        openFailures: 4,
        recoveredFailures: 1,
        totalDuplicates: 2,
      }),
    ]);

    // WHEN
    fixture.componentInstance.view.set('cards');
    fixture.detectChanges();

    // THEN
    const card = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.source-card')!;
    const top = card.querySelector<HTMLElement>('.source-top')!;
    expect(top.querySelector('.source-name')?.textContent?.trim()).toBe('Desafíos');
    expect(top.querySelector('generic-badge')?.textContent?.trim()).toBe('Con errores');
    expect(card.classList).toContain('is-failing');
    expect(card.textContent).toContain('Último evento hace');
    expect(card.textContent).toContain('8 recibidos en el período');
    expect(card.textContent).toContain('38,46 % de errores en el período');
    const redLines = [...card.querySelectorAll('.line.has-open')].map(line =>
      line.textContent?.trim(),
    );
    expect(redLines).toEqual(['38,46 % de errores en el período', '4 sin resolver']);
  });

  /** Opens the ⋮ menu with the given name (table row or card) and picks an entry, as a click does. */
  function pickFromMenu(menuLabel: string, itemId: SourceAction): void {
    const host = fixture.nativeElement as HTMLElement;
    host.querySelector<HTMLButtonElement>(`button[aria-label="${menuLabel}"]`)!.click();
    fixture.detectChanges();
    document
      .querySelector<HTMLButtonElement>(`.tpi-action-dropdown-item[data-item-id="${itemId}"]`)!
      .click();
    fixture.detectChanges();
  }

  /** The "Mostrando x–y de z fuentes" line of the pager, with its spaces collapsed. */
  function pagerSummary(): string {
    const summary = (fixture.nativeElement as HTMLElement).querySelector('.tpi-pager-summary');
    return summary?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  }

  function pagerButton(label: 'Página anterior' | 'Página siguiente'): HTMLButtonElement {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      `.pager-row button[aria-label="${label}"]`,
    )!;
  }

  it('tableMenu_emitsWhatToOpenForThatRow', async () => {
    // GIVEN: the table
    await createFixture();
    fixture.componentInstance.view.set('list');
    fixture.detectChanges();

    // WHEN: "Ver errores" in the menu of the row of Desafíos
    pickFromMenu('Acciones: Desafíos', 'failures');

    // THEN
    expect(emitted).toEqual([{ sourceTeam: 'T03', action: 'failures' }]);
  });

  it('cardMenu_emitsWhatToOpenForThatCard', async () => {
    // GIVEN: the cards
    await createFixture();
    fixture.componentInstance.view.set('cards');
    fixture.detectChanges();

    // WHEN: "Ver eventos" in the menu of the card of Desafíos
    pickFromMenu('Acciones de Desafíos', 'history');

    // THEN
    expect(emitted).toEqual([{ sourceTeam: 'T03', action: 'history' }]);
  });

  it('viewToggle_switchesBetweenCardsAndTableKeepingThePage', async () => {
    // GIVEN: the table on its second page
    await createFixture();
    fixture.componentInstance.view.set('list');
    fixture.componentInstance.pageSize.set(1);
    fixture.detectChanges();
    pagerButton('Página siguiente').click();
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    // WHEN: the cards button of the toggle
    host
      .querySelector<HTMLButtonElement>('button[role="radio"][title="Ver como tarjetas"]')!
      .click();
    fixture.detectChanges();

    // THEN: one card, the second source, and the same page in the pager
    expect(host.querySelector('generic-table')).toBeNull();
    expect([...host.querySelectorAll('.source-card .source-name')].map(n => n.textContent)).toEqual(
      ['Cursos'],
    );
    expect(pagerSummary()).toBe('Mostrando 2–2 de 3 fuentes');

    // WHEN: back to the table
    host.querySelector<HTMLButtonElement>('button[role="radio"][title="Ver como tabla"]')!.click();
    fixture.detectChanges();

    // THEN
    expect(host.querySelector('.source-card')).toBeNull();
    expect(host.querySelector('generic-table')?.textContent).toContain('Cursos');
  });

  it('pager_turnsThePagesAndSaysWhichSourcesAreShown', async () => {
    // GIVEN: one source per page
    await createFixture();
    fixture.componentInstance.view.set('list');
    fixture.componentInstance.pageSize.set(1);
    fixture.detectChanges();
    expect(pagerSummary()).toBe('Mostrando 1–1 de 3 fuentes');
    expect(pagerButton('Página anterior').disabled).toBe(true);

    // WHEN: next twice
    pagerButton('Página siguiente').click();
    fixture.detectChanges();
    pagerButton('Página siguiente').click();
    fixture.detectChanges();

    // THEN: the last source, and no page after it
    expect(pagerSummary()).toBe('Mostrando 3–3 de 3 fuentes');
    expect(fixture.componentInstance.rows().map(row => row['sourceTeam'])).toEqual(['T07']);
    expect(pagerButton('Página siguiente').disabled).toBe(true);

    // WHEN: previous
    pagerButton('Página anterior').click();
    fixture.detectChanges();

    // THEN
    expect(pagerSummary()).toBe('Mostrando 2–2 de 3 fuentes');
    expect(fixture.componentInstance.rows().map(row => row['sourceTeam'])).toEqual(['T02']);
  });

  it('pagerSize_showsThatManySourcesFromTheFirstPage', async () => {
    // GIVEN: the second page of one source each
    await createFixture();
    fixture.componentInstance.view.set('list');
    fixture.componentInstance.pageSize.set(1);
    fixture.detectChanges();
    pagerButton('Página siguiente').click();
    fixture.detectChanges();

    // WHEN: 20 rows per page in the pager
    (
      fixture.debugElement.query(By.directive(GenericPagination))
        .componentInstance as GenericPagination
    ).pickPageSize('20');
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.pageSize()).toBe(20);
    expect(fixture.componentInstance.page()).toBe(0);
    expect(fixture.componentInstance.rows().length).toBe(3);
    expect(pagerSummary()).toBe('Mostrando 1–3 de 3 fuentes');
  });

  it('action_emitsTheSourceAndWhatToOpen', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    (fixture.componentInstance as unknown as { run: (team: string, id: string) => void }).run(
      'T03',
      'history',
    );

    // THEN
    expect(emitted).toEqual([{ sourceTeam: 'T03', action: 'history' }]);
  });
});
