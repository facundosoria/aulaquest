// @vitest-environment jsdom
import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { SIGNAL } from '@angular/core/primitives/signals';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { FormQuestion } from '../../data-access/survey.models';
import { SurveyMatrixComponent } from './survey-matrix.component';

function setSignalInput<T>(inputSignal: unknown, value: T): void {
  const node = (
    inputSignal as Record<symbol, { applyValueToInputSignal: (n: unknown, v: T) => void }>
  )[SIGNAL];
  if (node && typeof node.applyValueToInputSignal === 'function') {
    node.applyValueToInputSignal(node, value);
  }
}

describe('SurveyMatrixComponent', () => {
  let component: SurveyMatrixComponent;
  let fixture: ComponentFixture<SurveyMatrixComponent>;

  const mockQuestions: FormQuestion[] = [
    {
      questionId: 'q-1',
      questionText: 'Claridad en la explicación',
      questionType: 'SCALE_UTN_STANDARD',
      required: true,
      orderIndex: 1,
      availableOptions: ['EXCELENTE', 'MUY_BUENO', 'BUENO', 'REGULAR', 'MALO', 'NO_CONTESTA'],
    },
    {
      questionId: 'q-2',
      questionText: 'Puntualidad de inicio',
      questionType: 'SCALE_UTN_STANDARD',
      required: false,
      orderIndex: 2,
      availableOptions: ['EXCELENTE', 'MUY_BUENO', 'BUENO', 'REGULAR', 'MALO', 'NO_CONTESTA'],
    },
  ];

  beforeEach(async (): Promise<void> => {
    await TestBed.configureTestingModule({
      imports: [SurveyMatrixComponent],
      providers: [provideFakeI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(SurveyMatrixComponent);
    component = fixture.componentInstance;
    setSignalInput(component.questions, mockQuestions);
    setSignalInput(component.answers, {});
    fixture.detectChanges();
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('renders all questions and option columns in GenericTable', () => {
    expect(component.columns().length).toBe(7); // prompt + 6 options
    expect(component.tableRows().length).toBe(2);
  });

  it('emits answerSelected when an option pill is clicked', () => {
    const emitSpy = vi.spyOn(component.answerSelected, 'emit');

    component.selectOption('q-1', 'EXCELENTE');

    expect(emitSpy).toHaveBeenCalledWith({
      questionId: 'q-1',
      targetProfessorId: null,
      selectedOption: 'EXCELENTE',
    });
  });

  it('includes targetProfessorId in emitted answer when provided', () => {
    setSignalInput(component.targetProfessorId, 'prof-99');
    fixture.detectChanges();

    const emitSpy = vi.spyOn(component.answerSelected, 'emit');
    component.selectOption('q-2', 'MUY_BUENO');

    expect(emitSpy).toHaveBeenCalledWith({
      questionId: 'q-2',
      targetProfessorId: 'prof-99',
      selectedOption: 'MUY_BUENO',
    });
  });

  it('correctly reports selected state for an answer', () => {
    setSignalInput(component.answers, {
      'q-1': {
        questionId: 'q-1',
        selectedOption: 'BUENO',
      },
    });
    fixture.detectChanges();

    expect(component.isSelected('q-1', 'BUENO')).toBe(true);
    expect(component.isSelected('q-1', 'EXCELENTE')).toBe(false);
  });
});
