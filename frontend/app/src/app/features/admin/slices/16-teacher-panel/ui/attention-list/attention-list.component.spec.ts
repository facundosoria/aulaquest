import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericBadge, GenericListItem, GenericSkeleton } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { AttentionRowView } from '../../data-access/teacher-panel.attention';
import { TeacherPanelAttentionListComponent } from './attention-list.component';

const row = (overrides: Partial<AttentionRowView> = {}): AttentionRowView => ({
  id: 'red-0001',
  name: 'Rosa Rojo',
  course: '',
  sentence: 'Hace 12 días que no registra actividad.',
  riskWords: 'Riesgo alto',
  riskTone: 'danger',
  ...overrides,
});

describe('TeacherPanelAttentionListComponent', () => {
  let fixture: ComponentFixture<TeacherPanelAttentionListComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [TeacherPanelAttentionListComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(TeacherPanelAttentionListComponent);
  });

  function show(rows: AttentionRowView[], total = rows.length): void {
    fixture.componentRef.setInput('rows', rows);
    fixture.componentRef.setInput('total', total);
    fixture.detectChanges();
  }

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const items = (): GenericListItem[] =>
    fixture.debugElement
      .queryAll(By.directive(GenericListItem))
      .map(item => item.componentInstance as GenericListItem);

  const buttonWith = (text: string): HTMLButtonElement | undefined =>
    Array.from(element().querySelectorAll('button')).find(button =>
      (button.textContent ?? '').includes(text),
    );

  it('attentionList_students_listsEachOneWithTheReasonInWordsAndTheRisk', () => {
    // GIVEN
    const rows = [
      row(),
      row({
        id: 'yellow01',
        name: 'Yago Amarillo',
        sentence: 'Se quedó sin vidas.',
        riskWords: 'Riesgo medio',
        riskTone: 'gold',
      }),
    ];

    // WHEN
    show(rows);

    // THEN: the name leads, the reason is a sentence and the risk is said in words
    expect(items().map(item => [item.title(), item.meta()])).toEqual([
      ['Rosa Rojo', 'Hace 12 días que no registra actividad.'],
      ['Yago Amarillo', 'Se quedó sin vidas.'],
    ]);
    const badges = fixture.debugElement.queryAll(By.directive(GenericBadge));
    expect(badges.map(badge => (badge.nativeElement as HTMLElement).textContent?.trim())).toEqual([
      'Riesgo alto',
      'Riesgo medio',
    ]);
    expect(element().querySelector('[role="list"]')?.getAttribute('aria-label')).toBe(
      'Alumnos que necesitan atención, del más urgente al menos urgente',
    );
  });

  it('attentionList_platformRows_sayTheCourseOfEachSoAStudentInTwoCoursesIsToldApart', () => {
    // GIVEN: the same student in two courses, on the panel of the platform
    const rows = [
      row({ id: 'CURS-1|red-0001', course: 'Programación IV' }),
      row({ id: 'CURS-2|red-0001', course: 'Redes' }),
    ];

    // WHEN
    show(rows);

    // THEN: the title names the student and the course, and the button reads both
    expect(items().map(item => item.title())).toEqual([
      'Rosa Rojo · Programación IV',
      'Rosa Rojo · Redes',
    ]);
    expect(buttonWith('Rosa Rojo · Redes')).toBeDefined();
  });

  it('attentionList_rowsOfOneCourse_nameOnlyTheStudent', () => {
    // GIVEN / WHEN: inside a course the rows carry no course
    show([row()]);

    // THEN
    expect(items().map(item => item.title())).toEqual(['Rosa Rojo']);
    expect(element().textContent).not.toContain(' · ');
  });

  it('attentionList_heading_saysWhatTheListIsAndTheRuleBehindIt', () => {
    // GIVEN / WHEN
    show([row()]);

    // THEN: the days of the note are the ones of the rule
    const text = element().textContent ?? '';
    expect(text).toContain('Alumnos que necesitan atención');
    expect(text).toContain('5 días o más sin actividad');
    expect(element().querySelector('h3')?.textContent).toContain('Alumnos que necesitan atención');
  });

  it('attentionList_rowActivated_asksToOpenTheDetailOfThatStudent', () => {
    // GIVEN
    const opened: string[] = [];
    fixture.componentInstance.opened.subscribe(id => opened.push(id));
    show([row(), row({ id: 'yellow01', name: 'Yago Amarillo' })]);

    // WHEN: the row is a real button, so the keyboard reaches it too
    buttonWith('Yago Amarillo')?.click();

    // THEN
    expect(opened).toEqual(['yellow01']);
  });

  it('attentionList_moreStudentsThanRows_saysHowManyAreShownAndOffersNoButtonForTheRest', () => {
    // GIVEN / WHEN
    show([row(), row({ id: 'b' })], 12);

    // THEN: the only buttons are the rows themselves; there is nothing to filter the table with
    expect(element().textContent).toContain('Se muestran los 2 más urgentes de 12.');
    expect(element().textContent).not.toContain('Ver todos en la tabla');
    expect(element().querySelectorAll('button').length).toBe(2);
  });

  it('attentionList_everyStudentListed_hasNoNoteAboutTheRest', () => {
    // GIVEN / WHEN
    show([row()], 1);

    // THEN
    expect(element().textContent).not.toContain('más urgentes de');
  });

  it('attentionList_nobodyNeedsAttention_saysSo', () => {
    // GIVEN / WHEN
    show([], 0);

    // THEN: an empty list is good news, not an error
    expect(element().textContent).toContain('Ningún alumno necesita atención en este momento.');
    expect(items()).toEqual([]);
    expect(element().querySelectorAll('button').length).toBe(0);
    expect(element().querySelector('[role="alert"]')).toBeNull();
  });

  it('attentionList_studentWithoutComputedRisk_showsNoRiskBadge', () => {
    // GIVEN / WHEN
    show([row({ riskWords: '', riskTone: 'neutral' })]);

    // THEN
    expect(fixture.debugElement.queryAll(By.directive(GenericBadge))).toEqual([]);
  });

  it('attentionList_namesStillBeingLookedUp_showsASkeletonInsteadOfRowsWithoutAName', () => {
    // GIVEN
    fixture.componentRef.setInput('loading', true);

    // WHEN
    show([row({ name: 'Alumno sin datos de cuenta' })]);

    // THEN: no row says "no account data" while the account is on its way
    expect(items()).toEqual([]);
    expect(fixture.debugElement.query(By.directive(GenericSkeleton))).not.toBeNull();
    expect(element().querySelector('.attention-body')?.getAttribute('aria-busy')).toBe('true');
    expect(element().querySelector('[role="status"]')?.textContent?.trim()).toBe(
      'Cargando los nombres de los alumnos.',
    );
  });

  it('attentionList_namesArrive_listsTheRowsAndEmptiesTheSameLiveRegion', () => {
    // GIVEN
    fixture.componentRef.setInput('loading', true);
    show([row()]);
    const region = element().querySelector('[role="status"]');

    // WHEN
    fixture.componentRef.setInput('loading', false);
    fixture.detectChanges();

    // THEN: the region stays mounted, so screen readers hear its changes
    expect(items().map(item => item.title())).toEqual(['Rosa Rojo']);
    expect(fixture.debugElement.query(By.directive(GenericSkeleton))).toBeNull();
    expect(element().querySelector('[role="status"]')).toBe(region);
    expect(region?.textContent?.trim()).toBe('');
  });
});
