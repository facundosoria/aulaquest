import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../../../core/interceptors/case-converter.interceptor';
import { EvidenceProvenanceComponent } from '../evidence-provenance/evidence-provenance.component';
import { EvidenceOriginOverviewComponent } from './evidence-origin-overview.component';

/** The example of contract 09, as the backend sends it (snake_case). */
const USAGE = {
  attempt_id: 'a1',
  ai_policy: 'ASSISTED',
  attempt_mode: 'PRACTICE',
  messages_by_profile: { tutor: 0, ask: 14, agent: 0 },
  steps: 14,
  prompt_tokens: 11200,
  completion_tokens: 2300,
  asks_solution_ratio: 0.21,
  re_asks: 2,
  policy_denials: 1,
  code_origin_breakdown: {
    human_lines: 140,
    agent_applied_lines: 0,
    agent_applied_then_edited_lines: 0,
    ai_pasted_lines: 12,
    unknown_lines: 3,
  },
  turns: [{ turn_id: 'turn-1', started_at: '2026-11-09T12:00:00Z', steps: 3, reason: 'end' }],
};

/** The profile of contract aiu-v1 (snake_case). */
const PROFILE = {
  attempt_id: 'a1',
  ai_policy: 'ASSISTED',
  profile_version: 'aiu-v1',
  available: true,
  indicators: {
    prompts_total: 6,
    turns_total: 4,
    before_first_prompt: { minutes: 1.5, own_edits: 0, own_runs: 0 },
    turns_with_prior_own_activity_ratio: 0.25,
    intents: { asks_solution: 4, asks_how_to: 1, asks_explanation: 1, asks_debug: 0 },
    ownership: {
      final_code_ai_similarity: 0.62,
      code_origin: {
        human_lines: 40,
        agent_applied_lines: 30,
        agent_applied_then_edited_lines: 5,
        ai_pasted_lines: 25,
        unknown_lines: 0,
      },
      agent_changes: { proposed: 7, accepted: 6, modified: 1, rejected: 0, reverted: 0 },
    },
    verification: { ai_changes_followed_by_own_run_ratio: 0.17 },
    limits: { policy_denials: 1, solution_requests: 4 },
  },
  patterns: [
    { code: 'TRIAL_AND_ERROR', strength: 0.4, turn_ids: ['turn-2'] },
    { code: 'FULL_DELEGATION', strength: 0.82, turn_ids: ['turn-1', 'turn-3'] },
  ],
  feedback: [
    { code: 'ASKED_FOR_FULL_SOLUTION', kind: 'IMPROVE', params: { count: 4, total: 6 } },
    { code: 'GAVE_CONTEXT', kind: 'STRENGTH', params: {} },
    { code: 'SOME_FUTURE_CODE', kind: 'IMPROVE', params: {} },
  ],
};

const PROVENANCE = {
  attempt_id: 'a1',
  estimated: true,
  typed_chars: 500,
  pasted_chars: 300,
  ai_similar_chars: 100,
  unexplained_chars: 100,
  total_chars: 1000,
};

type Answer = object | { status: number; statusText: string };

