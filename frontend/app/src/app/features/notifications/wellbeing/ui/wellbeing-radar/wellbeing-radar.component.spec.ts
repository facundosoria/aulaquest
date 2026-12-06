import { ComponentFixture, TestBed } from '@angular/core/testing';

import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { WELLBEING_FIGMA, WELLBEING_SAD_EXCLUDED } from '../../data-access/wellbeing.fixtures';
import { WellbeingRadarComponent } from './wellbeing-radar.component';

describe('WellbeingRadarComponent', () => {
  let fixture: ComponentFixture<WellbeingRadarComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [WellbeingRadarComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(WellbeingRadarComponent);
  });

  function render(
    components: typeof WELLBEING_FIGMA.components,
    balance: typeof WELLBEING_FIGMA.pillarBalance,
  ): HTMLElement {
    fixture.componentRef.setInput('components', components);
    fixture.componentRef.setInput('balance', balance);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders the radar with an accessible summary', () => {
    const element = render(WELLBEING_FIGMA.components, WELLBEING_FIGMA.pillarBalance);
    const svg = element.querySelector('svg[role="img"]');

    expect(svg?.getAttribute('aria-label')).toContain('Avance: 92');
    expect(svg?.getAttribute('aria-label')).toContain('IA: 64');
    expect(element.textContent).toContain('80');
    expect(element.textContent).toContain('3 de 4 pilares están por encima del objetivo.');
  });

  it('marks an excluded pillar and still shows the available average', () => {
    const element = render(WELLBEING_SAD_EXCLUDED.components, WELLBEING_SAD_EXCLUDED.pillarBalance);
    const svg = element.querySelector('svg[role="img"]');

    expect(svg?.getAttribute('aria-label')).toContain('IA: No cuenta por ahora');
    expect(element.textContent).toContain('Un pilar no cuenta por ahora.');
  });
});
