import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericSegmented } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseAiSettingsBarComponent } from './course-ai-settings-bar.component';

describe('CourseAiSettingsBarComponent', () => {
  let fixture: ComponentFixture<CourseAiSettingsBarComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const segments = (): GenericSegmented[] =>
    fixture.debugElement
      .queryAll(By.directive(GenericSegmented))
      .map(item => item.componentInstance as GenericSegmented);

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CourseAiSettingsBarComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(CourseAiSettingsBarComponent);
    fixture.componentRef.setInput('aiEnabled', true);
    fixture.componentRef.setInput('authoringEnabled', false);
    fixture.componentRef.setInput('locked', false);
    fixture.detectChanges();
  });

  it('shows both choices as Sí | No with the renamed authoring label', () => {
    const [authoring, ai] = segments();
    expect(authoring.label()).toBe('Crear prácticos con IA');
    expect(ai.label()).toBe('Habilitar IA en el curso');
    expect(ai.options().map(option => option.label)).toEqual(['Sí', 'No']);
    expect(ai.value()).toBe('yes');
    expect(authoring.value()).toBe('no');
    expect(host().querySelector('.save-bar')).toBeNull();
  });

  it('turning AI off also turns authoring off and disables it', () => {
    fixture.componentRef.setInput('authoringEnabled', true);
    fixture.detectChanges();
    const ai = vi.fn();
    const authoring = vi.fn();
    fixture.componentInstance.aiEnabled.subscribe(ai);
    fixture.componentInstance.authoringEnabled.subscribe(authoring);
    segments()[1].value.set('no');
    fixture.detectChanges();
    expect(ai).toHaveBeenCalledWith(false);
    expect(authoring).toHaveBeenCalledWith(false);
    expect(
      segments()[0]
        .options()
        .every(option => option.disabled),
    ).toBe(true);
  });

  it('shows the fixed bar with what changed and its two actions while unsaved', () => {
    const save = vi.fn();
    const discard = vi.fn();
    fixture.componentInstance.save.subscribe(save);
    fixture.componentInstance.discard.subscribe(discard);
    fixture.componentRef.setInput('aiChanged', true);
    fixture.componentRef.setInput('authoringChanged', true);
    fixture.detectChanges();
    const bar = host().querySelector('.save-bar')!;
    expect(bar.textContent).toContain('Sin guardar');
    expect(bar.textContent).toContain(
      'Cambiaste Habilitar IA en el curso y Crear prácticos con IA. No se aplica hasta que guardes.',
    );
    const [descartar, guardar] = [...bar.querySelectorAll('button')];
    descartar.click();
    guardar.click();
    expect(discard).toHaveBeenCalledTimes(1);
    expect(save).toHaveBeenCalledTimes(1);
  });

  it('tells that AI was asked for until a calibration is active', () => {
    fixture.componentRef.setInput('pending', true);
    fixture.detectChanges();
    expect(host().textContent).toContain(
      'Pedida: la IA se habilita sola cuando haya una calibración activa.',
    );
  });
});