describe('EvidenceOriginOverviewComponent', () => {
  let fixture: ComponentFixture<EvidenceOriginOverviewComponent>;
  let http: HttpTestingController;
  const base = '/api/practical-challenge/assessment/attempts/a1/evidence';
  const usageUrl = `${base}/ai-usage`;
  const profileUrl = `${base}/ai-usage/profile`;
  const provenanceUrl = `${base}/provenance`;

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
    fixture = TestBed.createComponent(EvidenceOriginOverviewComponent);
    http = TestBed.inject(HttpTestingController);
    fixture.componentRef.setInput('attemptId', 'a1');
  });
  afterEach(() => {
    try {
      http.verify({ ignoreCancelled: true });
    } finally {
      fixture.destroy();
      TestBed.resetTestingModule();
    }
  });

  const flush = (url: string, body: Answer): void => {
    const failure = 'status' in body && 'statusText' in body;
    http.match(url).forEach(req => (failure ? req.flush({}, body) : req.flush(body)));
  };

  /** Answers the three reads; the profile only once the usage shows activity. */
  const answer = async (
    reads: { usage?: Answer; profile?: Answer; provenance?: Answer } = {},
  ): Promise<HTMLElement> => {
    fixture.detectChanges();
    TestBed.tick();
    flush(usageUrl, reads.usage ?? USAGE);
    flush(provenanceUrl, reads.provenance ?? PROVENANCE);
    await settle();
    flush(profileUrl, reads.profile ?? PROFILE);
    await settle();
    return fixture.nativeElement as HTMLElement;
  };

  const panel = (root: HTMLElement, id: 'ai-panel' | 'origin-panel'): HTMLElement =>
    root.querySelector(`[data-testid="${id}"]`)!;

  it('lays the AI use and the origin of the code as two panels', async () => {
    const root = await answer();

    expect(panel(root, 'ai-panel')).not.toBeNull();
    expect(panel(root, 'origin-panel')).not.toBeNull();
    expect(root.querySelector('table')).toBeNull();
  });

  it('opens the AI panel with the policy, the mode and what the AI spent', async () => {
    const ai = panel(await answer(), 'ai-panel');

    expect(ai.querySelector('[data-testid="ai-policy"]')?.textContent).toContain('Asistido');
    expect(ai.querySelector('[data-testid="attempt-mode"]')?.textContent).toContain('Práctica');
    expect(ai.querySelector('[data-testid="ai-messages"]')?.textContent).toContain('Consulta 14');
    expect(ai.querySelector('[data-testid="ai-steps"]')?.textContent).toContain('14');
    const tokens = ai.querySelector('[data-testid="ai-tokens"]')?.textContent ?? '';
    expect(tokens).toMatch(/13[.,]?500/);
    expect(tokens).toMatch(/Entrada 11[.,]?200/);
    expect(ai.textContent).toContain('rechazó 1 pedidos');
    expect(ai.querySelector('generic-data-list')).toBeNull();
  });

  it('shows the turns used against the allowed ones, and the steps of the budget once', async () => {
    const root = await answer({
      usage: { ...USAGE, ai_budget: { turns_used: 3, turns_max: 5, steps_used: 120 } },
    });

    expect(root.querySelector('[data-testid="ai-budget-turns"]')?.textContent).toMatch(/3\s*\/ 5/);
    expect(root.querySelector('[data-testid="ai-steps"]')?.textContent).toContain('120');
    expect(root.querySelectorAll('[data-testid="ai-steps"]').length).toBe(1);
  });

  it('puts the requests and the feedback with the AI use, and no patterns of use', async () => {
    const ai = panel(await answer(), 'ai-panel');

    expect(ai.querySelector('[data-pattern]')).toBeNull();
    expect(ai.textContent).not.toContain('Delegación total');
    expect(
      ai.querySelector('[data-testid="ai-intents"] [data-part="asksSolution"]'),
    ).not.toBeNull();
    expect(ai.querySelector('[data-testid="ai-improvements"]')?.textContent).toContain(
      '4 de 6 pedidos buscaban la solución completa.',
    );
    expect(ai.querySelector('[data-testid="ai-improvements"]')?.textContent).toContain(
      'SOME_FUTURE_CODE',
    );
    expect(ai.querySelector('[data-testid="ai-metrics"]')).toBeNull();
  });

  it('puts the key metrics and the agent changes with the origin of the code', async () => {
    const origin = panel(await answer(), 'origin-panel');

    const state = (key: string): string | null =>
      origin.querySelector(`[data-metric="${key}"]`)?.getAttribute('data-state') ?? null;
    expect(state('ownCode')).toBe('warning');
    expect(state('verified')).toBe('critical');
    expect(origin.querySelector('[data-testid="ai-metrics"]')?.textContent).toContain('4 de 6');
    const changes = Array.from(
      origin.querySelectorAll('[data-testid="ai-changes"] [data-part]'),
      el => el.getAttribute('data-part'),
    );
    expect(changes).toEqual(['accepted', 'modified']);
  });

  it('draws how the text appeared and how the final lines appeared as bars with legends', async () => {
    const origin = panel(await answer(), 'origin-panel');

    const text = origin.querySelector('[data-testid="provenance-text"]')?.textContent ?? '';
    expect(text).toContain('Tipeado');
    expect(text).toContain('500 caracteres (50 %)');
    expect(text).toContain('Pegado desde afuera');
    expect(text).not.toContain('Aplicado por el agente');
    const lines = origin.querySelector('[data-testid="provenance-lines"]')?.textContent ?? '';
    expect(lines).toContain('140 líneas (90 %)');
    expect(lines).toContain('12 líneas (8 %)');
    expect(fixture.componentInstance.originHint()).toContain('Estimación');
    expect(fixture.componentInstance.originHint()).toContain('Texto que apareció como escritura');
  });

  it('does not ask for the profile nor draw the spend without AI activity', async () => {
    const root = await answer({
      usage: {
        ...USAGE,
        messages_by_profile: null,
        steps: 0,
        prompt_tokens: 0,
        completion_tokens: 0,
        code_origin_breakdown: null,
        turns: [],
        policy_denials: 0,
      },
    });

    expect(root.textContent).toContain('Sin actividad de IA');
    expect(root.querySelector('[data-testid="ai-tokens"]')).toBeNull();
    expect(root.querySelector('app-evidence-ai-profile')).toBeNull();
    http.expectNone(profileUrl);
  });

  it('hides the profile parts on a 404 and offers a retry on another failure', async () => {
    let root = await answer({ profile: { status: 404, statusText: 'Not Found' } });
    expect(root.querySelector('app-evidence-ai-profile')).toBeNull();
    expect(root.querySelector('[data-testid="ai-profile-error"]')).toBeNull();

    fixture.componentInstance.profile.reload();
    await settle();
    flush(profileUrl, { status: 500, statusText: 'Server Error' });
    await settle();
    root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('[data-testid="ai-profile-error"]')).not.toBeNull();
  });

  it('offers a retry when the AI usage read fails', async () => {
    const root = await answer({ usage: { status: 500, statusText: 'Server Error' } });

    expect(panel(root, 'ai-panel').textContent).toContain('Reintentar');
  });
});

