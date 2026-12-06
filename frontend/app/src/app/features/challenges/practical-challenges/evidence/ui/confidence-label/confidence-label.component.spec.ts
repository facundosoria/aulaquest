import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ConfidenceLabelComponent } from './confidence-label.component';

/**
 * The confidence label of DSH-006/DSH-009: it never relies on colour alone, and
 * the backend's own explanation (CON-500) wins over the static text, because a
 * CORROBORATED item names the rule that matched it.
 */
describe('ConfidenceLabelComponent', () => {
  let fixture: ComponentFixture<ConfidenceLabelComponent>;
  let component: ConfidenceLabelComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ConfidenceLabelComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(ConfidenceLabelComponent);
    component = fixture.componentInstance;
  });

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  it('renders the human text of each label, not the raw code', () => {
    for (const [label, expected] of [
      ['ATTESTED', 'Comprobado por el servidor'],
      ['CORROBORATED', 'Coincide con evidencia comprobada'],
      ['CLIENT_REPORTED', 'Declarado por el equipo del alumno'],
    ] as const) {
      fixture.componentRef.setInput('label', label);
      fixture.detectChanges();
      expect(text()).toContain(expected);
    }
  });

  it('explains what each label cannot prove', () => {
    fixture.componentRef.setInput('label', 'CORROBORATED');
    fixture.detectChanges();

    expect(text()).toContain('cruce de fuentes, no una verdad');
  });

  it('rides the explanation inline only in the compact mode', () => {
    fixture.componentRef.setInput('label', 'ATTESTED');
    fixture.detectChanges();
    const container = (fixture.nativeElement as HTMLElement).querySelector('.confidence');

    expect(container?.classList.contains('confidence--inline')).toBe(false);

    fixture.componentRef.setInput('compact', true);
    fixture.detectChanges();

    expect(container?.classList.contains('confidence--inline')).toBe(true);
  });

  it('prefers the backend explanation when it is present (CON-500)', () => {
    fixture.componentRef.setInput('label', 'CORROBORATED');
    fixture.componentRef.setInput(
      'explanation',
      'Matched with server evidence by rule R-7 (CON-500).',
    );
    fixture.detectChanges();

    expect(text()).toContain('rule R-7');
    expect(component.explanationText()).toContain('rule R-7');
  });

  it('falls back to the local explanation when the backend sends none', () => {
    fixture.componentRef.setInput('label', 'ATTESTED');
    fixture.componentRef.setInput('explanation', null);
    fixture.detectChanges();

    expect(component.explanationText()).toContain('No dice nada sobre la intención');
  });

  it('carries a tone per label, never the only signal', () => {
    fixture.componentRef.setInput('label', 'ATTESTED');
    expect(component.tone()).toBe('success');

    fixture.componentRef.setInput('label', 'CORROBORATED');
    expect(component.tone()).toBe('gold');

    fixture.componentRef.setInput('label', 'CLIENT_REPORTED');
    expect(component.tone()).toBe('neutral');
  });
});
