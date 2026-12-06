import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericButton, GenericInput } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { RubricNameFieldComponent } from './rubric-name-field.component';

describe('RubricNameFieldComponent', () => {
  let fixture: ComponentFixture<RubricNameFieldComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const input = (): GenericInput | undefined =>
    fixture.debugElement.query(By.directive(GenericInput))?.componentInstance as
      GenericInput | undefined;
  const iconButton = (): HTMLButtonElement =>
    (
      fixture.debugElement.query(By.directive(GenericButton)).nativeElement as HTMLElement
    ).querySelector('button')!;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [RubricNameFieldComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(RubricNameFieldComponent);
    fixture.componentRef.setInput('name', 'Entrega TP2');
    fixture.detectChanges();
  });

  it('is typed and confirmed with the check or with Enter', () => {
    const names = vi.fn();
    const confirm = vi.fn();
    fixture.componentInstance.nameChange.subscribe(names);
    fixture.componentInstance.confirm.subscribe(confirm);
    input()!.value.set('Entrega TP3');
    iconButton().click();
    host().dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));
    expect(names).toHaveBeenCalledWith('Entrega TP3');
    expect(confirm).toHaveBeenCalledTimes(2);
    expect(
      (
        fixture.debugElement.query(By.directive(GenericButton)).componentInstance as GenericButton
      ).ariaLabel(),
    ).toBe('Confirmar el nombre');
  });

  it('counts the characters against the limit of 30', () => {
    const count = (): HTMLElement => host().querySelector('.count')!;
    expect(input()!.maxlength()).toBe(30);
    expect(count().textContent).toContain('11/30');
    expect(count().classList).not.toContain('full');
    fixture.componentRef.setInput('name', 'x'.repeat(30));
    fixture.detectChanges();
    expect(count().textContent).toContain('30/30');
    expect(count().classList).toContain('full');
  });

  it('shows why the name cannot be confirmed', () => {
    fixture.componentRef.setInput('error', 'Ya hay una rúbrica con ese nombre en el curso.');
    fixture.detectChanges();
    expect(input()!.error()).toBe('Ya hay una rúbrica con ese nombre en el curso.');
  });

  it('stays fixed with a pencil once confirmed, and Enter does nothing then', () => {
    const confirm = vi.fn();
    const edit = vi.fn();
    fixture.componentInstance.confirm.subscribe(confirm);
    fixture.componentInstance.editName.subscribe(edit);
    fixture.componentRef.setInput('locked', true);
    fixture.detectChanges();
    expect(input()).toBeUndefined();
    expect(host().querySelector('.value')?.textContent).toBe('Entrega TP2');
    iconButton().click();
    host().dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));
    expect(edit).toHaveBeenCalledTimes(1);
    expect(confirm).not.toHaveBeenCalled();
  });

  it('keeps the name of a rubric being changed, with a lock and its next version', () => {
    fixture.componentRef.setInput('fixedVersion', 3);
    fixture.detectChanges();
    expect(input()).toBeUndefined();
    expect(host().textContent).toContain('pasa a v3');
    expect(host().textContent).toContain('el nombre no cambia entre versiones');
    expect(fixture.debugElement.query(By.directive(GenericButton))).toBeNull();
  });
});