describe('EvidenceProvenanceComponent', () => {
  let fixture: ComponentFixture<EvidenceProvenanceComponent>;

  const show = (provenance: object, lines: object | null = null): HTMLElement => {
    fixture.componentRef.setInput('provenance', provenance);
    fixture.componentRef.setInput('lines', lines);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };
  const chars = (typed: number, pasted: number, agent = 0, estimated = true): object => ({
    attemptId: 'a1',
    estimated,
    typedChars: typed,
    pastedChars: pasted,
    aiSimilarChars: 0,
    unexplainedChars: 0,
    agentAppliedChars: agent,
    totalChars: typed + pasted + agent,
  });

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(EvidenceProvenanceComponent);
  });
  afterEach(() => {
    fixture.destroy();
    TestBed.resetTestingModule();
  });

  it('shows the code an agent applied without raising the outside-the-editor notice', () => {
    const root = show(chars(36, 0, 64));

    expect(root.textContent).toContain('64 %');
    expect(fixture.componentInstance.outside()).toBe(0);
    expect(fixture.componentInstance.level()).toBeNull();
  });

  it('says there is nothing to attribute when no code was edited', () => {
    expect(show(chars(0, 0)).textContent).toContain('No hay cambios para atribuir');
  });

  it('warns when the backend did not mark the figure as an estimate', () => {
    expect(show(chars(10, 0, 0, false)).textContent).toContain('no marcó esta cifra');
  });

  it('stays quiet while most of the code appeared typed, warns from half and flags from 75 %', () => {
    show(chars(900, 100));
    expect(fixture.componentInstance.level()).toBeNull();
    show(chars(500, 500));
    expect(fixture.componentInstance.level()).toBe('warning');
    const root = show(chars(34, 56836));
    expect(fixture.componentInstance.level()).toBe('danger');
    expect(root.querySelector('[data-testid="provenance-level"]')?.textContent).toContain('100 %');
  });
});
