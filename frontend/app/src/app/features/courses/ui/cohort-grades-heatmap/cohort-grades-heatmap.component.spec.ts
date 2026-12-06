import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  GradeCellState,
  GradebookColumn,
  GradebookRow,
} from '../../data-access/cohort-grades.models';
import { HEATMAP_PAGE_SIZE } from '../../data-access/cohort-grades-summary.view';
import { CohortGradesHeatmapComponent } from './cohort-grades-heatmap.component';

const column = (challengeId: string, title: string): GradebookColumn => ({
  challengeId,
  title,
  sectionId: 's1',
  sectionName: 'Unit 1',
  mandatory: true,
  approvalThreshold: null,
});

const row = (
  userId: string,
  cells: { challengeId: string; score: number | null; state: GradeCellState }[],
): GradebookRow => ({
  student: { userId, fullName: 'Alumno ' + userId, studentNumber: null, groupIds: [] },
  finalScore: null,
  status: 'IN_PROGRESS',
  cells,
  passedChallenges: 0,
  pendingCorrections: 0,
});

describe('CohortGradesHeatmapComponent', () => {
  let fixture: ComponentFixture<CohortGradesHeatmapComponent>;

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const bodyRows = (): HTMLTableRowElement[] =>
    Array.from(root().querySelectorAll<HTMLTableRowElement>('tbody tr'));

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortGradesHeatmapComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortGradesHeatmapComponent);
  });

  function show(
    rows: GradebookRow[],
    gradesLink: readonly string[] | null = null,
    total: number = rows.length,
  ): void {
    fixture.componentRef.setInput('columns', [column('c1', 'Quiz 1'), column('c2', 'Práctico 1')]);
    fixture.componentRef.setInput('rows', rows);
    fixture.componentRef.setInput('total', total);
    fixture.componentRef.setInput('gradesLink', gradesLink);
    fixture.detectChanges();
  }

  const base = [
    row('ana', [
      { challengeId: 'c1', score: 85, state: 'passed' },
      { challengeId: 'c2', score: null, state: 'notStarted' },
    ]),
  ];

  it('table_hasACaptionAndOneHeaderPerChallengeKeepingTheRoadmapOrder', () => {
    show(base);

    expect(root().querySelector('caption')?.textContent).toContain('Mapa de notas');
    const headers = Array.from(root().querySelectorAll('thead th')).map(th =>
      (th.textContent ?? '').trim(),
    );
    expect(headers).toEqual(['Alumno', 'Quiz 1', 'Práctico 1']);
  });

  it('cell_withAScoreShowsItAsTextTogetherWithItsState', () => {
    show(base);

    const cell = bodyRows()[0].querySelectorAll('td')[1];
    expect(cell.textContent).toContain('85');
    expect(cell.textContent).toContain('Aprobado');
  });

  it('cell_withoutAScoreShowsTheStateInWords', () => {
    show(base);

    const cell = bodyRows()[0].querySelectorAll('td')[2];
    expect(cell.textContent).toContain('Sin empezar');
  });

  it('cells_neverRelyOnColorAlone_everyCellHasText', () => {
    show([
      row('ana', [
        { challengeId: 'c1', score: 40, state: 'failed' },
        { challengeId: 'c2', score: null, state: 'pendingCorrection' },
      ]),
    ]);

    for (const cell of Array.from(root().querySelectorAll('tbody td'))) {
      expect((cell.textContent ?? '').trim().length).toBeGreaterThan(0);
    }
  });

  it('rows_aboveThePageSize_areCutAndTheCutIsStated', () => {
    const firstPage = Array.from({ length: HEATMAP_PAGE_SIZE }, (_, index) =>
      row('s' + index, [{ challengeId: 'c1', score: 70, state: 'passed' }]),
    );

    show(firstPage, null, HEATMAP_PAGE_SIZE + 15);

    // The page hands over only the first page: the heatmap draws it all and states the roster total.
    expect(bodyRows().length).toBe(HEATMAP_PAGE_SIZE);
    expect(root().textContent).toContain(
      `Mostrando ${HEATMAP_PAGE_SIZE} de ${HEATMAP_PAGE_SIZE + 15} alumnos`,
    );
  });

  it('rows_withinThePageSize_stateNoCut', () => {
    show(base);

    expect(root().textContent).not.toContain('Mostrando');
  });

  it('link_toTheGradebook_isOfferedOnlyWhenThePageGivesIt', () => {
    show(base);
    expect(root().querySelector('a')).toBeNull();

    show(base, ['/courses', 'cohort-1', 'grades']);
    const link = root().querySelector('a');
    expect(link?.getAttribute('href')).toBe('/courses/cohort-1/grades');
    expect(link?.textContent).toContain('Ver todas las notas');
  });

  it('empty_withoutStudents_drawsNoTable', () => {
    show([]);

    expect(root().querySelector('table')).toBeNull();
  });
});
