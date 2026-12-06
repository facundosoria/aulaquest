// Builds what each of the five steps shows from the state the app knows. Pure: no DOM, no IPC.
// Every state of the old screens that matters to the student has a place here, with one primary
// action per card and, at most, a secondary text link.
import type { SetupView } from '@tpi/core';
import {
  allowsDeadlineWorkspaceRecovery,
  type DeadlineSubmissionView,
  type IdeStatus,
  type PreviewStatus,
  type SessionView,
} from '../shared/ipc';
import type { ActionModel, Block, CardModel, Panel, Tone } from './card-model';
import { describeChecks, type ChecksCard } from './checks-view';
import { describeComposition, type CompositionStartState } from './composition-start';
import { consentSummary } from './consent-summary';
import type { StepId } from './flow';
import { t, tn } from './i18n';
import { describeIdeAccess, describeIdeStatus, type StatusTone } from './ide-status';
import {
  describeDeadlineSubmission,
  isDeadlineLocked,
  isDeadlineSealing,
  type DeadlineScreen,
} from './deadline-submit-status';
import { aggregatePreviewStatus } from './preview-status';
import { deadlineTileValue, describeSetup } from './setup-status';
import { describeSubmit, type SubmitUiState } from './submit-status';
import type { RequirementsReport } from '@tpi/core';

const vmRuntime = typeof __TPI_RUNTIME__ === 'string' && __TPI_RUNTIME__ === 'vm';

/** The checks as the card needs them. */
export type ChecksInput =
  | { readonly phase: 'running' }
  | { readonly phase: 'error' }
  | {
      readonly phase: 'report';
      readonly report: RequirementsReport;
      /** The "ready" card is counting down to the next step on its own. */
      readonly autoAdvancing: boolean;
      /** How many times the checks ran again by themselves because Docker was starting. */
      readonly dockerAttempt: number;
      readonly dockerGaveUp: boolean;
    };

export interface ConsentInput {
  readonly state: 'loading' | 'ready' | 'failed';
  readonly version?: string;
  readonly text?: string;
}

export interface Notice {
  readonly tone: Tone;
  readonly title?: string;
  readonly text: string;
}

export interface CardInput {
  readonly step: StepId;
  readonly checks: ChecksInput;
  readonly session: SessionView;
  readonly setup: SetupView | undefined;
  readonly ide: IdeStatus;
  readonly preview: PreviewStatus;
  readonly webMode: boolean;
  readonly consent: ConsentInput;
  /** The typed code was refused before or after it reached the main process. */
  readonly codeError: 'format' | 'check-failed' | undefined;
  readonly pairSubmitting: boolean;
  readonly notice: Notice | undefined;
  readonly submit: SubmitUiState;
  /** The "start the servers of the challenge" control of the resolve card. */
  readonly composition: CompositionStartState;
  /** The evidence capture needs attention: a banner on the active steps (4 and 5). */
  readonly evidenceAttention?: boolean;
  /** The automatic submission at the academic deadline; absent when the attempt is not eligible. */
  readonly deadline?: DeadlineSubmissionView | undefined;
}

const act = (
  id: ActionModel['id'],
  label: string,
  extra: Partial<ActionModel> = {},
): ActionModel => ({
  id,
  label,
  ...extra,
});

const toneOf = (tone: StatusTone): Tone =>
  tone === 'ok' ? 'ok' : tone === 'fail' ? 'bad' : 'info';

function bannerOf(notice: Notice): Block {
  return {
    kind: 'banner',
    tone: notice.tone,
    ...(notice.title === undefined ? {} : { title: notice.title }),
    text: notice.text,
    live: 'status',
  };
}

// ---------------------------------------------------------------------------------------------
// Step 1: Tu equipo
// ---------------------------------------------------------------------------------------------

