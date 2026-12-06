import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { EffectView } from '../../data-access/calibration-effect-view';
import { EffectSummaryComponent } from './effect-summary.component';

const view = (overrides: Partial<EffectView> = {}): EffectView => ({
  verdict: 'ACERCA',
  warns: false,
  withPackage: { distance: 3, agreementPercent: 75 },
  withoutPackage: { distance: 8.5, agreementPercent: 50 },
  gain: 5.5,
  ...overrides,
});

describe('EffectSummaryComponent', () => {
  let fixture: ComponentFixture<EffectSummaryComponent>;
  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';
  const show = (effect: EffectView): void => {
    fixture.componentRef.setInput('effect', effect);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EffectSummaryComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(EffectSummaryComponent);
  });

  it('shows the distance and the level agreement with and without the package', () => {
    show(view());
    expect(text()).toContain('Con tu paquete');
    expect(text()).toContain('Sin tu paquete');
    expect(text()).toContain('3');
    expect(text()).toContain('8,5');
    expect(text()).toContain('75 %');
    expect(text()).toContain('50 %');
  });

  it('says the package gets closer, without a warning', () => {
    show(view());
    expect(text()).toContain('Tu paquete acerca al evaluador a tus notas');
    expect(text()).toContain('5,5');
    expect(text()).not.toContain('no está cambiando');
    expect(text()).not.toContain('Podés activar la calibración igual');
  });

  it('warns that the package is not changing the evaluator, and that it does not block', () => {
    show(view({ verdict: 'SIN_EFECTO', warns: true, gain: 0 }));
    expect(text()).toContain('Tu paquete no está cambiando al evaluador');
    expect(text()).toContain('Podés activar la calibración igual');
  });

  it('warns when the package moves the evaluator away', () => {
    show(view({ verdict: 'ALEJA', warns: true, gain: -4 }));
    expect(text()).toContain('Tu paquete aleja al evaluador de tus notas');
    expect(text()).toContain('sube');
    expect(text()).toContain('Podés activar la calibración igual');
  });

  it('prints a dash where the rubric has no anchors to compare levels', () => {
    show(
      view({
        withPackage: { distance: 3, agreementPercent: null },
        withoutPackage: { distance: 4, agreementPercent: null },
      }),
    );
    expect(text()).toContain('—');
    expect(text()).not.toContain('%');
  });
});
