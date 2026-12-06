import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  SETUP_STEP_IDS,
  describeSetupFailure,
  type RequirementCheck,
  type RequirementsReport,
  type SetupStepStatus,
  type SetupView,
} from '@tpi/core';
import type { IdeStatus, SessionView } from '../shared/ipc';
import type { ActionId, Block, CardModel } from './card-model';
import { buildCard, type CardInput } from './cards';
import type { StepId } from './flow';
import { declinedNotice } from './session-status';

const passedReport: RequirementsReport = {
  checks: [
    { id: 'docker-running', status: 'pass' },
    { id: 'disk', status: 'pass' },
    { id: 'wsl2', status: 'not-applicable' },
  ],
  passed: true,
  system: { os: 'linux' },
};

const reportOf = (checks: RequirementCheck[]): RequirementsReport => ({
  checks,
  passed: checks.every((c) => c.status === 'pass' || c.status === 'not-applicable'),
  system: { os: 'linux' },
});

const active: SessionView = {
  kind: 'active',
  sessionId: 's-1',
  expiresAt: '2099-01-01T00:00:00Z',
  renewal: 'ok',
};

const steps = (
  overrides: Partial<Record<(typeof SETUP_STEP_IDS)[number], SetupStepStatus>> = {},
): SetupView['steps'] => SETUP_STEP_IDS.map((id) => ({ id, status: overrides[id] ?? 'pending' }));

const setupView = (overrides: Partial<SetupView> = {}): SetupView => ({
  state: 'idle',
  steps: steps(),
  canCancel: false,
  canRetry: false,
  ...overrides,
});

const base = (step: StepId, overrides: Partial<CardInput> = {}): CardInput => ({
  step,
  checks: { phase: 'running' },
  session: { kind: 'unpaired' },
  setup: undefined,
  ide: { state: 'idle' },
  preview: { previews: [] },
  webMode: false,
  consent: { state: 'loading' },
  codeError: undefined,
  pairSubmitting: false,
  notice: undefined,
  submit: { kind: 'idle' },
  composition: { kind: 'idle' },
  ...overrides,
});

const running: IdeStatus = { state: 'running', url: 'http://127.0.0.1:8443/', port: 8443 };

/** Every action of every panel, in the order the student meets them. */
function actionsOf(card: CardModel): { id: ActionId; kind: 'primary' | 'secondary' | 'link' }[] {
  return card.panels.flatMap((panel) => [
    ...(panel.actions.primary === undefined
      ? []
      : [{ id: panel.actions.primary.id, kind: 'primary' as const }]),
    ...(panel.actions.secondary ?? []).map((a) => ({ id: a.id, kind: 'secondary' as const })),
    ...(panel.actions.links ?? []).map((a) => ({ id: a.id, kind: 'link' as const })),
  ]);
}

const blocksOf = (card: CardModel): Block[] => card.panels.flatMap((panel) => [...panel.blocks]);
const kinds = (card: CardModel): string[] => blocksOf(card).map((block) => block.kind);
const allText = (card: CardModel): string => JSON.stringify(card);

afterEach(() => {
  vi.unstubAllGlobals();
  vi.resetModules();
});