function checksCard(checks: ChecksInput): CardModel {
  if (checks.phase === 'running') {
    return {
      step: 1,
      variant: 'running',
      title: t('checks.running.title'),
      lead: t('checks.running.lead'),
      panels: [
        {
          blocks: [
            {
              kind: 'busy',
              label: t(vmRuntime ? 'checks.running.what.vm' : 'checks.running.what'),
            },
          ],
          actions: {},
        },
      ],
    };
  }
  if (checks.phase === 'error') {
    return {
      step: 1,
      variant: 'error',
      title: t('checks.error.title'),
      lead: t('checks.error.lead'),
      panels: [
        {
          blocks: [
            {
              kind: 'banner',
              tone: 'bad',
              title: t('checks.error.banner'),
              text: t('checks.error.bannerText'),
              live: 'alert',
            },
          ],
          actions: {
            primary: act('checks-recheck', t('checks.fail.recheck')),
            links: [act('copy-diagnostics', t('action.copyDiagnostics'))],
          },
        },
      ],
    };
  }

  const card: ChecksCard = describeChecks(checks.report);
  switch (card.kind) {
    case 'ok': {
      const blocks: Block[] = [
        {
          kind: 'banner',
          tone: 'ok',
          title: tn('checks.ok.banner.one', 'checks.ok.banner.many', card.passedCount),
          text: t(vmRuntime ? 'checks.ok.bannerText.vm' : 'checks.ok.bannerText'),
        },
        {
          kind: 'disclosure',
          summary: tn('checks.ok.all.one', 'checks.ok.all.many', card.rows.length),
          ...(card.notApplicableCount > 0
            ? {
                aside: tn(
                  'checks.ok.notApplicable.one',
                  'checks.ok.notApplicable.many',
                  card.notApplicableCount,
                ),
              }
            : {}),
          body: [
            {
              kind: 'rows',
              items: card.rows.map((row) => ({
                label: row.title,
                status: row.statusLabel,
                ...(row.detail === undefined ? {} : { detail: row.detail }),
              })),
            },
          ],
        },
      ];
      if (checks.autoAdvancing)
        blocks.push({ kind: 'text', text: t('checks.ok.autoNote'), muted: true });
      return {
        step: 1,
        variant: checks.autoAdvancing ? 'ok-advancing' : 'ok',
        title: t('checks.ok.title'),
        lead: t('checks.ok.lead'),
        panels: [
          {
            blocks,
            actions: {
              primary: act('checks-continue', t('checks.ok.continue')),
              links: [
                checks.autoAdvancing
                  ? act('checks-cancel-auto', t('checks.ok.autoCancel'), {
                      hint: t('checks.ok.autoCancelHint'),
                    })
                  : act('checks-recheck', t('checks.ok.recheck')),
              ],
            },
          },
        ],
      };
    }
    case 'starting': {
      const gaveUp = checks.dockerGaveUp;
      return {
        step: 1,
        variant: gaveUp ? 'starting-gave-up' : 'starting',
        title: t('checks.starting.title'),
        lead: t('checks.starting.lead'),
        panels: [
          {
            blocks: [
              gaveUp
                ? {
                    kind: 'banner',
                    tone: 'warn',
                    title: t('checks.starting.gaveUp'),
                    text: t('checks.starting.gaveUpText'),
                    live: 'status',
                  }
                : {
                    kind: 'banner',
                    tone: 'info',
                    title: t('checks.starting.banner'),
                    text: t('checks.starting.bannerText', { n: checks.dockerAttempt + 1 }),
                    live: 'status',
                    busy: true,
                  },
            ],
            actions: {
              primary: act('checks-recheck', t('checks.starting.recheck')),
              links: [act('copy-diagnostics', t('action.copyDiagnostics'))],
            },
          },
        ],
      };
    }
    case 'failed': {
      const blocks: Block[] = [
        {
          kind: 'fixes',
          items: card.fixes.map((fix) => ({
            title: fix.title,
            problem: fix.problem,
            steps: fix.steps,
            ...(fix.detail === undefined
              ? {}
              : { detail: t('checks.fail.detail', { text: fix.detail }) }),
          })),
        },
      ];
      if (card.restCount > 0) {
        blocks.push({
          kind: 'disclosure',
          summary: tn('checks.fail.rest.one', 'checks.fail.rest.many', card.restCount),
          aside: t('checks.fail.restShow'),
          body: [
            {
              kind: 'rows',
              items: card.rows.map((row) => ({
                label: row.title,
                status: row.statusLabel,
                ...(row.detail === undefined ? {} : { detail: row.detail }),
              })),
            },
          ],
        });
      }
      return {
        step: 1,
        variant: 'fail',
        title: tn('checks.fail.title.one', 'checks.fail.title.many', card.fixes.length),
        lead: t('checks.fail.lead'),
        panels: [
          {
            blocks,
            actions: {
              primary: act('checks-recheck', t('checks.fail.recheck')),
              links: [act('copy-diagnostics', t('action.copyDiagnostics'))],
            },
          },
        ],
      };
    }
  }
}

