import { ComponentFixture, TestBed } from '@angular/core/testing';
import { expect } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AnswerSubmission, FormQuestion, ProfessorSummary } from '../../data-access/survey.models';
import { SurveyProfessorTabsComponent } from './survey-professor-tabs.component';

const PROFESSORS: ProfessorSummary[] = [
  { professorId: 'p1', role: 'Titular', institutionalEmail: 'usuario25@example.com' },
  { professorId: 'p2', role: '', institutionalEmail: 'usuario5@example.com' },
];

function question(id: string): FormQuestion {
  return {
    questionId: id,
    questionText: `Pregunta ${id}`,
    questionType: 'SCALE_UTN_STANDARD',
    required: true,
    orderIndex: 0,
    availableOptions: ['MB', 'B', 'R'],
  };
}

const QUESTIONS = [question('q1'), question('q2'), question('q3')];

function answer(questionId: string, professorId: string, option: string | null): AnswerSubmission {
  return { questionId, targetProfessorId: professorId, selectedOption: option };
}

describe('SurveyProfessorTabsComponent', () => {
  let fixture: ComponentFixture<SurveyProfessorTabsComponent>;
  let component: SurveyProfessorTabsComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [SurveyProfessorTabsComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(SurveyProfessorTabsComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('professors', PROFESSORS);
    fixture.componentRef.setInput('questions', QUESTIONS);
  });

  it('starts on the first professor', () => {
    expect(component.activeProfessorId()).toBe('p1');
    expect(component.currentProfessor()).toBe(PROFESSORS[0]);
  });

  it('switches to the professor of the chosen tab', () => {
    component.onTabChange('p2');

    expect(component.activeProfessorId()).toBe('p2');
    expect(component.currentProfessor()).toBe(PROFESSORS[1]);
  });

  it('falls back to the first professor when the chosen one is gone', () => {
    component.onTabChange('missing');

    expect(component.currentProfessor()).toBe(PROFESSORS[0]);
  });

  it('has no professor without professors', () => {
    fixture.componentRef.setInput('professors', []);

    expect(component.activeProfessorId()).toBe('');
    expect(component.currentProfessor()).toBeNull();
    expect(component.answeredCount()).toBe(0);
  });

  it('labels each tab with the role when there is one, and counts its answers', () => {
    fixture.componentRef.setInput('answers', {
      q1_p1: answer('q1', 'p1', 'MB'),
      q2_p1: answer('q2', 'p1', 'B'),
      q1_p2: answer('q1', 'p2', 'R'),
    });

    expect(component.tabItems()).toEqual([
      { id: 'p1', label: 'Titular - usuario25@example.com', count: 2 },
      { id: 'p2', label: 'usuario5@example.com', count: 1 },
    ]);
  });

  it('does not count an answer without a chosen option', () => {
    fixture.componentRef.setInput('answers', { q1_p1: answer('q1', 'p1', null) });

    expect(component.answeredCount()).toBe(0);
    expect(component.tabItems()[0].count).toBe(0);
  });

  it('knows when the current professor has every criterion answered', () => {
    fixture.componentRef.setInput('answers', {
      q1_p1: answer('q1', 'p1', 'MB'),
      q2_p1: answer('q2', 'p1', 'MB'),
    });
    expect(component.answeredCount()).toBe(2);
    expect(component.isCurrentProfessorComplete()).toBe(false);

    fixture.componentRef.setInput('answers', {
      q1_p1: answer('q1', 'p1', 'MB'),
      q2_p1: answer('q2', 'p1', 'MB'),
      q3_p1: answer('q3', 'p1', 'B'),
    });
    expect(component.isCurrentProfessorComplete()).toBe(true);
  });

  it('shows the tabs only with more than one professor', () => {
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-tabs')).not.toBeNull();

    fixture.componentRef.setInput('professors', [PROFESSORS[0]]);
    fixture.detectChanges();
    expect(host.querySelector('generic-tabs')).toBeNull();
  });

  it('shows the current professor with the progress of the criteria', () => {
    fixture.componentRef.setInput('answers', { q1_p1: answer('q1', 'p1', 'MB') });
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelector('.prof-name')?.textContent).toContain('usuario25@example.com');
    expect(host.querySelector('.prof-role')?.textContent).toContain('Titular');
    expect(host.querySelector('generic-badge')?.textContent).toContain('1 / 3');
  });

  it('passes the answers of the matrix up', () => {
    const emitted: AnswerSubmission[] = [];
    component.answerSelected.subscribe(item => emitted.push(item));

    component.answerSelected.emit(answer('q1', 'p1', 'MB'));

    expect(emitted).toEqual([answer('q1', 'p1', 'MB')]);
  });
});
