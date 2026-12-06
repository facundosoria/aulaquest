import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import {
  ChestEditorFormValue,
  emptyChestEditorForm,
} from '../../../../data-access/chest-editor-form';
import { ChestStepDataComponent } from './chest-step-data.component';

describe('ChestStepDataComponent', () => {
  let fixture: ComponentFixture<ChestStepDataComponent>;
  let component: ChestStepDataComponent;

  const text = (): string =>
    ((fixture.nativeElement as HTMLElement).textContent ?? '').replace(/\s+/g, ' ');

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ChestStepDataComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ChestStepDataComponent);
    component = fixture.componentInstance;
  });

  it('renders all initial fields with placeholders and help-hint', () => {
    fixture.componentRef.setInput('form', emptyChestEditorForm());
    fixture.detectChanges();

    expect(text()).toContain('Nombre del cofre');
    expect(text()).toContain('Precio en monedas');
    expect(text()).toContain('Descripción');
    expect(text()).toContain('Mostrar probabilidades a los alumnos');
    expect(text()).toContain('Límite por alumno');
    expect(text()).toContain('Limitar compras por alumno');

    const host = fixture.nativeElement as HTMLElement;
    const helpBtn = host.querySelector('app-help-hint button');
    expect(helpBtn).not.toBeNull();
  });

  it('explains the purchase limit with a help beside its switch (#14228)', () => {
    fixture.componentRef.setInput('form', emptyChestEditorForm());
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const helps = Array.from(host.querySelectorAll<HTMLButtonElement>('app-help-hint button')).map(
      button => button.getAttribute('aria-label'),
    );
    expect(helps).toEqual(['Ayuda: Mostrar probabilidades', 'Ayuda: Límite por alumno']);
    expect(host.querySelector('.limit-header .switch-row app-help-hint')).not.toBeNull();
  });

  it('renders frozen notice when isFrozen is true', () => {
    fixture.componentRef.setInput('form', emptyChestEditorForm());
    fixture.componentRef.setInput('isFrozen', true);
    fixture.detectChanges();

    expect(text()).toContain(
      'Los premios y pesos de rareza quedan fijos porque este cofre ya fue publicado.',
    );
  });

  it('emits updated form on field changes', () => {
    let emitted: ChestEditorFormValue | undefined;
    component.formChange.subscribe(v => {
      emitted = v;
    });

    fixture.componentRef.setInput('form', emptyChestEditorForm());
    fixture.detectChanges();

    component.onNameChange('Nuevo Cofre');
    expect(emitted?.name).toBe('Nuevo Cofre');

    component.onPriceChange('200');
    expect(emitted?.coinPrice).toBe('200');

    component.onDescriptionChange('Descripción');
    expect(emitted?.description).toBe('Descripción');

    component.onShowProbabilitiesChange(false);
    expect(emitted?.showProbabilities).toBe(false);

    component.onLimitEnabledChange(true);
    expect(emitted?.limitEnabled).toBe(true);

    component.onLimitMaxChange('5');
    expect(emitted?.limitMax).toBe('5');

    component.onPeriodChange('WEEK');
    expect(emitted?.limitPeriod).toBe('WEEK');
  });

  it('keeps the colour on a shape that offers it and drops it on one that hides it', () => {
    const emitted: ChestEditorFormValue[] = [];
    component.formChange.subscribe(value => emitted.push(value));
    fixture.componentRef.setInput('form', { ...emptyChestEditorForm(), iconVariant: 'emerald' });
    fixture.detectChanges();

    component.onIconShapeChange(2);
    component.onIconShapeChange(4);

    expect(emitted.map(form => [form.iconShape, form.iconVariant])).toEqual([
      [2, 'emerald'],
      [4, 'default'],
    ]);
  });

  it('shows validation errors when touched is true and inputs are invalid', () => {
    fixture.componentRef.setInput('form', emptyChestEditorForm());
    fixture.componentRef.setInput('touched', true);
    fixture.detectChanges();

    expect(text()).toContain('El nombre es obligatorio.');
    expect(text()).toContain('El precio es obligatorio.');
  });

  it('shows server error overrides if present', () => {
    fixture.componentRef.setInput('form', {
      ...emptyChestEditorForm(),
      name: 'Cofre Duplicado',
    });
    fixture.componentRef.setInput('serverErrors', {
      name: 'Ya existe un cofre con este nombre en el curso.',
    });
    fixture.detectChanges();

    expect(text()).toContain('Ya existe un cofre con este nombre en el curso.');
  });
});
