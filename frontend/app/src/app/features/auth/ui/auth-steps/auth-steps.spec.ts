import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AuthSteps, InvitationStep } from './auth-steps';

describe('AuthSteps', () => {
  let fixture: ComponentFixture<AuthSteps>;

  function create(flow: 'staff' | 'student', current: InvitationStep): HTMLElement {
    TestBed.configureTestingModule({ imports: [AuthSteps], providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(AuthSteps);
    fixture.componentRef.setInput('flow', flow);
    fixture.componentRef.setInput('current', current);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => TestBed.resetTestingModule());

  it('lists the five steps of the staff flow, without the course code', () => {
    const host = create('staff', 'data');

    expect(host.querySelectorAll('li.tpi-wizard-step')).toHaveLength(5);
    expect(host.textContent).toContain('Verificación');
    expect(host.textContent).not.toContain('Curso');
  });

  it('adds the course code to the student flow', () => {
    const host = create('student', 'course');

    expect(host.querySelectorAll('li.tpi-wizard-step')).toHaveLength(6);
    expect(host.textContent).toContain('Curso');
  });

  it('marks the previous steps as done and the current one as active', () => {
    const host = create('staff', 'verification');

    expect(host.querySelectorAll('li.tpi-completed')).toHaveLength(3);
    expect(host.querySelector('li.tpi-active')?.textContent).toContain('Verificación');
  });

  it('is only a progress indicator: no step can be clicked', () => {
    const host = create('student', 'photo');

    const buttons = Array.from(host.querySelectorAll<HTMLButtonElement>('button'));
    expect(buttons.length).toBeGreaterThan(0);
    expect(buttons.every(button => button.disabled)).toBe(true);
  });

  it('names the group in the active language', () => {
    const host = create('staff', 'data');

    expect(host.getAttribute('aria-label')).toBe('Progreso');
  });
});