// ---------------------------------------------------------------------------------------------
// The session ended (steps 2, 4 and 5): ONE message and ONE button
// ---------------------------------------------------------------------------------------------

/**
 * The card for a session that is over. The message is shown once (the title says what happened, the
 * banner carries the core's explanation) and there is a single button; signing out, which is the way
 * to pair again, is a text link.
 */
export function endedCard(
  view: Extract<SessionView, { kind: 'lost' }>,
  step: StepId,
  duringSetup: boolean,
): CardModel {
  return {
    step,
    variant: 'ended',
    title: view.reason === 'superseded' ? t('ended.replaced') : t('ended.title'),
    lead: duringSetup ? t('ended.lead.setup') : t('ended.lead'),
    panels: [
      {
        blocks: [
          {
            kind: 'banner',
            tone: 'bad',
            text: view.message,
            live: 'alert',
          },
        ],
        actions: {
          primary: act('open-web', t('action.openChallengePage')),
          links: [act('logout', t('action.logout'))],
        },
      },
    ],
  };
}

// ---------------------------------------------------------------------------------------------
// Step 2: Vincular
// ---------------------------------------------------------------------------------------------

function failureTitle(type: string): string {
  switch (type) {
    case 'pairing-code-invalid':
      return t('pair.fail.code');
    case 'attempt-not-active':
      return t('pair.fail.attemptClosed');
    case 'session-not-active':
      return t('pair.fail.sessionActive');
    case 'network':
    case 'timeout':
      return t('pair.fail.offline');
    default:
      return t('pair.fail.generic');
  }
}

function pairCard(input: CardInput): CardModel {
  const { session } = input;
  if (session.kind === 'blocked') {
    return {
      step: 2,
      variant: 'blocked',
      title: t('pair.blocked.title'),
      lead: t('pair.blocked.lead', { version: session.appVersion }),
      panels: [
        {
          blocks: [
            {
              kind: 'banner',
              tone: 'bad',
              title: t('pair.blocked.banner'),
              text: t('pair.blocked.text'),
              live: 'alert',
            },
          ],
          actions: { primary: act('open-web', t('action.openChallengePage')) },
        },
      ],
    };
  }
  if (session.kind === 'lost') return endedCard(session, 2, false);

  const failure = session.kind === 'unpaired' ? session.failure : undefined;
  let variant = 'wait';
  let banner: Block | undefined;
  let invalid = false;
  if (input.codeError === 'format') {
    variant = 'invalid-format';
    invalid = true;
    banner = {
      kind: 'banner',
      tone: 'warn',
      title: t('pair.invalidFormat.title'),
      text: t('pair.invalidFormat.text'),
      live: 'alert',
    };
  } else if (input.codeError === 'check-failed') {
    variant = 'check-failed';
    banner = { kind: 'banner', tone: 'warn', text: t('pair.codeCheckFailed'), live: 'alert' };
  } else if (failure !== undefined) {
    variant = `failure-${failure.type}`;
    invalid = failure.type === 'pairing-code-invalid';
    banner = {
      kind: 'banner',
      tone: failure.type === 'attempt-not-active' ? 'bad' : 'warn',
      title: failureTitle(failure.type),
      text: failure.message,
      live: 'alert',
    };
  } else if (input.notice !== undefined) {
    variant = 'notice';
    banner = bannerOf(input.notice);
  }

  const blocks: Block[] = banner === undefined ? [] : [banner];
  // A closed attempt cannot be paired with any code: the field would lead nowhere.
  const attemptClosed = failure?.type === 'attempt-not-active';
  if (!attemptClosed) {
    blocks.push({
      kind: 'code-field',
      label: banner === undefined ? t('pair.field.label') : t('pair.field.newLabel'),
      hint: t('pair.field.hint'),
      placeholder: t('pair.field.placeholder'),
      invalid,
    });
  }
  return {
    step: 2,
    variant,
    title: t('pair.title'),
    lead: t('pair.lead'),
    panels: [
      {
        blocks,
        actions: attemptClosed
          ? { primary: act('open-web', t('action.openChallengePage')) }
          : {
              primary: act(
                'pair-submit',
                input.pairSubmitting ? t('pair.submitting') : t('pair.submit'),
                { disabled: input.pairSubmitting },
              ),
              // The tutorial needs no attempt: it is offered only before the student is paired.
              links:
                input.session.kind === 'unpaired'
                  ? [
                      act('open-web', t('action.openChallengePage')),
                      act('tutorial-open', t('tutorial.entry')),
                    ]
                  : [act('open-web', t('action.openChallengePage'))],
            },
      },
    ],
  };
}

