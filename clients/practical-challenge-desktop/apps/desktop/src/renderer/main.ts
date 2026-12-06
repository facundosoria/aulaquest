// The student flow in ONE window: a fixed header with the progress, one card per step and a closed
// drawer with the technical details. The renderer has no Node access: everything privileged goes
// through the preload bridge (`window.tpi`), and it never sees a token, a key, a code or the consent
// payload.
//
// The step is DERIVED from the state the main process reports (`deriveFlow`); this file only holds
// that state, asks the pure modules what to show, draws it, and turns a press into a call.
import { normalizePairingCode } from '@tpi/contracts';
import { buildApi } from '../shared/transport';
import { planWeblinkCopy, storageBanner, webLinkPanel } from './app-notices';
import {
  buildCard,
  type CardInput,
  type ChecksInput,
  type ConsentInput,
  type Notice,
} from './cards';
import type { ActionId } from './card-model';
import {
  clearCode,
  codeInputElement,
  codeValue,
  focusCode,
  onCodeInput,
  renderCard,
  resetDisclosures,
} from './card-view';
import { browserClipboardDeps, copyText } from './clipboard';
import { isEngineStarting } from './checks-view';
import { createCompositionStart, type CompositionStartState } from './composition-start';
import { createConsentLoader } from './consent-loader';
import {
  crashDumpNote,
  describeCopyResult,
  describeSaveResult,
  planDiagnosticsCopy,
  planDiagnosticsSave,
} from './diagnostics-view';
import { createAutoAdvance } from './auto-advance';
import { initDataRemovalScreen } from './data-removal-screen';
import { initTutorialScreen } from './tutorial-screen';
import { demoBuildLabel, isDemoBuildBundle, windowTitle } from './demo-label';
import { browserDownloadDeps, downloadBase64File } from './download';
import {
  deadlineAnnouncement,
  isDeadlineLocked,
  isDeadlineSealing,
} from './deadline-submit-status';
import { required, requiredButton } from './dom';
import {
  deriveFlow,
  planDockerRecheck,
  stepperOf,
  type ChecksPhase,
  type FlowPosition,
  type StepId,
} from './flow';
import { getLocale, t } from './i18n';
import { browserLocaleStorage, initLanguageSelector, restoreLocale } from './language';
import { initProfessorScreen } from './professor-screen';
import { initReviewScreen } from './review-screen';
import { describeBlocked, describeRun, latestRuns } from './runner-log';
import { declinedNotice, logoutNotice, mainNotice } from './session-status';
import { setupAnnouncement } from './setup-status';
import {
  beginSubmit,
  completeSubmit,
  enterSession,
  initialSubmitPanel,
  submitStateOf,
  type SubmitPanel,
  type SubmitUiState,
} from './submit-status';
import {
  describeEvidenceChip,
  describeTelemetryStatus,
  evidenceAlert,
  evidenceAlertSentence,
  type EvidenceAlert,
} from './telemetry-status';
import { initAppearance } from './appearance';
import { mountVscodeWorkbench } from './workbench/vscode/mount-vscode-workbench';
import { createWorkbenchLifecycle } from './workbench-lifecycle';
import { renderStoppedWorkbench } from './workbench/vscode/workbench-chrome';
import './styles/tokens.css';
import './styles/platform-theme.css';
import './styles/appearance.css';
import '@fontsource/inter/latin-400.css';
import '@fontsource/inter/latin-500.css';
import '@fontsource/inter/latin-600.css';
import '@fontsource/inter/latin-700.css';
import '@fontsource/chakra-petch/latin-400.css';
import '@fontsource/chakra-petch/latin-600.css';
import '@fontsource/chakra-petch/latin-700.css';
import '@fontsource/ibm-plex-sans/latin-400.css';
import '@fontsource/ibm-plex-sans/latin-500.css';
import '@fontsource/ibm-plex-sans/latin-600.css';
import '@fontsource/ibm-plex-sans/latin-700.css';
import './styles.css';
import './styles/flow.css';
import { createStateRefresher } from './state-refresh';
import { createWebTransport } from './web-transport';
import type { EgressBlockedPayload } from '@tpi/contracts';
import type { RequirementsReport, RunSummary, SetupView } from '@tpi/core';
import { mergeBlocked } from '../shared/blocked-log';
import {
  allowsDeadlineWorkspaceRecovery,
  type DeadlineSubmissionView,
  type IdeStatus,
  type PreviewStatus,
  type SessionView,
  type TelemetryStatus,
} from '../shared/ipc';

// Served over HTTP to a plain browser there is no preload, so `window.tpi` is built on the web
// transport. With the Electron preload it already exists and this does nothing.
const isWebMode = (window as { tpi?: unknown }).tpi === undefined;
if (isWebMode) {
  Object.defineProperty(window, 'tpi', {
    value: buildApi(
      createWebTransport({
        fetch: window.fetch.bind(window),
        EventSource: window.EventSource,
        // After an event-stream reconnect, reload what may have changed while it was down.
        onReconnect: () => {
          void refreshState();
        },
        onSessionExpired: showSessionExpired,
      }),
    ),
  });
}

// The saved language is current before anything is worded.
const localeStorage = browserLocaleStorage();
restoreLocale(localeStorage);

const receiveAppearance = initAppearance(window.tpi.app.initialAppearance);

/** The browser session ended (HTTP 401): say so once, in a visible alert. */
function showSessionExpired(): void {
  const notice = document.getElementById('session-expired');
  if (notice === null || !notice.hidden) return;
  showSessionExpiredText();
  notice.hidden = false;
}