describe('step 1: Tu equipo', () => {
  it('shows what is being checked while it runs, with no buttons', () => {
    const card = buildCard(base(1));
    expect(card.step).toBe(1);
    expect(card.variant).toBe('running');
    expect(actionsOf(card)).toEqual([]);
  });

  it('all OK: one line with the count, the full list collapsed, one primary action', () => {
    const card = buildCard(
      base(1, {
        checks: {
          phase: 'report',
          report: passedReport,
          autoAdvancing: false,
          dockerAttempt: 0,
          dockerGaveUp: false,
        },
      }),
    );
    expect(card.title).toBe('Tu equipo está listo');
    const [banner, disclosure] = blocksOf(card);
    expect(banner).toMatchObject({
      kind: 'banner',
      tone: 'ok',
      title: '2 verificaciones correctas',
    });
    expect(disclosure).toMatchObject({
      kind: 'disclosure',
      summary: 'Ver las 2 verificaciones',
      aside: '1 no aplica en este modo',
    });
    expect((disclosure as Extract<Block, { kind: 'disclosure' }>).open).toBeUndefined();
    expect(actionsOf(card)).toEqual([
      { id: 'checks-continue', kind: 'primary' },
      { id: 'checks-recheck', kind: 'link' },
    ]);
  });

  it('while the automatic advance counts down, the student can go back (and read why)', () => {
    const card = buildCard(
      base(1, {
        checks: {
          phase: 'report',
          report: passedReport,
          autoAdvancing: true,
          dockerAttempt: 0,
          dockerGaveUp: false,
        },
      }),
    );
    expect(card.variant).toBe('ok-advancing');
    expect(actionsOf(card)).toEqual([
      { id: 'checks-continue', kind: 'primary' },
      { id: 'checks-cancel-auto', kind: 'link' },
    ]);
    expect(allText(card)).toContain('Pasamos solos al siguiente paso');
  });

  it('failures: ONLY the failing items, each with numbered steps, the rest collapsed', () => {
    const card = buildCard(
      base(1, {
        checks: {
          phase: 'report',
          report: reportOf([
            { id: 'docker-running', status: 'pass' },
            {
              id: 'disk',
              status: 'fail',
              remediation: 'At least 15.0 GB are required. Free some space and retry.',
            },
            { id: 'ram', status: 'skipped' },
          ]),
          autoAdvancing: false,
          dockerAttempt: 0,
          dockerGaveUp: false,
        },
      }),
    );
    expect(card.title).toBe('Hay 1 cosa para arreglar');
    const fixes = blocksOf(card).find((b) => b.kind === 'fixes') as Extract<
      Block,
      { kind: 'fixes' }
    >;
    expect(fixes.items).toHaveLength(1);
    expect(fixes.items[0]).toMatchObject({
      title: 'Poco espacio libre en disco',
      steps: ['Free some space and retry.'],
    });
    expect(kinds(card)).toEqual(['fixes', 'disclosure']);
    expect(actionsOf(card)).toEqual([
      { id: 'checks-recheck', kind: 'primary' },
      { id: 'copy-diagnostics', kind: 'link' },
    ]);
  });

  it('pluralises the number of things to fix', () => {
    const card = buildCard(
      base(1, {
        checks: {
          phase: 'report',
          report: reportOf([
            { id: 'disk', status: 'fail', remediation: 'A. B.' },
            { id: 'ram', status: 'fail', remediation: 'C. D.' },
          ]),
          autoAdvancing: false,
          dockerAttempt: 0,
          dockerGaveUp: false,
        },
      }),
    );
    expect(card.title).toBe('Hay 2 cosas para arreglar');
  });

  it('never offers to continue, nor to advance by itself, when something failed', () => {
    const card = buildCard(
      base(1, {
        checks: {
          phase: 'report',
          report: reportOf([{ id: 'disk', status: 'fail', remediation: 'A. B.' }]),
          autoAdvancing: true,
          dockerAttempt: 0,
          dockerGaveUp: false,
        },
      }),
    );
    expect(actionsOf(card).map((a) => a.id)).not.toContain('checks-continue');
    expect(card.variant).toBe('fail');
  });

  it('Docker still starting: its own state, not "0 requirements not met"', () => {
    const starting = reportOf([
      { id: 'docker-running', status: 'pass' },
      { id: 'docker-version', status: 'skipped', detail: 'Docker is still starting.' },
    ]);
    const card = buildCard(
      base(1, {
        checks: {
          phase: 'report',
          report: starting,
          autoAdvancing: false,
          dockerAttempt: 2,
          dockerGaveUp: false,
        },
      }),
    );
    expect(card.title).toBe('Docker todavía está iniciando');
    expect(card.variant).toBe('starting');
    expect(allText(card)).toContain('Revisión 3');
    expect(allText(card)).not.toMatch(/not met|0 requirement|0 cosas/);
    expect(actionsOf(card)[0]).toEqual({ id: 'checks-recheck', kind: 'primary' });
  });

  it('Docker starting for too long: asks to open Docker and re-check by hand', () => {
    const card = buildCard(
      base(1, {
        checks: {
          phase: 'report',
          report: reportOf([{ id: 'docker-version', status: 'skipped' }]),
          autoAdvancing: false,
          dockerAttempt: 30,
          dockerGaveUp: true,
        },
      }),
    );
    expect(card.variant).toBe('starting-gave-up');
    expect(allText(card)).toContain('Docker sigue sin responder');
  });

  it('the checks could not run: says so and offers to try again', () => {
    const card = buildCard(base(1, { checks: { phase: 'error' } }));
    expect(card.variant).toBe('error');
    expect(actionsOf(card)[0]).toEqual({ id: 'checks-recheck', kind: 'primary' });
  });
});

describe('step 2: Vincular', () => {
  it('lets students paste or type the pairing code', () => {
    const field = blocksOf(buildCard(base(2)))[0];
    expect(field?.kind).toBe('code-field');
    if (field?.kind !== 'code-field') throw new Error('Expected a pairing code field');
    expect(field.hint).toContain('pegarlo o escribirlo');
    expect(field.hint).toContain('8 letras y números');
    expect(field.hint).toContain('5 minutos');
  });

  it('waiting: the field and ONE primary button, the web page as a link', () => {
    const card = buildCard(base(2));
    expect(card.title).toBe('Vinculá la app con tu intento');
    expect(kinds(card)).toEqual(['code-field']);
    expect(actionsOf(card)).toEqual([
      { id: 'pair-submit', kind: 'primary' },
      { id: 'open-web', kind: 'link' },
      { id: 'tutorial-open', kind: 'link' },
    ]);
    // Never the six buttons of the old screen.
    expect(actionsOf(card).filter((a) => a.kind !== 'link')).toHaveLength(1);
  });

  it('offers the "Preparar mi equipo" link only while the student is unpaired', () => {
    const tutorialLink = (card: CardModel) =>
      card.panels[0]?.actions.links?.find((a) => a.id === 'tutorial-open');
    expect(tutorialLink(buildCard(base(2)))?.label).toBe('Preparar mi equipo para practicar');
    // A saved session, a pairing in progress, a lost or blocked one: no way to the tutorial.
    const others: SessionView[] = [
      active,
      { kind: 'pairing', phase: 'consent' },
      { kind: 'lost', reason: 'attempt-not-active', message: 'm' },
      { kind: 'blocked', appVersion: '1.0.0' },
    ];
    for (const session of others) {
      expect(tutorialLink(buildCard(base(2, { session })))).toBeUndefined();
    }
  });

  it('a mistyped code: a banner and the same field marked invalid', () => {
    const card = buildCard(base(2, { codeError: 'format' }));
    expect(card.variant).toBe('invalid-format');
    const [banner, field] = blocksOf(card);
    expect(banner).toMatchObject({ kind: 'banner', tone: 'warn', live: 'alert' });
    expect(field).toMatchObject({ kind: 'code-field', invalid: true, label: 'Código nuevo' });
  });

  it('an expired or used code: the banner names it and keeps the core sentence', () => {
    const card = buildCard(
      base(2, {
        session: {
          kind: 'unpaired',
          failure: {
            type: 'pairing-code-invalid',
            message: 'This pairing code is not valid anymore.',
            action: 'request-new-code',
            retryable: false,
          },
        },
      }),
    );
    const [banner, field] = blocksOf(card);
    expect(banner).toMatchObject({
      tone: 'warn',
      title: 'Ese código ya no sirve',
      text: 'This pairing code is not valid anymore.',
    });
    expect(field).toMatchObject({ kind: 'code-field', invalid: true });
    expect(actionsOf(card)[0]).toEqual({ id: 'pair-submit', kind: 'primary' });
  });

  it('a closed attempt: no field that could not help, the web page is the way on', () => {
    const card = buildCard(
      base(2, {
        session: {
          kind: 'unpaired',
          failure: {
            type: 'attempt-not-active',
            message: 'This attempt is not in progress anymore.',
            action: 'open-web',
            retryable: false,
          },
        },
      }),
    );
    expect(kinds(card)).toEqual(['banner']);
    expect(actionsOf(card)).toEqual([{ id: 'open-web', kind: 'primary' }]);
  });

  it('an app update is required: one banner and the way to the page', () => {
    const card = buildCard(base(2, { session: { kind: 'blocked', appVersion: '0.0.1' } }));
    expect(card.variant).toBe('blocked');
    expect(card.lead).toContain('0.0.1');
    expect(actionsOf(card)).toEqual([{ id: 'open-web', kind: 'primary' }]);
  });

  it('after declining the consent, the notice is a banner above the same field', () => {
    const card = buildCard(base(2, { notice: declinedNotice() }));
    expect(card.variant).toBe('notice');
    expect(blocksOf(card)[0]).toMatchObject({
      kind: 'banner',
      title: 'Rechazaste el consentimiento',
    });
    expect(kinds(card)).toEqual(['banner', 'code-field']);
  });

  it('blocks the button while a code is being checked', () => {
    const card = buildCard(base(2, { pairSubmitting: true }));
    expect(card.panels[0]?.actions.primary).toMatchObject({ id: 'pair-submit', disabled: true });
  });
});