// ---------------------------------------------------------------------------------------------
// Step 3: Consentimiento
// ---------------------------------------------------------------------------------------------

/** The masked pairing code (`7K••••XP`) in front of a lead, so the student knows which code this is. */
function withCodeHint(codeHint: string | undefined, lead: string): string {
  return codeHint === undefined || codeHint === ''
    ? lead
    : `${t('consent.codeHint', { code: codeHint })} ${lead}`;
}

function consentCard(input: CardInput): CardModel {
  const { session, consent } = input;
  if (session.kind !== 'pairing') return pairCard(input);

  if (session.phase === 'exchanging') {
    return {
      step: 3,
      variant: 'exchanging',
      title: t('consent.exchanging.title'),
      lead: t('consent.exchanging.lead'),
      panels: [{ blocks: [{ kind: 'busy', label: t('consent.exchanging.title') }], actions: {} }],
    };
  }

  if (session.phase === 'retry') {
    return {
      step: 3,
      variant: 'retry',
      title: t('consent.retry.title'),
      lead: withCodeHint(session.codeHint, t('consent.retry.lead')),
      panels: [
        {
          blocks: [
            {
              kind: 'banner',
              tone: 'warn',
              text: session.failure?.message ?? '',
              live: 'alert',
            },
          ],
          actions: {
            primary: act('consent-retry', t('action.retry')),
            links: [act('consent-decline', t('consent.retry.cancel'))],
          },
        },
      ],
    };
  }

  const blocks: Block[] = [];
  const summary = consent.version === undefined ? undefined : consentSummary(consent.version);
  if (summary !== undefined) {
    blocks.push({ kind: 'points', items: summary.points, note: summary.note });
  } else if (consent.version !== undefined) {
    blocks.push({ kind: 'text', text: t('consent.noSummary', { version: consent.version }) });
  }
  if (consent.state === 'failed') {
    blocks.push({
      kind: 'banner',
      tone: 'bad',
      text: t('consent.loadFailed'),
      live: 'alert',
    });
  } else if (consent.state === 'loading') {
    blocks.push({ kind: 'busy', label: t('consent.loading') });
  } else {
    blocks.push({
      kind: 'disclosure',
      summary: t('consent.full'),
      ...(consent.version === undefined
        ? {}
        : { aside: t('consent.fullVersion', { version: consent.version }) }),
      // Without a summary the full text is the only thing to read: it starts open.
      open: summary === undefined,
      body: [{ kind: 'legal', text: consent.text ?? '' }],
    });
  }
  return {
    step: 3,
    variant: consent.state === 'ready' ? 'read' : `read-${consent.state}`,
    title: t('consent.title'),
    lead: withCodeHint(session.codeHint, t('consent.lead')),
    panels: [
      {
        blocks,
        actions: {
          primary: act('consent-accept', t('consent.accept'), {
            disabled: consent.state !== 'ready',
          }),
          links: [act('consent-decline', t('consent.decline'))],
        },
      },
    ],
  };
}

