import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { RoscoGeneratedQuestion } from '../../data-access/rosco.models';
import { RoscoCreatorComponent } from './rosco-creator.component';

describe('RoscoCreatorComponent editing and confirmation', () => {
  let fixture: ComponentFixture<RoscoCreatorComponent>;
  let component: RoscoCreatorComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(RoscoCreatorComponent);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    component = fixture.componentInstance;
  });

  const fill = (letter: string): void => {
    component.selectLetter(letter);
    component.updateStatement(`Clue for ${letter}`);
    component.updateAnswersText(`Answer ${letter}, Alternative ${letter}`);
  };

  it('excludes and re-enables a letter without losing its authored text', () => {
    fill('B');
    component.toggleLetterEnabled('B');
    expect(component.enabledCount()).toBe(26);
    expect(component.configuredCount()).toBe(0);
    expect(component.drafts()['B'].statement).toBe('Clue for B');
    component.toggleLetterEnabled('B');
    expect(component.enabledCount()).toBe(27);
    expect(component.configuredCount()).toBe(1);
    expect(component.drafts()['B'].answersText).toBe('Answer B, Alternative B');
  });

  it('ignores an unknown letter when toggling active letters', () => {
    const initial = component.drafts();
    component.toggleLetterEnabled('?');
    expect(component.drafts()).toBe(initial);
    expect(component.enabledCount()).toBe(27);
    expect(component.drafts()['?']).toBeUndefined();
  });

  it('changes only the selected letter condition', () => {
    fill('Ñ');
    component.setMode('CONTAINS');
    expect(component.currentDraft().mode).toBe('CONTAINS');
    expect(component.drafts()['A'].mode).toBe('STARTS_WITH');
    expect(component.currentDraft().statement).toBe('Clue for Ñ');
  });

  it('selects the next letter without discarding the current draft', () => {
    fill('A');
    component.saveAndNext();
    expect(component.selectedLetter()).toBe('B');
    expect(component.drafts()['A'].statement).toBe('Clue for A');
    expect(component.currentDraft().statement).toBe('');
  });

  it('wraps from Z to A when advancing through the alphabet', () => {
    fill('Z');
    component.saveAndNext();
    expect(component.selectedLetter()).toBe('A');
    expect(component.drafts()['Z'].answersText).toBe('Answer Z, Alternative Z');
  });

  it.each([120, 150, 180, 240])('applies the %i second preset to confirmed questions', seconds => {
    for (const letter of ['A', 'B', 'C', 'D', 'E']) fill(letter);
    component.setTimeLimit(seconds);
    const confirmed = vi.fn();
    component.questionsConfirmed.subscribe(confirmed);
    component.confirmAndEmit();
    expect(confirmed).toHaveBeenCalledOnce();
    expect(confirmed.mock.calls[0][0]).toHaveLength(5);
    expect(
      (confirmed.mock.calls[0][0] as RoscoGeneratedQuestion[]).every(
        q => q.timeLimitSeconds === seconds,
      ),
    ).toBe(true);
  });

  it.each(['29', '1801', 'NaN', 'Infinity', ''])(
    'retains the previous limit for invalid input %s',
    raw => {
      component.setTimeLimit(180);
      component.onCustomTimeLimitChange(raw);
      expect(component.timeLimitSeconds()).toBe(180);
    },
  );

  it.each([
    ['30', 30],
    ['1800', 1800],
    [' 90.6 ', 91],
  ] as const)('accepts custom limit %s as %i seconds', (raw, expected) => {
    component.onCustomTimeLimitChange(raw);
    expect(component.timeLimitSeconds()).toBe(expected);
  });

  it('loads complete demo questions for every letter, including Ñ', () => {
    component.toggleLetterEnabled('A');
    component.loadDemoData();
    expect(component.enabledCount()).toBe(27);
    expect(component.configuredCount()).toBe(27);
    expect(component.drafts()['Ñ'].mode).toBe('CONTAINS');
    expect(component.drafts()['Ñ'].answersText).toBe('Diseño');
    expect(component.isLetterComplete('Ñ')).toBe(true);
  });

  it('clears authored and demo content and re-enables all letters', () => {
    component.loadDemoData();
    component.toggleLetterEnabled('C');
    component.clearAll();
    expect(component.enabledCount()).toBe(27);
    expect(component.configuredCount()).toBe(0);
    expect(component.drafts()['C'].enabled).toBe(true);
    expect(component.drafts()['C'].answersText).toBe('');
    expect(component.isLetterComplete('C')).toBe(false);
  });

  it('requires both a nonblank clue and nonblank answers for completion', () => {
    component.selectLetter('A');
    component.updateStatement('   ');
    component.updateAnswersText('Answer');
    expect(component.isLetterComplete('A')).toBe(false);
    component.updateStatement('A clue');
    component.updateAnswersText('   ');
    expect(component.isCurrentComplete()).toBe(false);
    expect(component.isLetterComplete('?')).toBe(false);
    component.updateAnswersText('Answer');
    expect(component.isCurrentComplete()).toBe(true);
  });

  it('keeps the editor open and emits nothing with only four valid questions', () => {
    for (const letter of ['A', 'B', 'C', 'D']) fill(letter);
    const confirmed = vi.fn();
    component.questionsConfirmed.subscribe(confirmed);
    component.confirmAndEmit();
    expect(confirmed).not.toHaveBeenCalled();
    expect(component.open()).toBe(true);
  });

  it('does not count an excluded fifth letter toward the minimum', () => {
    for (const letter of ['A', 'B', 'C', 'D', 'E']) fill(letter);
    component.toggleLetterEnabled('E');
    const confirmed = vi.fn();
    component.questionsConfirmed.subscribe(confirmed);
    component.confirmAndEmit();
    expect(component.configuredCount()).toBe(4);
    expect(confirmed).not.toHaveBeenCalled();
    expect(component.open()).toBe(true);
  });

  it('emits the trimmed questions in alphabet order and closes after confirmation', () => {
    for (const letter of ['E', 'D', 'C', 'B', 'A']) fill(letter);
    component.selectLetter('A');
    component.updateStatement('  A clue  ');
    component.updateAnswersText('  First, , Second  ');
    component.setMode('CONTAINS');
    const confirmed = vi.fn();
    component.questionsConfirmed.subscribe(confirmed);
    component.confirmAndEmit();
    expect(confirmed).toHaveBeenCalledOnce();
    const questions = confirmed.mock.calls[0][0] as RoscoGeneratedQuestion[];
    expect(questions.map(q => q.letter)).toEqual(['A', 'B', 'C', 'D', 'E']);
    expect(questions[0]).toEqual({
      letter: 'A',
      mode: 'CONTAINS',
      statement: 'A clue',
      answers: ['First', 'Second'],
      timeLimitSeconds: 150,
    });
    expect(component.open()).toBe(false);
  });

  it('loads a different quiz when the editor is reopened for it', () => {
    fill('A');
    component.open.set(false);
    fixture.detectChanges();
    fixture.componentRef.setInput('initialQuestions', [
      {
        letter: 'D',
        mode: 'CONTAINS',
        statement: 'Different quiz',
        answers: ['Data'],
        timeLimitSeconds: 240,
      },
    ]);
    component.open.set(true);
    fixture.detectChanges();
    expect(component.selectedLetter()).toBe('D');
    expect(component.timeLimitSeconds()).toBe(240);
    expect(component.drafts()['D'].statement).toBe('Different quiz');
    expect(component.drafts()['A'].statement).toBe('');
    expect(component.drafts()['A'].enabled).toBe(false);
  });
});