function showSessionExpiredText(): void {
  const notice = document.getElementById('session-expired');
  if (notice !== null) notice.textContent = t('web.sessionExpired');
}

// ---------------------------------------------------------------------------------------------
// State
// ---------------------------------------------------------------------------------------------

type ScreenName = 'flow' | 'workbench' | 'professor' | 'data-removal' | 'review' | 'tutorial';

type ChecksState =
  | { readonly phase: 'running' }
  | { readonly phase: 'error' }
  | { readonly phase: 'report'; readonly report: RequirementsReport };

let checksState: ChecksState = { phase: 'running' };
let checksRunning = false;
const autoAdvance = createAutoAdvance<ReturnType<typeof setTimeout>>({
  setTimer: (callback, delayMs) => setTimeout(callback, delayMs),
  clearTimer: (handle) => {
    clearTimeout(handle);
  },
  onAdvance: () => {
    update();
  },
  onWaitStarted: () => {
    announce(t('checks.ok.autoAnnounce'));
  },
});
let dockerTimer: ReturnType<typeof setTimeout> | undefined;
let dockerAttempt = 0;
let dockerGaveUp = false;

let currentView: SessionView = { kind: 'unpaired' };
let currentSetup: SetupView | undefined;
let currentIde: IdeStatus = { state: 'idle' };
let currentPreview: PreviewStatus = { previews: [] };
let currentTelemetry: TelemetryStatus | undefined;
let consent: ConsentInput = { state: 'loading' };
let codeError: CardInput['codeError'];
let pairSubmitting = false;
/** A one-off message and the step it was raised on: it is dropped when the student moves on. */
let notice: { readonly value: () => Notice; readonly step: StepId } | undefined;
let submitPanelState: SubmitPanel = initialSubmitPanel;
/** The automatic submission at the academic deadline, as the main process reports it. */
let deadlineSubmit: DeadlineSubmissionView | undefined;
/** The phase announced to assistive technology, so the same state is not read again on every draw. */
let announcedDeadlinePhase: string | undefined;
/** The "start the servers of the challenge" control of the resolve card. */
let compositionState: CompositionStartState = { kind: 'idle' };

let currentScreen: ScreenName = 'flow';
/** What had focus in the flow when another screen opened, and the current card heading. */
let focusBeforeScreen: HTMLElement | null = null;
let cardTitleElement: HTMLElement | undefined;
/** The screen to go back to when professor mode ends. */
let screenBeforeProfessor: Exclude<
  ScreenName,
  'professor' | 'data-removal' | 'review' | 'tutorial'
> = 'flow';
/** The screen to go back to when "Remove app data" is left. */
let screenBeforeRemoval: Exclude<ScreenName, 'data-removal' | 'review' | 'tutorial'> = 'flow';
/** The screen to go back to when reviewer mode is left. */
let screenBeforeReview: Exclude<ScreenName, 'review'> = 'flow';
/** The screen to go back to when "Preparar mi equipo" is left. */
let screenBeforeTutorial: Exclude<ScreenName, 'tutorial'> = 'flow';

const stepRoot = required('step-root');
const flowScreen = required('screen-flow');
const workbenchScreen = required('screen-workbench');
const workbenchRoot = required('workbench-root');
const professorScreen = required('screen-professor');
const dataRemovalScreen = required('screen-data-removal');
const reviewScreen = required('screen-review');
const tutorialScreen = required('screen-tutorial');
const srStatus = required('sr-status');

const isVmRuntime = typeof __TPI_RUNTIME__ === 'string' && __TPI_RUNTIME__ === 'vm';
const workbenchLifecycle = createWorkbenchLifecycle({
  isVmRuntime,
  getRoot: () => workbenchRoot,
  mountWorkbench: (root) => mountVscodeWorkbench(root),
  renderStopped: (root) => {
    renderStoppedWorkbench(root, window.tpi);
  },
  showScreen: (name) => {
    if (currentScreen !== name) showScreen(name);
  },
});

function checksPhase(): ChecksPhase {
  if (checksState.phase === 'running') return 'running';
  if (checksState.phase === 'error') return 'failed';
  return checksState.report.passed ? 'passed' : 'failed';
}

const checksPassed = (): boolean => checksPhase() === 'passed';

function dockerStarting(): boolean {
  return checksState.phase === 'report' && isEngineStarting(checksState.report);
}

/** Says something to assistive technology without moving focus. */
let lastAnnouncement = '';
function announce(message: string): void {
  // The same sentence twice in a row is not read again unless the text node actually changes.
  lastAnnouncement =
    lastAnnouncement === message ? `${message}${String.fromCharCode(0xa0)}` : message;
  srStatus.textContent = lastAnnouncement;
}

function showNotice(value: () => Notice, step: StepId): void {
  notice = { value, step };
  update();
}

// ---------------------------------------------------------------------------------------------
// Drawing
// ---------------------------------------------------------------------------------------------

const stepper = required('stepper');
const evidenceChip = required('evidence-chip');
const evidenceLabel = required('evidence-label');

let lastSignature = '';
let lastStep: StepId | undefined;
let lastPosition: FlowPosition = { step: 1, completed: [] };

