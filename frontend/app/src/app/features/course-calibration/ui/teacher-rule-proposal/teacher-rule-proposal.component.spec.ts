import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Observable, Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { textOf } from '../../../../testing/dom.testing';
import { TeacherRulesService } from '../../data-access/teacher-rules-api';
import {
  TeacherRule,
  TeacherRuleDecisionRequest,
  TeacherRuleDecisionResponse,
} from '../../data-access/teacher-rules.models';
import {
  TeacherRuleProposalComponent,
  TeacherRuleProposalResult,
} from './teacher-rule-proposal.component';

const rule = (patch: Partial<TeacherRule> = {}): TeacherRule => ({
  id: 'r1',
  origin_attempt_id: 'a1',
  criterion: 'Pedir que el alumno explique el caso límite.',
  state: 'PROPOSED',
  proposed_by: 'SYSTEM',
  conflicts: [],
  ...patch,
});

const problem = (status: number, detail?: string): ApiError =>
  new ApiError(
    { type: 'about:blank', title: 't', status, ...(detail ? { detail } : {}) } as ProblemDetails,
    null,
  );

const accepted = (recalibration = true): TeacherRuleDecisionResponse => ({
  rule: rule({ state: 'APPROVED' }),
  version: 3,
  recalibration_required: recalibration,
});

