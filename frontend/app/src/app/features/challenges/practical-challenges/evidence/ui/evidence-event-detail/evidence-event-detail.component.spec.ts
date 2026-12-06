import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { RegionalFormatService } from '../../../../../../core/format';
import { EvidenceDetailState } from '../../evidence-event-detail.state';
import { ErasureAuditPayload, TimelineItem } from '../../evidence-panel.models';
import { EvidenceEventDetailComponent } from './evidence-event-detail.component';

/** One timeline item, minimal but complete. */
const item = (overrides: Partial<TimelineItem> = {}): TimelineItem => ({
  eventId: 'evt-1',
  sessionId: 's-1',
  type: 'FILE_CHANGED',
  serverTs: '2026-01-01T00:00:00Z',
  clientTs: null,
  confidence: 'ATTESTED',
  confidenceExplanation: 'observed',
  confidenceReferences: [],
  source: 'SERVER',
  summary: 'changed Main.java',
  payloadAvailable: true,
  payloadErased: false,
  flagCodes: [],
  ...overrides,
});

/** The erasure audit payload of the erased tests. */
const auditPayload: ErasureAuditPayload = {
  targetEventIds: ['evt-1'],
  targets: [{ eventId: 'evt-1', payloadHash: 'sha256:abc' }],
  actorId: 'prof-1',
  reason: 'CREDENTIAL_EXPOSURE',
  erasedAt: '2026-01-01T01:00:00Z',
};

/**
 * The detail drawer of one fact (#6579): the erasure notice of #6439, every
 * per-type structured view, the allowed states, and the close / retry wiring.
 */