function renderHeader(position: FlowPosition, submitted: boolean): void {
  stepper.replaceChildren(
    ...stepperOf(position, submitted).map((item) => {
      const li = document.createElement('li');
      li.className = 'stepper__item';
      li.dataset['state'] = item.done ? 'done' : item.current ? 'current' : 'todo';
      if (item.current) li.setAttribute('aria-current', 'step');
      const n = document.createElement('span');
      n.className = 'stepper__n';
      n.setAttribute('aria-hidden', 'true');
      n.textContent = item.done ? '✓' : String(item.id);
      const label = document.createElement('span');
      label.className = 'stepper__label';
      label.textContent = t(`step.${String(item.id) as '1'}`);
      const state = document.createElement('span');
      state.className = 'sr-only';
      state.textContent = ` (${t(item.done && !item.current ? 'step.state.done' : item.current ? 'step.state.current' : 'step.state.todo')})`;
      li.append(n, label, state);
      return li;
    }),
  );
  const chip = describeEvidenceChip(
    currentTelemetry,
    submitted ? 'submitted' : position.step <= 3 ? 'before' : 'during',
  );
  evidenceChip.dataset['tone'] = chip.tone;
  evidenceChip.title = t('evidence.title');
  evidenceLabel.textContent = chip.label;
}

function cardInput(position: FlowPosition): CardInput {
  const checks: ChecksInput =
    checksState.phase === 'report'
      ? {
          phase: 'report',
          report: checksState.report,
          autoAdvancing: autoAdvance.waiting,
          dockerAttempt,
          dockerGaveUp,
        }
      : { phase: checksState.phase };
  return {
    step: position.step,
    checks,
    session: currentView,
    setup: currentSetup,
    ide: currentIde,
    preview: currentPreview,
    webMode: isWebMode,
    consent,
    codeError,
    pairSubmitting,
    notice: notice !== undefined && notice.step === position.step ? notice.value() : undefined,
    submit: submitPanelState.state,
    deadline: deadlineSubmit,
    composition: compositionState,
    evidenceAttention:
      evidenceAlert(currentTelemetry, evidencePhase(position.step)) === 'attention',
  };
}

const cardDeps = {
  onAction: (id: ActionId, value?: string): void => {
    handleAction(id, value);
  },
};

/** Re-evaluates what the screen should show and draws it. Cheap when nothing changed. */
function update(): void {
  planSideEffects();
  const position = deriveFlow({
    checks: checksPhase(),
    acknowledged: autoAdvance.acknowledged,
    session: currentView,
    setup: currentSetup,
    ide: currentIde,
  });
  const stepChanged = lastStep !== position.step;
  if (stepChanged) {
    // Nothing raised on another step, and no typed code, outlives the step it belongs to.
    if (notice !== undefined && notice.step !== position.step) notice = undefined;
    if (lastStep === 2) clearCode();
    if (position.step !== 2) codeError = undefined;
    resetDisclosures();
  }
  syncConsent(position);
  const card = buildCard(cardInput(position));
  const submitted = submitPanelState.state.kind === 'done' || deadlineSubmit?.phase === 'verified';
  renderHeader(position, submitted);
  renderDrawerState();
  document.body.dataset['screen'] = currentScreen;
  flowScreen.hidden = currentScreen !== 'flow';
  workbenchScreen.hidden = currentScreen !== 'workbench';
  professorScreen.hidden = currentScreen !== 'professor';
  dataRemovalScreen.hidden = currentScreen !== 'data-removal';
  reviewScreen.hidden = currentScreen !== 'review';
  tutorialScreen.hidden = currentScreen !== 'tutorial';
  lastPosition = position;
  syncEvidenceAlert(position.step);

  const signature = JSON.stringify(card);
  if (signature !== lastSignature || stepChanged) {
    lastSignature = signature;
    draw(card, stepChanged);
  }
  if (stepChanged) {
    lastStep = position.step;
    announce(
      t('app.stepOf', { n: position.step, name: t(`step.${String(position.step) as '1'}`) }),
    );
    if (position.step === 5) {
      window.tpi.ide.status().then(applyIde, () => undefined);
    }
  }
}

function draw(card: ReturnType<typeof buildCard>, stepChanged: boolean): void {
  const active = document.activeElement;
  const wasInCard = active !== null && stepRoot.contains(active);
  const actionId = active instanceof HTMLElement ? active.dataset['action'] : undefined;
  const wasCode = active === codeInputElement();
  const selection = wasCode
    ? [codeInputElement().selectionStart, codeInputElement().selectionEnd]
    : [];
  const title = renderCard(stepRoot, card, cardDeps);
  cardTitleElement = title;

  if (stepChanged) {
    // Keyboard and screen-reader users start at the heading of the new step.
    title.focus();
    return;
  }
  if (!wasInCard) return;
  const same = wasCode
    ? codeInputElement()
    : actionId === undefined
      ? undefined
      : stepRoot.querySelector<HTMLElement>(`[data-action="${actionId}"]:not(:disabled)`);
  if (same !== undefined && same !== null) {
    same.focus();
    if (wasCode) {
      const [start, end] = selection;
      if (typeof start === 'number' && typeof end === 'number') {
        codeInputElement().setSelectionRange(start, end);
      }
    }
  } else {
    // What had focus is gone (the card changed under it): the new heading tells where we are.
    title.focus();
  }
}

// ---------------------------------------------------------------------------------------------
// Things that happen by themselves (auto-advance, Docker re-check)
// ---------------------------------------------------------------------------------------------

function planSideEffects(): void {
  // Step 1 to 2: only when everything passed; cancellable; announced.
  autoAdvance.update({
    checks: checksPhase(),
    allPassed: checksState.phase === 'report' && checksState.report.passed,
    session: currentView,
  });

  // Docker answered ping but not info yet: look again by ourselves for a while.
  const starting = dockerStarting();
  if (!starting) {
    if (dockerTimer !== undefined) clearTimeout(dockerTimer);
    dockerTimer = undefined;
    dockerAttempt = 0;
    dockerGaveUp = false;
    return;
  }
  if (checksRunning) return;
  const recheck = planDockerRecheck(starting, dockerAttempt);
  if (recheck.kind === 'wait') {
    dockerTimer ??= setTimeout(() => {
      dockerTimer = undefined;
      dockerAttempt += 1;
      void runChecks(true);
    }, recheck.delayMs);
  } else {
    dockerGaveUp = true;
  }
}

