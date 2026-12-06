import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericWizard } from './wizard';
import { GenericWizardStep } from './wizard-step';

@Component({
  imports: [GenericWizard, GenericWizardStep],
  template: `
    <generic-wizard
      [linear]="linear()"
      [(currentIndex)]="index"
      (next)="events.push('next:' + $event.stepId)"
      (back)="events.push('back:' + $event.stepId)"
      (finish)="events.push('finish:' + $event.stepId)"
    >
      <generic-wizard-step id="a" label="Account" [valid]="aValid()">
        <p class="a">Step A</p>
      </generic-wizard-step>
      <generic-wizard-step id="b" label="Profile"><p class="b">Step B</p></generic-wizard-step>
      <generic-wizard-step id="c" label="Review"><p class="c">Step C</p></generic-wizard-step>
    </generic-wizard>
  `,
})
class Host {
  readonly linear = signal(true);
  readonly aValid = signal(true);
  readonly index = signal(0);
  readonly events: string[] = [];
}

function setup() {
  const fixture = TestBed.createComponent(Host);
  fixture.detectChanges();
  const el: HTMLElement = fixture.nativeElement;
  const action = (index: number) =>
    el.querySelectorAll<HTMLButtonElement>('.wizard-actions button')[index];
  return { fixture, el, host: fixture.componentInstance, action };
}

describe('GenericWizard', () => {
  it('renders only the active step content', () => {
    const { el } = setup();
    expect(el.querySelector('.a')).not.toBeNull();
    expect(el.querySelector('.b')).toBeNull();
  });

  it('clamps the active step to the reachable one in linear mode', () => {
    const { fixture, el, host } = setup();
    host.aValid.set(false);
    host.index.set(2);
    fixture.detectChanges();
    expect(el.querySelector('.a')).not.toBeNull();
    expect(el.querySelector('.c')).toBeNull();
  });

  it('moves with Next and Back, emitting outputs and updating the model', () => {
    const { fixture, el, host, action } = setup();
    action(1).click();
    fixture.detectChanges();
    expect(el.querySelector('.b')).not.toBeNull();
    expect(host.index()).toBe(1);
    action(0).click();
    fixture.detectChanges();
    expect(el.querySelector('.a')).not.toBeNull();
    expect(host.events).toEqual(['next:a', 'back:b']);
  });

  it('disables Next and locks later steps while the step is invalid in linear mode', () => {
    const { fixture, el, host, action } = setup();
    host.aValid.set(false);
    fixture.detectChanges();
    expect(action(1).disabled).toBe(true);
    const buttons = el.querySelectorAll<HTMLButtonElement>('.tpi-step-btn');
    expect(buttons[1].disabled).toBe(true);
    action(1).click();
    expect(host.events).toEqual([]);
  });

  it('allows free navigation when linear is off', () => {
    const { fixture, el, host, action } = setup();
    host.linear.set(false);
    host.aValid.set(false);
    fixture.detectChanges();
    expect(action(1).disabled).toBe(false);
    el.querySelectorAll<HTMLButtonElement>('.tpi-step-btn')[2].click();
    fixture.detectChanges();
    expect(el.querySelector('.c')).not.toBeNull();
  });

  it('shows Finish on the last step and emits finish', () => {
    const { fixture, host, action } = setup();
    host.index.set(2);
    fixture.detectChanges();
    expect(action(1).textContent?.trim()).toBe('Finalizar');
    action(1).click();
    expect(host.events).toEqual(['finish:c']);
  });

  it('announces the new step and focuses the panel', async () => {
    const { fixture, el, action } = setup();
    action(1).click();
    fixture.detectChanges();
    await new Promise(resolve => setTimeout(resolve, 70));
    expect(document.body.textContent).toContain('Paso 2 de 3: Profile');
    expect(document.activeElement).toBe(el.querySelector('.wizard-panel'));
  });

  it('exposes an accessible name on the group and the step region', () => {
    const { el } = setup();
    expect(el.querySelector('[role="group"]')?.getAttribute('aria-label')).toBe('Asistente');
    expect(el.querySelector('[role="region"]')?.getAttribute('aria-label')).toBe('Account');
    vi.restoreAllMocks();
  });
});
