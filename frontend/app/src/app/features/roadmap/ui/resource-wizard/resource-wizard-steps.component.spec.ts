import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ResourceWizardStepsComponent } from './resource-wizard-steps.component';
import { ResourceWizardState } from './resource-wizard.state';

const STEPS = [
  { number: 1, key: 'resourceWizard.steps.content' },
  { number: 2, key: 'resourceWizard.steps.availability' },
  { number: 3, key: 'resourceWizard.steps.requirements' },
] as const;

describe('ResourceWizardStepsComponent', () => {
  let fixture: ComponentFixture<ResourceWizardStepsComponent>;
  let state: ResourceWizardState;

  function mount(editing: boolean): void {
    fixture = TestBed.createComponent(ResourceWizardStepsComponent);
    fixture.componentRef.setInput('steps', STEPS);
    fixture.componentRef.setInput('state', state);
    fixture.componentRef.setInput('editing', editing);
    fixture.detectChanges();
  }

  function buttons(): HTMLButtonElement[] {
    return Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button.step'));
  }

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    state = new ResourceWizardState();
  });

  it('locks the steps that are out of reach when adding', () => {
    mount(false);

    expect(buttons().map(button => button.disabled)).toEqual([false, true, true]);
  });

  it('opens every step when editing, and marks none as done while on the first', () => {
    state.reached.set(3);
    mount(true);

    expect(buttons().map(button => button.disabled)).toEqual([false, false, false]);
    expect(buttons().map(button => button.classList.contains('done'))).toEqual([
      false,
      false,
      false,
    ]);
  });

  it('marks as done only the steps behind the one on screen when editing', () => {
    state.reached.set(3);
    state.step.set(3);
    mount(true);

    expect(buttons().map(button => button.classList.contains('done'))).toEqual([true, true, false]);
  });

  it('marks as done the steps below the farthest one reached when adding', () => {
    state.reached.set(3);
    state.step.set(1);
    mount(false);

    expect(buttons().map(button => button.classList.contains('done'))).toEqual([
      false,
      true,
      false,
    ]);
  });

  it('tells which step the teacher picked', () => {
    state.reached.set(3);
    mount(true);
    const picked: number[] = [];
    fixture.componentInstance.stepSelected.subscribe(step => picked.push(step));

    buttons()[1]?.click();

    expect(picked).toEqual([2]);
  });
});
