import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { provideFakeAuthoringParameters } from '../../data-access/authoring-parameters.testing';
import { FieldHelpService, HelpField } from '../../data-access/field-help.service';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { FieldHelpComponent } from './field-help.component';

describe('FieldHelpComponent', () => {
  let fixture: ComponentFixture<FieldHelpComponent>;

  async function render(field: HelpField): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [FieldHelpComponent],
      providers: [provideSpanishI18n(), provideFakeAuthoringParameters()],
    }).compileComponents();
    fixture = TestBed.createComponent(FieldHelpComponent);
    fixture.componentRef.setInput('field', field);
    fixture.detectChanges();
  }

  function button(): HTMLButtonElement {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button')!;
  }

  it('renders one real button that is not a submit, so it never sends a form', async () => {
    await render('itemsAllowed');

    expect(button().type).toBe('button');
  });

  it('names the button after the field, not just "help"', async () => {
    await render('retries');

    expect(button().getAttribute('aria-label')).toBe('Ayuda sobre: Intentos que no consumen vidas');
  });

  it('opens to the left unless the screen asks for another side', async () => {
    await render('itemsAllowed');
    const hint = (): HTMLElement =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('app-help-hint')!;
    const placement = (): string =>
      (
        fixture.debugElement.query(debug => debug.name === 'app-help-hint')
          .componentInstance as HelpHintComponent
      ).placement();

    expect(hint()).not.toBeNull();
    expect(placement()).toBe('left');
    fixture.componentRef.setInput('placement', 'right');
    fixture.detectChanges();
    expect(placement()).toBe('right');
  });

  it('uses the shared information icon for every field help button', async () => {
    await render('itemsAllowed');

    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('generic-status-icon[tone="info"]')).not.toBeNull();
    expect(root.querySelector('.question')).toBeNull();
  });

  it('is reachable by keyboard like any button', async () => {
    await render('itemsAllowed');

    expect(button().tabIndex).toBeGreaterThanOrEqual(0);
    button().focus();
    expect(document.activeElement).toBe(button());
  });

  it('opens a closable pop that shows the help in steps, with the live Backoffice figure', async () => {
    await render('retries');
    button().click();
    fixture.detectChanges();
    await fixture.whenStable();

    const dialog = document.querySelector<HTMLElement>('[role="dialog"]')!;
    expect(dialog.textContent).toContain('Intentos que no consumen vidas');
    const step = dialog.querySelector('.live .step')?.textContent ?? '';
    expect(step).toContain('Cuántos intentos puede hacer el alumno sin consumir una vida');
    expect(step).not.toContain('Con 0');
    expect(dialog.textContent).toContain('Paso 1 de 3');
    expect(dialog.querySelector('button[aria-label="Cerrar la ayuda"]')).not.toBeNull();
  });

  it('cuts the help into one step per idea and keeps the live figure on the last one', () => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), provideFakeAuthoringParameters()],
    });
    const steps = TestBed.inject(FieldHelpService).steps('retries');

    expect(steps).toEqual([
      'Cuántos intentos puede hacer el alumno sin consumir una vida.',
      'Con 0, ningún intento sin consumir vidas.',
      'Podés permitir hasta 4 intentos que no consumen vidas.',
    ]);

    const timeLimitSteps = TestBed.inject(FieldHelpService).steps('timeLimitMinutes');
    expect(timeLimitSteps.length).toBe(2);
    expect(timeLimitSteps[0]).toContain('Establece el tiempo máximo en minutos');
    expect(timeLimitSteps[1]).toContain('Si lo dejás vacío, el intento no tendrá límite de tiempo');
  });
});
