import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { EvidenceFlag } from '../../evidence-panel.models';
import { EvidenceFlagsPanelComponent } from './evidence-flags-panel.component';

/**
 * The flags panel of DSH-005: it states once that flags prompt review and are
 * never findings, and an unknown code is shown verbatim.
 */
describe('EvidenceFlagsPanelComponent', () => {
  let fixture: ComponentFixture<EvidenceFlagsPanelComponent>;
  let component: EvidenceFlagsPanelComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EvidenceFlagsPanelComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(EvidenceFlagsPanelComponent);
    component = fixture.componentInstance;
  });

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  it('always states that flags are not findings, even with no flags', () => {
    fixture.componentRef.setInput('flags', []);
    fixture.detectChanges();

    expect(text()).toContain('No son hallazgos');
  });

  it('shows the empty state when there are no flags', () => {
    fixture.componentRef.setInput('flags', []);
    fixture.detectChanges();

    expect(text()).toContain('Sin señales');
  });

  it('renders a known flag with its human text', () => {
    fixture.componentRef.setInput('flags', [
      { code: 'CHAIN_BREAK', severity: 'REVIEW', evidenceEventIds: ['evt-1'], detail: null },
    ] satisfies EvidenceFlag[]);
    fixture.detectChanges();

    expect(text()).not.toContain('CHAIN_BREAK');
    expect(text()).toContain('La cadena de eventos no cierra');
  });

  it('shows CAPTURE_DISABLED with its text and the strongest badge tone', () => {
    fixture.componentRef.setInput('flags', [
      { code: 'CAPTURE_DISABLED', severity: 'SERIOUS', evidenceEventIds: ['evt-1'], detail: null },
      { code: 'CHAIN_BREAK', severity: 'REVIEW', evidenceEventIds: ['evt-2'], detail: null },
    ] satisfies EvidenceFlag[]);
    fixture.detectChanges();

    expect(text()).toContain('La extensión que registra la actividad quedó deshabilitada');
    expect(component.tone('CAPTURE_DISABLED')).toBe('danger');
    expect(component.tone('CHAIN_BREAK')).toBe('neutral');
  });

  it('renders an unknown flag code verbatim (CON-501)', () => {
    fixture.componentRef.setInput('flags', [
      { code: 'SOME_FUTURE_FLAG', severity: 'REVIEW', evidenceEventIds: [], detail: null },
    ] satisfies EvidenceFlag[]);
    fixture.detectChanges();

    expect(text()).toContain('SOME_FUTURE_FLAG');
  });

  it('labels the new AI signals with words and an unknown one with its code', () => {
    expect(component.label('AGENT_TEST_LOOP')).toBe('Ciclo repetido de pruebas con el agente');
    expect(component.label('DELEGATED_STATEMENT')).toBe('Consigna delegada al asistente');
    expect(component.label('SOME_FUTURE_FLAG')).toBe('SOME_FUTURE_FLAG');
  });

  it('emits the clicked flag', () => {
    const flag: EvidenceFlag = {
      code: 'CLOCK_SKEW',
      severity: 'REVIEW',
      evidenceEventIds: ['evt-1'],
      detail: null,
    };
    fixture.componentRef.setInput('flags', [flag]);
    fixture.detectChanges();
    const emitted: EvidenceFlag[] = [];
    component.flagClicked.subscribe(value => emitted.push(value));

    component.onFlagClick(flag);

    expect(emitted).toEqual([flag]);
  });
});
