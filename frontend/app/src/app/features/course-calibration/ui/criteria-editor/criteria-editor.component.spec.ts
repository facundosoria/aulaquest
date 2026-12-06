import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericButton, GenericInput, GenericTextarea } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { Criterion } from '../../data-access/authoring-criteria';
import { CriteriaEditorComponent } from './criteria-editor.component';

const criteria: Criterion[] = [
  { name: 'Claridad', weight: 60, description: 'Explica con sus palabras qué hace.' },
  { name: '', weight: 30, description: 'corta' },
];

describe('CriteriaEditorComponent', () => {
  let fixture: ComponentFixture<CriteriaEditorComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const button = (label: string): GenericButton => {
    const found = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .find(item => (item.nativeElement as HTMLElement).textContent?.includes(label));
    if (!found) throw new Error(`No button ${label}`);
    return found.componentInstance as GenericButton;
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CriteriaEditorComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(CriteriaEditorComponent);
    fixture.componentRef.setInput('criteria', criteria);
    fixture.componentRef.setInput('total', 90);
    fixture.detectChanges();
  });

  it('lists the criteria with their weight and marks the ones to fix', () => {
    const rows = [...host().querySelectorAll('.row')];
    expect(rows.map(row => row.querySelector('.name')?.textContent?.trim())).toEqual([
      'Claridad',
      'Sin nombre',
    ]);
    expect(rows[0].getAttribute('aria-current')).toBe('true');
    expect(rows[1].querySelector('.dot-bad')).not.toBeNull();
    expect(rows[1].textContent).toContain('tiene algo para corregir');
    expect(host().textContent).toContain('Faltan 10 %');
  });

  it('reports a change of the chosen criterion and selecting another one', () => {
    const edits = vi.fn();
    const selections = vi.fn();
    fixture.componentInstance.edit.subscribe(edits);
    fixture.componentInstance.selectCriterion.subscribe(selections);

    (
      fixture.debugElement.query(By.directive(GenericInput)).componentInstance as GenericInput
    ).value.set('Claridad de la explicación');
    (host().querySelectorAll('.row')[1] as HTMLElement).click();

    expect(edits).toHaveBeenCalledWith({
      index: 0,
      field: 'name',
      value: 'Claridad de la explicación',
    });
    expect(selections).toHaveBeenCalledWith(1);
  });

  it('asks for a longer description on the criterion that needs it', () => {
    fixture.componentRef.setInput('selected', 1);
    fixture.detectChanges();
    const description = fixture.debugElement.query(By.directive(GenericTextarea))
      .componentInstance as GenericTextarea;
    expect(description.error()).toContain('al menos 15 caracteres');
  });

  it('undoes only when there is something to undo, and also with Ctrl+Z outside text fields', () => {
    const undo = vi.fn();
    fixture.componentInstance.undo.subscribe(undo);
    expect(button('Deshacer').disabled()).toBe(true);

    fixture.componentRef.setInput('canUndo', true);
    fixture.componentRef.setInput('undoTitle', 'Deshacer: quitar «Autonomía» (Ctrl+Z)');
    fixture.detectChanges();
    expect(button('Deshacer').disabled()).toBe(false);
    expect(button('Deshacer').ariaLabel()).toContain('quitar «Autonomía»');

    host().dispatchEvent(new KeyboardEvent('keydown', { key: 'z', ctrlKey: true }));
    expect(undo).toHaveBeenCalledTimes(1);
  });

  it('shows the description read only and keeps the weight editable when it is locked', () => {
    fixture.componentRef.setInput('fixed', true);
    fixture.componentRef.setInput('lockDescription', true);
    fixture.detectChanges();
    expect(fixture.debugElement.query(By.directive(GenericTextarea))).toBeNull();
    expect(
      host().querySelector('[data-testid="criterion-description-locked"]')?.textContent?.trim(),
    ).toBe('Explica con sus palabras qué hace.');
    const edits = vi.fn();
    fixture.componentInstance.edit.subscribe(edits);
    (
      fixture.debugElement.query(By.directive(GenericInput)).componentInstance as GenericInput
    ).value.set('45');
    fixture.detectChanges();
    expect(edits).toHaveBeenCalledWith({ index: 0, field: 'weight', value: 45 });
  });

  it('keeps one criterion at least and ten at most', () => {
    fixture.componentRef.setInput('criteria', [criteria[0]]);
    fixture.detectChanges();
    expect(button('Quitar criterio').disabled()).toBe(true);

    fixture.componentRef.setInput(
      'criteria',
      Array.from({ length: 10 }, (_, n) => ({ ...criteria[0], name: `C${n}` })),
    );
    fixture.detectChanges();
    expect(button('Agregar criterio').disabled()).toBe(true);
  });
});
