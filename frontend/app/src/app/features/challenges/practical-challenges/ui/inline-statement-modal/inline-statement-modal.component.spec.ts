import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../../testing/dom.testing';

import { InlineStatementModalComponent } from './inline-statement-modal.component';

describe('InlineStatementModalComponent', () => {
  let fixture: ComponentFixture<InlineStatementModalComponent>;
  let saved: string[];

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [InlineStatementModalComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(InlineStatementModalComponent);
    fixture.componentRef.setInput('statement', 'Encontrá el error.');
    fixture.componentRef.setInput('open', true);
    saved = [];
    fixture.componentInstance.save.subscribe(statement => saved.push(statement));
    fixture.detectChanges();
  });

  const textarea = (): HTMLTextAreaElement => {
    const field = elementOf(fixture).querySelector('textarea');
    if (!field) throw new Error('No textarea');
    return field;
  };

  const saveButton = (): HTMLButtonElement => {
    const button = Array.from(elementOf(fixture).querySelectorAll('button')).find(candidate =>
      candidate.textContent?.includes('Guardar consigna'),
    );
    if (!button) throw new Error('No save button');
    return button;
  };

  it('edits the saved statement and emits what was typed', () => {
    expect(textOf(fixture)).toContain('Qué tiene que resolver el alumno');
    expect(textarea().value).toBe('Encontrá el error.');

    textarea().value = 'Encontrá las dos líneas que fallan.';
    textarea().dispatchEvent(new Event('input'));
    saveButton().click();

    expect(saved).toEqual(['Encontrá las dos líneas que fallan.']);
  });

  it('keeps the text while it saves and shows why a save failed', () => {
    textarea().value = 'Nueva consigna';
    textarea().dispatchEvent(new Event('input'));
    fixture.componentRef.setInput('saving', true);
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('Guardando…');
    expect(textarea().disabled).toBe(true);

    fixture.componentRef.setInput('saving', false);
    fixture.componentRef.setInput('error', 'La consigna no puede quedar vacía.');
    fixture.detectChanges();

    expect(textarea().value).toBe('Nueva consigna');
    expect(textOf(fixture)).toContain('La consigna no puede quedar vacía.');
  });

  it('starts again from the saved statement when it opens again', () => {
    textarea().value = 'Descartado';
    textarea().dispatchEvent(new Event('input'));
    fixture.componentRef.setInput('open', false);
    fixture.detectChanges();
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();

    expect(textarea().value).toBe('Encontrá el error.');
  });
});