// ---------------------------------------------------------------------------------------------
// Step 4: Preparar
// ---------------------------------------------------------------------------------------------

function checklistOf(screen: ReturnType<typeof describeSetup>): Block {
  return {
    kind: 'checklist',
    items: screen.steps.map((row) => ({
      label: row.label,
      state:
        row.status === 'done'
          ? 'done'
          : row.status === 'active'
            ? 'now'
            : row.status === 'failed'
              ? 'fail'
              : row.status === 'skipped'
                ? 'skipped'
                : 'todo',
      stateLabel: t(`prepare.status.${row.status}`),
      ...(row.detail === undefined ? {} : { detail: row.detail }),
    })),
  };
}

function prepareCard(input: CardInput): CardModel {
  const { session, setup } = input;
  // A technical abort revokes the session too, but the useful reason lives in the setup failure:
  // do not hide it behind the generic lost-session card.
  if (session.kind === 'lost' && setup?.activation?.state !== 'ABORTED') {
    return endedCard(session, 4, true);
  }
  if (setup === undefined) {
    return {
      step: 4,
      variant: 'loading',
      title: t('prepare.title'),
      lead: t('prepare.lead'),
      panels: [{ blocks: [{ kind: 'busy', label: t('generic.loading') }], actions: {} }],
    };
  }
  const screen = describeSetup(setup, session.kind === 'active');
  const blocks: Block[] = [];
  if (screen.notice !== '') blocks.push({ kind: 'text', text: screen.notice, muted: true });

  if (setup.cancelling === true) {
    blocks.push({ kind: 'busy', label: screen.title }, checklistOf(screen));
    return {
      step: 4,
      variant: 'cancelling',
      title: screen.title,
      lead: screen.detail,
      panels: [{ blocks, actions: {} }],
    };
  }

  switch (setup.state) {
    case 'running': {
      blocks.push({ kind: 'text', text: t('prepare.download'), muted: true });
      if (screen.progress !== undefined) {
        blocks.push({
          kind: 'progress',
          label: screen.progress.label,
          valueText: screen.progress.valueText,
          percent: screen.progress.percent,
          ariaLabel: t('prepare.progress'),
        });
      }
      blocks.push(checklistOf(screen));
      const deadline = deadlineTileValue(input.setup?.activation?.deadline);
      if (deadline !== undefined) {
        blocks.push({
          kind: 'banner',
          tone: 'info',
          text: t('prepare.clockStarted', { deadline }),
          live: 'status',
        });
      }
      return {
        step: 4,
        variant: 'running',
        title: screen.title,
        lead: screen.detail,
        panels: [
          {
            blocks,
            actions: screen.actions.cancel
              ? { links: [act('setup-cancel', t('prepare.cancel'))] }
              : {},
          },
        ],
      };
    }
    case 'failed': {
      const failure = screen.failure;
      if (failure !== undefined) {
        blocks.push({
          kind: 'banner',
          tone: 'bad',
          title: failure.title,
          text: failure.text,
          ...(failure.code === undefined
            ? {}
            : { code: t('prepare.failed.code', { code: failure.code }) }),
          live: 'alert',
        });
      }
      if (failure?.compensation !== undefined) {
        blocks.push({ kind: 'text', text: failure.compensation, muted: true });
      }
      blocks.push(checklistOf(screen));
      const retry = screen.actions.retry
        ? act('setup-start', t('prepare.failed.retry'))
        : undefined;
      return {
        step: 4,
        variant: 'failed',
        title: screen.title,
        lead: screen.detail,
        panels: [
          {
            blocks,
            actions:
              retry === undefined
                ? screen.actions.openWeb
                  ? {
                      primary: act('open-web', t('action.openChallengePage')),
                      links: [act('copy-diagnostics', t('action.copyDiagnostics'))],
                    }
                  : { primary: act('copy-diagnostics', t('action.copyDiagnostics')) }
                : { primary: retry, links: [act('copy-diagnostics', t('action.copyDiagnostics'))] },
          },
        ],
      };
    }
    case 'cancelled': {
      blocks.push(
        { kind: 'banner', tone: 'info', text: screen.detail, live: 'status' },
        checklistOf(screen),
      );
      return {
        step: 4,
        variant: 'cancelled',
        title: screen.title,
        panels: [
          {
            blocks,
            actions: screen.actions.retry
              ? { primary: act('setup-start', t('prepare.idle.action')) }
              : {},
          },
        ],
      };
    }
    case 'idle':
    case 'ready':
    default: {
      blocks.push({ kind: 'text', text: t('prepare.download'), muted: true });
      return {
        step: 4,
        variant: 'idle',
        title: t('prepare.idle.title'),
        lead: t('prepare.idle.lead'),
        panels: [
          {
            blocks,
            actions: screen.actions.retry
              ? { primary: act('setup-start', t('prepare.idle.action')) }
              : {},
          },
        ],
      };
    }
  }
}

