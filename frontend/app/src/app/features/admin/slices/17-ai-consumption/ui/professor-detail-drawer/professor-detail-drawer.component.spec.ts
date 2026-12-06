import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { COURSE_UUID, PROFESSOR_UUID } from '../../data-access/ai-consumption-users.fixture';
import { ConsumptionProblem } from '../../data-access/consumption-error';
import { ProfessorDetail } from '../../data-access/professor-detail';
import { ProfessorDetailDrawerComponent } from './professor-detail-drawer.component';

const OTHER_COURSE = 'c0ffee00-0000-4000-8000-000000000002';

const DETAIL: ProfessorDetail = {
  userId: PROFESSOR_UUID,
  consumedUsd: '10.0000',
  calls: 5,
  tokens: 1_250,
  courses: [
    { courseCohortId: COURSE_UUID, consumedUsd: '8.0000', calls: 4, tokens: 1_000, sharePct: 80 },
    { courseCohortId: OTHER_COURSE, consumedUsd: '2.0000', calls: 1, tokens: 250, sharePct: 20 },
  ],
};

/** A request that got no answer: the shared state offers a retry right away. */
const NO_ANSWER: ConsumptionProblem = {
  status: 0,
  code: null,
  retryAfterSeconds: null,
  minimumUsd: null,
  availableUsd: null,
  parameter: null,
};

describe('ProfessorDetailDrawerComponent', () => {
  let fixture: ComponentFixture<ProfessorDetailDrawerComponent>;
  let component: ProfessorDetailDrawerComponent;

  /** Builds an open drawer over `DETAIL`, with the inputs the test overrides; it does not render. */
  async function setUp(inputs: Record<string, unknown> = {}): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [ProfessorDetailDrawerComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(ProfessorDetailDrawerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('professorName', 'Luis Gómez');
    fixture.componentRef.setInput('courseNames', new Map([[COURSE_UUID, 'Programación IV']]));
    fixture.componentRef.setInput('detail', DETAIL);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
  }

  /** The kit renders the drawer panel outside the host, so the text is read from the document. */
  const text = (): string => (document.body.textContent ?? '').replace(/\s+/g, ' ').trim();

  const button = (label: string): HTMLButtonElement | undefined =>
    Array.from(document.querySelectorAll<HTMLButtonElement>('button')).find(
      candidate => candidate.textContent?.trim() === label,
    );

  afterEach(() => fixture?.destroy());

  describe('states of the request', () => {
    it('render_rowsLoading_showsSkeletonAndNoDetail', async () => {
      // GIVEN
      await setUp({ loading: true, detail: null });

      // WHEN
      fixture.detectChanges();

      // THEN
      expect(document.querySelector('[role="status"] generic-skeleton')).not.toBeNull();
      expect(text()).not.toContain('Totales');
      expect(text()).not.toContain('Sin consumo para mostrar');
    });

    it('retry_requestFailedAndAdminRetries_emitsRetry', async () => {
      // GIVEN
      await setUp({ problem: NO_ANSWER, detail: null });
      fixture.detectChanges();
      let retried = 0;
      component.retry.subscribe(() => retried++);

      // WHEN
      button('Reintentar')!.click();

      // THEN
      expect(document.querySelector('[role="alert"]')).not.toBeNull();
      expect(retried).toBe(1);
      expect(text()).not.toContain('Totales');
    });

    it('render_noRowBelongsToProfessor_showsEmptyState', async () => {
      // GIVEN
      await setUp({ detail: null });

      // WHEN
      fixture.detectChanges();

      // THEN
      expect(text()).toContain('Sin consumo para mostrar');
      expect(text()).not.toContain('Historial mensual');
    });
  });

  it('totals_detailOfAProfessor_titlesTheDrawerAndListsTotals', async () => {
    // GIVEN
    await setUp();

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(text()).toContain('Luis Gómez');
    expect(component.totals()).toEqual([
      { label: 'Costo total', value: 'US$ 10,00' },
      { label: 'Llamadas', value: '5' },
      { label: 'Tokens', value: '1.250' },
      { label: 'Cursos', value: '2' },
    ]);
  });

  it('courseLines_twoCourses_breaksTheCostDownWithEachShareAndNoId', async () => {
    // GIVEN
    await setUp();

    // WHEN
    fixture.detectChanges();

    // THEN: the course with a name shows it, the other one "Curso sin nombre", never its id
    const lines = component.courseLines();
    expect(lines.map(line => line.name)).toEqual(['Programación IV', 'Curso sin nombre']);
    expect(document.body.textContent).not.toContain('c0ffee00');
    expect(lines[0].cost).toBe('US$ 8,00');
    expect(lines[0].share).toBe('80 % de su costo');
    expect(lines[1].usage).toBe('1 llamadas · 250 tokens');
  });

  it('courseLines_professorSpentNothing_hidesTheShare', async () => {
    // GIVEN
    await setUp({
      detail: {
        ...DETAIL,
        consumedUsd: '0.0000',
        courses: [{ ...DETAIL.courses[0], consumedUsd: '0.0000', sharePct: null }],
      },
    });

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(component.courseLines()[0].share).toBe('');
    expect(text()).not.toContain('de su costo');
  });

  it('render_anyDetail_hidesTheMonthlyHistoryTheServiceDoesNotPublish', async () => {
    // GIVEN
    await setUp();

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(text()).toContain('Por curso');
    expect(text()).not.toContain('Historial mensual');
    expect(text()).not.toContain('Todavía no hay historial por mes');
  });

  it('render_monthlyHistoryTurnedOn_saysTheMonthlyHistoryIsNotPublishedYet', async () => {
    // GIVEN
    await setUp({ showMonthlyHistory: true });

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(text()).toContain('Historial mensual');
    expect(text()).toContain('Todavía no hay historial por mes');
  });

  it('closed_escapePressed_emitsClosed', async () => {
    // GIVEN
    await setUp();
    fixture.detectChanges();
    let closed = 0;
    component.closed.subscribe(() => closed++);

    // WHEN
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();

    // THEN
    expect(closed).toBe(1);
  });
});