describe('EvidenceEventDetailComponent', () => {
  let fixture: ComponentFixture<EvidenceEventDetailComponent>;
  let component: EvidenceEventDetailComponent;

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  /** Renders one state with optional payload, audit and item overrides. */
  const render = (
    state: EvidenceDetailState,
    payload: unknown = undefined,
    audit: ErasureAuditPayload | null = null,
    itemOverrides: Partial<TimelineItem> = {},
  ): void => {
    fixture.componentRef.setInput('item', item(itemOverrides));
    fixture.componentRef.setInput('state', state);
    fixture.componentRef.setInput('payload', payload);
    fixture.componentRef.setInput('audit', audit);
    fixture.detectChanges();
  };

  /** Whether the conversation of an AI turn is on screen. */
  const turnShown = (): boolean =>
    !!(fixture.nativeElement as HTMLElement).querySelector('app-evidence-ai-turn');

  /** The first button whose visible text contains the label. */
  const buttonWithText = (label: string): HTMLButtonElement | undefined =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button')).find(button =>
      (button.textContent ?? '').includes(label),
    );

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EvidenceEventDetailComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(EvidenceEventDetailComponent);
    component = fixture.componentInstance;
  });

  afterEach(() => {
    try {
      fixture.destroy();
    } finally {
      TestBed.resetTestingModule();
    }
  });

  it('names the fact in the detail panel: type, timestamp and confidence', () => {
    render('ready', { path: 'Main.java' });

    // The accessible name identifies the concrete fact, not only its type.
    const panel = (fixture.nativeElement as HTMLElement).querySelector('[role="region"]');
    const accessibleName = panel?.getAttribute('aria-label') ?? '';
    expect(accessibleName).toContain('Cambio de archivo capturado');
    expect(accessibleName).toContain(
      TestBed.inject(RegionalFormatService).dateTime('2026-01-01T00:00:00Z'),
    );
    expect(text()).toContain('Comprobado por el servidor');
  });

  it('shows a spinner while the payload is loading', () => {
    render('loading');

    const spinner = (fixture.nativeElement as HTMLElement).querySelector('[role="status"]');
    expect(spinner?.getAttribute('aria-label')).toBe('Cargando el detalle del hecho');
  });

  it('renders a FILE_CHANGED with its localized op, counts and diff', () => {
    render('ready', {
      path: 'src/Main.java',
      op: 'MODIFY',
      linesAdded: 4,
      linesRemoved: 2,
      diff: '@@ -1 +1 @@',
    });

    expect(text()).toContain('src/Main.java');
    expect(text()).toContain('Modificación');
    expect(text()).toContain('+4 / −2');
    expect(text()).toContain('@@ -1 +1 @@');
  });

  it('uses a human fallback when the operation code is unknown', () => {
    render('ready', { path: 'x', op: 'SQUASH' });

    expect(text()).toContain('Información no clasificada');
    expect(text()).not.toContain('SQUASH');
  });

  it('renders a FILE_SNAPSHOT with bounded content but no hash', () => {
    render('ready', { path: 'pom.xml', contentHash: 'sha256:abc', content: '<project />' }, null, {
      type: 'FILE_SNAPSHOT',
    });

    expect(text()).toContain('pom.xml');
    expect(text()).not.toContain('sha256:abc');
    expect(text()).toContain('<project />');
  });

  it('renders a PTY_COMMAND with its command, directory and start time', () => {
    render(
      'ready',
      {
        command: './mvnw test',
        cwd: '/workspace',
        startedAt: '2026-01-01T00:00:00Z',
      },
      null,
      { type: 'PTY_COMMAND' },
    );

    expect(text()).toContain('./mvnw test');
    expect(text()).toContain('/workspace');
    expect(text()).toContain('Inicio');
  });

  it('renders a PTY_OUTPUT and states the truncation in words', () => {
    render('ready', { chunk: 'BUILD OK', truncated: true }, null, { type: 'PTY_OUTPUT' });

    expect(text()).toContain('BUILD OK');
    expect(text()).toContain('Esta salida está truncada');
  });

  it('links an output chunk to its command when the command is in the loaded timeline', () => {
    const selected: string[] = [];
    component.eventSelected.subscribe(id => selected.push(id));
    fixture.componentRef.setInput('timelineItems', [
      item({ eventId: 'cmd-1', type: 'PTY_COMMAND' }),
    ]);
    render('ready', { commandEventId: 'cmd-1', chunk: 'ok' }, null, { type: 'PTY_OUTPUT' });

    const link = (fixture.nativeElement as HTMLElement).querySelector(
      '[data-testid="view-command"]',
    );
    expect(link?.textContent).toContain('Ver el comando');
    (link?.querySelector('button') ?? (link as HTMLElement)).click();
    expect(selected).toEqual(['cmd-1']);
  });

  it('links to the command even when it is not in the loaded timeline: the page reads it', () => {
    const selected: string[] = [];
    component.eventSelected.subscribe(id => selected.push(id));
    render('ready', { commandEventId: 'cmd-1', chunk: 'ok' }, null, { type: 'PTY_OUTPUT' });

    const link = (fixture.nativeElement as HTMLElement).querySelector(
      '[data-testid="view-command"]',
    );
    expect(link).not.toBeNull();
    (link?.querySelector('button') ?? (link as HTMLElement)).click();
    expect(selected).toEqual(['cmd-1']);
  });

  it('does not claim truncation when the output is not truncated', () => {
    render('ready', { chunk: 'BUILD OK', truncated: false }, null, { type: 'PTY_OUTPUT' });

    expect(text()).not.toContain('Esta salida está truncada');
  });

  it('renders a RUN_STARTED with the localized kind and command', () => {
    render(
      'ready',
      {
        runId: 'run-1',
        kind: 'BUILD',
        toolchainAlias: 'java-21',
        imageDigest: 'sha256:abc',
        command: './mvnw package',
      },
      null,
      { type: 'RUN_STARTED' },
    );

    expect(text()).toContain('Compilación');
    expect(text()).toContain('./mvnw package');
    expect(text()).not.toContain('java-21');
  });

  it('renders a RUN_FINISHED with exit code, duration, termination and counts', () => {
    render(
      'ready',
      {
        runId: 'run-1',
        kind: 'TEST',
        exitCode: 1,
        durationMs: 4200,
        terminatedBy: 'TIMEOUT',
        testSummary: { passed: 3, failed: 1, skipped: 2 },
      },
      null,
      { type: 'RUN_FINISHED' },
    );

    expect(text()).toContain('Código de salida');
    expect(text()).toContain('4200 ms');
    expect(text()).toContain('Tiempo agotado');
    expect(text()).toContain('Aprobadas');
    expect(text()).toContain('Fallidas');
    expect(text()).toContain('Omitidas');
  });

  it('renders an AI_REQUEST with its message and policy', () => {
    render(
      'ready',
      {
        clientRequestId: 'req-1',
        interactionKey: 'key-1',
        aiPolicy: 'TUTOR',
        message: '¿Cómo resuelvo esto?',
        contextDigest: 'digest-1',
      },
      null,
      { type: 'AI_REQUEST' },
    );

    expect(text()).toContain('¿Cómo resuelvo esto?');
    expect(text()).not.toContain('key-1');
    expect(text()).toContain('TUTOR');
  });

  it('continuationRequestsCollapseIntoTheirTurn: a continuation says it has no question of its own', () => {
    render('ready', { turnId: 't-1', continuation: true, message: '', aiPolicy: 'AGENT' }, null, {
      type: 'AI_REQUEST',
    });

    expect(text()).toContain('Paso siguiente del turno del agente');
    expect(text()).not.toContain('Pregunta registrada');
  });

  it('toolCallShowsTheDiff: shows the patch of an edit and says when it was cut', () => {
    render(
      'ready',
      {
        toolName: 'apply_patch',
        path: 'src/Main.java',
        linesAdded: 1,
        linesRemoved: 1,
        patch: '@@ -1 +1 @@\n-int a;\n+int b;',
        patchTruncated: true,
      },
      null,
      { type: 'AI_TOOL_CALL' },
    );

    expect(text()).toContain('apply_patch');
    expect(text()).toContain('src/Main.java');
    expect(text()).toContain('+1 / −1');
    expect(text()).toContain('+int b;');
    expect(text()).toContain('recortó');
  });

  it('terminalToolCallShowsTheCommand: shows the command of a terminal call', () => {
    render('ready', { toolName: 'run_in_terminal', command: 'tpi-run test' }, null, {
      type: 'AI_TOOL_CALL',
    });

    expect(text()).toContain('run_in_terminal');
    expect(text()).toContain('tpi-run test');
    expect(text()).not.toContain('recortó');
  });

  it('renders an AI_RESPONSE with its localized state and model metadata', () => {
    render(
      'ready',
      {
        interactionKey: 'key-1',
        state: 'blocked',
        message: 'No puedo ayudarte con eso.',
        conversationId: 'conv-1',
        latencyMs: 800,
        model: 'tutor-mini',
        tokens: 120,
      },
      null,
      { type: 'AI_RESPONSE' },
    );

    expect(text()).toContain('No puedo ayudarte con eso.');
    expect(text()).toContain('Bloqueada');
    expect(text()).toContain('tutor-mini');
    expect(text()).toContain('800 ms');
  });

  it('shows the provider, the model and whose key answered an AI_RESPONSE', () => {
    const credentials: [string, string][] = [
      ['STUDENT', 'Key del alumno'],
      ['COURSE', 'Key del curso'],
      ['SYSTEM', 'Key de la plataforma'],
    ];
    for (const [scope, label] of credentials) {
      render(
        'ready',
        { state: 'completed', provider: 'openai', model: 'gpt-x', credentialScope: scope },
        null,
        { type: 'AI_RESPONSE' },
      );

      expect(text()).toContain('Proveedor');
      expect(text()).toContain('openai');
      expect(text()).toContain('Credencial');
      expect(text()).toContain(label);
    }
  });

  it('shows no provider nor credential when an AI_RESPONSE does not carry them', () => {
    render('ready', { state: 'completed', model: 'tutor-mini' }, null, { type: 'AI_RESPONSE' });

    expect(text()).toContain('tutor-mini');
    expect(text()).not.toContain('Proveedor');
    expect(text()).not.toContain('Credencial');
  });

  it('shows nothing for a credential scope it does not know', () => {
    render('ready', { state: 'completed', credentialScope: 'OTHER' }, null, {
      type: 'AI_RESPONSE',
    });

    expect(text()).not.toContain('Credencial');
    expect(text()).not.toContain('OTHER');
  });

  it('says which key was skipped and why, never the key', () => {
    render(
      'ready',
      {
        state: 'completed',
        skipped_keys: [
          { provider: 'gemini', reason: 'provider_not_admitted', mask: 'AIza****9z' },
          { provider: 'openai', reason: 'something_new' },
        ],
      },
      null,
      { type: 'AI_RESPONSE' },
    );

    expect(text()).toContain('Se salteó la key de Gemini: el curso no admite ese proveedor');
    expect(text()).toContain('Se salteó la key de Openai');
    expect(text()).not.toContain('something_new');
    expect(text()).not.toContain('AIza');
  });

  it('shows the classifier mark of an AI_RESPONSE only when the classifier failed', () => {
    render('ready', { state: 'completed', classifier_status: 'UNREADABLE' }, null, {
      type: 'AI_RESPONSE',
    });
    expect(text()).toContain('intención ilegible, se aplicó el filtro');

    render('ready', { state: 'completed', classifier_status: 'OK' }, null, {
      type: 'AI_RESPONSE',
    });
    expect(text()).not.toContain('Clasificador de intención');
  });

  it('shows the token cap block with used, cap and level', () => {
    render(
      'ready',
      {
        aiPolicy: 'AGENT',
        reason: 'TOKEN_CAP',
        assistance: 'AGENT',
        usedTokens: 5200,
        capTokens: 5000,
      },
      null,
      { type: 'AI_POLICY_DENIED' },
    );

    expect(text()).toContain('Tope de tokens alcanzado');
    expect(text()).toContain('Tokens usados');
    expect(text()).toContain('5200');
    expect(text()).toContain('5000');
    expect(text()).toContain('Agente');
  });

  it('shows the classifier block with the unclassified mark', () => {
    render(
      'ready',
      {
        reason: 'ASSISTANT_CLASSIFIER_UNAVAILABLE',
        assistance: 'SOCRATIC_TUTOR',
        classifierStatus: 'UNAVAILABLE',
      },
      null,
      { type: 'AI_POLICY_DENIED' },
    );

    expect(text()).toContain('Clasificador de intención no disponible');
    expect(text()).toContain('sin clasificar');
    expect(text()).toContain('Tutor socrático');
  });

  it('renders a GIT_PUSH_ACCEPTED with the changed files but no shas', () => {
    render(
      'ready',
      {
        ref: 'refs/heads/main',
        oldSha: '1111111aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',
        newSha: '2222222bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb',
        commitCount: 2,
        packBytes: 4096,
        changedFiles: ['A.java', 'B.java'],
        addedLines: 10,
        removedLines: 4,
        clientTrigger: 'SUBMIT',
      },
      null,
      { type: 'GIT_PUSH_ACCEPTED' },
    );

    expect(text()).toContain('refs/heads/main');
    expect(text()).toContain('A.java');
    expect(text()).toContain('B.java');
    expect(text()).toContain('Envío de la entrega');
    expect(text()).not.toContain('1111111');
    expect(text()).not.toContain('1111111aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa');
  });

  it('renders a GIT_PUSH_REJECTED with its localized reason', () => {
    render(
      'ready',
      {
        ref: 'refs/heads/main',
        reasonCode: 'FORCE_PUSH',
        claimedOldSha: 'aaa',
        claimedNewSha: 'bbb',
      },
      null,
      { type: 'GIT_PUSH_REJECTED' },
    );

    expect(text()).toContain('refs/heads/main');
    expect(text()).toContain('Push forzado');
  });

  it('does not dump unclassified payload keys, UUIDs or nested metadata into the detail', () => {
    render(
      'ready',
      { note: 'alive', nested: { internal_id: 'e5e00000-0000-4000-8000-000000000002' } },
      null,
      { type: 'FUTURE_EVENT' },
    );

    expect(text()).toContain('todavía no tiene una vista de contenido');
    expect(text()).not.toContain('alive');
    expect(text()).not.toContain('internal_id');
    expect(text()).not.toContain('e5e00000');
  });

  it('lists only the facts a HEARTBEAT carries and says it is not student activity', () => {
    render('ready', { intervalSec: 20, bufferedEvents: 32 }, null, { type: 'HEARTBEAT' });

    expect(text()).not.toContain('todavía no tiene una vista de contenido');
    expect(text()).toContain('Intervalo');
    expect(text()).toContain('20 s');
    expect(text()).toContain('Eventos en cola');
    expect(text()).toContain('no es actividad del alumno');
  });

  it('shows the conversation of the turn directly on the request that opened it', () => {
    render('ready', { message: 'levantalo', turnId: 't-1' }, null, { type: 'AI_REQUEST' });
    expect(turnShown()).toBe(false);

    fixture.componentRef.setInput('attemptId', 'a1');
    fixture.detectChanges();
    expect(turnShown()).toBe(true);
    expect(text()).toContain('Datos del pedido');

    render('ready', { message: 'hola' }, null, { type: 'AI_REQUEST' });
    expect(turnShown()).toBe(false);

    render('ready', { turnId: 't-1', continuation: true }, null, { type: 'AI_REQUEST' });
    expect(turnShown()).toBe(false);
  });

  it('shows only what a request carries when it is listed on its own, not as the row of its turn', () => {
    fixture.componentRef.setInput('attemptId', 'a1');
    fixture.componentRef.setInput('showTurn', false);
    render('ready', { message: 'agregá una búsqueda binaria', turnId: 't-1' }, null, {
      type: 'AI_REQUEST',
    });

    expect(turnShown()).toBe(false);
    expect(text()).toContain('agregá una búsqueda binaria');
  });

  it('does not repeat the conversation on every other event of the turn', () => {
    fixture.componentRef.setInput('attemptId', 'a1');
    render('ready', { toolName: 'read_file', path: 'a.cs', turnId: 't-1' }, null, {
      type: 'AI_TOOL_CALL',
    });
    expect(turnShown()).toBe(false);
  });

  it('badges a terminal command with who ran it', () => {
    fixture.componentRef.setInput('attemptId', 'a1');
    render('ready', { command: 'tpi-run dotnet run', launchedBy: 'AGENT', turnId: 't-1' }, null, {
      type: 'PTY_COMMAND',
    });
    const badge = (fixture.nativeElement as HTMLElement).querySelector(
      '[data-testid="command-launcher"]',
    );
    expect(badge?.textContent).toContain('Agente');
    // The conversation is offered on the request of the turn, not on each of its commands.
    expect(turnShown()).toBe(false);

    render('ready', { command: 'ls', launchedBy: 'STUDENT' }, null, { type: 'PTY_COMMAND' });
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[data-testid="command-launcher"]')
        ?.textContent,
    ).toContain('Alumno');
    expect(turnShown()).toBe(false);

    render('ready', { command: 'ls' }, null, { type: 'PTY_COMMAND' });
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[data-testid="command-launcher"]'),
    ).toBeNull();
  });

  it('keeps the hashes of ENV_REPORTED in the collapsed technical detail', () => {
    render('ready', { os: 'Linux', dockerVersion: '29.7.2', stackHash: 'c24e8415' }, null, {
      type: 'ENV_REPORTED',
    });

    expect(text()).toContain('Linux');
    expect(text()).toContain('29.7.2');
    const disclosure = (fixture.nativeElement as HTMLElement).querySelector('generic-disclosure');
    expect(disclosure).not.toBeNull();
    expect(disclosure?.textContent).toContain('stackHash');
  });

  it('renders an EDITOR_PASTE with the pasted text and where it went', () => {
    render(
      'ready',
      { file: 'src/Main.java', content: 'int x = 1;', applied: true, recordedBytes: 420 },
      null,
      { type: 'EDITOR_PASTE' },
    );

    expect(text()).toContain('src/Main.java');
    expect(text()).toContain('int x = 1;');
    expect(text()).toContain('Sí');
  });

  it('renders an EDITOR_COPY without inventing the copied text', () => {
    render(
      'ready',
      { file: 'src/Main.java', lines: 12, characters: 340, textHash: 'sha256:xyz' },
      null,
      { type: 'EDITOR_COPY' },
    );

    expect(text()).toContain('src/Main.java');
    expect(text()).toContain('12');
    expect(text()).toContain('340');
    expect(text()).toContain('no guarda el texto copiado');
  });

  it('omits identifiers and hashes from the professor detail', () => {
    render(
      'ready',
      { runId: 'run-1', kind: 'TEST', toolchainAlias: 'java-21', imageDigest: 'sha256:abc' },
      null,
      { type: 'RUN_STARTED' },
    );

    const details = (fixture.nativeElement as HTMLElement).querySelector<HTMLDetailsElement>(
      'generic-disclosure details',
    );
    expect(details).toBeNull();
    expect(text()).not.toContain('sha256:abc');
    expect(text()).not.toContain('run-1');
    expect(text()).not.toContain('Detalles técnicos');
  });

  it('shows the captured content before the record context', () => {
    render('ready', {
      path: 'src/Main.java',
      op: 'MODIFY',
      linesAdded: 4,
      linesRemoved: 2,
      diff: '@@ -1 +1 @@',
    });

    const body = text();
    expect(body.indexOf('@@ -1 +1 @@')).toBeLessThan(body.indexOf('Origen del registro'));
  });

  it('states the erasure and shows the permitted audit when it is provided', () => {
    render('erased', { erased: true, erasureEventId: 'erase-1' }, auditPayload);

    expect(text()).toContain('Contenido retirado');
    expect(text()).toContain('La historia académica se conserva');
    expect(text()).toContain('Registro de la retirada');
    expect(text()).toContain('Exposición de credenciales');
    expect(text()).not.toContain('prof-1');
    expect(text()).not.toContain('2026-01-01T01:00:00Z');
    // The removed content (and its hash) is never rendered.
    expect(text()).not.toContain('sha256:abc');
  });

  it('uses a human fallback for an unknown erasure reason', () => {
    render(
      'erased',
      { erased: true, erasureEventId: 'erase-1' },
      {
        ...auditPayload,
        reason: 'FUTURE_REASON',
      },
    );

    expect(text()).toContain('Información no clasificada');
    expect(text()).not.toContain('FUTURE_REASON');
  });

  it('stands alone when the audit could not be read', () => {
    render('erased', { erased: true, erasureEventId: 'erase-1' }, null);

    expect(text()).toContain('Contenido retirado');
    expect(text()).not.toContain('Registro de la retirada');
  });

  it('denies without a retry control', () => {
    render('denied');

    expect(text()).toContain('Sin acceso al detalle');
    expect(buttonWithText('Reintentar')).toBeUndefined();
  });

  it('reports the missing event without a retry control', () => {
    render('notFound');

    expect(text()).toContain('Hecho no encontrado');
    expect(buttonWithText('Reintentar')).toBeUndefined();
  });

  it('offers a retry on a disabled environment and emits it', () => {
    render('disabled');

    expect(text()).toContain('deshabilitado');
    const emitted = vi.fn();
    component.retry.subscribe(emitted);

    buttonWithText('Reintentar')!.click();

    expect(emitted).toHaveBeenCalledTimes(1);
  });

  it('offers a retry on an error and emits it', () => {
    render('error');

    const emitted = vi.fn();
    component.retry.subscribe(emitted);

    buttonWithText('Reintentar')!.click();

    expect(emitted).toHaveBeenCalledTimes(1);
  });

  it('emits closed when the drawer close control is used', () => {
    render('ready', { path: 'Main.java' });
    const emitted = vi.fn();
    component.closed.subscribe(emitted);

    const close = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'button[aria-label="Cerrar el detalle del hecho"]',
    );
    close!.click();

    expect(emitted).toHaveBeenCalledTimes(1);
  });

  it('lists the console messages of the preview with their level and says what is not recorded', () => {
    render(
      'ready',
      {
        entries: [
          {
            level: 'error',
            message: 'TypeError: x is undefined',
            count: 3,
            sourcePath: '/main.js',
            line: 42,
          },
          { level: 'info', message: 'game started', count: 1 },
        ],
        dropped: 5,
      },
      null,
      { type: 'BROWSER_CONSOLE_LOG' },
    );

    expect(text()).toContain('TypeError: x is undefined');
    expect(text()).toContain('/main.js:42');
    expect(text()).toContain('game started');
    expect(text()).toContain('Error');
    expect(text()).toContain('Info');
    expect(text()).toContain('5 mensajes más');
    expect(text()).toContain(
      'lo que el alumno escribe en la consola de las herramientas de desarrollo',
    );
  });

  it('shows the console of the preview as the text of a terminal, with the table behind a disclosure', () => {
    render(
      'ready',
      {
        entries: [
          { level: 'error', message: 'TypeError: x', count: 3, sourcePath: '/main.js', line: 42 },
        ],
      },
      null,
      { type: 'BROWSER_CONSOLE_LOG' },
    );

    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('generic-code-block')?.textContent).toContain(
      '[error] /main.js:42  TypeError: x (×3)',
    );
    expect(root.querySelector('generic-disclosure generic-table')).not.toBeNull();
    expect(text()).toContain('Ver como tabla');
  });

  it('does not mention dropped messages when none were dropped', () => {
    render('ready', { entries: [{ level: 'warn', message: 'careful', count: 2 }] }, null, {
      type: 'BROWSER_CONSOLE_LOG',
    });

    expect(text()).toContain('careful');
    expect(text()).not.toContain('que no entraron');
  });
});
