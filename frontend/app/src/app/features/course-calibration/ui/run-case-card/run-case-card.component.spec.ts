import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { RunCaseCardComponent } from './run-case-card.component';

describe('RunCaseCardComponent', () => {
  let fixture: ComponentFixture<RunCaseCardComponent>;
  let card: RunCaseCardComponent;
  let element: HTMLElement;
  const emitted = {
    startEdit: 0,
    cancelEdit: 0,
    typed: [] as { key: string; value: string }[],
    accept: 0,
    retry: 0,
  };

  function render(
    inputs: Partial<{
      model: Record<string, number>;
      unstable: boolean;
      canWrite: boolean;
      editing: boolean;
      typed: Record<string, string>;
    }> = {},
  ) {
    TestBed.configureTestingModule({
      imports: [RunCaseCardComponent],
      providers: [provideFakeI18n()],
    });
    fixture = TestBed.createComponent(RunCaseCardComponent);
    card = fixture.componentInstance;
    fixture.componentRef.setInput('number', 1);
    fixture.componentRef.setInput('dimensions', [
      { key: 'claridad', name: 'Claridad' },
      { key: 'autonomia', name: 'Autonomía' },
    ]);
    fixture.componentRef.setInput('reference', { claridad: 80, autonomia: 60 });
    fixture.componentRef.setInput('model', inputs.model ?? { claridad: 70, autonomia: 60 });
    fixture.componentRef.setInput('unstable', inputs.unstable ?? false);
    fixture.componentRef.setInput('canWrite', inputs.canWrite ?? true);
    fixture.componentRef.setInput('editing', inputs.editing ?? false);
    fixture.componentRef.setInput('typed', inputs.typed ?? {});
    fixture.detectChanges();
    element = fixture.nativeElement as HTMLElement;
    card.startEdit.subscribe(() => emitted.startEdit++);
    card.cancelEdit.subscribe(() => emitted.cancelEdit++);
    card.typeScore.subscribe(change => emitted.typed.push(change));
    card.acceptModel.subscribe(() => emitted.accept++);
    card.retry.subscribe(() => emitted.retry++);
  }

  beforeEach(() => {
    TestBed.resetTestingModule();
    emitted.startEdit = 0;
    emitted.cancelEdit = 0;
    emitted.typed = [];
    emitted.accept = 0;
    emitted.retry = 0;
  });

  it('shows the gap between the reference and the model per dimension', () => {
    render();
    expect(card.rows().map(row => row.gap)).toEqual([10, 0]);
  });

  it('highlights an unstable case with the plain message and allows retrying it', () => {
    render({ unstable: true });
    expect(element.textContent).toContain('calibrationFlow.run.cases.unstableHint');
    expect(card.retriable()).toBe(true);
  });

  it('does not offer a retry for a stable case that was evaluated', () => {
    render();
    expect(card.retriable()).toBe(false);
  });

  it('a case without model output can be retried but not accepted', () => {
    render({ model: {} });
    expect(card.hasModel()).toBe(false);
    expect(card.retriable()).toBe(true);
    expect(element.textContent).toContain('calibrationFlow.run.cases.notEvaluated');
  });

  it('shows what the page holds as typed, and the saved score where nothing is typed', () => {
    render({ editing: true, typed: { claridad: '55' } });
    expect(card.textOf('claridad')).toBe('55');
    expect(card.textOf('autonomia')).toBe('60');
  });

  it('asks the page to open and close the editor and reports each typed score, with no save of its own', () => {
    render();
    element.querySelector<HTMLElement>('generic-button')!.click();
    expect(emitted.startEdit).toBe(1);
    expect(element.textContent).not.toContain('calibrationFlow.run.cases.save');
  });

  it('reports a typed score to the page as it is typed, valid or not', () => {
    render({ editing: true });
    card.typeScore.emit({ key: 'claridad', value: '101' });
    expect(emitted.typed).toEqual([{ key: 'claridad', value: '101' }]);
    expect(card.invalid('claridad')).toBe(false);
  });

  it('hides the actions from a read-only teacher', () => {
    render({ canWrite: false });
    expect(element.querySelector('generic-button')).toBeNull();
  });
});