// ---------------------------------------------------------------------------------------------
// Checks
// ---------------------------------------------------------------------------------------------

/** `quiet` keeps the last report on screen while Docker is re-checked in the background. */
async function runChecks(quiet = false): Promise<void> {
  if (checksRunning) return;
  checksRunning = true;
  if (dockerTimer !== undefined) clearTimeout(dockerTimer);
  dockerTimer = undefined;
  autoAdvance.reset();
  if (!quiet) {
    checksState = { phase: 'running' };
    dockerAttempt = 0;
    dockerGaveUp = false;
  }
  update();
  try {
    checksState = { phase: 'report', report: await window.tpi.checks.run() };
  } catch {
    checksState = { phase: 'error' };
  } finally {
    checksRunning = false;
  }
  update();
}

// ---------------------------------------------------------------------------------------------
// Editor (IDE)
// ---------------------------------------------------------------------------------------------

function applyIde(status: IdeStatus): void {
  currentIde = status;
  if (isVmRuntime && status.state === 'running') {
    workbenchLifecycle.mount();
  } else if (isVmRuntime && status.state === 'stopped') {
    workbenchLifecycle.showStopped();
  } else if (
    isVmRuntime &&
    (status.state === 'idle' || status.state === 'closing' || status.state === 'error')
  ) {
    workbenchLifecycle.unmount();
    if (currentScreen === 'workbench') showScreen('flow');
  }
  update();
}

function ideCall(call: () => Promise<IdeStatus>): void {
  // The final status also arrives through onStatus; the returned value covers the quick cases.
  call().then(applyIde, () => {
    applyIde({ state: 'error', message: t('ide.requestFailed') });
  });
}

async function openIde(): Promise<IdeStatus> {
  const status = await window.tpi.ide.open();
  if (isVmRuntime) {
    workbenchLifecycle.mount();
  }
  return status;
}

window.tpi.ide.onStatus(applyIde);

function applyPreview(status: PreviewStatus): void {
  currentPreview = status;
  update();
}

window.tpi.preview.onStatus(applyPreview);

// ---------------------------------------------------------------------------------------------
// Setup
// ---------------------------------------------------------------------------------------------

function applySetup(view: SetupView): void {
  const sentence = setupAnnouncement(currentSetup, view);
  currentSetup = view;
  update();
  if (sentence !== undefined) announce(sentence);
}

function setupCall(call: () => Promise<SetupView>): void {
  call().then(applySetup, () => {
    showNotice(() => ({ tone: 'warn', text: t('ide.requestFailed') }), lastPosition.step);
  });
}

window.tpi.setup.onState(applySetup);

// "Open the web page": in a container no browser can be opened, so the address is shown to copy.
const weblinkPanel = required('weblink-panel');
const weblinkText = required('weblink-text');
const weblinkUrl = required('weblink-url');
const weblinkCopy = requiredButton('weblink-copy');

function openWeb(): Promise<void> {
  return window.tpi.session.openWeb().then((result) => {
    const panel = webLinkPanel(result, isWebMode);
    if (panel === undefined) return;
    weblinkText.textContent = panel.text;
    weblinkUrl.textContent = panel.url;
    weblinkCopy.textContent = t('action.copy');
    weblinkPanel.hidden = false;
  });
}

weblinkCopy.addEventListener('click', () => {
  // In the browser the clipboard is the student's own: copy the URL already shown in the panel.
  const plan = planWeblinkCopy(weblinkUrl.textContent);
  const copied = isWebMode
    ? plan.action === 'copy'
      ? copyText(plan.text, browserClipboardDeps(window, document)).then((ok) =>
          ok ? undefined : Promise.reject(new Error('copy failed')),
        )
      : Promise.reject(new Error('nothing to copy'))
    : window.tpi.session.copyWebUrl();
  copied.then(
    () => {
      weblinkCopy.textContent = t('action.copied');
    },
    () => {
      weblinkCopy.textContent = t('notice.selectAddress');
    },
  );
});
requiredButton('weblink-close').addEventListener('click', () => {
  weblinkPanel.hidden = true;
});

// ---------------------------------------------------------------------------------------------
// Consent
// ---------------------------------------------------------------------------------------------

const consentLoader = createConsentLoader({
  load: () => window.tpi.pairing.consent(),
  display: (loaded) => {
    consent = { state: 'ready', version: loaded.version, text: loaded.text };
    update();
  },
  enableAccept: () => undefined,
  failed: () => {
    consent = { state: 'failed' };
    update();
  },
});

function syncConsent(position: FlowPosition): void {
  const needed =
    position.step === 3 && currentView.kind === 'pairing' && currentView.phase === 'consent';
  if (!needed && consent.state !== 'loading') consent = { state: 'loading' };
  // A load that failed is not retried in a loop: the student leaves the step and comes back.
  if (needed && consent.state === 'failed') return;
  consentLoader.update(checksPassed(), needed);
}

// ---------------------------------------------------------------------------------------------
// Session and pairing
// ---------------------------------------------------------------------------------------------

