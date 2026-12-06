import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { GradebookColumn, GradebookRow } from '../../data-access/cohort-grades.models';
import { CohortGradesTableComponent } from './cohort-grades-table.component';

const columns: GradebookColumn[] = [
  {
    challengeId: 'c1',
    title: 'Loops TP',
    sectionId: 's1',
    sectionName: 'Unit 1',
    mandatory: true,
    approvalThreshold: 60,
    contentType: 'PRACTICAL',
  },
  {
    challengeId: 'c2',
    title: 'Extra quiz',
    sectionId: 's1',
    sectionName: 'Unit 1',
    mandatory: false,
    approvalThreshold: 60,
    contentType: 'THEORETICAL',
  },
];

const rows: GradebookRow[] = [
  {
    student: { userId: 'u1', fullName: 'Pérez, Ana', studentNumber: '41200', groupIds: [] },
    finalScore: 75.5,
    status: 'APPROVED',
    cells: [
      { challengeId: 'c1', score: 75.5, state: 'passed' },
      { challengeId: 'c2', score: null, state: 'pendingCorrection' },
    ],
    passedChallenges: 1,
    pendingCorrections: 1,
  },
  {
    student: { userId: 'u2', fullName: 'Gómez, Luis', studentNumber: null, groupIds: [] },
    finalScore: null,
    status: 'NOT_STARTED',
    cells: [
      { challengeId: 'c1', score: null, state: 'notStarted' },
      { challengeId: 'c2', score: null, state: 'notStarted' },
    ],
    passedChallenges: 0,
    pendingCorrections: 0,
  },
];

describe('CohortGradesTableComponent', () => {
  let fixture: ComponentFixture<CohortGradesTableComponent>;
  let host: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortGradesTableComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortGradesTableComponent);
    fixture.componentRef.setInput('columns', columns);
    fixture.componentRef.setInput('rows', rows);
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;
  });

  const text = (element: Element | null | undefined): string =>
    (element?.textContent ?? '').replace(/\s+/g, ' ').trim();

  it('renders a fixed 4-column table without horizontal scroll wrapper or extra breakdown column', () => {
    expect(host.querySelector('.table-scroll')).toBeNull();
    expect(text(host.querySelector('caption'))).toBe('Calificaciones de los alumnos por desafío');
    const headers = Array.from(host.querySelectorAll('th')).map(text);
    expect(headers).toEqual([
      expect.stringContaining('Alumno'),
      expect.stringContaining('Nota actual'),
      expect.stringContaining('Prácticos'),
      expect.stringContaining('Teóricos'),
    ]);
  });

  it('colors the score by threshold, reserves at most one badge per row for actionable items, and spells each challenge for screen readers', () => {
    const firstRow = host.querySelectorAll('tbody tr')[0];
    expect(text(firstRow)).toContain('Pérez, Ana');
    expect(text(firstRow)).toContain('Legajo 41200');
    expect(text(firstRow.querySelector('.final'))).toBe('75,5 Aprobado');
    expect(firstRow.querySelector('.final-score')?.classList.contains('passed')).toBe(true);
    expect(text(firstRow)).toContain('1/1 aprobados');
    expect(text(firstRow)).toContain('0/1 aprobados');
    expect(text(firstRow)).toContain('1 pendiente');
    expect(firstRow.querySelectorAll('generic-badge')).toHaveLength(1);
    const spoken = Array.from(firstRow.querySelectorAll('.visually-hidden')).map(text);
    expect(spoken).toEqual(['Loops TP: 75,5, Aprobado', 'Extra quiz: Pendiente de corrección']);
  });

  it('uses plain text without badges or duplicate Sin nota / Sin empezar on normal rows', () => {
    const secondRow = host.querySelectorAll('tbody tr')[1];
    expect(text(secondRow)).not.toContain('Sin legajo');
    expect(text(secondRow.querySelector('.final'))).toBe('Sin empezar');
    expect(secondRow.querySelectorAll('generic-badge')).toHaveLength(0);
    expect(Array.from(secondRow.querySelectorAll('.visually-hidden')).map(text)).toEqual([
      'Loops TP: Sin empezar',
      'Extra quiz: Sin empezar',
    ]);
  });

  it('asks for the drawer from the row or its discrete detail action, and never expands in place', () => {
    const picked: string[] = [];
    const bodyRows = (): HTMLTableRowElement[] =>
      Array.from(host.querySelectorAll<HTMLTableRowElement>('tbody tr'));
    fixture.componentInstance.selectionChange.subscribe(id => picked.push(id));
    const action = (): HTMLButtonElement | null =>
      host.querySelector<HTMLButtonElement>('button[data-student="u2"]');
    expect(action()?.getAttribute('aria-label')).toBe('Ver desglose de Gómez, Luis');
    expect(action()?.getAttribute('aria-haspopup')).toBe('dialog');
    expect(action()?.hasAttribute('aria-expanded')).toBe(false);

    bodyRows()[1]?.click();
    expect(picked).toEqual(['u2']);

    picked.length = 0;
    action()?.click();
    expect(picked).toContain('u2');

    fixture.componentRef.setInput('selectedStudentId', 'u2');
    fixture.detectChanges();
    expect(bodyRows()[1]?.getAttribute('aria-current')).toBe('true');
    expect(host.querySelector('app-cohort-grade-breakdown')).toBeNull();
    expect(host.querySelector('.tpi-table-detail-row')).toBeNull();
  });

  it('never paginates inside the table: the page owns pagination', () => {
    expect(host.querySelector('generic-pagination')).toBeNull();
  });

  it('displays challenge title and individual score and status when filtered to a single challenge', () => {
    fixture.componentRef.setInput('columns', [columns[0]]);
    fixture.componentRef.setInput('singleChallengeFiltered', true);
    fixture.componentRef.setInput('rows', [
      {
        student: { userId: 'u1', fullName: 'Pérez, Ana', studentNumber: '41200', groupIds: [] },
        finalScore: 75.5,
        status: 'APPROVED',
        cells: [{ challengeId: 'c1', score: 75.5, state: 'passed' }],
        passedChallenges: 1,
        pendingCorrections: 0,
      },
    ]);
    fixture.detectChanges();

    const headers = Array.from(host.querySelectorAll('th')).map(text);
    expect(headers).toEqual([
      expect.stringContaining('Alumno'),
      expect.stringContaining('Nota actual'),
      expect.stringContaining('Loops TP'),
      expect.stringContaining('Estado'),
    ]);

    const firstRow = host.querySelectorAll('tbody tr')[0];
    expect(firstRow.querySelector('.challenge-score')?.textContent?.trim()).toBe('75,5');
    expect(firstRow.querySelector('generic-badge')?.textContent?.trim()).toBe('Aprobado');
  });
});
