import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { evidencePayloadEndpoint } from '../../evidence-panel.service';
import { EvidenceCommandOutputComponent } from './evidence-command-output.component';

/** The command and its output as one console: only the chunks that name the command. */
describe('EvidenceCommandOutputComponent', () => {
  let fixture: ComponentFixture<EvidenceCommandOutputComponent>;
  let http: HttpTestingController;

  const settle = (): Promise<void> => new Promise(resolve => setTimeout(resolve));
  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  /** Renders the command with its candidate chunks and answers each payload read. */
  const render = async (payloads: Record<string, object>): Promise<void> => {
    fixture.componentRef.setInput('attemptId', 'att-1');
    fixture.componentRef.setInput('commandEventId', 'cmd-1');
    fixture.componentRef.setInput('command', './mvnw test');
    fixture.componentRef.setInput('candidateIds', Object.keys(payloads));
    fixture.detectChanges();
    await settle();
    for (const [eventId, body] of Object.entries(payloads)) {
      http
        .expectOne(request => request.url.endsWith(evidencePayloadEndpoint('att-1', eventId)))
        .flush(body);
    }
    await settle();
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EvidenceCommandOutputComponent],
      providers: [provideSpanishI18n(), provideHttpClient(), provideHttpClientTesting()],
    });
    fixture = TestBed.createComponent(EvidenceCommandOutputComponent);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
  });

  it('shows the command with only its own two chunks, in order', async () => {
    await render({
      'out-a': { commandEventId: 'cmd-1', chunk: 'Tests run: 2\n', truncated: false },
      'out-b': { commandEventId: 'cmd-2', chunk: 'SOMEONE ELSE\n', truncated: false },
      'out-c': { commandEventId: 'cmd-1', chunk: 'BUILD OK', truncated: false },
    });

    const code = text();
    expect(code).toContain('$ ./mvnw test');
    expect(code.indexOf('Tests run: 2')).toBeGreaterThan(code.indexOf('$ ./mvnw test'));
    expect(code.indexOf('BUILD OK')).toBeGreaterThan(code.indexOf('Tests run: 2'));
    expect(code).not.toContain('SOMEONE ELSE');
    expect(code).not.toContain('La salida no está en esta página del registro');
  });

  it('says the output is not on this page when no chunk names the command', async () => {
    await render({ 'out-b': { commandEventId: 'cmd-2', chunk: 'SOMEONE ELSE' } });

    expect(text()).toContain('$ ./mvnw test');
    expect(text()).not.toContain('SOMEONE ELSE');
    expect(text()).toContain('La salida no está en esta página del registro');
  });

  it('states the truncation when one of its chunks was cut', async () => {
    await render({ 'out-a': { commandEventId: 'cmd-1', chunk: 'partial', truncated: true } });

    expect(text()).toContain('Esta salida está truncada');
  });
});