describe('step 3: Consentimiento', () => {
  const pairing = (phase: 'consent' | 'exchanging' | 'retry'): SessionView => ({
    kind: 'pairing',
    phase,
    ...(phase === 'retry'
      ? {
          failure: {
            type: 'network',
            message: 'Cannot reach the server.',
            action: 'retry' as const,
            retryable: true,
          },
        }
      : {}),
  });

  it('shows a three-point summary, labelled as such, and the full text in a disclosure', () => {
    const card = buildCard(
      base(3, {
        session: pairing('consent'),
        consent: { state: 'ready', version: '2', text: '# Consent\n\nFull text.' },
      }),
    );
    expect(card.title).toBe('Antes de empezar, tu consentimiento');
    const [points, disclosure] = blocksOf(card) as [
      Extract<Block, { kind: 'points' }>,
      Extract<Block, { kind: 'disclosure' }>,
    ];
    expect(points.items.map((p) => p.title)).toEqual([
      'Qué se registra',
      'Qué no se registra',
      'Quién lo ve y por cuánto tiempo',
    ]);
    expect(points.note).toContain('Resumen');
    expect(points.note).toContain('2');
    expect(disclosure).toMatchObject({
      summary: 'Leer el texto completo',
      aside: 'Versión 2',
    });
    expect(disclosure.body).toEqual([{ kind: 'legal', text: '# Consent\n\nFull text.' }]);
  });

  it('shows the summary of the backend text (version 2) and the full text exactly as served', () => {
    const served = readFileSync(
      fileURLToPath(new URL('../main/consent/consent-2.es.md', import.meta.url)),
      'utf8',
    );
    const card = buildCard(
      base(3, {
        session: pairing('consent'),
        consent: { state: 'ready', version: '2', text: served },
      }),
    );
    const [points, disclosure] = blocksOf(card) as [
      Extract<Block, { kind: 'points' }>,
      Extract<Block, { kind: 'disclosure' }>,
    ];
    expect(points.note).toBe('Resumen. Lo que aceptás es el texto completo (versión 2).');
    // Never altered: the disclosure body is the served text itself, headings included.
    expect(disclosure.body).toEqual([{ kind: 'legal', text: served }]);
    expect(served).toContain('## 6. Qué pasa si no aceptás');
    // Accepting does not depend on the summary or on opening the disclosure.
    expect(card.panels[0]?.actions.primary).toMatchObject({ id: 'consent-accept' });
    expect(card.panels[0]?.actions.primary?.disabled).not.toBe(true);
  });

  it('names the masked pairing code in the lead of the consent step', () => {
    const card = buildCard(
      base(3, {
        session: { kind: 'pairing', phase: 'consent', codeHint: '7K••••XP' },
        consent: { state: 'ready', version: '2', text: 'x' },
      }),
    );
    expect(card.lead).toBe('Código 7K••••XP. No se envía nada hasta que aceptes.');
    const retry = buildCard(
      base(3, { session: { kind: 'pairing', phase: 'retry', codeHint: '7K••••XP' } }),
    );
    expect(retry.lead).toContain('Código 7K••••XP.');
    expect(
      buildCard(
        base(3, {
          session: pairing('consent'),
          consent: { state: 'ready', version: '2', text: 'x' },
        }),
      ).lead,
    ).toBe('No se envía nada hasta que aceptes.');
  });

  it('accepting is an explicit click: a primary button, never started by the card itself', () => {
    const ready = buildCard(
      base(3, {
        session: pairing('consent'),
        consent: { state: 'ready', version: '2', text: 'x' },
      }),
    );
    expect(actionsOf(ready)).toEqual([
      { id: 'consent-accept', kind: 'primary' },
      { id: 'consent-decline', kind: 'link' },
    ]);
    expect(ready.panels[0]?.actions.primary).toMatchObject({ label: 'Aceptar y conectar' });
    expect(ready.panels[0]?.actions.primary?.disabled).not.toBe(true);
    expect(ready.panels[0]?.actions.links?.[0]?.label).toBe('Rechazar');
  });

  it('cannot be accepted before the text is there', () => {
    for (const state of ['loading', 'failed'] as const) {
      const card = buildCard(
        base(3, { session: pairing('consent'), consent: { state, version: '2' } }),
      );
      expect(card.panels[0]?.actions.primary).toMatchObject({
        id: 'consent-accept',
        disabled: true,
      });
    }
  });

  it('never shows a summary for a version it was not written for; the full text opens instead', () => {
    const card = buildCard(
      base(3, {
        session: pairing('consent'),
        consent: { state: 'ready', version: '2027-1', text: 'New text.' },
      }),
    );
    expect(kinds(card)).toEqual(['text', 'disclosure']);
    const disclosure = blocksOf(card)[1] as Extract<Block, { kind: 'disclosure' }>;
    expect(disclosure.open).toBe(true);
  });

  it('while connecting: one message and no buttons', () => {
    const card = buildCard(base(3, { session: pairing('exchanging') }));
    expect(card.variant).toBe('exchanging');
    expect(actionsOf(card)).toEqual([]);
  });

  it('when the connection did not complete: the core sentence, Try again and a way out', () => {
    const card = buildCard(base(3, { session: pairing('retry') }));
    expect(blocksOf(card)[0]).toMatchObject({ text: 'Cannot reach the server.' });
    expect(actionsOf(card)).toEqual([
      { id: 'consent-retry', kind: 'primary' },
      { id: 'consent-decline', kind: 'link' },
    ]);
  });
});

