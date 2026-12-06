import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Observable, Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { textOf } from '../../../../testing/dom.testing';
import { TeacherRulesService } from '../../data-access/teacher-rules-api';
import {
  TeacherRule,
  TeacherRuleDecisionResponse,
  TeacherRuleList,
} from '../../data-access/teacher-rules.models';
import { TeacherRulesPanelComponent } from './teacher-rules-panel.component';

const rule = (patch: Partial<TeacherRule> = {}): TeacherRule => ({
  id: 'r1',
  origin_attempt_id: '123e4567-e89b-12d3-a456-426614174000',
  criterion: 'Pedir que explique el caso límite.',
  dimension: 'Razonamiento',
  state: 'APPROVED',
  proposed_by: 'SYSTEM',
  entered_version: 2,
  conflicts: [],
  ...patch,
});

const list = (items: TeacherRule[]): TeacherRuleList => ({
  items,
  active_count: items.filter(item => item.state === 'APPROVED').length,
  active_limit: 20,
  version: 2,
});

const retired = (recalibration = true): TeacherRuleDecisionResponse => ({
  rule: rule({ state: 'RETIRED' }),
  version: 3,
  recalibration_required: recalibration,
});

describe('TeacherRulesPanelComponent', () => {
  let fixture: ComponentFixture<TeacherRulesPanelComponent>;
  let component: TeacherRulesPanelComponent;
  let listRules: ReturnType<typeof vi.fn>;
  let decide: ReturnType<typeof vi.fn>;

  const settle = async (): Promise<void> => {
    for (let round = 0; round < 3; round++) {
      TestBed.tick();
      await new Promise<void>(resolve => setTimeout(resolve, 0));
    }
    fixture.detectChanges();
  };
  const buttons = (): HTMLButtonElement[] =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button'));
  const named = (label: string): HTMLButtonElement | undefined =>
    buttons().find(item => (item.textContent ?? '').trim() === label);

  const setup = async (
    served: () => Observable<TeacherRuleList> = () => of(list([rule()])),
    inputs: Record<string, unknown> = {
      canWrite: true,
      dimensions: [{ key: 'Razonamiento', label: 'Razonamiento' }],
    },
    decision: () => Observable<TeacherRuleDecisionResponse> = () => of(retired()),
  ): Promise<void> => {
    TestBed.resetTestingModule();
    listRules = vi.fn(served);
    decide = vi.fn(decision);
    TestBed.configureTestingModule({
      imports: [TeacherRulesPanelComponent],
      providers: [
        provideSpanishI18n(),
        { provide: TeacherRulesService, useValue: { list: listRules, decide } },
      ],
    });
    fixture = TestBed.createComponent(TeacherRulesPanelComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('courseId', 'c1');
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
    await settle();
  };

  beforeEach(() => TestBed.resetTestingModule());

  it('shows it is loading', async () => {
    const pending = new Subject<TeacherRuleList>();
    await setup(() => pending);
    expect(component.loading()).toBe(true);
    expect(textOf(fixture)).toContain('Cargando');
  });

  it('lists each rule with its text, criterion, state, origin and version, and the budget', async () => {
    await setup(() =>
      of(
        list([
          rule(),
          rule({
            id: 'r2',
            criterion: 'Otra regla.',
            dimension: null,
            state: 'PROPOSED',
            entered_version: null,
          }),
        ]),
      ),
    );
    const text = textOf(fixture);
    expect(text).toContain('Reglas del docente');
    expect(text).toContain('1 de 20 vigentes');
    expect(text).toContain('Pedir que explique el caso límite.');
    expect(text).toContain('Vigente');
    expect(text).toContain('Criterio: Razonamiento');
    expect(text).toContain('Del caso 123e4567');
    expect(text).toContain('Versión 2');
    expect(text).toContain('Pendiente');
    expect(text).toContain('Criterio: General');
    expect(text).toContain('Sin versión');
  });

  it('warns that a rule did not change the grades, only on the rule that says so', async () => {
    await setup(() =>
      of(list([rule(), rule({ id: 'r2', without_effect_on_new_cases: true, criterion: 'Otra.' })])),
    );
    const text = textOf(fixture);
    expect(text.match(/Esta regla no cambió las notas/g)).toHaveLength(1);
    expect(text).not.toContain('without_effect');
  });

  it('says there are no rules yet', async () => {
    await setup(() => of(list([])));
    expect(textOf(fixture)).toContain('Todavía no aprobaste ninguna regla');
  });

  it('says why the list failed and reads it again on retry', async () => {
    await setup(() =>
      throwError(
        () =>
          new ApiError({ type: 'about:blank', title: 't', status: 503 } as ProblemDetails, null),
      ),
    );
    expect(textOf(fixture)).toContain('No se pudieron cargar las reglas');
    listRules.mockImplementation(() => of(list([rule()])));
    named('Reintentar')?.click();
    await settle();
    expect(textOf(fixture)).toContain('Pedir que explique el caso límite.');
  });

  it('offers to retire only the rules in force, and only to who can write', async () => {
    await setup(() => of(list([rule(), rule({ id: 'r2', state: 'REJECTED' })])));
    expect(buttons().filter(item => item.textContent?.trim() === 'Retirar')).toHaveLength(1);

    await setup(undefined, { canWrite: false });
    expect(named('Retirar')).toBeUndefined();
  });

  it('asks for confirmation before retiring, and retires the rule with the action RETIRE', async () => {
    await setup();
    named('Retirar')?.click();
    await settle();
    expect(component.retiring()?.id).toBe('r1');
    expect(decide).not.toHaveBeenCalled();

    component.confirmRetire();
    await settle();
    expect(decide).toHaveBeenCalledWith('c1', 'r1', { action: 'RETIRE' });
    expect(component.retiring()).toBeNull();
    expect(listRules).toHaveBeenCalledTimes(2);
  });

  it('cancels the retirement without calling the server', async () => {
    await setup();
    component.askRetire(rule());
    component.cancelRetire();
    expect(component.retiring()).toBeNull();
    expect(decide).not.toHaveBeenCalled();
  });

  it('notifies the hub to refresh the persistent calibration status', async () => {
    await setup();
    const changed = vi.fn();
    component.changed.subscribe(changed);
    component.askRetire(rule());
    component.confirmRetire();
    expect(changed).toHaveBeenCalledOnce();
  });

  it('allows deciding a pending proposal', async () => {
    await setup(() => of(list([rule({ state: 'PROPOSED' })])));
    component.decideProposed(rule({ state: 'PROPOSED' }), 'APPROVE');
    expect(decide).toHaveBeenCalledWith('c1', 'r1', { action: 'APPROVE' });
  });

  it('explains a refused retirement and keeps the list', async () => {
    await setup(undefined, { canWrite: true }, () =>
      throwError(
        () =>
          new ApiError({ type: 'about:blank', title: 't', status: 409 } as ProblemDetails, null),
      ),
    );
    component.askRetire(rule());
    component.confirmRetire();
    await settle();
    expect(textOf(fixture)).toContain('La regla cambió mientras la mirabas');
    expect(textOf(fixture)).toContain('Pedir que explique el caso límite.');
    expect(component.busy()).toBe(false);
  });

  it('ignores a second confirmation while the first is in flight', async () => {
    const pending = new Subject<TeacherRuleDecisionResponse>();
    await setup(undefined, { canWrite: true }, () => pending);
    component.askRetire(rule());
    component.confirmRetire();
    component.confirmRetire();
    expect(decide).toHaveBeenCalledTimes(1);
    component.cancelRetire();
    expect(component.retiring()).not.toBeNull();
  });

  it('ignores an older list that answers after a newer one', async () => {
    const first = new Subject<TeacherRuleList>();
    const second = new Subject<TeacherRuleList>();
    const queue = [first, second];
    await setup(() => queue.shift() ?? second, { canWrite: true, refreshKey: 1 });
    fixture.componentRef.setInput('refreshKey', 2);
    await settle();
    second.next(list([rule({ id: 'new', criterion: 'Regla nueva.' })]));
    first.next(list([rule({ id: 'old', criterion: 'Regla vieja.' })]));
    await settle();
    expect(component.rules().map(item => item.id)).toEqual(['new']);
  });

  it('reads the list again when the page says a rule was decided', async () => {
    await setup(undefined, { canWrite: true, refreshKey: 1 });
    fixture.componentRef.setInput('refreshKey', 2);
    await settle();
    expect(listRules).toHaveBeenCalledTimes(2);
  });
});