describe('TeacherRuleProposalComponent', () => {
  let fixture: ComponentFixture<TeacherRuleProposalComponent>;
  let component: TeacherRuleProposalComponent;
  let propose: ReturnType<typeof vi.fn>;
  let decide: ReturnType<typeof vi.fn>;
  let decided: TeacherRuleProposalResult[];

  const settle = async (): Promise<void> => {
    for (let round = 0; round < 3; round++) {
      TestBed.tick();
      await new Promise<void>(resolve => setTimeout(resolve, 0));
    }
    fixture.detectChanges();
  };
  const button = (label: string): HTMLButtonElement => {
    const found = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
    ).find(item => (item.textContent ?? '').trim() === label);
    if (!found) throw new Error(`no button "${label}" in: ${textOf(fixture)}`);
    return found;
  };

  const setup = async (
    proposal: () => Observable<TeacherRule> = () => of(rule()),
    decision: () => Observable<TeacherRuleDecisionResponse> = () => of(accepted()),
  ): Promise<void> => {
    TestBed.resetTestingModule();
    propose = vi.fn(proposal);
    decide = vi.fn(decision);
    decided = [];
    TestBed.configureTestingModule({
      imports: [TeacherRuleProposalComponent],
      providers: [
        provideSpanishI18n(),
        { provide: TeacherRulesService, useValue: { propose, decide } },
      ],
    });
    fixture = TestBed.createComponent(TeacherRuleProposalComponent);
    component = fixture.componentInstance;
    component.decided.subscribe(value => decided.push(value));
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.componentRef.setInput('attemptId', 'a1');
    fixture.detectChanges();
    await settle();
  };

  beforeEach(() => TestBed.resetTestingModule());

  it('ignores an older proposal that answers after a newer one', async () => {
    const first = new Subject<TeacherRule>();
    const second = new Subject<TeacherRule>();
    const queue = [first, second];
    await setup(() => queue.shift() ?? second);
    fixture.componentRef.setInput('attemptId', 'a2');
    await settle();
    second.next(rule({ id: 'new', criterion: 'Regla nueva.' }));
    first.next(rule({ id: 'old', criterion: 'Regla vieja.' }));
    await settle();
    expect(component.rule()?.id).toBe('new');
  });

  it('shows it is loading while the proposal is being asked for', async () => {
    const pending = new Subject<TeacherRule>();
    await setup(() => pending);
    expect(component.loading()).toBe(true);
    expect(textOf(fixture)).toContain('Preparando la regla propuesta');
    pending.next(rule());
    await settle();
    expect(component.loading()).toBe(false);
    expect(propose).toHaveBeenCalledWith('c1', 'a1');
  });

  it('shows the proposed rule with the three ways to answer', async () => {
    await setup();
    expect(textOf(fixture)).toContain('Pedir que el alumno explique el caso límite.');
    expect(textOf(fixture)).toContain('No vale hasta que la aprobes');
    expect(button('Aprobar regla')).toBeTruthy();
    expect(button('Editar')).toBeTruthy();
    expect(button('Rechazar')).toBeTruthy();
  });

  it('says why the proposal failed without showing the detail of the problem, and asks again on retry', async () => {
    await setup(() => throwError(() => problem(409, 'Presupuesto completo')));
    expect(textOf(fixture)).toContain('ya tiene una regla propuesta');
    expect(textOf(fixture)).not.toContain('Presupuesto completo');
    propose.mockImplementation(() => of(rule()));
    button('Reintentar').click();
    await settle();
    expect(propose).toHaveBeenCalledTimes(2);
    expect(textOf(fixture)).toContain('Pedir que el alumno explique');
  });

  it('approves the rule as proposed, and says to recalibrate', async () => {
    await setup();
    button('Aprobar regla').click();
    await settle();
    expect(decide).toHaveBeenCalledWith('c1', 'r1', { action: 'APPROVE' });
    expect(decided).toEqual(['approved']);
    expect(textOf(fixture)).toContain('Aprobaste la regla.');
    expect(textOf(fixture)).toContain('Recalibrá el curso');
  });

  it('does not say to recalibrate when the server does not ask for it', async () => {
    await setup(undefined, () => of(accepted(false)));
    button('Aprobar regla').click();
    await settle();
    expect(textOf(fixture)).not.toContain('Recalibrá el curso');
  });

  it('rejects the rule', async () => {
    await setup(undefined, () => of({ ...accepted(false), rule: rule({ state: 'REJECTED' }) }));
    button('Rechazar').click();
    await settle();
    expect(decide).toHaveBeenCalledWith('c1', 'r1', { action: 'REJECT' });
    expect(decided).toEqual(['rejected']);
    expect(textOf(fixture)).toContain('Descartaste la propuesta');
  });

  it('checks the edited text as it is typed: empty, long and code block the approval', async () => {
    await setup();
    button('Editar').click();
    await settle();
    expect(component.text()).toBe('Pedir que el alumno explique el caso límite.');
    expect(component.canApprove()).toBe(true);

    component.text.set('');
    expect(component.textError()).toBe('Escribí la regla.');
    expect(component.canApprove()).toBe(false);

    component.text.set('a'.repeat(301));
    expect(component.textError()).toContain('máximo 300');
    expect(component.canApprove()).toBe(false);

    component.text.set('Usar `while` siempre');
    expect(component.textError()).toContain('sin código');
    component.approve();
    expect(decide).not.toHaveBeenCalled();
  });

  it('approves the edited criterion, trimmed, and goes back without sending', async () => {
    await setup();
    button('Editar').click();
    await settle();
    button('Volver').click();
    await settle();
    expect(component.editing()).toBe(false);

    button('Editar').click();
    component.text.set('  Valorar la explicación.  ');
    component.approve();
    await settle();
    expect(decide.mock.calls[0]).toEqual([
      'c1',
      'r1',
      {
        action: 'APPROVE',
        criterion: 'Valorar la explicación.',
      } satisfies TeacherRuleDecisionRequest,
    ]);
  });

  describe('when the rule contradicts one in force', () => {
    const conflicting = (): TeacherRule =>
      rule({
        conflicts: [
          { id: 'old1', criterion: 'Descontar si no usa for.' },
          { id: 'old2', criterion: 'Exigir comentarios.' },
        ],
      });

    it('shows the rules in force and asks which one rules', async () => {
      await setup(() => of(conflicting()));
      const text = textOf(fixture);
      expect(text).toContain('Contradice una regla vigente');
      expect(text).toContain('Descontar si no usa for.');
      expect(text).toContain('Exigir comentarios.');
      expect(button('Que mande la vigente')).toBeTruthy();
      expect(button('Que mande la nueva')).toBeTruthy();
    });

    it('lets the new one rule by retiring the ones in force in the same decision', async () => {
      await setup(() => of(conflicting()));
      button('Que mande la nueva').click();
      await settle();
      expect(decide).toHaveBeenCalledWith('c1', 'r1', {
        action: 'APPROVE',
        retire_rule_ids: ['old1', 'old2'],
      });
    });

    it('keeps the current one by rejecting the proposal', async () => {
      await setup(() => of(conflicting()));
      button('Que mande la vigente').click();
      await settle();
      expect(decide).toHaveBeenCalledWith('c1', 'r1', { action: 'REJECT' });
      expect(decided).toEqual(['rejected']);
    });
  });

  it('explains a refused decision, keeps the proposal and allows another attempt', async () => {
    await setup(undefined, () => throwError(() => problem(422, 'Criterio inválido')));
    button('Aprobar regla').click();
    await settle();
    expect(textOf(fixture)).toContain('Revisá el texto de la regla');
    expect(textOf(fixture)).not.toContain('Criterio inválido');
    expect(decided).toEqual([]);
    expect(component.sending()).toBe(false);
    expect(button('Aprobar regla')).toBeTruthy();
  });

  it('ignores a second answer while one is in flight', async () => {
    const pending = new Subject<TeacherRuleDecisionResponse>();
    await setup(undefined, () => pending);
    component.approve();
    component.reject();
    expect(decide).toHaveBeenCalledTimes(1);
    pending.next(accepted());
    await settle();
    expect(decided).toEqual(['approved']);
  });

  it('asks again when the case changes', async () => {
    await setup();
    fixture.componentRef.setInput('attemptId', 'a2');
    await settle();
    expect(propose).toHaveBeenLastCalledWith('c1', 'a2');
  });
});