describe('step 4: Preparar', () => {
  it('shows a bar with the current step, the bytes when known, and the six-step checklist', () => {
    const card = buildCard(
      base(4, {
        session: active,
        setup: setupView({
          state: 'running',
          steps: steps({ validate: 'done', images: 'active' }),
          detail: {
            kind: 'images',
            done: 1,
            total: 4,
            current: 'toolchain',
            bytesDone: 640 * 1024 * 1024,
            bytesTotal: 1100 * 1024 * 1024,
          },
          canCancel: true,
        }),
      }),
    );
    expect(card.title).toBe('Preparando tu entorno');
    const progress = blocksOf(card).find((b) => b.kind === 'progress') as Extract<
      Block,
      { kind: 'progress' }
    >;
    expect(progress.label).toBe('Descargando las herramientas del entorno');
    expect(progress.valueText).toBe('imagen 2 de 4 · 640 MB de 1,1 GB');
    expect(progress.percent).toBeGreaterThan(0);
    const checklist = blocksOf(card).find((b) => b.kind === 'checklist') as Extract<
      Block,
      { kind: 'checklist' }
    >;
    expect(checklist.items).toHaveLength(6);
    expect(checklist.items.map((i) => i.state)).toEqual([
      'done',
      'now',
      'todo',
      'todo',
      'todo',
      'todo',
    ]);
    expect(allText(card)).toContain('La primera vez descarga varios GB: podés cancelar.');
    expect(actionsOf(card)).toEqual([{ id: 'setup-cancel', kind: 'link' }]);
    expect(card.panels[0]?.actions.links?.[0]?.label).toBe('Cancelar la preparación');
  });

  it('after activation, shows that the academic clock already started with the deadline', () => {
    const card = buildCard(
      base(4, {
        session: active,
        setup: setupView({
          state: 'running',
          steps: steps({
            validate: 'done',
            images: 'done',
            workspace: 'done',
            repository: 'active',
          }),
          activation: { state: 'ACTIVE', deadline: '2026-11-02T13:31:00Z' },
          canCancel: true,
        }),
      }),
    );
    expect(allText(card)).toContain('El reloj académico ya comenzó');
  });

  it('shows the technical abort reason instead of the generic lost-session card', () => {
    const card = buildCard(
      base(4, {
        session: { kind: 'lost', reason: 'revoked', message: 'La sesión se cerró.' },
        setup: setupView({
          state: 'failed',
          steps: steps({
            validate: 'done',
            images: 'done',
            workspace: 'done',
            repository: 'failed',
          }),
          failure: {
            step: 'repository',
            class: 'ATTEMPT_CLOSED',
            message: 'El intento ya no está activo.',
            code: 'repository/preparation-timeout',
            retryable: false,
          },
          activation: {
            state: 'ABORTED',
            technicalAbortReason: 'PREPARATION_TIMEOUT',
            cleanupState: 'PENDING',
          },
          canRetry: false,
        }),
      }),
    );
    expect(card.title).toBe('No pudimos preparar el entorno');
    expect(blocksOf(card)[0]).toMatchObject({
      kind: 'banner',
      tone: 'bad',
      title: 'La preparación se detuvo por un problema técnico',
    });
    expect(allText(card)).toContain('No se inició el reloj académico');
    expect(allText(card)).toContain('no puede confirmarla');
  });

  it('a failure: a plain banner with the code, Try again as the primary, and the diagnostics', () => {
    const card = buildCard(
      base(4, {
        session: active,
        setup: setupView({
          state: 'failed',
          steps: steps({ validate: 'done', images: 'failed' }),
          failure: {
            step: 'images',
            class: 'CHECK_CONNECTION',
            message: 'Check your internet connection and try again.',
            code: 'images/network',
            retryable: true,
          },
          canRetry: true,
        }),
      }),
    );
    expect(card.title).toBe('No pudimos preparar el entorno');
    expect(blocksOf(card)[0]).toMatchObject({
      kind: 'banner',
      tone: 'bad',
      title: 'Se cortó la conexión',
      text: 'Check your internet connection and try again.',
      code: 'Código: images/network',
    });
    expect(actionsOf(card)).toEqual([
      { id: 'setup-start', kind: 'primary' },
      { id: 'copy-diagnostics', kind: 'link' },
    ]);
    expect(card.panels[0]?.actions.primary?.label).toBe('Reintentar');
  });

  it('a failed repository (the backend never created it) is announced as an alert', () => {
    const card = buildCard(
      base(4, {
        session: active,
        setup: setupView({
          state: 'failed',
          steps: steps({ validate: 'done', repository: 'failed' }),
          failure: {
            step: 'repository',
            class: 'WORKSPACE_FAILED',
            message: describeSetupFailure('WORKSPACE_FAILED'),
            code: 'repository/workspace-failed',
            retryable: false,
          },
          canRetry: true,
        }),
      }),
    );
    expect(blocksOf(card)[0]).toMatchObject({
      kind: 'banner',
      tone: 'bad',
      title: 'No pudimos preparar tu repositorio',
      live: 'alert',
    });
  });

  it('a failure nobody can retry: the diagnostics become the primary action', () => {
    const card = buildCard(
      base(4, {
        session: active,
        setup: setupView({
          state: 'failed',
          steps: steps({ workspace: 'failed' }),
          failure: {
            step: 'workspace',
            class: 'WORKSPACE_CONFLICT',
            message: 'Contact support.',
            code: 'repository/workspace-conflict',
            retryable: false,
          },
          canRetry: true,
        }),
      }),
    );
    expect(actionsOf(card)).toEqual([{ id: 'copy-diagnostics', kind: 'primary' }]);
  });

  it('the session ended mid-setup: ONE message and ONE button, not the doubled text', () => {
    const message = 'Your session was closed. It may have been replaced from another device.';
    const card = buildCard(
      base(4, {
        session: { kind: 'lost', reason: 'revoked', message },
        setup: setupView({ state: 'cancelled', cancelCause: 'session-ended', steps: steps() }),
      }),
    );
    expect(card.variant).toBe('ended');
    expect(card.title).toBe('Tu sesión terminó');
    // The core's explanation appears exactly once, and the title is not repeated inside it.
    expect(allText(card).split(message).length - 1).toBe(1);
    expect(allText(card).split('Tu sesión terminó').length - 1).toBe(1);
    const buttons = actionsOf(card).filter((a) => a.kind !== 'link');
    expect(buttons).toEqual([{ id: 'open-web', kind: 'primary' }]);
    expect(actionsOf(card).filter((a) => a.id === 'open-web')).toHaveLength(1);
    expect(actionsOf(card).find((a) => a.kind === 'link')?.id).toBe('logout');
  });

  it('a replaced session says so in the title', () => {
    const card = buildCard(
      base(4, {
        session: { kind: 'lost', reason: 'superseded', message: 'm' },
        setup: setupView({ state: 'cancelled', cancelCause: 'session-ended' }),
      }),
    );
    expect(card.title).toBe('Esta sesión fue reemplazada');
  });

  it('not started yet with a session: offers to prepare it', () => {
    const card = buildCard(base(4, { session: active, setup: setupView() }));
    expect(card.variant).toBe('idle');
    expect(actionsOf(card)).toEqual([{ id: 'setup-start', kind: 'primary' }]);
    expect(card.panels[0]?.actions.primary?.label).toBe('Preparar el entorno');
    expect(allText(card)).toContain('La primera vez descarga varios GB: podés cancelar.');
  });

  it('cancelled by the student: says so and offers to start again', () => {
    const card = buildCard(
      base(4, {
        session: active,
        setup: setupView({ state: 'cancelled', cancelCause: 'user', canRetry: true }),
      }),
    );
    expect(card.variant).toBe('cancelled');
    expect(actionsOf(card)).toEqual([{ id: 'setup-start', kind: 'primary' }]);
  });
});