function applySession(view: SessionView): void {
  currentView = view;
  // A different session (another attempt, paired after a logout) starts from a clean panel, whatever
  // the previous one was doing: its pending answer is ignored when it arrives.
  if (view.kind === 'active') {
    submitPanelState = enterSession(submitPanelState, view.sessionId);
    // Another attempt starts from a clean card: the failure of the previous one is not its own.
    composition.reset();
    notice = undefined;
  }
  // The session ended (logout, or lost): the editor has nothing to work on, so the student goes back to
  // the pairing flow instead of staying in a workbench whose buttons no longer do anything.
  if ((view.kind === 'unpaired' || view.kind === 'lost') && currentScreen === 'workbench') {
    workbenchLifecycle.unmount();
    showScreen('flow');
    return;
  }
  update();
}

function pairingCall(call: () => Promise<SessionView>): void {
  call().then(applySession, () => {
    showNotice(() => ({ tone: 'warn', text: t('notice.pairingStartFailed') }), lastPosition.step);
  });
}

async function submitCode(): Promise<void> {
  if (pairSubmitting) return;
  const typed = codeValue();
  // The format is checked here first: a mistyped code never travels and the answer is immediate.
  if (normalizePairingCode(typed) === undefined) {
    codeError = 'format';
    update();
    focusCode();
    return;
  }
  codeError = undefined;
  notice = undefined;
  pairSubmitting = true;
  update();
  try {
    const answer = await window.tpi.pairing.submitCode(typed);
    if (!answer.accepted) {
      notice = { value: () => ({ tone: 'warn', text: mainNotice(answer.message).text }), step: 2 };
    }
  } catch {
    codeError = 'check-failed';
  } finally {
    pairSubmitting = false;
  }
  update();
  if (codeError !== undefined || notice !== undefined) focusCode();
}

onCodeInput(() => {
  if (codeError !== undefined) {
    codeError = undefined;
    update();
  }
});

window.tpi.session.onState(applySession);

// The automatic submission at the deadline: the main process owns the timer and the upload; this
// window only shows the lock and the honest result, and stops offering manual controls.
function applyDeadline(view: DeadlineSubmissionView): void {
  deadlineSubmit = view;
  // A confirmation left open when the deadline arrived would offer a submit that is already shut.
  if (isDeadlineLocked(view) && submitPanelState.state.kind === 'confirming') {
    submitPanelState = { ...submitPanelState, state: { kind: 'idle' } };
  }
  const signature = `${view.phase}/${view.delivery ?? ''}/${view.submittedSha ?? ''}/${String(view.locked)}`;
  if (signature !== announcedDeadlinePhase) {
    const sentence = deadlineAnnouncement(view);
    if (sentence !== '') announce(sentence);
  }
  announcedDeadlinePhase = signature;
  update();
}
window.tpi.session.onDeadlineSubmitState(applyDeadline);
window.tpi.session.deadlineSubmitState().then(applyDeadline, () => undefined);
// A submit made from the SQL screen: the main window shows the delivered attempt, not "Resume".
window.tpi.session.onSubmitted((outcome) => {
  finishSubmit(submitPanelState.sessionId, submitStateOf(outcome));
});
window.tpi.pairing.onNotice((message) => {
  showNotice(() => mainNotice(message), lastPosition.step);
});

// ---------------------------------------------------------------------------------------------
// Submit
// ---------------------------------------------------------------------------------------------

function setSubmitState(state: SubmitUiState): void {
  submitPanelState = { ...submitPanelState, state };
  update();
}

/** An answer counts only if the panel is still on the session that asked for it. */
function finishSubmit(origin: string | undefined, state: SubmitUiState): void {
  submitPanelState = completeSubmit(submitPanelState, origin, state);
  update();
}

function confirmSubmit(): void {
  if (isDeadlineLocked(deadlineSubmit)) return;
  if (submitPanelState.state.kind !== 'confirming') return;
  const started = beginSubmit(submitPanelState);
  submitPanelState = started.panel;
  update();
  window.tpi.session.submit().then(
    (outcome) => {
      finishSubmit(started.origin, submitStateOf(outcome));
    },
    () => {
      finishSubmit(started.origin, { kind: 'failed', reason: 'unconfirmed' });
    },
  );
}

// ---------------------------------------------------------------------------------------------
// The servers of the challenge
// ---------------------------------------------------------------------------------------------

// The renderer owns no command: the main process composes from the definitions the stack persists and
// only needs to be asked. Its answer is reported in the card, never swallowed.
const composition = createCompositionStart({
  start: () => window.tpi.runner.startComposition({ commands: {} }),
  onChange: (state) => {
    compositionState = state;
    update();
  },
});

// ---------------------------------------------------------------------------------------------
// Diagnostics
// ---------------------------------------------------------------------------------------------

async function copyDiagnostics(): Promise<string> {
  try {
    const result = await window.tpi.diagnostics.copy();
    // Web mode: the text comes back and the page copies it into the student's own clipboard.
    const plan = planDiagnosticsCopy(result);
    if (plan.action === 'clipboard') {
      const copied = await copyText(plan.text, browserClipboardDeps(window, document));
      return describeCopyResult({ kind: copied ? 'copied' : 'failed' });
    }
    return describeCopyResult(result);
  } catch {
    return describeCopyResult({ kind: 'failed' });
  }
}

async function saveDiagnostics(): Promise<string> {
  try {
    const result = await window.tpi.diagnostics.save();
    // Web mode: the zip comes back as base64 and the browser downloads it.
    const plan = planDiagnosticsSave(result);
    if (plan.action === 'download') {
      const downloaded = downloadBase64File(
        { fileName: plan.fileName, base64: plan.base64, mime: 'application/zip' },
        browserDownloadDeps(window, document),
      );
      return describeSaveResult(downloaded ? result : { kind: 'failed' });
    }
    return describeSaveResult(result);
  } catch {
    return describeSaveResult({ kind: 'failed' });
  }
}

