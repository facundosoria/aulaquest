import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PersonalKeyTerms } from '../../../admin/slices/10-llm-models/data-access/function-models.models';
import { PersonalKeyFunding } from '../../data-access/calibration.models';
import { CalibrateWithKeyComponent } from './calibrate-with-key.component';

const OPTIONS = [
  { id: 'pk1', label: 'Mi Groq · llama' },
  { id: 'pk2', label: 'Mi OpenAI · gpt' },
];
const TERMS: PersonalKeyTerms = { version: 'v3', text: 'Tus datos viajan al proveedor.' };

describe('CalibrateWithKeyComponent', () => {
  let fixture: ComponentFixture<CalibrateWithKeyComponent>;

  function render(inputs: Record<string, unknown>): HTMLElement {
    TestBed.configureTestingModule({
      imports: [CalibrateWithKeyComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(CalibrateWithKeyComponent);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const startButton = (host: HTMLElement): HTMLButtonElement =>
    host.querySelector<HTMLButtonElement>('.actions generic-button button')!;

  const acceptTerms = (host: HTMLElement): void => {
    host.querySelector<HTMLInputElement>('generic-checkbox input')?.click();
    fixture.detectChanges();
  };

  it('rendersNothingWithoutModelsOfTheTeacherKeys', () => {
    const host = render({ options: [], terms: TERMS, ready: true });

    expect(host.querySelector('section')).toBeNull();
    expect(host.textContent?.trim()).toBe('');
  });

  it('showsTheOptionWithItsTermsAndTheWarningThatChangingModelNeedsRecalibrating', () => {
    const host = render({ options: OPTIONS, terms: TERMS, ready: true });

    expect(host.textContent).toContain('Calibrar con mi key');
    expect(host.textContent).toContain('Cambiar de modelo obliga a calibrar de nuevo.');
    expect(host.textContent).toContain('Tus datos viajan al proveedor.');
    expect(host.textContent).toContain('Acepto los términos (versión v3)');
  });

  it('doesNotStartUntilTheTermsAreAccepted', () => {
    const host = render({ options: OPTIONS, terms: TERMS, ready: true });
    const sent: PersonalKeyFunding[] = [];
    fixture.componentInstance.launchWithKey.subscribe(funding => sent.push(funding));

    expect(startButton(host).disabled).toBe(true);
    startButton(host).click();
    expect(sent).toEqual([]);

    acceptTerms(host);
    expect(startButton(host).disabled).toBe(false);
    startButton(host).click();
    expect(sent).toEqual([{ personalDeploymentId: 'pk1', acceptTermsVersion: 'v3' }]);
  });

  it('doesNotStartWithoutTheTermsOrWhileTheRunIsNotReady', () => {
    const noTerms = render({ options: OPTIONS, terms: null, termsFailed: true, ready: true });
    expect(startButton(noTerms).disabled).toBe(true);
    expect(noTerms.textContent).toContain('No se pudieron cargar los términos');
    TestBed.resetTestingModule();

    const notReady = render({ options: OPTIONS, terms: TERMS, ready: false });
    acceptTerms(notReady);
    expect(startButton(notReady).disabled).toBe(true);
  });

  it('asksAgainWhenTheServerRefusedTheTerms', () => {
    const host = render({ options: OPTIONS, terms: TERMS, ready: true });
    acceptTerms(host);
    expect(startButton(host).disabled).toBe(false);

    fixture.componentRef.setInput('termsRefused', true);
    fixture.detectChanges();

    expect(host.querySelector('[role="alert"]')?.textContent).toContain(
      'Tenés que aceptar los términos',
    );
    expect(startButton(host).disabled).toBe(true);
  });

  it('saysItIsRunningWithTheKeyWhileItsRunIsInFlight', () => {
    const host = render({
      options: OPTIONS,
      terms: TERMS,
      ready: true,
      launching: true,
      running: true,
    });

    expect(startButton(host).textContent?.trim()).toBe('Calibrando con tu key…');
    expect(startButton(host).disabled).toBe(true);
  });
});
