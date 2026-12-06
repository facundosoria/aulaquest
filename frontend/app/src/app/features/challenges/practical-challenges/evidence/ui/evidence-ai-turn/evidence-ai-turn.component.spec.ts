import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../../../core/interceptors/case-converter.interceptor';
import { EvidenceAiTurnComponent } from './evidence-ai-turn.component';

/** A turn recorded before the conversation was kept: only its tools. */
const TOOLS_ONLY = {
  turn_id: 'turn-1',
  started_at: '2026-11-09T12:00:00Z',
  finished_at: '2026-11-09T12:01:01Z',
  reason: 'end',
  prompt_tokens: 9000,
  completion_tokens: 1200,
  steps: [
    {
      step_id: 'step_7c9e',
      at: '2026-11-09T12:00:04Z',
      intent_label: 'asks_how_to',
      tool_calls: [
        {
          tool_call_id: 'call_1',
          tool_name: 'apply_patch',
          path: 'src/Main.java',
          allowed: true,
          lines_added: 4,
          lines_removed: 1,
          classification: 'AGENT_APPLIED_THEN_EDITED',
        },
      ],
    },
  ],
};

/** A turn with the conversation of the new wire: question, texts, a command, the answer. */
const CONVERSATION = {
  turn_id: 'turn-1',
  started_at: '2026-11-09T12:00:00Z',
  reason: 'end',
  prompt_tokens: 900,
  completion_tokens: 120,
  question: 'why does it not compile?',
  initiator: 'STUDENT',
  intent: 'asks_debug',
  editor_context: {
    active_path: 'components/api/src/StudentService.cs',
    line: 22,
    neighbour_files: ['a.cs', 'b.cs'],
  },
  answer: 'The method is missing a return.',
  model: 'deepseek-v4.1-flash',
  duration_ms: 24166,
  steps: [
    {
      step_id: 'step_1',
      text: 'I will check the project first.',
      tool_calls: [
        { tool_call_id: 'c1', tool_name: 'read_file', kind: 'READ', path: 'src/A.cs' },
        { tool_call_id: 'c2', tool_name: 'list_dir', kind: 'LIST', path: 'src' },
      ],
    },
    {
      step_id: 'step_2',
      tool_calls: [
        {
          tool_call_id: 'c3',
          tool_name: 'apply_patch',
          kind: 'EDIT',
          path: 'src/A.cs',
          lines_added: 12,
          lines_removed: 3,
          resolution: 'ACCEPTED',
        },
        {
          tool_call_id: 'c4',
          tool_name: 'run_in_terminal',
          kind: 'COMMAND',
          command: 'tpi-run dotnet run',
          output_event_id: 'e-out-1',
        },
      ],
    },
    { step_id: 'step_3', text: 'The method is missing a return.' },
  ],
};

describe('EvidenceAiTurnComponent', () => {
  let fixture: ComponentFixture<EvidenceAiTurnComponent>;
  let http: HttpTestingController;
  const turnUrl = '/api/practical-challenge/assessment/attempts/a1/evidence/ai-turns/turn-1';

  const settle = async (): Promise<void> => {
    for (let round = 0; round < 3; round++) {
      TestBed.tick();
      await new Promise<void>(resolve => setTimeout(resolve, 0));
    }
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
      ],
    });
    fixture = TestBed.createComponent(EvidenceAiTurnComponent);
    http = TestBed.inject(HttpTestingController);
    fixture.componentRef.setInput('attemptId', 'a1');
    fixture.componentRef.setInput('turnId', 'turn-1');
  });
  afterEach(() => {
    try {
      http.verify({ ignoreCancelled: true });
    } finally {
      fixture.destroy();
      TestBed.resetTestingModule();
    }
  });

  const answer = async (body: object): Promise<HTMLElement> => {
    fixture.detectChanges();
    TestBed.tick();
    http.expectOne(turnUrl).flush(body);
    await settle();
    return fixture.nativeElement as HTMLElement;
  };

  it('shows the tools of a turn recorded before the conversation was kept', async () => {
    const text = (await answer(TOOLS_ONLY)).textContent ?? '';

    expect(text).toContain('Editó');
    expect(text).toContain('src/Main.java');
    expect(text).toContain('Aplicado y luego editado');
    expect(text).toContain('asks_how_to');
  });

  it('shows what the turn spent, input and output tokens apart, before the conversation', async () => {
    const root = await answer(CONVERSATION);
    const text = root.textContent ?? '';

    const spend = root.querySelector('.turn__spend')?.textContent ?? '';
    expect(spend).toContain('1020 tokens (entrada 900, salida 120)');
    expect(spend).toContain('3 pasos');
    expect(spend).toContain('24.2 s');
    expect(spend).toContain('deepseek-v4.1-flash');
    expect(text.indexOf(spend)).toBeLessThan(text.indexOf('why does it not compile?'));
  });

  it('shows a turn as the ordered conversation the student had', async () => {
    const root = await answer(CONVERSATION);
    const text = root.textContent ?? '';

    expect(root.querySelector('[data-testid="turn-context"]')?.textContent).toContain(
      'Contexto: StudentService.cs, línea 22',
    );
    const order = [
      'why does it not compile?',
      'I will check the project first.',
      'Leyó',
      'Listó',
      'Editó',
      'Ejecutó',
      'The method is missing a return.',
    ].map(part => text.indexOf(part));
    expect(order.every(index => index >= 0)).toBe(true);
    expect([...order].sort((a, b) => a - b)).toEqual(order);
    expect(text).toContain('+12 / −3');
    expect(text).toContain('El alumno lo aceptó');
    expect(text).toContain('tpi-run dotnet run');
    expect(text).toContain('Ver la salida');
    expect(text.split('The method is missing a return.').length - 1).toBe(1);
  });

  it('emits the event of the output of a command row', async () => {
    const selected: string[] = [];
    fixture.componentInstance.eventSelected.subscribe(id => selected.push(id));
    const root = await answer(CONVERSATION);

    Array.from(root.querySelectorAll<HTMLElement>('generic-button'))
      .find(button => button.textContent?.includes('Ver la salida'))
      ?.click();

    expect(selected).toEqual(['e-out-1']);
  });
});