// ---------------------------------------------------------------------------------------------
// Actions
// ---------------------------------------------------------------------------------------------

function handleAction(id: ActionId, value?: string): void {
  switch (id) {
    case 'checks-continue':
      autoAdvance.acknowledge();
      update();
      return;
    case 'checks-recheck':
      void runChecks();
      return;
    case 'checks-cancel-auto':
      autoAdvance.cancel();
      announce(t('checks.ok.autoCancel'));
      update();
      return;
    case 'copy-diagnostics':
      void copyDiagnostics().then((message) => {
        showNotice(() => ({ tone: 'info', text: message }), lastPosition.step);
        announce(message);
      });
      return;
    case 'pair-submit':
      void submitCode();
      return;
    case 'open-web':
      openWeb().catch(() => {
        showNotice(() => ({ tone: 'warn', text: t('pair.openWebFailed') }), lastPosition.step);
      });
      return;
    case 'consent-accept':
    case 'consent-retry':
      pairingCall(() => window.tpi.pairing.accept());
      return;
    case 'consent-decline':
      window.tpi.pairing.decline().then(
        (view) => {
          notice = { value: declinedNotice, step: 2 };
          applySession(view);
        },
        () => {
          showNotice(() => ({ tone: 'warn', text: t('notice.declineFailed') }), lastPosition.step);
        },
      );
      return;
    case 'setup-start':
      setupCall(() => window.tpi.setup.retry());
      return;
    case 'setup-cancel':
      setupCall(() => window.tpi.setup.cancel());
      return;
    case 'ide-open':
      ideCall(openIde);
      return;
    case 'ide-stop':
      // While the snapshot is being sealed or uploaded, stopping the runtime could cut it off.
      if (isDeadlineSealing(deadlineSubmit)) return;
      ideCall(() => window.tpi.ide.stop());
      return;
    case 'ide-resume':
      if (isDeadlineLocked(deadlineSubmit) && !allowsDeadlineWorkspaceRecovery(deadlineSubmit))
        return;
      ideCall(() => window.tpi.ide.resume());
      return;
    case 'ide-close':
      if (isDeadlineSealing(deadlineSubmit)) return;
      if (isVmRuntime) {
        workbenchLifecycle.unmount();
        if (currentScreen === 'workbench') showScreen('flow');
      }
      ideCall(() => window.tpi.ide.close());
      return;
    case 'composition-start':
      if (isDeadlineLocked(deadlineSubmit)) return;
      composition.start();
      return;
    case 'preview-open':
      if (value !== undefined) {
        // The refusal (a preview that is no longer there) needs no message: the list refreshes.
        window.tpi.preview.open(value).catch(() => undefined);
      }
      return;
    case 'logout':
      logout();
      return;
    case 'submit-start':
      if (isDeadlineLocked(deadlineSubmit)) return;
      setSubmitState({ kind: 'confirming' });
      return;
    case 'submit-cancel':
      setSubmitState({ kind: 'idle' });
      return;
    case 'submit-confirm':
      confirmSubmit();
      return;
    case 'copy-command':
      void copyText(value ?? '', browserClipboardDeps(window, document));
      return;
    case 'tutorial-open':
      tutorialPage.open();
      return;
  }
}

function logout(): void {
  window.tpi.session
    .logout()
    .then(
      (result) => {
        const message = logoutNotice(result);
        if (message !== undefined)
          notice = { value: () => logoutNotice(result) ?? message, step: 2 };
        return window.tpi.session.state();
      },
      () => window.tpi.session.state(),
    )
    .then(applySession, () => undefined);
}

// ---------------------------------------------------------------------------------------------
// Technical drawer
// ---------------------------------------------------------------------------------------------

function setText(id: string, text: string): void {
  required(id).textContent = text;
}

function initDrawer(): void {
  setText('app-name', t('app.name'));
  setText('drawer-title', t('drawer.title'));
  setText('drawer-aside', t('drawer.aside'));
  setText('drawer-runner-title', t('drawer.runner.title'));
  setText('drawer-runner-lead', t('drawer.runner.lead'));
  setText('runner-empty', t('drawer.runner.empty'));
  setText('drawer-blocked-title', t('drawer.blocked.title'));
  setText('drawer-blocked-lead', t('drawer.blocked.lead'));
  setText('blocked-empty', t('drawer.blocked.empty'));
  setText('drawer-evidence-title', t('drawer.evidence.title'));
  setText('drawer-diagnostics-title', t('drawer.diagnostics.title'));
  setText('drawer-diagnostics-lead', t('drawer.diagnostics.lead'));
  setText('diagnostics-crash-note', crashDumpNote());
  setText('diagnostics-copy', t('drawer.diagnostics.copy'));
  setText('diagnostics-save', t('drawer.diagnostics.save'));
  setText('drawer-session-title', t('drawer.session.title'));
  setText('drawer-session-lead', t('drawer.session.lead'));
  setText('drawer-logout', t('action.logout'));
  setText('drawer-risk-title', t('drawer.risk.title'));
  setText('drawer-risk-lead', t('drawer.risk.lead'));
  setText('data-removal-open', t('drawer.risk.action'));
  const heads: readonly [string, readonly string[]][] = [
    [
      'runner-head',
      [
        'drawer.col.run',
        'drawer.col.toolchain',
        'drawer.col.kind',
        'drawer.col.command',
        'drawer.col.status',
        'drawer.col.exit',
        'drawer.col.duration',
        'drawer.col.endedBy',
      ],
    ],
    [
      'blocked-head',
      ['drawer.col.destination', 'drawer.col.protocol', 'drawer.col.source', 'drawer.col.attempts'],
    ],
  ];
  for (const [id, keys] of heads) {
    required(id).replaceChildren(
      ...keys.map((key) => {
        const th = document.createElement('th');
        th.scope = 'col';
        th.textContent = t(key as 'drawer.col.run');
        return th;
      }),
    );
  }
}

