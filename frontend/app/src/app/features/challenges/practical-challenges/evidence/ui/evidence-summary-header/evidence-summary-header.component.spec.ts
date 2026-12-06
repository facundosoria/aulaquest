import { ComponentFixture, TestBed } from '@angular/core/testing';

import { RegionalFormatService } from '../../../../../../core/format';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { EvidenceSummary } from '../../evidence-panel.models';
import { EvidenceSummaryHeaderComponent } from './evidence-summary-header.component';

/** A summary with every block populated, as CON-502 defines it. */
const summary: EvidenceSummary = {
  attemptId: 'intento-1',
  sessions: [
    {
      sessionId: 's-1',
      state: 'ENDED',
      startedAt: '2026-01-01T00:00:00Z',
      endedAt: '2026-01-01T01:00:00Z',
      chainVerdict: 'OK',
    },
  ],
  chainVerdict: 'OK',
  gaps: [],
  flags: [],
  capturers: [],
  confidenceCounts: { ATTESTED: 2, CORROBORATED: 1, CLIENT_REPORTED: 0 },
  anchors: [{ day: '2026-01-01', status: 'VERIFIED' }],
};

/**
 * The summary header of DSH-002: it presents sessions, chain verdict, counts,
 * anchors and capturers without a score or a verdict about the student.
 */
describe('EvidenceSummaryHeaderComponent', () => {
  let fixture: ComponentFixture<EvidenceSummaryHeaderComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EvidenceSummaryHeaderComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(EvidenceSummaryHeaderComponent);
  });

  const render = (value: EvidenceSummary): string => {
    fixture.componentRef.setInput('summary', value);
    fixture.detectChanges();
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  };

  it('omits technical integrity indicators from the header', () => {
    expect(render(summary)).not.toContain('Cadena continua');
    expect((fixture.nativeElement as HTMLElement).querySelector('.summary__integrity')).toBeNull();
  });

  it('places the capture help beside the evidence heading without changing its accessible name', () => {
    render(summary);
    const host = fixture.nativeElement as HTMLElement;
    const button = host.querySelector(
      'app-help-hint button[aria-label="Ayuda: Qué registra la evidencia"]',
    );
    expect(button).not.toBeNull();
    expect(button?.closest('h1, h2, h3, [role="heading"], generic-title')).toBeNull();
    expect(
      button?.closest('.summary__title-row')?.querySelector('[role="heading"]')?.textContent,
    ).toContain('Proceso de resolución');
  });

  it('leaves confidence aggregates and capturer health to the charts', () => {
    const text = render({ ...summary, confidenceCounts: { ATTESTED: 3 } as never });

    expect(text).not.toContain('Conteo por confianza');
    expect(text).not.toContain('Componentes de captura');
    expect((fixture.nativeElement as HTMLElement).querySelector('.summary__grid')).toBeNull();
  });

  it('shows the state of each session and the hours they span, without raw ids', () => {
    const text = render(summary);
    expect(text).toContain('Sesión cerrada');
    expect(text).not.toContain('Sesión 1');
    expect(text).not.toContain('Dispositivo no informado');
    expect(text).not.toContain('s-1');
    expect(text).not.toContain('intento-1');
    expect(text).toContain('Nombre del alumno no disponible');
    const formatter = TestBed.inject(RegionalFormatService);
    const range = `${formatter.dateTime('2026-01-01T00:00:00Z')} – ${formatter.dateTime('2026-01-01T01:00:00Z')}`;
    expect(text).toContain(range);
  });

  it('numbers the sessions only when there is more than one', () => {
    const text = render({
      ...summary,
      sessions: [
        ...summary.sessions,
        { ...summary.sessions[0], sessionId: 's-2', state: 'ACTIVE', endedAt: null },
      ],
    });
    expect(text).toContain('Sesión 1');
    expect(text).toContain('Sesión 2');
    expect(text).toContain('en curso');
  });

  it('names the challenge and the attempt when the grades provide them', () => {
    fixture.componentRef.setInput('attemptLabel', 'Loops TP · Intento 2');
    expect(render(summary)).toContain('Loops TP · Intento 2');
  });

  it('uses authorized human-readable identity inputs when available', () => {
    fixture.componentRef.setInput('studentName', 'Alex Example');
    fixture.componentRef.setInput('sessionDevices', { 's-1': 'Windows · Chrome' });
    const text = render(summary);
    expect(text).toContain('Alex Example');
    expect(text).toContain('Windows · Chrome');
    expect(text).not.toContain('no disponible');
  });

  it('does not reintroduce technical chain verdicts on a session', () => {
    const text = render({
      ...summary,
      sessions: [
        { ...summary.sessions[0], chainVerdict: 'OK' },
        {
          sessionId: 's-2',
          state: 'ACTIVE',
          startedAt: '2026-01-01T01:05:00Z',
          endedAt: null,
          chainVerdict: 'BREAK',
        },
      ],
    });

    expect(text).not.toContain('Discontinuidad de cadena');
  });

  it('shows an honest empty state when there are no sessions', () => {
    expect(render({ ...summary, sessions: [] })).toContain('no tiene sesiones');
  });

  it('does not show anchor metadata', () => {
    expect(render(summary)).not.toContain('Anclaje verificado');
  });

  it('does not restore the removed capturer cards when health is available', () => {
    const text = render({
      ...summary,
      capturers: [
        { component: 'AGENT', state: 'ACTIVE', reason: null, observedAt: '2026-01-01T00:00:00Z' },
        {
          component: 'IDE',
          state: 'INTERRUPTED',
          reason: 'capture stopped',
          observedAt: '2026-01-01T00:00:00Z',
        },
      ],
    });

    expect(text).not.toContain('Agente de captura');
    expect(text).not.toContain('Captura informada como interrumpida');
    expect(text).not.toContain('capture stopped');
  });

  it('does not add an empty capturer panel', () => {
    expect(render({ ...summary, capturers: [] })).not.toContain('no tiene componentes de captura');
  });

  it('keeps technical flags out of the identity header', () => {
    fixture.componentRef.setInput('summary', {
      ...summary,
      flags: [
        { code: 'CLOCK_SKEW', severity: 'REVIEW', evidenceEventIds: ['evt-1'], detail: null },
      ],
    });
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-evidence-flags-panel'),
    ).toBeNull();
  });
});