// ---------------------------------------------------------------------------------------------
// Step 5: Resolver
// ---------------------------------------------------------------------------------------------

function submitPanel(input: CardInput): Panel | undefined {
  const screen = describeSubmit(input.submit, input.session.kind === 'active', vmRuntime);
  if (!screen.visible) return undefined;
  const blocks: Block[] = [];
  const tone: Tone =
    screen.tone === 'fail'
      ? 'bad'
      : screen.tone === 'neutral' || screen.tone === 'busy'
        ? 'info'
        : screen.tone;
  switch (input.submit.kind) {
    case 'idle':
      blocks.push({ kind: 'text', text: screen.detail });
      return {
        heading: screen.title,
        blocks,
        actions: { secondary: [act('submit-start', screen.startLabel)] },
      };
    case 'submitting':
      blocks.push({ kind: 'busy', label: screen.title });
      return { heading: screen.title, blocks, actions: {} };
    case 'failed':
      blocks.push({ kind: 'banner', tone, text: screen.detail, live: 'alert' });
      return {
        heading: screen.title,
        blocks,
        actions: screen.actions.start
          ? { secondary: [act('submit-start', screen.startLabel)] }
          : {},
      };
    default:
      return undefined;
  }
}

/** The lock notice or the outcome of the automatic submission, as the top banner of the step. */
function deadlineBanner(screen: DeadlineScreen): Block {
  return {
    kind: 'banner',
    tone: screen.tone,
    title: screen.title,
    text: screen.detail,
    live: screen.live,
    busy: screen.busy,
  };
}

/** The card that ends the journey: the server confirmed the automatic submission. */
function deadlineDoneCard(screen: DeadlineScreen, input: CardInput): CardModel {
  const noCommit = input.deadline?.delivery === 'no-commit';
  const secondary: ActionModel[] = [];
  if (input.session.kind === 'active' && allowsDeadlineWorkspaceRecovery(input.deadline)) {
    const ide = describeIdeStatus(input.ide, input.webMode);
    const access = describeIdeAccess(input.ide, input.webMode);
    if (access.kind === 'link')
      secondary.push(act('ide-open', access.label, { href: access.href }));
    else if (ide.actions.open) secondary.push(act('ide-open', t('resolve.openEditor')));
    if (ide.actions.resume)
      secondary.push(act('ide-resume', ide.resumeLabel ?? t('resolve.resume')));
  }
  return {
    step: 5,
    variant: 'done',
    title: noCommit ? screen.title : t('resolve.done.title'),
    lead: noCommit ? screen.detail : t('resolve.done.lead'),
    panels: [
      {
        blocks: noCommit ? [] : [deadlineBanner(screen)],
        actions: { primary: act('logout', t('action.logout')), secondary },
      },
    ],
  };
}