function renderDrawerState(): void {
  required('drawer-session').hidden = currentView.kind !== 'active';
  if (currentTelemetry !== undefined) {
    const view = describeTelemetryStatus(currentTelemetry);
    setText('telemetry-title', view.title);
    setText('telemetry-detail', view.detail);
  }
}

const diagnosticsStatus = required('diagnostics-status');
const diagnosticsCopy = requiredButton('diagnostics-copy');
const diagnosticsSave = requiredButton('diagnostics-save');

function showDiagnosticsStatus(message: string): void {
  diagnosticsStatus.hidden = message === '';
  diagnosticsStatus.textContent = message;
}

diagnosticsCopy.addEventListener('click', () => {
  diagnosticsCopy.disabled = true;
  void copyDiagnostics()
    .then(showDiagnosticsStatus)
    .finally(() => {
      diagnosticsCopy.disabled = false;
    });
});
diagnosticsSave.addEventListener('click', () => {
  diagnosticsSave.disabled = true;
  void saveDiagnostics()
    .then(showDiagnosticsStatus)
    .finally(() => {
      diagnosticsSave.disabled = false;
    });
});
requiredButton('drawer-logout').addEventListener('click', logout);

// Runner: the run log of the session (RUN-009). Rows are built with textContent only.
const runnerEmpty = required('runner-empty');
const runnerTable = required('runner-table');
const runnerRows = required('runner-rows');
const runs = new Map<string, RunSummary>();

function renderRuns(): void {
  runnerRows.replaceChildren();
  for (const run of latestRuns([...runs.values()])) {
    const row = describeRun(run);
    const tr = document.createElement('tr');
    tr.className = `run run--${row.tone}`;
    for (const text of [
      row.id,
      row.toolchain,
      row.kind,
      row.command,
      row.status,
      row.exitCode,
      row.duration,
      row.terminatedBy,
    ]) {
      const td = document.createElement('td');
      td.textContent = text;
      tr.append(td);
    }
    runnerRows.append(tr);
  }
  runnerTable.hidden = runs.size === 0;
  runnerEmpty.hidden = runs.size !== 0;
}

window.tpi.runner.onRun((summary) => {
  runs.set(summary.runId, summary);
  renderRuns();
});

// Blocked connections (RUN-015, CON-110): what the egress proxy refused, per destination.
const blockedEmpty = required('blocked-empty');
const blockedTable = required('blocked-table');
const blockedRows = required('blocked-rows');
let blocked: readonly EgressBlockedPayload[] = [];

function renderBlocked(): void {
  blockedRows.replaceChildren();
  for (const entry of blocked) {
    const row = describeBlocked(entry);
    const tr = document.createElement('tr');
    for (const text of [row.destination, row.protocol, row.run, row.count]) {
      const td = document.createElement('td');
      td.textContent = text;
      tr.append(td);
    }
    blockedRows.append(tr);
  }
  blockedTable.hidden = blocked.length === 0;
  blockedEmpty.hidden = blocked.length !== 0;
}

window.tpi.runner.onBlocked((entry) => {
  blocked = mergeBlocked(blocked, entry);
  renderBlocked();
});

/** The evidence phase the header chip uses: before the work, during it, or after submitting. */
function evidencePhase(step: StepId): 'before' | 'during' | 'submitted' {
  if (submitPanelState.state.kind === 'done') return 'submitted';
  return step <= 3 ? 'before' : 'during';
}

let lastEvidenceAlert: EvidenceAlert | undefined;

/** Announce only when the alert CHANGES (attention, stopped, recovered), never on every tick. */
function syncEvidenceAlert(step: StepId): void {
  const alert = evidenceAlert(currentTelemetry, evidencePhase(step));
  const sentence = evidenceAlertSentence(lastEvidenceAlert, alert);
  lastEvidenceAlert = alert;
  if (sentence !== undefined) announce(sentence);
}

function applyTelemetry(status: TelemetryStatus): void {
  currentTelemetry = status;
  update();
}

window.tpi.telemetry.onStatus(applyTelemetry);

// ---------------------------------------------------------------------------------------------
// Other screens: professor mode (deep link or the dev button) and "Remove app data"
// ---------------------------------------------------------------------------------------------

function showScreen(name: ScreenName): void {
  if (
    name === 'professor' &&
    currentScreen !== 'professor' &&
    currentScreen !== 'data-removal' &&
    currentScreen !== 'tutorial' &&
    currentScreen !== 'review'
  ) {
    screenBeforeProfessor = currentScreen;
  }
  if (name === 'data-removal' && currentScreen !== 'data-removal') {
    screenBeforeRemoval =
      currentScreen === 'review' || currentScreen === 'tutorial' ? 'flow' : currentScreen;
  }
  if (name === 'review' && currentScreen !== 'review') {
    screenBeforeReview = currentScreen;
  }
  if (name === 'tutorial' && currentScreen !== 'tutorial') {
    screenBeforeTutorial = currentScreen;
  }
  const previous = currentScreen;
  if (previous === 'flow' && name !== 'flow') {
    // Remember what had focus (the button that opened the screen) to give it back on return.
    focusBeforeScreen =
      document.activeElement instanceof HTMLElement ? document.activeElement : null;
  }
  currentScreen = name;
  update();
  if (name !== previous) moveFocusToScreen(name);
}

