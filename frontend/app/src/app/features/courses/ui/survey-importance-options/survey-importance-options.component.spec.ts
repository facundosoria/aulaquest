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
import { SurveyImportanceOptionsComponent } from './survey-importance-options.component';

function setSignalInput<T>(inputSignal: unknown, value: T): void {
  const node = (
    inputSignal as Record<symbol, { applyValueToInputSignal: (n: unknown, v: T) => void }>
  )[SIGNAL];
  if (node && typeof node.applyValueToInputSignal === 'function') {
    node.applyValueToInputSignal(node, value);
  }
}

describe('SurveyImportanceOptionsComponent', () => {
  let component: SurveyImportanceOptionsComponent;
  let fixture: ComponentFixture<SurveyImportanceOptionsComponent>;

  const mockQuestion: FormQuestion = {
    questionId: 'q-imp-1',
    questionText: 'Importancia del contenido práctico',
    questionType: 'SCALE_IMPORTANCE',
    required: true,
    orderIndex: 1,
    availableOptions: [
      'MUY_IMPORTANTE',
      'IMPORTANTE',
      'POCO_IMPORTANTE',
      'SIN_IMPORTANCIA',
      'NO_CONTESTA',
    ],
  };

  beforeEach(async (): Promise<void> => {
    await TestBed.configureTestingModule({
      imports: [SurveyImportanceOptionsComponent],
      providers: [provideFakeI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(SurveyImportanceOptionsComponent);
    component = fixture.componentInstance;
    setSignalInput(component.question, mockQuestion);
    setSignalInput(component.selectedOption, null);
    fixture.detectChanges();
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('initializes radio options matching importance scale', () => {
    expect(component.radioOptions().length).toBe(5);
    expect(component.radioOptions()[0].value).toBe('MUY_IMPORTANTE');
    expect(component.isAnswered()).toBe(false);
  });

  it('emits answerSelected when an option is chosen', () => {
    const emitSpy = vi.spyOn(component.answerSelected, 'emit');

    component.onValueChange('IMPORTANTE');

    expect(emitSpy).toHaveBeenCalledWith({
      questionId: 'q-imp-1',
      selectedOption: 'IMPORTANTE',
    });
  });

  it('reports isAnswered as true when selectedOption is set', () => {
    setSignalInput(component.selectedOption, 'MUY_IMPORTANTE');
    expect(component.isAnswered()).toBe(true);
  });
});