function resolveCard(input: CardInput): CardModel {
  const { session, submit } = input;
  const deadlineScreen = describeDeadlineSubmission(input.deadline);
  const locked = isDeadlineLocked(input.deadline);
  // While the snapshot is sealed, sent or awaited, stopping or closing the runtime could cut the
  // upload off. After a failure or a confirmed receipt the student may leave.
  const sealing = isDeadlineSealing(input.deadline);

  // A delivered attempt is the end of the journey, whatever happens to the session afterwards.
  if (submit.kind === 'done') {
    const screen = describeSubmit(submit, true, vmRuntime);
    return {
      step: 5,
      variant: 'done',
      title: screen.title,
      lead: screen.detail,
      panels: [
        {
          blocks: [
            {
              kind: 'banner',
              tone: submit.dispatchFailed ? 'warn' : 'ok',
              title: screen.delivered?.title ?? '',
              text: screen.delivered?.text ?? '',
              live: 'status',
            },
          ],
          actions: { primary: act('logout', t('action.logout')) },
        },
      ],
    };
  }

  // The receipt is final even if the student reopens the local editor to recover work.
  if (deadlineScreen?.confirmed === true) return deadlineDoneCard(deadlineScreen, input);

  if (session.kind === 'lost') return endedCard(session, 5, false);

  if (submit.kind === 'confirming' && !locked) {
    const screen = describeSubmit(submit, session.kind === 'active', vmRuntime);
    const blocks: Block[] = [
      { kind: 'banner', tone: 'warn', title: screen.title, text: screen.detail, live: 'status' },
    ];
    return {
      step: 5,
      variant: 'confirm',
      title: t('submit.idle.title'),
      lead: t('submit.confirm.lead'),
      panels: [
        {
          blocks,
          actions: {
            primary: act('submit-confirm', screen.confirmLabel),
            secondary: [act('submit-cancel', screen.cancelLabel)],
          },
        },
      ],
    };
  }

  const ideView = describeIdeStatus(input.ide, input.webMode);
  const previewView = aggregatePreviewStatus(input.preview);
  const access = describeIdeAccess(input.ide, input.webMode);
  const tiles = [
    {
      label: t('resolve.tile.session'),
      value:
        session.kind === 'active' && session.renewal === 'retrying'
          ? t('resolve.session.retrying')
          : t('resolve.session.active'),
    },
    { label: t('resolve.tile.editor'), value: ideView.tile },
    { label: t('preview.tile'), value: previewView.tile },
  ];
  const deadline = deadlineTileValue(input.setup?.activation?.deadline);
  if (deadline !== undefined) {
    tiles.push({ label: t('resolve.tile.deadline'), value: deadline });
  }
  const blocks: Block[] = [];
  if (deadlineScreen !== undefined) blocks.push(deadlineBanner(deadlineScreen));
  blocks.push({ kind: 'tiles', items: tiles });
  if (ideView.tone === 'ok') {
    blocks.push({ kind: 'text', text: ideView.detail, muted: true });
  } else {
    blocks.push({
      kind: 'banner',
      tone: toneOf(ideView.tone),
      title: ideView.title,
      text: ideView.detail,
      live: ideView.tone === 'fail' ? 'alert' : 'status',
      busy: ideView.tone === 'busy',
    });
  }

  const openAction: ActionModel =
    access.kind === 'link'
      ? act('ide-open', access.label, { href: access.href })
      : act('ide-open', t('resolve.openEditor'), {
          disabled: access.kind === 'none' || !ideView.actions.open,
        });
  const secondary: ActionModel[] = [];
  if (ideView.actions.stop && !sealing) secondary.push(act('ide-stop', t('resolve.stop')));
  if (ideView.actions.resume && (!locked || allowsDeadlineWorkspaceRecovery(input.deadline))) {
    secondary.push(act('ide-resume', ideView.resumeLabel ?? t('resolve.resume')));
  }
  const links: ActionModel[] =
    ideView.actions.close && !sealing
      ? [act('ide-close', t('resolve.closeSession'), { hint: t('resolve.closeSessionHint') })]
      : [];

  blocks.push(
    previewView.tone === 'ok'
      ? { kind: 'text', text: previewView.detail, muted: true }
      : {
          kind: 'banner',
          tone: toneOf(previewView.tone),
          title: previewView.title,
          text: previewView.detail,
          live: previewView.tone === 'fail' ? 'alert' : 'status',
          busy: previewView.tone === 'busy',
        },
  );
  const compositionView = describeComposition(input.composition);
  // A backend preview whose tab was closed can be opened again; nothing else offers Abrir.
  for (const entry of input.preview.previews) {
    if (entry.state !== 'closed') continue;
    secondary.push(
      act('preview-open', t('preview.action.open'), {
        hint: t('preview.action.open.hint', { component: entry.alias }),
        value: entry.id,
      }),
    );
  }
  if (compositionView.notice !== undefined) {
    blocks.push({
      kind: 'banner',
      tone: compositionView.notice.tone === 'busy' ? 'info' : 'bad',
      title: compositionView.notice.title,
      text: compositionView.notice.text,
      live: compositionView.notice.tone === 'busy' ? 'status' : 'alert',
      busy: compositionView.notice.tone === 'busy',
    });
  }
  if (input.ide.state === 'running' && input.ide.serversAvailable === false) {
    // A challenge that declares no server has nothing to start: say so instead of offering a start
    // that can only fail.
    blocks.push({ kind: 'text', text: t('composition.none'), muted: true });
  } else {
    if (!locked) {
      secondary.push(
        act('composition-start', compositionView.label, { disabled: compositionView.busy }),
      );
    }
  }
  const panels: Panel[] = [{ blocks, actions: { primary: openAction, secondary, links } }];
  // From the deadline on there is no manual submit: the app seals, sends and reports the receipt.
  const submit2 = locked ? undefined : submitPanel(input);
  if (submit2 !== undefined) panels.push(submit2);
  return {
    step: 5,
    variant: submit.kind === 'idle' ? 'run' : `run-${submit.kind}`,
    title: t('resolve.title'),
    lead: t('resolve.lead'),
    panels,
  };
}

