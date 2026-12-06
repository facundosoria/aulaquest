import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseAiSettingsFormComponent } from './course-ai-settings-form.component';

describe('CourseAiSettingsFormComponent', () => {
  let fixture: ComponentFixture<CourseAiSettingsFormComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const switches = (): HTMLInputElement[] => [
    ...host().querySelectorAll<HTMLInputElement>('generic-switch input'),
  ];
  const buttons = (): HTMLElement[] => [...host().querySelectorAll<HTMLElement>('generic-button')];

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CourseAiSettingsFormComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(CourseAiSettingsFormComponent);
    fixture.componentRef.setInput('aiEnabled', true);
    fixture.componentRef.setInput('authoringEnabled', false);
    fixture.componentRef.setInput('dirty', true);
    fixture.componentRef.setInput('locked', false);
    fixture.detectChanges();
  });

  it('reports the switch changes through its models', () => {
    const ai = vi.fn();
    const authoring = vi.fn();
    fixture.componentInstance.aiEnabled.subscribe(ai);
    fixture.componentInstance.authoringEnabled.subscribe(authoring);

    switches()[1].click();
    switches()[0].click();

    expect(authoring).toHaveBeenCalledWith(true);
    expect(ai).toHaveBeenCalledWith(false);
  });

  it('turns authoring off when AI is turned off, before saving', () => {
    fixture.componentRef.setInput('authoringEnabled', true);
    fixture.detectChanges();
    const authoringAtSave: boolean[] = [];
    fixture.componentInstance.save.subscribe(() =>
      authoringAtSave.push(fixture.componentInstance.authoringEnabled()),
    );

    switches()[0].click();

    expect(fixture.componentInstance.aiEnabled()).toBe(false);
    expect(authoringAtSave).toEqual([false]);
  });

  it('asks to save as soon as a switch is flipped, with no button in between', () => {
    const save = vi.fn();
    fixture.componentInstance.save.subscribe(save);

    switches()[1].click();
    switches()[0].click();

    expect(save).toHaveBeenCalledTimes(2);
    expect(host().querySelector('.actions')).toBeNull();
  });

  it('emits discard and save from its buttons, shown only after a failed save', () => {
    const discard = vi.fn();
    const save = vi.fn();
    fixture.componentInstance.discard.subscribe(discard);
    fixture.componentInstance.save.subscribe(save);
    expect(buttons().filter(button => host().querySelector('.actions')?.contains(button))).toEqual(
      [],
    );

    fixture.componentRef.setInput('error', 'No se pudo guardar');
    fixture.detectChanges();
    const actions = [...host().querySelectorAll<HTMLElement>('.actions generic-button')];
    actions[0].click();
    actions[1].click();

    expect(discard).toHaveBeenCalledTimes(1);
    expect(save).toHaveBeenCalledTimes(1);
  });

  it('disables the authoring switch while AI is off', () => {
    fixture.componentRef.setInput('aiEnabled', false);
    fixture.detectChanges();

    expect(switches()[0].disabled).toBe(false);
    expect(switches()[1].disabled).toBe(true);
  });

  it('shows the read-only reason and hides the buttons', () => {
    fixture.componentRef.setInput('readOnlyReason', 'Curso archivado');
    fixture.componentRef.setInput('locked', true);
    fixture.detectChanges();

    expect(host().querySelector('generic-callout')?.textContent).toContain('Curso archivado');
    expect(buttons()).toHaveLength(0);
    expect(switches().every(input => input.disabled)).toBe(true);
  });

  it('shows the calibration hint only while AI is on', () => {
    fixture.componentRef.setInput('calibrationHint', 'Falta calibrar');
    fixture.detectChanges();
    expect(host().textContent).toContain('Falta calibrar');

    fixture.componentRef.setInput('aiEnabled', false);
    fixture.detectChanges();
    expect(host().textContent).not.toContain('Falta calibrar');
  });

  it('shows the error and announces the save only without pending changes', () => {
    fixture.componentRef.setInput('saved', true);
    fixture.componentRef.setInput('error', 'No se pudo guardar');
    fixture.detectChanges();
    const announced = (): string => host().querySelector('[aria-live]')?.textContent?.trim() ?? '';

    expect(host().querySelector('generic-callout')?.textContent).toContain('No se pudo guardar');
    expect(announced()).toBe('');

    fixture.componentRef.setInput('dirty', false);
    fixture.detectChanges();
    expect(announced()).not.toBe('');
  });
});