describe('step 5: Resolver', () => {
  const ready = (overrides: Partial<CardInput> = {}): CardInput =>
    base(5, { session: active, setup: setupView({ state: 'ready' }), ide: running, ...overrides });

  it('uses a neutral title (the challenge title is not available to the app)', () => {
    const card = buildCard(ready());
    expect(card.title).toBe('Tu entorno está listo');
  });

  it('summarises the session, editor and preview; no deadline tile without a known deadline', () => {
    const tiles = blocksOf(buildCard(ready())).find((b) => b.kind === 'tiles') as Extract<
      Block,
      { kind: 'tiles' }
    >;
    expect(tiles.items).toEqual([
      { label: 'Sesión', value: 'Activa' },
      { label: 'Editor', value: 'En ejecución' },
      { label: 'Vista previa', value: 'No disponible' },
    ]);
  });

  it('shows the authoritative deadline tile only once activation provided it', () => {
    const card = buildCard(
      ready({
        setup: setupView({
          state: 'ready',
          activation: { state: 'ACTIVE', deadline: '2026-11-02T13:31:00Z' },
        }),
      }),
    );
    const tiles = blocksOf(card).find((b) => b.kind === 'tiles') as Extract<
      Block,
      { kind: 'tiles' }
    >;
    const deadline = tiles.items.find((item) => item.label === 'Plazo');
    expect(deadline?.value).toEqual(expect.any(String));
    expect(deadline?.value).not.toBe('');
  });

  it('the editor is the primary action; Stop is secondary and the session close is a link', () => {
    const card = buildCard(ready());
    expect(actionsOf(card)).toEqual([
      { id: 'ide-open', kind: 'primary' },
      { id: 'ide-stop', kind: 'secondary' },
      { id: 'composition-start', kind: 'secondary' },
      { id: 'ide-close', kind: 'link' },
      { id: 'submit-start', kind: 'secondary' },
    ]);
    expect(card.panels[0]?.actions.primary?.label).toBe('Abrir el editor');
    expect(card.panels[0]?.actions.links?.[0]?.label).toBe('Cerrar sesión');
  });

  it('the preview tile aggregates every preview', () => {
    const entry = (alias: string, state: 'ready' | 'starting') => ({
      id: `preview:${alias}`,
      alias,
      kind: 'backend' as const,
      state,
    });
    const tilesOf = (input: ReturnType<typeof ready>) =>
      (
        blocksOf(buildCard(input)).find((b) => b.kind === 'tiles') as Extract<
          Block,
          { kind: 'tiles' }
        >
      ).items.find((item) => item.label === 'Vista previa');
    expect(
      tilesOf(ready({ preview: { previews: [entry('api', 'ready'), entry('java', 'ready')] } })),
    ).toEqual({ label: 'Vista previa', value: '2/2 listas' });
    expect(
      tilesOf(ready({ preview: { previews: [entry('api', 'ready'), entry('java', 'starting')] } })),
    ).toEqual({ label: 'Vista previa', value: 'Iniciando…' });
  });

  it('the card offers Abrir only for closed entries', () => {
    const entry = (alias: string, state: 'ready' | 'closed' | 'error') => ({
      id: `preview:${alias}`,
      alias,
      kind: 'backend' as const,
      state,
      ...(state === 'error' ? { message: 'down' } : {}),
    });
    const opens = (input: ReturnType<typeof ready>) =>
      (buildCard(input).panels[0]?.actions.secondary ?? [])
        .filter((action) => action.id === 'preview-open')
        .map((action) => [action.label, action.value]);
    expect(
      opens(
        ready({
          preview: {
            previews: [
              { id: 'preview', alias: 'frontend', kind: 'frontend', state: 'ready' },
              entry('api', 'ready'),
              entry('java-backend', 'closed'),
              entry('third', 'error'),
              entry('fourth', 'closed'),
            ],
          },
        }),
      ),
    ).toEqual([
      ['Abrir', 'preview:java-backend'],
      ['Abrir', 'preview:fourth'],
    ]);
    expect(opens(ready({ preview: { previews: [entry('api', 'ready')] } }))).toEqual([]);
    expect(opens(ready())).toEqual([]);
  });

  it('never offers legacy manual preview actions when the integrated preview is ready', () => {
    const card = buildCard(
      ready({
        preview: {
          previews: [{ id: 'preview', alias: 'frontend', kind: 'frontend', state: 'ready' }],
        },
      }),
    );
    expect(actionsOf(card).some((action) => action.id.startsWith('preview-'))).toBe(false);
  });

  it('in the browser the editor is a real link', () => {
    const card = buildCard(ready({ webMode: true }));
    expect(card.panels[0]?.actions.primary).toMatchObject({ id: 'ide-open', href: '/ide/open' });
  });

  it('shows a banner in the active steps when the evidence capture needs attention', () => {
    const card = buildCard(ready({ evidenceAttention: true }));
    expect(card.panels[0]?.blocks[0]).toMatchObject({
      kind: 'banner',
      tone: 'bad',
      title: 'El registro de evidencia necesita atención',
      live: 'alert',
    });
    expect(allText(buildCard(ready()))).not.toContain('necesita atención');
    // Not on the steps before the work starts.
    expect(allText(buildCard(base(2, { evidenceAttention: true })))).not.toContain(
      'necesita atención',
    );
  });

  it('Submit lives in its OWN card, apart from the editor', () => {
    const card = buildCard(ready());
    expect(card.panels).toHaveLength(2);
    expect(card.panels[1]?.heading).toBe('Entregar tu trabajo');
    expect(allText(card.panels[1] as never)).toContain(
      'Al entregar, guardamos automáticamente todos tus cambios en un commit y los subimos. Se entrega lo que hay ahora en tu carpeta de trabajo.',
    );
    expect(
      actionsOf({ ...card, panels: [card.panels[0] as never] }).map((a) => a.id),
    ).not.toContain('submit-start');
  });

  it('the confirmation tells the student everything in the working directory is committed automatically and delivered', () => {
    const card = buildCard(ready({ submit: { kind: 'confirming' } }));
    expect(card.variant).toBe('confirm');
    const text = allText(card);
    expect(text).toContain('Vas a entregar tu trabajo actual');
    expect(text).toContain('Después ya no se podrá cambiar tu trabajo.');
    expect(text).toContain('guardamos automáticamente todos tus cambios en un commit');
    expect(text).not.toContain('git add');
    expect(text).not.toContain('git push');
    expect(kinds(card)).not.toContain('command');
    expect(card.panels[0]?.actions.primary?.label).toBe('Sí, entregar mi trabajo');
    expect(card.panels[0]?.actions.secondary?.[0]?.label).toBe('Cancelar y revisar');
  });

  it('once delivered in the container runtime: uses the develop wording and ends the journey', () => {
    const card = buildCard(
      ready({
        submit: {
          kind: 'done',
          alreadyFrozen: false,
          commit: '9f3a1c2',
          submittedAt: new Date(2026, 9, 23, 13, 25).toISOString(),
          dispatchFailed: false,
        },
      }),
    );
    expect(card.variant).toBe('done');
    expect(card.title).toBe('Intento entregado');
    expect(blocksOf(card)[0]).toMatchObject({
      tone: 'ok',
      title: 'Entregamos tu trabajo (commit 9f3a1c2)',
      text: expect.stringContaining('Lo que hagas desde ahora no lo cambia.') as string,
    });
    expect(actionsOf(card)).toEqual([{ id: 'logout', kind: 'primary' }]);
  });

  it('once delivered in the VM runtime: shows the workbench wording and receipt', async () => {
    vi.resetModules();
    vi.stubGlobal('__TPI_RUNTIME__', 'vm');
    const { buildCard: buildVmCard } = await import('./cards');
    const card = buildVmCard(
      ready({
        submit: {
          kind: 'done',
          alreadyFrozen: false,
          commit: '9f3a1c2',
          submittedAt: new Date(2026, 9, 23, 13, 25).toISOString(),
          dispatchFailed: false,
        },
      }),
    );
    expect(card.variant).toBe('done');
    expect(card.title).toBe('¡Entrega confirmada!');
    expect(blocksOf(card)[0]).toMatchObject({
      tone: 'ok',
      title: 'Recibimos tu entrega el 23/10 a las 13:25.',
      text: expect.stringContaining('El editor pasó a modo solo lectura.') as string,
    });
    expect(actionsOf(card)).toEqual([{ id: 'logout', kind: 'primary' }]);
  });

  it('a delivered attempt stays delivered even after the session ends', () => {
    const card = buildCard(
      ready({
        session: { kind: 'lost', reason: 'attempt-not-active', message: 'm' },
        submit: {
          kind: 'done',
          alreadyFrozen: false,
          commit: 'abc1234',
          submittedAt: new Date(2026, 9, 23, 13, 25).toISOString(),
          dispatchFailed: false,
        },
      }),
    );
    expect(card.variant).toBe('done');
  });

  it('a failed submission shows the core sentence in the submit card and offers to try again', () => {
    const card = buildCard(
      ready({
        submit: { kind: 'failed', reason: 'unavailable' },
      }),
    );
    expect(card.panels[1]?.heading).toBe('No se entregó el intento');
    expect(allText(card)).toContain('El servidor no pudo recibir tu entrega por ahora.');
    expect(actionsOf(card)).toContainEqual({ id: 'submit-start', kind: 'secondary' });
  });

  it('a degraded editor is explained in a banner and the restart is offered', () => {
    const card = buildCard(
      ready({
        ide: {
          state: 'degraded',
          component: 'ide',
          phase: 'failed',
          title: 'The IDE keeps stopping',
          detail: 'Automatic restarts were paused.',
        },
      }),
    );
    const banner = blocksOf(card).find((b) => b.kind === 'banner');
    expect(banner).toMatchObject({ tone: 'bad', title: 'The IDE keeps stopping' });
    expect(card.panels[0]?.actions.secondary?.map((a) => a.label)).toEqual([
      'Reiniciar el entorno',
      'Iniciar los servidores',
    ]);
  });

  it('a stopped editor starts again from the servers, not from a dead Resume', () => {
    const card = buildCard(ready({ ide: { state: 'stopped' } }));
    expect(card.panels[0]?.actions.secondary?.map((a) => [a.id, a.label])).toEqual([
      ['composition-start', 'Iniciar los servidores'],
    ]);
  });

  it('the session ended: one message, one button, the way to start again', () => {
    const card = buildCard(
      base(5, {
        session: { kind: 'lost', reason: 'revoked', message: 'Your session was closed.' },
        setup: setupView({ state: 'ready' }),
        ide: running,
      }),
    );
    expect(card.variant).toBe('ended');
    expect(actionsOf(card).filter((a) => a.kind !== 'link')).toEqual([
      { id: 'open-web', kind: 'primary' },
    ]);
    // No submit card for a session that is over.
    expect(card.panels).toHaveLength(1);
  });

  it('does not offer to start servers when the challenge declares none, and says why', () => {
    const card = buildCard(ready({ ide: { ...running, serversAvailable: false } }));
    expect(card.panels[0]?.actions.secondary?.some((a) => a.id === 'composition-start')).toBe(
      false,
    );
    expect(allText(card)).toContain('no tiene servidores para iniciar');
  });

  it('keeps offering the servers when the challenge declares them', () => {
    const card = buildCard(ready({ ide: { ...running, serversAvailable: true } }));
    expect(card.panels[0]?.actions.secondary?.some((a) => a.id === 'composition-start')).toBe(true);
  });

  it('offers to start the servers of the challenge, once, without its own screen', () => {
    const card = buildCard(ready());
    const start = card.panels[0]?.actions.secondary?.find((a) => a.id === 'composition-start');
    expect(start).toMatchObject({
      id: 'composition-start',
      label: 'Iniciar los servidores',
      disabled: false,
    });
    expect(allText(card)).not.toContain('Iniciando los servidores');
  });

  it('shows a start in flight as busy and cannot be pressed again', () => {
    const card = buildCard(ready({ composition: { kind: 'starting' } }));
    expect(
      card.panels[0]?.actions.secondary?.find((a) => a.id === 'composition-start'),
    ).toMatchObject({ label: 'Iniciando los servidores…', disabled: true });
    expect(
      blocksOf(card).find((b) => b.kind === 'banner' && b.title === 'Iniciando los servidores…'),
    ).toMatchObject({ tone: 'info', busy: true, live: 'status' });
  });

  it('says why the servers could not start and offers to try again', () => {
    const card = buildCard(
      ready({ composition: { kind: 'failed', message: 'No se pudo pedir el inicio.' } }),
    );
    expect(
      card.panels[0]?.actions.secondary?.find((a) => a.id === 'composition-start'),
    ).toMatchObject({ label: 'Reintentar', disabled: false });
    const banner = blocksOf(card).find(
      (b) => b.kind === 'banner' && b.title === 'No se pudieron iniciar los servidores',
    );
    expect(banner).toMatchObject({
      tone: 'bad',
      live: 'alert',
      text: 'No se pudo pedir el inicio.',
    });
  });
});

