import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it, vi } from 'vitest';

import { GenericButton, GenericModal, GenericRadioGroup, GenericSelect } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AuthoringStartModalComponent } from './authoring-start-modal.component';

const rubrics = [
  { id: 'p1', name: 'Entrega TP1', version: 2, active: true },
  { id: 'p2', name: 'Parcial 1', version: 1, active: false },
];

describe('AuthoringStartModalComponent', () => {
  let fixture: ComponentFixture<AuthoringStartModalComponent>;
  const started = vi.fn();
  const radios = (): GenericRadioGroup =>
    fixture.debugElement.query(By.directive(GenericRadioGroup))
      .componentInstance as GenericRadioGroup;
  const click = (label: string): void => {
    const button = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .find(item => (item.nativeElement as HTMLElement).textContent?.trim() === label);
    (button!.nativeElement as HTMLElement).querySelector('button')!.click();
    fixture.detectChanges();
  };

  const create = (nextVersionAvailable: boolean, list = rubrics): void => {
    started.mockReset();
    TestBed.configureTestingModule({
      imports: [AuthoringStartModalComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(AuthoringStartModalComponent);
    fixture.componentRef.setInput('mode', 'ai');
    fixture.componentRef.setInput('rubrics', list);
    fixture.componentRef.setInput('nextVersionAvailable', nextVersionAvailable);
    fixture.componentRef.setInput('open', true);
    fixture.componentInstance.started.subscribe(started);
    fixture.detectChanges();
  };

  it('is titled by the mode and starts a new rubric by default', () => {
    create(false);
    const modal = fixture.debugElement.query(By.directive(GenericModal))
      .componentInstance as GenericModal;
    expect(modal.title()).toBe('Con IA de la organización');
    expect(radios().value()).toBe('blank');
    click('Empezar');
    expect(started).toHaveBeenCalledWith({ source: 'blank', baseId: null });
    expect(fixture.componentInstance.open()).toBe(false);
  });

  it('keeps the next version off and says why while the server cannot save it', () => {
    create(false);
    const existing = radios().options()[1];
    expect(existing.disabled).toBe(true);
    expect(existing.description).toContain('Todavía no disponible');
  });

  it('says when the course has no rubric to change', () => {
    create(true, []);
    expect(radios().options()[1]).toMatchObject({
      disabled: true,
      description: 'El curso todavía no tiene rúbricas publicadas.',
    });
  });

  it('picks a rubric of the course to change once the server supports it', () => {
    create(true);
    radios().value.set('existing');
    fixture.detectChanges();
    const select = fixture.debugElement.query(By.directive(GenericSelect))
      .componentInstance as GenericSelect;
    expect(select.options().map(option => option.label)).toEqual([
      'Entrega TP1 · v2 · Activa',
      'Parcial 1 · v1 · Inactiva',
    ]);
    select.value.set('p2');
    fixture.detectChanges();
    expect(document.body.textContent).toContain('los cambios quedan en la versión 2');
    click('Empezar');
    expect(started).toHaveBeenCalledWith({ source: 'existing', baseId: 'p2' });
  });

  it('closes with Cancel without starting', () => {
    create(false);
    click('Cancelar');
    expect(started).not.toHaveBeenCalled();
    expect(fixture.componentInstance.open()).toBe(false);
  });
});
