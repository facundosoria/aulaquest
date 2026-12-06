import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { RuleGroup } from '../../data-access/roadmap/roadmap.models';
import type { RuleCandidate } from '../../domain/unlock-rules';
import { type RulesChoice, RulesWizardComponent } from './rules-wizard.component';

function candidate(id: string, extra: Partial<RuleCandidate> = {}): RuleCandidate {
  return { id, name: `Nodo ${id}`, detail: 'Unidad 1', blocked: false, ...extra };
}

describe('RulesWizardComponent: more cases of groups (HU-59)', () => {
  let fixture: ComponentFixture<RulesWizardComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  function open(
    candidates: RuleCandidate[] = [candidate('a'), candidate('b'), candidate('c')],
    rule?: RuleGroup,
  ): RulesWizardComponent {
    fixture = TestBed.createComponent(RulesWizardComponent);
    fixture.componentRef.setInput('subject', 'Nodo d');
    fixture.componentRef.setInput('candidates', candidates);
    fixture.componentRef.setInput('rule', rule);
    fixture.detectChanges();
    return fixture.componentInstance;
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  function emitted(component: RulesWizardComponent): RulesChoice[] {
    const results: RulesChoice[] = [];
    component.completed.subscribe(result => results.push(result));
    return results;
  }

  it('unticks a node of a group without touching the rest of the rule', () => {
    const component = open();
    component.toggle('a', true);
    component.addGroup();
    component.toggleInGroup(1, 'b', true);
    component.toggleInGroup(1, 'c', true);

    component.toggleInGroup(1, 'c', false);

    expect(component.groupDrafts()[0].ids).toEqual(['b']);
    expect(component.selectedIds()).toEqual(['a']);
  });

  it('ignores a node ticked twice and a mode that is neither «todos» nor «cualquiera»', () => {
    const component = open();
    component.addGroup();
    component.toggleInGroup(1, 'b', true);
    component.toggleInGroup(1, 'b', true);

    component.setGroupMode(1, 'MAYBE');
    component.setGroupMode(1, undefined);

    expect(component.groupDrafts()[0].ids).toEqual(['b']);
    expect(component.groupDrafts()[0].op).toBe('OR');
  });

  it('shows the hint to build a group only while there is none', () => {
    const component = open();
    expect(text()).toContain('Un grupo combina varios nodos');

    component.addGroup();
    fixture.detectChanges();

    expect(text()).not.toContain('Un grupo combina varios nodos');
  });

  it('keeps a blocked node disabled inside the groups too', () => {
    const component = open([candidate('a'), candidate('b', { blocked: true }), candidate('c')]);

    component.addGroup();
    fixture.detectChanges();
    const boxes = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
        'section.group input[type="checkbox"]',
      ),
    );

    expect(boxes.map(box => box.disabled)).toEqual([false, true, false]);
  });

  it('saves «cualquiera» in the root: A o (B y C)', () => {
    const component = open();
    const results = emitted(component);
    component.toggle('a', true);
    component.addGroup();
    component.toggleInGroup(1, 'b', true);
    component.toggleInGroup(1, 'c', true);
    component.setGroupMode(1, 'AND');
    component.modeValue = 'OR';

    component.activeStep.set('review');
    fixture.detectChanges();
    expect(text()).toContain('Requiere: Nodo a o (Nodo b y Nodo c)');
    component.save();

    expect(results[0].mode).toBe('OR');
    expect(results[0].rule).toEqual({
      op: 'OR',
      operands: [
        { elementId: 'a' },
        { op: 'AND', operands: [{ elementId: 'b' }, { elementId: 'c' }] },
      ],
    });
  });

  it('lets the same node be in the root and in a group, and lists it once', () => {
    const component = open();
    const results = emitted(component);
    component.toggle('a', true);
    component.addGroup();
    component.toggleInGroup(1, 'a', true);
    component.toggleInGroup(1, 'b', true);

    component.save();

    expect(results).toHaveLength(1);
    expect(results[0].prerequisiteIds).toEqual(['a', 'b']);
    expect(results[0].rule?.operands).toHaveLength(2);
  });

  it('treats a group of a single node as «todos», whatever was chosen for it', () => {
    const component = open();
    const results = emitted(component);
    component.toggle('a', true);
    component.addGroup();
    component.toggleInGroup(1, 'b', true);
    component.setGroupMode(1, 'OR');

    component.save();

    expect(results[0].rule?.operands[1]).toEqual({ op: 'AND', operands: [{ elementId: 'b' }] });
  });

  it('goes back from the review to the mode step when there are groups to combine', () => {
    const component = open();
    component.toggle('a', true);
    component.addGroup();
    component.toggleInGroup(1, 'b', true);
    component.next();
    component.next();
    expect(component.activeStep()).toBe('review');

    component.back();
    expect(component.activeStep()).toBe('mode');
    component.back();
    expect(component.activeStep()).toBe('prerequisites');
    component.back();
    expect(component.activeStep()).toBe('prerequisites');
  });

  it('does not let the stepper skip an empty group to the review', () => {
    const component = open();
    component.toggle('a', true);
    component.addGroup();
    component.toggleInGroup(1, 'b', true);
    component.addGroup();
    fixture.detectChanges();

    component.onStepClick(2);
    fixture.detectChanges();

    expect(component.activeStep()).toBe('prerequisites');
    expect(text()).toContain('El grupo 2 está vacío');
  });

  it('does not save with an empty group, from the review either', () => {
    const component = open();
    const results = emitted(component);
    component.toggle('a', true);
    component.addGroup();

    component.activeStep.set('review');
    component.save();
    fixture.detectChanges();

    expect(results).toEqual([]);
    expect(component.activeStep()).toBe('prerequisites');
  });

  it('gives a new group a number that is not in use when another one was removed before', () => {
    const component = open();
    component.addGroup();
    component.addGroup();
    component.removeGroup(1);

    component.addGroup();

    expect(component.groupDrafts().map(group => group.id)).toEqual([2, 3]);
  });

  it('ignores the removal of a group that does not exist', () => {
    const component = open();
    component.addGroup();

    component.removeGroup(99);

    expect(component.groupDrafts()).toHaveLength(1);
  });

  it('clears the rule when everything is unticked and the groups are removed', () => {
    const component = open(undefined, {
      op: 'AND',
      operands: [
        { elementId: 'a' },
        { op: 'OR', operands: [{ elementId: 'b' }, { elementId: 'c' }] },
      ],
    });
    const results = emitted(component);

    component.toggle('a', false);
    component.removeGroup(1);
    component.save();

    expect(results).toEqual([{ mode: 'AND', prerequisiteIds: [] }]);
  });

  it('asks before «Cancelar» drops a change, and keeps it when the teacher stays', () => {
    const component = open();
    let cancelled = 0;
    component.cancelled.subscribe(() => cancelled++);
    component.toggle('a', true);

    component.requestCancel();

    expect(component.discardConfirmationOpen()).toBe(true);
    expect(cancelled).toBe(0);
    component.discardConfirmationOpen.set(false);
    expect(component.selectedIds()).toEqual(['a']);

    component.requestCancel();
    component.confirmDiscard();
    expect(cancelled).toBe(1);
  });

  it('emits «cancelled» from the first step', () => {
    const component = open();
    let cancelled = 0;
    component.cancelled.subscribe(() => cancelled++);

    const cancel = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
    ).find(item => (item.textContent ?? '').includes('Cancelar'));
    cancel?.click();

    expect(cancelled).toBe(1);
  });
});