/** Focus follows the screen: the new screen's heading, or where the student was when they return. */
function moveFocusToScreen(name: ScreenName): void {
  if (name === 'flow') {
    const back = focusBeforeScreen;
    focusBeforeScreen = null;
    if (back !== null && back.isConnected && !back.hidden && back.offsetParent !== null) {
      back.focus();
    } else {
      cardTitleElement?.focus();
    }
    return;
  }
  const screen =
    name === 'professor'
      ? professorScreen
      : name === 'workbench'
        ? workbenchScreen
        : name === 'review'
          ? reviewScreen
          : name === 'tutorial'
            ? tutorialScreen
            : dataRemovalScreen;
  const heading = screen.querySelector<HTMLElement>('h1, [aria-label]');
  if (heading !== null) {
    heading.tabIndex = -1;
    heading.focus();
  }
}

initProfessorScreen({
  webMode: isWebMode,
  show: () => {
    showScreen('professor');
  },
  leave: () => {
    if (currentScreen === 'professor') {
      showScreen(screenBeforeProfessor);
    }
  },
});

const dataRemoval = initDataRemovalScreen({
  show: () => {
    showScreen('data-removal');
  },
  leave: () => {
    if (currentScreen === 'data-removal') {
      showScreen(screenBeforeRemoval);
    }
  },
});

// Reviewer mode: only a review link (or TPI_REVIEW_CODE) opens it. There is no drawer entry, so a
// student never sees the option in a normal session; the person who arrives for a review stays in
// reviewer mode after closing it instead of dropping into the student flow.
let reviewFromLink = false;
const review = initReviewScreen({
  show: () => {
    if (currentScreen === 'review') return;
    reviewFromLink = true;
    showScreen('review');
  },
  leave: () => {
    if (currentScreen !== 'review') return;
    if (reviewFromLink) return;
    showScreen(screenBeforeReview);
  },
});

const tutorialPage = initTutorialScreen({
  show: () => {
    showScreen('tutorial');
  },
  leave: () => {
    if (currentScreen === 'tutorial') {
      showScreen(screenBeforeTutorial);
    }
  },
});

// A demo build says so on every screen (the banner is outside the screens) and in the window title.
const demoLabel = demoBuildLabel(isDemoBuildBundle());
if (demoLabel !== undefined) {
  const banner = required('demo-banner');
  banner.textContent = demoLabel;
  banner.hidden = false;
  document.title = windowTitle(true);
}

// Container mode: say where the session is stored when it is not encrypted (one line, always shown).
let lastAppInfo: Parameters<typeof storageBanner>[0] | undefined;
function renderStorageBanner(info: Parameters<typeof storageBanner>[0]): void {
  lastAppInfo = info;
  const text = storageBanner(info);
  if (text === undefined) return;
  const banner = required('storage-banner');
  banner.textContent = text;
  banner.hidden = false;
}

// The state the page shows. Each loader is independent, so one failing call (an error is ignored,
// as before) never stops the others. It runs at start and again after an event-stream reconnect.
// The checks are not part of it: they are a one-off run, not state that can go stale.
const stateRefresher = createStateRefresher({
  loaders: {
    telemetry: async () => {
      applyTelemetry(await window.tpi.telemetry.status());
    },
    runs: async () => {
      for (const run of await window.tpi.runner.runs()) runs.set(run.runId, run);
      renderRuns();
    },
    blocked: async () => {
      blocked = await window.tpi.runner.blocked();
      renderBlocked();
    },
    appInfo: async () => {
      const info = await window.tpi.app.info();
      receiveAppearance(info.appearance);
      renderStorageBanner(info);
    },
    setup: async () => {
      applySetup(await window.tpi.setup.state());
    },
    session: async () => {
      applySession(await window.tpi.session.state());
    },
    ide: async () => {
      applyIde(await window.tpi.ide.status());
    },
    preview: async () => {
      applyPreview(await window.tpi.preview.status());
    },
  },
  onError: () => undefined,
});

function refreshState(): Promise<unknown> {
  return stateRefresher.refresh();
}

initDrawer();
renderRuns();
renderBlocked();
update();

/** Tells the main process the language, so the IDE and its window speak it too. A failure changes nothing here. */
function reportLocale(): Promise<void> {
  return window.tpi.app.setLocale(getLocale()).catch(() => undefined);
}

/** The language changed: word again everything that is not rebuilt from state by itself. */
function redrawInLanguage(): void {
  // What the main process words (errors, remediations, notices) is asked for again once it knows the
  // language; the checks are run again quietly while their result is what is on screen.
  void reportLocale().then(() => {
    void refreshState();
    void dataRemoval.relabel();
    review.relabel();
    tutorialPage.relabel();
    if (lastPosition.step === 1 && checksState.phase === 'report') void runChecks(true);
  });
  initDrawer();
  renderRuns();
  renderBlocked();
  if (lastAppInfo !== undefined) renderStorageBanner(lastAppInfo);
  if (!required('session-expired').hidden) showSessionExpiredText();
  const demo = demoBuildLabel(isDemoBuildBundle());
  if (demo !== undefined) required('demo-banner').textContent = demo;
  // The card is the same data in other words: draw it even though its inputs did not change.
  lastSignature = '';
  update();
  announce(
    t('app.stepOf', { n: lastPosition.step, name: t(`step.${String(lastPosition.step) as '1'}`) }),
  );
}

initLanguageSelector(localeStorage, redrawInLanguage);
void reportLocale();
void refreshState();
void runChecks();