// ---------------------------------------------------------------------------------------------
// Entry point
// ---------------------------------------------------------------------------------------------

function cardOf(input: CardInput): CardModel {
  switch (input.step) {
    case 1:
      return checksCard(input.checks);
    case 2:
      return pairCard(input);
    case 3:
      return consentCard(input);
    case 4:
      return prepareCard(input);
    case 5:
      return resolveCard(input);
  }
}

/**
 * A notice that arrives while the student is past the pairing (a launch link that was ignored, a
 * diagnostics copy) is shown on top of the card they are on. On the pairing step the card itself
 * places it next to the field.
 */
function withNotice(card: CardModel, notice: Notice | undefined): CardModel {
  const [first, ...rest] = card.panels;
  if (notice === undefined || first === undefined || card.step === 2) return card;
  return { ...card, panels: [{ ...first, blocks: [bannerOf(notice), ...first.blocks] }, ...rest] };
}

function withEvidence(card: CardModel, attention: boolean | undefined): CardModel {
  const [first, ...rest] = card.panels;
  if (attention !== true || first === undefined || (card.step !== 4 && card.step !== 5)) {
    return card;
  }
  const banner: Block = {
    kind: 'banner',
    tone: 'bad',
    title: t('telemetry.blocked'),
    text: t('telemetry.bannerText'),
    live: 'alert',
  };
  return { ...card, panels: [{ ...first, blocks: [banner, ...first.blocks] }, ...rest] };
}

/** The deadline banner is the first thing the student sees on the step the deadline caught them in. */
function withDeadline(card: CardModel, view: DeadlineSubmissionView | undefined): CardModel {
  const [first, ...rest] = card.panels;
  const screen = describeDeadlineSubmission(view);
  // Step 5 renders its own banner (and the confirmed receipt has its own card).
  if (screen === undefined || screen.confirmed || card.step !== 4 || first === undefined)
    return card;
  return {
    ...card,
    panels: [{ ...first, blocks: [deadlineBanner(screen), ...first.blocks] }, ...rest],
  };
}

/** The card of the step the student is on. */
export function buildCard(input: CardInput): CardModel {
  return withDeadline(
    withEvidence(withNotice(cardOf(input), input.notice), input.evidenceAttention),
    input.deadline,
  );
}
