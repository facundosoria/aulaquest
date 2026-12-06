import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericIcon, GenericStat } from '@2026-p4-fe/ui';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AiUsageFeedback } from '../../data-access/ai-usage-feedback.models';
import { AiUsageFeedbackComponent } from './ai-usage-feedback.component';

/** The student DTO of contract 3.5, already camelCased by the interceptor. */
const FEEDBACK: AiUsageFeedback = {
  attemptId: 'a1',
  available: true,
  profileVersion: 'aiu-v1',
  summary: { promptsTotal: 6, turnsTotal: 4, ownCodeRatio: 0.4, verifiedChangesRatio: 0.17 },
  feedback: [
    { code: 'GAVE_CONTEXT', kind: 'STRENGTH', params: {} },
    { code: 'TRIED_BEFORE_ASKING', kind: 'STRENGTH', params: { minutes: 12 } },
    { code: 'PLANNED_FIRST', kind: 'STRENGTH', params: {} },
    { code: 'OWN_CODE_MAJORITY', kind: 'STRENGTH', params: {} },
    { code: 'ASKED_FOR_FULL_SOLUTION', kind: 'IMPROVE', params: { count: 4, total: 6 } },
    { code: 'ACCEPTED_WITHOUT_VERIFYING', kind: 'IMPROVE', params: { count: 5, total: 6 } },
    { code: 'REPEATED_SAME_QUESTION', kind: 'IMPROVE', params: { count: 3 } },
    { code: 'HIT_LIMITS', kind: 'IMPROVE', params: { count: 2 } },
    { code: 'SOME_FUTURE_CODE', kind: 'IMPROVE', params: {} },
  ],
};

describe('AiUsageFeedbackComponent', () => {
  const create = (feedback: AiUsageFeedback): ComponentFixture<AiUsageFeedbackComponent> => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(AiUsageFeedbackComponent);
    fixture.componentRef.setInput('feedback', feedback);
    fixture.detectChanges();
    return fixture;
  };
  const render = (feedback: AiUsageFeedback): HTMLElement =>
    create(feedback).nativeElement as HTMLElement;

  /** The icon names the kit draws inside one list, read from the components themselves. */
  const iconsIn = (fixture: ComponentFixture<AiUsageFeedbackComponent>, testId: string): string[] =>
    fixture.debugElement
      .queryAll(By.css(`[data-testid="${testId}"] li`))
      .flatMap(item => item.queryAll(By.directive(GenericIcon)))
      .map(icon => (icon.componentInstance as GenericIcon).name());

  it('shows the summary numbers: requests, turns, own code and verified changes', () => {
    const text = render(FEEDBACK).textContent ?? '';

    expect(text).toContain('Pedidos al asistente');
    expect(text).toContain('6');
    expect(text).toContain('Turnos');
    expect(text).toContain('40 %');
    expect(text).toContain('17 %');
  });

  it('gives each figure its icon and the kit tone of its number, in the professor order', () => {
    const fixture = create(FEEDBACK);
    const stats = fixture.debugElement
      .queryAll(By.directive(GenericStat))
      .map(stat => stat.componentInstance as GenericStat);

    expect(stats.map(stat => stat.label())).toEqual([
      'Pedidos al asistente',
      'Turnos',
      'Código propio',
      'Cambios verificados',
    ]);
    expect(stats.map(stat => stat.icon())).toEqual(['chat', 'bot', 'user', 'check']);
    expect(stats.map(stat => stat.tone())).toEqual(['primary', 'primary', 'gold', 'gold']);
  });

  it('draws a check beside each strength and an alert beside each thing to improve', () => {
    const fixture = create(FEEDBACK);

    expect(iconsIn(fixture, 'ai-usage-strengths')).toEqual(['check', 'check', 'check']);
    expect(iconsIn(fixture, 'ai-usage-improvements')).toEqual(['alert', 'alert', 'alert']);
  });

  it('keeps both lists announced as lists although they have no bullets', () => {
    const root = render(FEEDBACK);

    for (const testId of ['ai-usage-strengths', 'ai-usage-improvements']) {
      expect(root.querySelector(`[data-testid="${testId}"] ul`)?.getAttribute('role')).toBe('list');
    }
  });

  it('lists at most three strengths and three things to improve, in tú, with params', () => {
    const root = render(FEEDBACK);

    expect(root.querySelectorAll('[data-testid="ai-usage-strengths"] li').length).toBe(3);
    expect(root.querySelectorAll('[data-testid="ai-usage-improvements"] li').length).toBe(3);
    const improvements = root.querySelector('[data-testid="ai-usage-improvements"]')?.textContent;
    expect(improvements).toContain('En 4 de 6 pedidos buscabas la solución completa');
    expect(improvements).toContain('Aceptaste 5 de 6 cambios');
    expect(root.querySelector('[data-testid="ai-usage-strengths"]')?.textContent).toContain(
      'Trabajaste por tu cuenta',
    );
  });

  it('leaves out a code it does not know instead of showing a raw key', () => {
    const root = render({
      ...FEEDBACK,
      feedback: [{ code: 'SOME_FUTURE_CODE', kind: 'IMPROVE', params: {} }],
    });

    expect(root.textContent).not.toContain('SOME_FUTURE_CODE');
    expect(root.querySelector('[data-testid="ai-usage-improvements"]')).toBeNull();
  });

  it('says it neutrally when the assistant was not used', () => {
    const root = render({
      attemptId: 'a1',
      available: false,
      feedback: [{ code: 'NO_AI_USED', kind: 'NOTE', params: {} }],
    });

    expect(root.querySelector('[data-testid="ai-usage-none"]')?.textContent).toContain(
      'No usaste el asistente en este intento',
    );
    expect(root.querySelector('generic-stat')).toBeNull();
  });

  it('never renders fields that are not in the student DTO', () => {
    const leaked = {
      ...FEEDBACK,
      patterns: [{ code: 'FULL_DELEGATION', strength: 0.9, turnIds: ['turn-1'] }],
      finalCodeAiSimilarity: 0.77,
      thresholds: { fullDelegation: 0.6 },
      integritySignals: ['PASTE_BURST'],
    } as AiUsageFeedback;

    const text = render(leaked).textContent ?? '';

    expect(text).not.toContain('FULL_DELEGATION');
    expect(text).not.toContain('Delegación total');
    expect(text).not.toContain('turn-1');
    expect(text).not.toContain('77');
    expect(text).not.toContain('PASTE_BURST');
  });
});