describe('notices on top of any card', () => {
  it('a notice raised after the pairing is shown above the card, not lost', () => {
    const card = buildCard(
      base(4, {
        session: active,
        setup: setupView(),
        notice: { tone: 'info', text: 'A pairing link was ignored.' },
      }),
    );
    expect(blocksOf(card)[0]).toMatchObject({
      kind: 'banner',
      text: 'A pairing link was ignored.',
    });
  });
});

describe('automatic submission at the academic deadline', () => {
  const ready = (overrides: Partial<CardInput> = {}): CardInput =>
    base(5, { session: active, setup: setupView({ state: 'ready' }), ide: running, ...overrides });

  it('shows the lock notice and withdraws Submit, Resume, Stop and Close while sealing', () => {
    const card = buildCard(ready({ deadline: { phase: 'sealing', locked: true } }));
    const banner = blocksOf(card)[0] as Extract<Block, { kind: 'banner' }>;
    expect(banner).toMatchObject({
      kind: 'banner',
      tone: 'info',
      title: 'Se acabó el tiempo. Estamos guardando y enviando tus cambios.',
      live: 'status',
      busy: true,
    });
    const ids = actionsOf(card).map((action) => action.id);
    expect(ids).not.toContain('submit-start');
    expect(ids).not.toContain('ide-resume');
    expect(ids).not.toContain('ide-stop');
    expect(ids).not.toContain('ide-close');
    expect(ids).not.toContain('composition-start');
    // Looking at the work is still possible; only the actions that would cut the upload off are gone.
    expect(ids).toContain('ide-open');
  });

  it('keeps a confirmation from before the deadline from reopening the manual submit', () => {
    const card = buildCard(
      ready({ submit: { kind: 'confirming' }, deadline: { phase: 'sealing', locked: true } }),
    );
    const ids = actionsOf(card).map((action) => action.id);
    expect(ids).not.toContain('submit-confirm');
    expect(ids).not.toContain('submit-start');
  });

  it('does not present the confirmed receipt as a snapshot when the delivery is unknown', () => {
    const card = buildCard(ready({ deadline: { phase: 'verified', locked: true } }));
    expect(card.variant).toBe('done');
    expect(allText(card)).toContain('Entrega confirmada por el servidor');
    expect(allText(card)).toContain('no informó qué se guardó');
    expect(actionsOf(card)).toEqual([{ id: 'logout', kind: 'primary' }]);
  });

  it('reports a fallback delivery as the last progress that reached the server', () => {
    const card = buildCard(
      ready({ deadline: { phase: 'verified', locked: true, delivery: 'fallback' } }),
    );
    expect(allText(card)).toContain('con el último avance que había llegado al servidor');
    expect(allText(card)).toContain('El último guardado no llegó.');
  });

  it('reports when the server has no commit without saying the attempt was delivered', () => {
    const card = buildCard(
      ready({ deadline: { phase: 'verified', locked: true, delivery: 'no-commit' } }),
    );
    expect(allText(card)).toContain('El servidor cerró tu intento sin registrar un commit.');
    expect(allText(card)).not.toContain('Intento entregado');
  });

  it('after a failure does not claim success and still lets the student leave', () => {
    const card = buildCard(ready({ deadline: { phase: 'failed', locked: true } }));
    const banner = blocksOf(card)[0] as Extract<Block, { kind: 'banner' }>;
    expect(banner).toMatchObject({ tone: 'bad', live: 'alert' });
    expect(JSON.stringify(card)).not.toContain('Recibimos tu entrega');
    const ids = actionsOf(card).map((action) => action.id);
    expect(ids).toContain('ide-close');
    expect(ids).not.toContain('submit-start');
  });

  it('shows the lock notice while the deadline catches the student in the setup step', () => {
    const card = buildCard(
      base(4, {
        session: active,
        setup: setupView({ state: 'running', steps: steps({ validate: 'active' }) }),
        deadline: { phase: 'uploading', locked: true },
      }),
    );
    expect(blocksOf(card)[0]).toMatchObject({
      kind: 'banner',
      title: 'Se acabó el tiempo. Estamos guardando y enviando tus cambios.',
    });
  });

  it('allows the editor to resume after a failed upload without restoring submission', () => {
    const degraded = {
      state: 'degraded',
      component: 'ide',
      phase: 'failed',
      title: 'El editor se detiene',
      detail: 'Los reinicios automáticos se pausaron.',
    } as const;
    expect(actionsOf(buildCard(ready({ ide: degraded })))).toContainEqual({
      id: 'ide-resume',
      kind: 'secondary',
    });
    const locked = actionsOf(
      buildCard(ready({ ide: degraded, deadline: { phase: 'failed', locked: true } })),
    );
    expect(locked).toContainEqual({ id: 'ide-resume', kind: 'secondary' });
    expect(locked).not.toContainEqual({ id: 'submit-start', kind: 'secondary' });
  });
});

describe('every step has a single heading and a single primary action', () => {
  it('holds for a sample of states', () => {
    const cards = [
      buildCard(base(1)),
      buildCard(base(2)),
      buildCard(
        base(3, {
          session: { kind: 'pairing', phase: 'consent' },
          consent: { state: 'ready', version: '2', text: 'x' },
        }),
      ),
      buildCard(
        base(4, {
          session: active,
          setup: setupView({ state: 'running', steps: steps({ validate: 'active' }) }),
        }),
      ),
      buildCard(base(5, { session: active, setup: setupView({ state: 'ready' }), ide: running })),
    ];
    for (const card of cards) {
      expect(card.title).not.toBe('');
      for (const panel of card.panels) {
        expect(
          panel.actions.primary === undefined || typeof panel.actions.primary.id === 'string',
        ).toBe(true);
      }
      expect(actionsOf(card).filter((a) => a.kind === 'primary').length).toBeLessThanOrEqual(1);
    }
  });
});
