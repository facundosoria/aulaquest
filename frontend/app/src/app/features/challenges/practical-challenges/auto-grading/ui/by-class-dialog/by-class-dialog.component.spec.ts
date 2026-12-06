import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n, spanishSubset } from '../../../../../../core/i18n/i18n-testing';
import { AvailableClassInfo } from '../../data-access/cards/class-distribution';
import { ByClassDialogComponent } from './by-class-dialog.component';

const CLASSES: AvailableClassInfo[] = [
  { className: 'ej4.SumaTest', freeMethods: ['a', 'b'], totalMethods: 2 },
  { className: 'ej4.RestaTest', freeMethods: ['c'], totalMethods: 3 },
  { className: 'ej4.ColaTest', freeMethods: ['d', 'e', 'f'], totalMethods: 3 },
];

describe('ByClassDialogComponent', () => {
  let fixture: ComponentFixture<ByClassDialogComponent>;
  let component: ByClassDialogComponent;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent ?? '';
  const confirm = (): HTMLButtonElement | null =>
    host().querySelector<HTMLButtonElement>('[data-testid="by-class-confirm"] button');
  const cancel = (): HTMLButtonElement | null =>
    host().querySelector<HTMLButtonElement>('[data-testid="by-class-cancel"] button');
  const boxes = (): HTMLInputElement[] =>
    Array.from(host().querySelectorAll<HTMLInputElement>('input[type="checkbox"]'));

  function render(inputs: { classes?: AvailableClassInfo[]; currentCount?: number }): void {
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('classes', inputs.classes ?? CLASSES);
    fixture.componentRef.setInput('currentCount', inputs.currentCount ?? 0);
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ByClassDialogComponent],
      providers: [provideFakeI18n(spanishSubset('autoGrading'))],
    });
    fixture = TestBed.createComponent(ByClassDialogComponent);
    component = fixture.componentInstance;
  });

  it('starts with every class with free methods marked and says how many tests it creates', () => {
    render({});

    expect(component.pickedClasses()).toEqual(['ej4.SumaTest', 'ej4.RestaTest', 'ej4.ColaTest']);
    expect(boxes().length).toBe(3);
    expect(boxes().every(box => box.checked)).toBe(true);
    expect(text()).toContain('Se van a crear 3 pruebas.');
    expect(confirm()?.textContent?.trim()).toBe('Crear 3 pruebas');
    expect(confirm()?.disabled).toBe(false);
  });

  it('shows how many methods each test would include: the free ones, not the total of the class', () => {
    render({});

    expect(text()).toContain('ej4.RestaTest');
    expect(text()).toContain('1 método');
    expect(text()).toContain('2 métodos');
    expect(text()).toContain('3 métodos');
  });

  it('speaks of files and tests when the profile has no classes', () => {
    fixture.componentRef.setInput('classNoun', 'archivo');
    fixture.componentRef.setInput('classNounPlural', 'archivos');
    fixture.componentRef.setInput('methodNoun', 'test');
    fixture.componentRef.setInput('methodNounPlural', 'tests');
    render({});

    expect(text()).toContain('Crear una prueba por cada archivo del repo');
    expect(text()).toContain('1 test');
    expect(text()).toContain('3 tests');
  });

  it('blocks the confirmation and asks for one class when none is marked', () => {
    render({});

    component.selectNone();
    fixture.detectChanges();

    expect(text()).toContain('Marcá al menos una.');
    expect(confirm()?.disabled).toBe(true);
    expect(confirm()?.textContent?.trim()).toBe('Crear');
  });

  it('marks all again after clearing them', () => {
    render({});
    component.selectNone();

    component.selectAll();
    fixture.detectChanges();

    expect(component.pickedClasses().length).toBe(3);
  });

  it('toggles one class without touching the others', () => {
    render({});

    boxes()[1].click();
    fixture.detectChanges();

    expect(component.pickedClasses()).toEqual(['ej4.SumaTest', 'ej4.ColaTest']);
    expect(text()).toContain('Se van a crear 2 pruebas.');
  });

  it('uses the singular when only one test is created', () => {
    render({});
    component.selectNone();
    component.toggle('ej4.ColaTest');
    fixture.detectChanges();

    expect(text()).toContain('Se va a crear 1 prueba.');
    expect(confirm()?.textContent?.trim()).toBe('Crear 1 prueba');
  });

  it('does not allow going over 100 tests and says how many to unmark', () => {
    render({ currentCount: 98 });

    expect(text()).toContain('Solo caben 2 más: el máximo es 100 pruebas. Desmarcá 1.');
    expect(confirm()?.disabled).toBe(true);

    component.toggle('ej4.RestaTest');
    fixture.detectChanges();

    expect(confirm()?.disabled).toBe(false);
  });

  it('says every class already has a test when none has free methods', () => {
    render({ classes: [] });

    expect(text()).toContain('Ya hay pruebas para todas las clases del repo.');
    expect(confirm()?.disabled).toBe(true);
  });

  it('emits the marked classes, in order, on confirm and closes the dialog', () => {
    render({});
    component.toggle('ej4.RestaTest');
    fixture.detectChanges();
    let emitted: readonly string[] | null = null;
    component.created.subscribe(value => {
      emitted = value;
    });

    confirm()?.click();

    expect(emitted).toEqual(['ej4.SumaTest', 'ej4.ColaTest']);
    expect(component.open()).toBe(false);
  });

  it('does not emit twice when confirmed twice quickly', () => {
    render({});
    const emitted: (readonly string[])[] = [];
    component.created.subscribe(value => emitted.push(value));

    confirm()?.click();
    confirm()?.click();

    expect(emitted.length).toBe(1);
  });

  it('closes without emitting on cancel', () => {
    render({});
    let emitted = false;
    component.created.subscribe(() => {
      emitted = true;
    });

    cancel()?.click();

    expect(emitted).toBe(false);
    expect(component.open()).toBe(false);
  });

  it('marks everything again the next time it opens', () => {
    render({});
    component.selectNone();
    component.open.set(false);
    fixture.detectChanges();

    component.open.set(true);
    fixture.detectChanges();

    expect(component.pickedClasses().length).toBe(3);
  });
});
