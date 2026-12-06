import type { ComponentRole, Stack } from '@tpi/contracts';
import type { Locale } from '../shared/locale';
import {
  PortError,
  buildEnvDegradedEvent,
  buildIdeRestartedEvent,
  createSupervisionPolicy,
  describeSupervision,
  envDegradedFor,
  componentStartOrder,
  previewTargetsOf,
  stackHasServers,
  type AppEvent,
  type AppEventSink,
  type ComponentSnapshot,
  type CompositionResult,
  type IdeFailingPart,
  type IdeHandle,
  type IdeHealthReport,
  type IdeProviderPort,
  type IdeStartStep,
  type GuestVmPort,
  type PreparedWorkspace,
  type SupervisedComponent,
  type SupervisionDecision,
} from '@tpi/core';
import type {
  DeclaredPreview,
  FrontendDeclaration,
  FrontendPreviewController,
} from './frontend-preview-controller';
import { componentPreviewId } from './preview-id';
import type { ApiClientController } from './api-client-controller';
import { resolveApiAssociation, type ApiAssociation } from './api-target';
import { egressResourceNames } from './adapters/docker-egress-gateway';
import type { IdeStatus, PreviewEntryStatus, PreviewStatus } from '../shared/ipc';
import { m } from '@tpi/core';

/** Shows and hides the editor for a running IDE (an Electron window, or the system browser). */
export interface IdeEditor {
  /** Opens the editor for `handle`, logged in. Replaces an editor that is already open. */
  open(handle: IdeHandle): Promise<void>;
  close(): void;
  /**
   * The IDE now speaks `language` (`es`, `en`, `pt-br`; it only takes effect when the editor page
   * loads again): the window offers the student a reload instead of reloading by itself, so no
   * unsaved work is lost. A page opened later loads in `handle.language`.
   */
  languageChanged?(language: string): void;
  /** The language the student chose, for the window's own texts. */
  setLocale?(locale: Locale): void;
}

/** What the preview window needs to open the preview. */
export interface PreviewHandle {
  readonly sessionId: string;
  readonly url: string;
  /** The route the preview window opens inside `url`'s origin; absent means `/`. */
  readonly path?: string | undefined;
  /** The loopback port the hardened gateway publishes (allocated per start). */
  readonly port: number;
  /** The port the student's dev server listens on, as the Runner discovered it. */
  readonly serverPort?: number;
  /** The tab the window gives this preview. */
  readonly tab: PreviewTabInfo;
}

/** How the editor window lists one preview next to the IDE and the API tab. */
export interface PreviewTabInfo {
  /** `preview:<alias lowercased>`, the same for a frontend and a backend. */
  readonly id: string;
  readonly alias: string;
  readonly kind: 'frontend' | 'backend';
  /** Position in composition order among the tabs of the same kind; frontends sort before backends. */
  readonly order: number;
  /** The route of the preview names a Swagger UI. */
  readonly swagger: boolean;
}

export interface IdeControllerDeps {
  readonly provider: IdeProviderPort;
  readonly editor: IdeEditor;
  readonly frontendPreview?: FrontendPreviewController;
  /** Pestaña API: el controller recibe la asociación activa y gestiona su propia ruta con rol api. */
  readonly apiClient?: Pick<ApiClientController, 'setAssociation'>;
  /**
   * A standing advisory shown with the running IDE (for example: the backend address cannot be
   * allowed, so the editor has no way to the platform). Absent when there is nothing to say.
   */
  readonly notice?: string;
  /** Called on every status change. */
  readonly publish: (status: IdeStatus) => void;
  /** Called when the preview list changes without the preview controller (a preview forgotten or reopened). */
  readonly publishPreview?: (status: PreviewStatus) => void;
  /** Schedules the health poll; without it the controller does not poll (tests, headless). */
  readonly schedule?: (callback: () => void, delayMs: number) => () => void;
  /** Health poll interval. Default 15 s. */
  readonly healthIntervalMs?: number;
  /**
   * Overall deadline of one supervision pass. Every call of a pass is bounded on its own, but a pass
   * chains several of them while it holds the controller's single flight; past the deadline the pass is
   * abandoned and counted as unhealthy. Default 60 s.
   */
  readonly passDeadlineMs?: number;
  /**
   * Runtime supervision (DSK-015, DSK-024). Without it the poll only reports what it sees; with it
   * the poll also probes the engine, restarts what died within a budget, and emits the events.
   */
  readonly supervision?: IdeSupervisionDeps;
}

export const DEFAULT_HEALTH_INTERVAL_MS = 15_000;
export const DEFAULT_PASS_DEADLINE_MS = 60_000;
/** While the engine does not answer the poll is faster, so the return of Docker is noticed soon. */
export const ENGINE_LOST_INTERVAL_MS = 5_000;

export interface PreviewTarget {
  /** The alias of the component that declares the preview. */
  readonly alias: string;
  readonly host: string;
  readonly port: number;
  readonly internalNetwork: string;
  /** The route the component declares for its preview (`preview_path`); absent means `/`. */
  readonly path?: string | undefined;
  /**
   * The mode of the component behind the port; absent in a v1 stack, which declares no components.
   * Only a browser dev server has a run the integrated preview window can attach to.
   */
  readonly mode?: ComponentRole['mode'] | undefined;
}

/**
 * Resolves every preview server the stack declares inside the toolchain network, each with its
 * route, in component start order. The selection itself belongs to `previewTargetsOf`.
 */
export function resolvePreviewTargets(stack: Stack, sessionId: string): readonly PreviewTarget[] {
  const internalNetwork = egressResourceNames(sessionId).internal;
  return previewTargetsOf(stack).flatMap((declared) => {
    const host = declared.port.toolchain;
    if (host === undefined) return [];
    return [
      {
        alias: declared.alias,
        host,
        port: declared.port.containerPort,
        internalNetwork,
        ...(declared.path === undefined ? {} : { path: declared.path }),
        ...(declared.mode === undefined ? {} : { mode: declared.mode }),
      },
    ];
  });
}

/**
 * The browser dev servers of the stack, in component start order: each one owns a preview tab of its
 * own, opened from its run. A dev server that is a preview target opens its own `preview_path`; any
 * other opens its root. A backend's `preview_path` belongs to the composition gateway, whose host is
 * the component itself, never to a dev server's origin. A v1 stack declares no components, so it
 * declares no dev server: its terminal run still lands in an entry of its own, at the application root.
 */
export function frontendDeclarationsOf(
  stack: Pick<Stack, 'toolchains'>,
  targets: readonly PreviewTarget[],
): readonly FrontendDeclaration[] {
  const routes = new Map(
    targets
      .filter((target) => target.mode === 'BROWSER_DEV_SERVER')
      .map((target) => [target.alias.toLowerCase(), target.path]),
  );
  const devServers = new Set(
    stack.toolchains
      .filter((toolchain) => toolchain.component?.mode === 'BROWSER_DEV_SERVER')
      .map((toolchain) => toolchain.alias.toLowerCase()),
  );
  return componentStartOrder(stack).flatMap((alias, order): FrontendDeclaration[] => {
    const key = alias.toLowerCase();
    if (!devServers.has(key)) return [];
    const path = routes.get(key);
    return [{ alias, order, ...(path === undefined ? {} : { path }) }];
  });
}

/**
 * A supervised part outside the IDE that has its own probe and recovery (the proxy of the toolchains:
 * it is created on the first run and rebuilt by the next one, so recovering it is removing the dead
 * container).
 */
export interface ComponentProbe {
  readonly component: 'toolchain-proxy';
  /** True when the part is fine, or has nothing to supervise yet. */
  check(sessionId: string): Promise<boolean>;
  /** Brings it back; true when it did. */
  recover(sessionId: string): Promise<boolean>;
}

export interface IdeSupervisionDeps {
  /** The Docker engine ping. Two failed pings in a row make the engine "lost". */
  readonly engine?: { ping(): Promise<boolean> };
  readonly guestVm?: GuestVmPort;
  readonly runtime?: 'docker' | 'vm';
  /** Where `ENV_DEGRADED` and `IDE_RESTARTED` go (DSK-019). Never awaited for long: a refusal is only logged. */
  readonly events: AppEventSink;
  readonly now: () => number;
  /** In [0, 1): the jitter source of the backoff. */
  readonly random: () => number;
  readonly extraProbes?: readonly ComponentProbe[];
  /**
   * Called once when the engine answers again after an outage, before anything is rebuilt: the
   * leftover scan that could not run while the daemon was down (DSK-012).
   */
  readonly onEngineReturned?: () => Promise<void>;
  /** Supervision decisions for the log. Fixed sentences with component names only. */
  readonly log?: (message: string) => void;
  /** Grace after a resume. Default 30 s. */
  readonly graceMs?: number;
}

/** What prepares the workspace of a paired session: the session, its attempt and the delivered stack. */
export interface IdePrepare {
  readonly sessionId: string;
  /** `a-<attemptId>` or `s-<sessionId>` (DSK-017): names the workspace volume. */
  readonly attemptKey: string;
  readonly stack: Stack;
  readonly reportedStack?: Readonly<Record<string, unknown>>;
  /** Called as the provider moves through its steps, besides the status the controller publishes. */
  readonly onStep?: (step: IdeStartStep) => void;
}

/** The workspace that was left ready and, when preparing failed, what the provider threw. */
export interface IdePrepareResult {
  readonly status: IdeStatus;
  readonly workspace?: PreparedWorkspace;
  readonly error?: unknown;
}

/** What starts an IDE: the PAIRED session and the stack that session delivered (DSK-016). */
export interface IdeLaunch {
  readonly sessionId: string;
  /** Names the workspace volume when the IDE is started without a `prepare` before it. */
  readonly attemptKey?: string;
  readonly stack: Stack;
  readonly reportedStack?: Readonly<Record<string, unknown>>;
  /** Called as the provider moves through its steps, besides the status the controller publishes. */
  readonly onStep?: (step: IdeStartStep) => void;
}

/** The status after a launch and, when it failed, what the provider or the editor threw. */
export interface IdeLaunchResult {
  readonly status: IdeStatus;
  readonly error?: unknown;
}

export interface IdeController {
  status(): IdeStatus;
  /** Current preview window status (HU24-D-T01). */
  previewStatus(): PreviewStatus;
  /**
   * Opens the preview a composition declared, through the integrated window: the case of a component
   * with no run of its own, such as a Spring backend and its Swagger UI. Nothing opens when the
   * result declares no preview, when the IDE is not running, or when the preview target is the
   * browser dev server whose own run already opens the window. Best effort: it never fails a
   * composition that started well.
   */
  openCompositionPreview(result: CompositionResult): Promise<void>;
  /**
   * Closes the backend previews a composition opened and leaves the frontend preview, when the
   * composition is stopped. Best effort: a failing dispose never rejects.
   */
  closeCompositionPreviews(): Promise<void>;
  /**
   * Reopens a backend preview the student closed, by its opaque id (`preview:<alias>`). The id must
   * be one the session's last composition declared and that has no live tab; anything else is
   * refused. It brings the editor window back if needed and opens the preview through the same
   * gateway path as the first open.
   */
  reopenCompositionPreview(id: string): Promise<void>;
  /**
   * Adds a sticky advisory (it is never cleared during the session) to the running status, for
   * example "blocked connections may no longer be reported". Repeating a message adds nothing.
   */
  addNotice(message: string): void;
  /**
   * First half of a start, for the setup sequence (DSK-005): the attempt's workspace, the networks
   * and the IDE proxy are made ready and nothing runs yet, so the repository can be provisioned into
   * the volume before the IDE mounts it. The status stays `starting`.
   */
  prepare(request: IdePrepare): Promise<IdePrepareResult>;
  /**
   * Starts the IDE of a paired session and opens the editor. Over a workspace `prepare` left ready
   * for the same session it only launches; otherwise it prepares first.
   */
  launch(request: IdeLaunch): Promise<IdeLaunchResult>;
  stop(): Promise<IdeStatus>;
  resume(): Promise<IdeStatus>;
  close(): Promise<IdeStatus>;
  open(): Promise<IdeStatus>;
  /**
   * Changes the display language of the IDE (`es`, `en` or `pt-br`) and tells the editor window.
   * The latest choice is kept: an IDE that is starting or recovering takes it before its page opens.
   * Changes apply one at a time and in order, so the last one wins. Nothing throws.
   */
  setLanguage(language: string): Promise<void>;
  /** App quit: closes the editor and removes the session's containers; the workspace stays. */
  shutdown(): Promise<void>;
  /** The machine is going to sleep: probes pause (DSK-024). No effect without supervision. */
  powerSuspended(): void;
  /** The machine woke up: probes restart after a grace period (DSK-015). */
  powerResumed(): void;
  /** Per-component supervision state, for diagnostics; absent without supervision. */
  supervisionSnapshot(): Readonly<Record<SupervisedComponent, ComponentSnapshot>> | undefined;
}

/** The parts that are recovered by recreating the IDE container. */
const IDE_PARTS = ['ide', 'editor', 'editor-gateway', 'ide-proxy'] as const;

/** Which part a health report blames; `undefined` when nothing is wrong. */
function blamedPart(report: IdeHealthReport): SupervisedComponent | undefined {
  if (report.health === 'stopped') return 'ide';
  if (report.health !== 'unhealthy') return undefined;
  const failing: IdeFailingPart | undefined = report.failing;
  if (failing === 'editor-gateway') return 'editor-gateway';
  if (failing === 'ide-proxy') return 'ide-proxy';
  return 'editor';
}

/** Student-facing sentence per `PortError` code. Only these sentences ever reach the screen. */
const FRIENDLY_FAILURE: Readonly<Record<string, string>> = {
  get unavailable() {
    return m('ideController.no-se-puede-llegar-a');
  },
  get timeout() {
    return m('ideController.docker-tardo-demasiado-en-responder');
  },
  get denied() {
    return m('ideController.la-politica-de-seguridad-rechazo');
  },
  get conflict() {
    return m('ideController.un-recurso-de-la-sesion');
  },
  get 'address-pool-exhausted'() {
    return m('ideController.docker-no-tiene-redes-libres');
  },
  get 'not-found'() {
    return m('runnerService.falta-una-imagen-un-contenedor');
  },
  get integrity() {
    return m('runnerService.la-imagen-no-coincide-con');
  },
  get 'invalid-response'() {
    return m('runnerService.docker-respondio-algo-inesperado');
  },
  get unknown() {
    return m('runnerService.docker-informo-un-error');
  },
};

/**
 * Turns a failure into one readable sentence. The text of the error (Docker's own output, a server
 * answer, a path, a token that slipped into a message) NEVER reaches the screen: the controller
 * returns the original error to the setup, which logs its name only.
 */
export function describeFailure(error: unknown, action: string): string {
  if (error instanceof PortError) {
    const friendly = FRIENDLY_FAILURE[error.code] ?? m('runnerService.docker-informo-un-error');
    return `${action}: ${friendly}`;
  }
  return `${action}: error inesperado.`;
}

/**
 * Session control for the IDE (DSK-005, DSK-006). Operations are serialised: a request that
 * arrives while another one runs gets the current status back instead of racing it.
 */
export function createIdeController(deps: IdeControllerDeps): IdeController {
  const healthIntervalMs = deps.healthIntervalMs ?? DEFAULT_HEALTH_INTERVAL_MS;
  const passDeadlineMs = deps.passDeadlineMs ?? DEFAULT_PASS_DEADLINE_MS;
  let status: IdeStatus = { state: 'idle' };
  let handle: IdeHandle | undefined;
  let sessionId: string | undefined;
  /** The session whose workspace `prepare` left ready and no `launch` consumed yet. */
  let preparedFor: string | undefined;
  /**
   * The previews the stack declares (each whole target, route included). Remembered so a Stop/Resume,
   * a recovery and a composition start all hand the same one over again.
   */
  let previewTargets: readonly PreviewTarget[] = [];
  /** The dev servers of the stack with the route of each one; handed to the preview controller. */
  let frontendDeclarations: readonly FrontendDeclaration[] = [];
  /** La asociación del backend HTTP del stack; se recuerda como el target de la vista previa. */
  let apiTarget: ApiAssociation | undefined;
  /**
   * The backend previews of the last composition result, by preview id. They outlive their tabs so a
   * closed one can be offered again; cleared when the composition or the session stops.
   */
  let declaredPreviews = new Map<string, DeclaredPreview>();
  /** Whether the stack of the session declares servers to start (see `stackHasServers`). */
  let serversAvailable: boolean | undefined;
  let busy: Promise<unknown> | undefined;
  let healthTimer: (() => void) | undefined;
  /** The student's latest IDE language, and the one the current container is set to (when known). */
  let wantedLanguage: string | undefined;
  let ideLanguage: string | undefined;
  /** Language changes run one after the other, so two quick ones cannot finish out of order. */
  let languageTurn: Promise<void> = Promise.resolve();
  /** Standing advisories: the one from the setup plus whatever degrades while the session runs. */
  const notices: string[] = deps.notice === undefined ? [] : [deps.notice];

  const supervision = deps.supervision;
  const nowMs = supervision?.now ?? Date.now;
  const policy =
    supervision === undefined
      ? undefined
      : createSupervisionPolicy({
          now: supervision.now,
          random: supervision.random,
          ...(supervision.graceMs === undefined ? {} : { graceMs: supervision.graceMs }),
        });
  /** The machine is asleep (or about to be): nothing is probed. */
  let suspended = false;
  let supervisionGeneration = 0;
  /** When the current IDE container started, for `IDE_RESTARTED.previousStartedAt`. */
  let ideStartedAtMs = nowMs();
  /** Consecutive editor-gateway health failure count before policy escalation. */
  let gatewayFailures = 0;

  function resetGatewayFailures(): void {
    gatewayFailures = 0;
  }

  function invalidateSupervision(): void {
    supervisionGeneration += 1;
    resetGatewayFailures();
  }

  function forgetDeclaredPreviews(): void {
    if (declaredPreviews.size === 0) return;
    declaredPreviews = new Map();
    deps.publishPreview?.(previewStatus());
  }

  /** The live entries, then the declared backends with no live tab as `closed`, in tab order. */
  function previewStatus(): PreviewStatus {
    const live = deps.frontendPreview?.statuses() ?? [];
    const liveIds = new Set(live.map((entry) => entry.id));
    const closed = [...declaredPreviews.entries()]
      .filter(([id]) => !liveIds.has(id))
      .map(([id, target]): [PreviewEntryStatus, number] => [
        { id, alias: target.alias, kind: 'backend', state: 'closed' },
        target.order,
      ]);
    if (closed.length === 0) return { previews: live };
    // The live list is already in tab order (frontends, then backends). A closed backend slots in by
    // its declared order among the backends; the frontends keep the front.
    const orderOf = (entry: PreviewEntryStatus): number =>
      declaredPreviews.get(entry.id)?.order ?? Number.MAX_SAFE_INTEGER;
    const frontends = live.filter((entry) => entry.kind === 'frontend');
    const backends = [
      ...live
        .filter((entry) => entry.kind === 'backend')
        .map((entry): [PreviewEntryStatus, number] => [entry, orderOf(entry)]),
      ...closed,
    ].sort((a, b) => a[1] - b[1]);
    return { previews: [...frontends, ...backends.map(([entry]) => entry)] };
  }

  function stopHealthPolling(): void {
    healthTimer?.();
    healthTimer = undefined;
  }

  const say = (message: string): void => {
    try {
      supervision?.log?.(message);
    } catch {
      /* Logging never stops supervision. */
    }
  };

  /**
   * Brings the IDE of `id` to the student's latest language, queued behind any change in flight. A
   * failure is logged and leaves `ideLanguage` as it was, so the next change or start tries again.
   */
  function syncLanguage(id: string): Promise<void> {
    const turn = languageTurn.then(async () => {
      const language = wantedLanguage;
      if (deps.provider.setLanguage === undefined) return;
      if (language === undefined || language === ideLanguage || sessionId !== id) return;
      try {
        await deps.provider.setLanguage(id, language);
        ideLanguage = language;
        deps.editor.languageChanged?.(language);
      } catch (error) {
        say(
          `The IDE language could not be changed: ${error instanceof Error ? error.message : 'unknown error'}`,
        );
      }
    });
    languageTurn = turn;
    return turn;
  }

  /**
   * Opens the editor on a new container: first the container takes the language chosen while it was
   * starting, so its page loads in it; the handle then says which language the page loads in.
   */
  async function openEditor(id: string, next: IdeHandle): Promise<IdeHandle> {
    ideLanguage = next.language;
    await syncLanguage(id);
    const shown = ideLanguage === undefined ? next : { ...next, language: ideLanguage };
    await deps.editor.open(shown);
    return shown;
  }

  /** Hands an event to the sink; a refusal is logged, never allowed to stop a recovery. */
  async function emit(event: AppEvent): Promise<void> {
    try {
      await supervision?.events.append(event);
    } catch {
      say(`The ${event.type} event could not be queued.`);
    }
  }

  async function announce(
    component: SupervisedComponent,
    decision: SupervisionDecision,
  ): Promise<void> {
    if (decision.emitDegraded) {
      say(
        `${component} is down (${decision.action === 'restart' ? 'restarting' : decision.phase}).`,
      );
      await emit(buildEnvDegradedEvent({ ...envDegradedFor(component), detectedAtMs: nowMs() }));
    }
    if (decision.justFailed) say(`${component} keeps failing: automatic restarts stopped.`);
    if (decision.recovered !== undefined) {
      say(
        `${component} is back after ${String(Math.round(decision.recovered.outageMs / 1000))} s.`,
      );
    }
  }

  function showDegraded(
    component: SupervisedComponent,
    phase: 'waiting' | 'recovering' | 'failed',
  ): void {
    if (status.state === 'degraded' && status.component === component && status.phase === phase) {
      return;
    }
    const text = describeSupervision(
      component,
      phase === 'waiting' ? 'degraded' : phase,
      supervision?.runtime,
    );
    set({ state: 'degraded', component, phase, title: text.title, detail: text.detail });
  }

  /** Supervised polling stays alive while the app is waiting for the environment to come back. */
  const supervised = (): boolean => status.state === 'running' || status.state === 'degraded';

  function scheduleSupervision(): void {
    const schedule = deps.schedule;
    if (
      schedule === undefined ||
      policy === undefined ||
      healthTimer !== undefined ||
      suspended ||
      !supervised()
    ) {
      return;
    }
    const delay = policy.phase('engine') === 'healthy' ? healthIntervalMs : ENGINE_LOST_INTERVAL_MS;
    healthTimer = schedule(() => {
      healthTimer = undefined;
      void superviseOnce().finally(scheduleSupervision);
    }, delay);
  }

  /** One supervision pass, in the single flight of the controller: it never overlaps an operation. */
  async function superviseOnce(): Promise<void> {
    const id = sessionId;
    if (policy === undefined || id === undefined || suspended || !supervised()) return;
    try {
      await exclusive(async () => {
        await probeAndRecoverWithin(id);
        return status;
      });
    } catch {
      say('A supervision pass failed unexpectedly.');
    }
  }

  /**
   * Races one pass against the deadline. A pass that does not finish in time is abandoned: it is marked
   * expired (so it can no longer act when its pending call finally answers), the timeout counts as an
   * unhealthy IDE for this pass, and the single flight is released.
   */
  async function probeAndRecoverWithin(id: string): Promise<void> {
    const pass = { expired: false };
    const generation = supervisionGeneration;
    let timer: ReturnType<typeof setTimeout> | undefined;
    const deadline = new Promise<'timeout'>((resolve) => {
      timer = setTimeout(() => {
        resolve('timeout');
      }, passDeadlineMs);
    });
    try {
      const outcome = await Promise.race([
        probeAndRecover(id, pass).then(() => 'done' as const),
        deadline,
      ]);
      if (outcome === 'timeout') {
        pass.expired = true;
        say(`A supervision pass took longer than ${String(Math.round(passDeadlineMs / 1000))} s.`);
        if (
          policy !== undefined &&
          supervisionGeneration === generation &&
          sessionId === id &&
          supervised() &&
          !suspended
        ) {
          // Same reading as a health report that fails: the IDE is not answering.
          const decision = policy.report('editor', false);
          await announce('editor', decision);
          if (supervisionGeneration !== generation || sessionId !== id) {
            return;
          }
          // The policy already spent a restart of its budget on this decision: carry it out.
          if (decision.action === 'restart') {
            await recoverIde(
              id,
              'editor',
              () =>
                supervisionGeneration === generation &&
                sessionId === id &&
                supervised() &&
                !suspended,
            );
          }
        }
      }
    } finally {
      clearTimeout(timer);
    }
  }

  async function probeAndRecover(id: string, pass: { expired: boolean }): Promise<void> {
    if (supervision === undefined || policy === undefined) return;
    const generation = supervisionGeneration;
    const stillCurrent = (): boolean =>
      !pass.expired &&
      generation === supervisionGeneration &&
      sessionId === id &&
      supervised() &&
      !suspended;

    const up = await (
      supervision.guestVm === undefined
        ? (supervision.engine?.ping() ?? Promise.resolve(false))
        : supervision.guestVm.health(`vm-${id}`).then((health) => health === 'healthy')
    ).catch(() => false);
    if (!stillCurrent()) return;
    const engine = policy.report('engine', up);
    await announce('engine', engine);
    if (!stillCurrent()) return;
    if (!up) {
      if (policy.phase('engine') !== 'healthy') await deps.frontendPreview?.stop();
      // No container call while the engine does not answer (DSK-024).
      if (policy.phase('engine') !== 'healthy') showDegraded('engine', 'waiting');
      return;
    }
    if (engine.recovered !== undefined && supervision.guestVm === undefined) {
      try {
        await supervision.onEngineReturned?.();
      } catch {
        say('The leftover scan after the engine returned failed.');
      }
      if (!stillCurrent()) return;
    }

    const report: IdeHealthReport = await deps.provider
      .healthReport(id)
      .catch((): IdeHealthReport => ({ health: 'unhealthy' }));
    if (!stillCurrent()) return;

    if (report.health === 'healthy') {
      resetGatewayFailures();
      policy.reset();
    }

    let blamed = blamedPart(report);
    if (blamed === 'editor-gateway') {
      let editorResponsive: boolean;
      try {
        editorResponsive = (await deps.provider.health(id).catch(() => 'unhealthy')) === 'healthy';
      } catch {
        editorResponsive = false;
      }
      if (!stillCurrent()) return;
      gatewayFailures += 1;
      if (editorResponsive) resetGatewayFailures();
      if (editorResponsive || gatewayFailures < 2) {
        blamed = undefined;
      }
    } else {
      resetGatewayFailures();
    }

    let restartFor: SupervisedComponent | undefined;
    for (const part of IDE_PARTS) {
      const decision = policy.report(part, part !== blamed);
      await announce(part, decision);
      if (!stillCurrent()) return;
      if (decision.action === 'restart') restartFor ??= part;
    }

    for (const probe of supervision.extraProbes ?? []) {
      const healthy = await probe.check(id).catch(() => true);
      if (!stillCurrent()) return;
      const decision = policy.report(probe.component, healthy);
      await announce(probe.component, decision);
      if (!stillCurrent()) return;
      const recovered =
        decision.action === 'restart' && (await probe.recover(id).catch(() => false));
      if (!stillCurrent()) return;
      if (recovered) {
        policy.report(probe.component, true);
      }
    }
    if (!stillCurrent()) return;

    if (restartFor !== undefined) {
      await recoverIde(id, restartFor, stillCurrent);
      return;
    }
    reflect(report);
  }

  /** Shows what the policy and the last report say when nothing is being restarted. */
  function reflect(report: IdeHealthReport): void {
    const current = handle;
    if (policy === undefined || current === undefined) return;
    const failed = IDE_PARTS.find((part) => policy.phase(part) === 'failed');
    if (failed !== undefined) {
      showDegraded(failed, 'failed');
      return;
    }
    const waiting = IDE_PARTS.find((part) => policy.phase(part) !== 'healthy');
    if (waiting !== undefined) {
      showDegraded(waiting, 'recovering');
      return;
    }
    // Nothing is confirmed down: show what the provider sees, as the unsupervised poll does.
    if (report.health === 'healthy') {
      if (status.state !== 'running' || status.health !== 'healthy') {
        set(running(current, 'healthy'));
      }
    } else if (report.health === 'unhealthy') {
      if (
        status.state !== 'running' ||
        status.health !== 'unhealthy' ||
        status.failing !== report.failing
      ) {
        set(running(current, 'unhealthy', report.failing));
      }
    } else if (status.state === 'degraded') {
      set(running(current));
    }
  }

  /**
   * Recreates the IDE over the same workspace volume: the Stop and Resume the student could do by
   * hand (the runner bridge is released and re-attached by the provider), then reopens the editor,
   * which may sit on another port. Runs inside the controller's single flight.
   */
  async function recoverIde(
    id: string,
    component: SupervisedComponent,
    isCurrent: () => boolean = () => true,
  ): Promise<void> {
    if (policy === undefined || !isCurrent()) return;
    showDegraded(component, 'recovering');
    const previousStartedAt = new Date(ideStartedAtMs).toISOString();
    try {
      await deps.frontendPreview?.stop();
      if (!isCurrent()) return;
      await deps.provider.stop(id).catch(() => undefined);
      if (!isCurrent()) return;
      deps.frontendPreview?.start(id, frontendDeclarations);
      deps.apiClient?.setAssociation(apiTarget);
      const resumed = await deps.provider.resume(id);
      if (!isCurrent()) return;
      const next = await openEditor(id, resumed);
      if (!isCurrent()) return;
      handle = next;
      ideStartedAtMs = nowMs();
      for (const part of IDE_PARTS) policy.report(part, true);
      set(running(next, 'healthy'));
      say('The IDE was started again over the same workspace.');
      await emit(buildIdeRestartedEvent({ previousStartedAt, restartedAtMs: ideStartedAtMs }));
    } catch {
      if (!isCurrent()) return;
      // The provider cleaned up what it created: the next pass sees the IDE missing and the policy
      // decides whether to try again (backoff, budget).
      deps.editor.close();
      say('Starting the IDE again failed.');
      showDegraded(component, 'recovering');
    }
  }

  /**
   * Polls the provider while the IDE runs so the UI shows a dead or unresponsive container
   * (DSK-015). With supervision (`deps.supervision`) the poll is `superviseOnce` instead.
   */
  function startHealthPolling(): void {
    const schedule = deps.schedule;
    if (policy !== undefined) {
      scheduleSupervision();
      return;
    }
    if (schedule === undefined || healthTimer !== undefined) return;
    const poll = (): void => {
      healthTimer = undefined;
      const current = handle;
      const id = sessionId;
      if (status.state !== 'running' || current === undefined || id === undefined) return;
      void deps.provider.healthReport(id).then(
        ({ health, failing }) => {
          if (status.state !== 'running' || handle !== current) return;
          if (health === 'healthy') {
            if (status.health !== 'healthy') set({ ...running(current), health: 'healthy' });
          } else if (health === 'unhealthy') {
            // Published again when the failing part changes, so the text always names the right one.
            if (status.health !== 'unhealthy' || status.failing !== failing) {
              set({ ...running(current), health: 'unhealthy', ...(failing ? { failing } : {}) });
            }
          } else {
            set({
              state: 'error',
              message: m('ideController.el-contenedor-del-editor-ya'),
            });
          }
        },
        () => {
          if (status.state !== 'running' || handle !== current) return;
          if (status.health !== 'unhealthy') set({ ...running(current), health: 'unhealthy' });
        },
      );
      healthTimer = schedule(poll, healthIntervalMs);
    };
    healthTimer = schedule(poll, healthIntervalMs);
  }

  function set(next: IdeStatus): IdeStatus {
    // A supervised controller keeps polling while the environment is down: that is how it notices
    // the return of Docker or the end of a backoff.
    const keepPolling =
      next.state === 'running' || (policy !== undefined && next.state === 'degraded');
    if (!keepPolling) resetGatewayFailures();
    if (!keepPolling) stopHealthPolling();
    // Back to running from anything else: catch up with a language chosen meanwhile.
    if (next.state === 'running' && status.state !== 'running' && sessionId !== undefined)
      void syncLanguage(sessionId);
    status = next;
    deps.publish(next);
    return next;
  }

  /** Runs `operation` unless another one is in flight. */
  async function exclusive(operation: () => Promise<IdeStatus>): Promise<IdeStatus> {
    if (busy !== undefined) return status;
    const run = operation();
    busy = run.catch(() => undefined);
    try {
      return await run;
    } finally {
      busy = undefined;
    }
  }

  const running = (
    h: IdeHandle,
    health?: 'healthy' | 'unhealthy',
    failing?: IdeFailingPart,
  ): Extract<IdeStatus, { state: 'running' }> => ({
    state: 'running',
    url: h.url,
    port: h.port,
    ...(serversAvailable === undefined ? {} : { serversAvailable }),
    ...(health === undefined ? {} : { health }),
    ...(failing === undefined ? {} : { failing }),
    ...(notices.length === 0 ? {} : { notice: notices.join(' ') }),
  });

  return {
    status: () => status,

    addNotice(message) {
      if (notices.includes(message)) return;
      notices.push(message);
      // Visible at once when the IDE runs; otherwise the next running status carries it.
      if (status.state === 'running') set({ ...status, notice: notices.join(' ') });
    },

    async prepare(request) {
      let failure: unknown;
      let workspace: PreparedWorkspace | undefined;
      const result = await exclusive(async () => {
        if (status.state !== 'idle' && status.state !== 'error') return status;
        const id = request.sessionId;
        sessionId = id;
        preparedFor = undefined;
        previewTargets = resolvePreviewTargets(request.stack, id);
        frontendDeclarations = frontendDeclarationsOf(request.stack, previewTargets);
        apiTarget = resolveApiAssociation(request.stack, id, request.attemptKey);
        serversAvailable = stackHasServers(request.stack);
        set({ state: 'starting', step: 'image' });
        try {
          workspace = await deps.provider.prepare({
            sessionId: id,
            attemptKey: request.attemptKey,
            stack: request.stack,
            ...(request.reportedStack === undefined
              ? {}
              : { reportedStack: request.reportedStack }),
            onProgress: (step) => {
              set({ state: 'starting', step });
              request.onStep?.(step);
            },
          });
          preparedFor = id;
          return status;
        } catch (error) {
          failure = error;
          // A failed prepare already removed its own resources (the provider cleans up).
          return set({
            state: 'error',
            message: describeFailure(error, m('ideController.no-se-pudo-preparar-el')),
          });
        }
      });
      return {
        status: result,
        ...(workspace === undefined ? {} : { workspace }),
        ...(failure === undefined ? {} : { error: failure }),
      };
    },

    async launch(request) {
      let failure: unknown;
      const result = await exclusive(async () => {
        const id = request.sessionId;
        const prepared = preparedFor === id && status.state === 'starting';
        if (status.state !== 'idle' && status.state !== 'error' && !prepared) return status;
        if (status.state === 'idle' || status.state === 'error') invalidateSupervision();
        preparedFor = undefined;
        sessionId = id;
        previewTargets = resolvePreviewTargets(request.stack, id);
        frontendDeclarations = frontendDeclarationsOf(request.stack, previewTargets);
        apiTarget = resolveApiAssociation(request.stack, id, request.attemptKey);
        serversAvailable = stackHasServers(request.stack);
        deps.frontendPreview?.start(id, frontendDeclarations);
        deps.apiClient?.setAssociation(apiTarget);
        const onProgress = (step: IdeStartStep): void => {
          set({ state: 'starting', step });
          request.onStep?.(step);
        };
        set({ state: 'starting', step: prepared ? 'container' : 'image' });
        try {
          const started = prepared
            ? await deps.provider.launch(id, onProgress)
            : await deps.provider.start({
                sessionId: id,
                ...(request.attemptKey === undefined ? {} : { attemptKey: request.attemptKey }),
                stack: request.stack,
                ...(request.reportedStack === undefined
                  ? {}
                  : { reportedStack: request.reportedStack }),
                onProgress,
              });
          handle = await openEditor(id, started);
          ideStartedAtMs = nowMs();
          const next = set(running(handle));
          startHealthPolling();
          return next;
        } catch (error) {
          failure = error;
          deps.editor.close();
          // A failed start already removed its own resources (the provider cleans up).
          handle = undefined;
          await deps.frontendPreview?.stop();
          return set({
            state: 'error',
            message: describeFailure(error, m('ideController.no-se-pudo-iniciar-el')),
          });
        }
      });
      return failure === undefined ? { status: result } : { status: result, error: failure };
    },

    stop: () => {
      invalidateSupervision();
      return exclusive(async () => {
        if (status.state !== 'running' || sessionId === undefined) return status;
        forgetDeclaredPreviews();
        await deps.frontendPreview?.stop();
        deps.editor.close();
        try {
          await deps.provider.stop(sessionId);
          return set({ state: 'stopped' });
        } catch (error) {
          return set({
            state: 'error',
            message: describeFailure(error, m('ideController.no-se-pudo-detener-el')),
          });
        }
      });
    },

    async resume() {
      // The student asked to restart a failed environment while a supervision pass was running:
      // wait for it, so the click is not lost.
      if (policy !== undefined && status.state === 'degraded' && busy !== undefined) await busy;
      return exclusive(async () => {
        // "Restart the environment": the supervisor gave up, the student asks again (DSK-024).
        if (
          policy !== undefined &&
          status.state === 'degraded' &&
          status.phase === 'failed' &&
          sessionId !== undefined
        ) {
          invalidateSupervision();
          policy.reset();
          const id = sessionId;
          const generation = supervisionGeneration;
          const isCurrent = (): boolean =>
            generation === supervisionGeneration && sessionId === id && supervised() && !suspended;
          await recoverIde(id, status.component, isCurrent);
          return status;
        }
        if (status.state !== 'stopped' || sessionId === undefined) return status;
        invalidateSupervision();
        set({ state: 'starting', step: 'resuming' });
        try {
          deps.frontendPreview?.start(sessionId, frontendDeclarations);
          deps.apiClient?.setAssociation(apiTarget);
          handle = await openEditor(sessionId, await deps.provider.resume(sessionId));
          ideStartedAtMs = nowMs();
          const next = set(running(handle));
          startHealthPolling();
          return next;
        } catch (error) {
          deps.editor.close();
          return set({
            state: 'error',
            message: describeFailure(error, m('ideController.no-se-pudo-reanudar-el')),
          });
        }
      });
    },

    close: () => {
      invalidateSupervision();
      return exclusive(async () => {
        if (sessionId === undefined || status.state === 'idle') return status;
        forgetDeclaredPreviews();
        const previewCleanup = deps.frontendPreview?.stop();
        deps.apiClient?.setAssociation(undefined);
        set({ state: 'closing' });
        preparedFor = undefined;
        await previewCleanup;
        deps.editor.close();
        try {
          const report = await deps.provider.shutdown(sessionId);
          handle = undefined;
          if (report.failures.length > 0) {
            return set({
              state: 'error',
              message: m('ideController.no-se-pudieron-quitar-algunos', {
                names: report.failures.map((f) => f.name).join(', '),
              }),
            });
          }
          sessionId = undefined;
          previewTargets = [];
          frontendDeclarations = [];
          apiTarget = undefined;
          serversAvailable = undefined;
          return set({ state: 'idle' });
        } catch (error) {
          return set({
            state: 'error',
            message: describeFailure(error, m('ideController.no-se-pudo-cerrar-la')),
          });
        }
      });
    },

    open: () =>
      exclusive(async () => {
        if (status.state !== 'running' || handle === undefined) return status;
        const generation = supervisionGeneration;
        try {
          // A change that failed earlier is tried again; the window then offers the reload.
          if (sessionId !== undefined) await syncLanguage(sessionId);
          await deps.editor.open(
            ideLanguage === undefined ? handle : { ...handle, language: ideLanguage },
          );
          // Native close stops preview observation, but deliberately keeps this IDE session alive.
          // start is idempotent when open only focused the existing native window.
          if (generation === supervisionGeneration && sessionId !== undefined) {
            deps.frontendPreview?.start(sessionId, frontendDeclarations);
            deps.apiClient?.setAssociation(apiTarget);
          }
        } catch (error) {
          return set({
            state: 'error',
            message: describeFailure(error, m('ideController.no-se-pudo-abrir-el')),
          });
        }
        return status;
      }),

    async setLanguage(language: string): Promise<void> {
      wantedLanguage = language;
      // Not running yet (or recovering): the IDE takes it before its page opens, or once it runs.
      if (sessionId === undefined || status.state !== 'running') return;
      await syncLanguage(sessionId);
    },

    async shutdown(): Promise<void> {
      invalidateSupervision();
      forgetDeclaredPreviews();
      await deps.frontendPreview?.stop();
      deps.apiClient?.setAssociation(undefined);
      deps.editor.close();
      preparedFor = undefined;
      const id = sessionId;
      if (id === undefined) return;
      // Best effort at quit: leftovers are found by the crash-recovery scan (DSK-012).
      const cleanUp = async (): Promise<void> => {
        try {
          await deps.provider.shutdown(id);
        } catch {
          // ignored on purpose
        }
      };
      // Shutting down first cancels a start that is still waiting; once it settled, clean again
      // in case it created something after the first pass.
      await cleanUp();
      await busy;
      // A start that was in flight may have opened the editor after the first close: close it again.
      deps.editor.close();
      await deps.frontendPreview?.stop();
      deps.apiClient?.setAssociation(undefined);
      await cleanUp();
      handle = undefined;
      sessionId = undefined;
      previewTargets = [];
      frontendDeclarations = [];
      apiTarget = undefined;
      serversAvailable = undefined;
      // Nothing is left of this session: the next one starts from a clean status.
      set({ state: 'idle' });
      policy?.reset();
    },

    powerSuspended() {
      if (policy === undefined) return;
      suspended = true;
      invalidateSupervision();
      policy.suspend();
      stopHealthPolling();
      say('The machine is going to sleep: probes paused.');
    },

    powerResumed() {
      if (policy === undefined) return;
      invalidateSupervision();
      suspended = false;
      policy.resume();
      say('The machine woke up: probes resume after the grace period.');
      scheduleSupervision();
    },

    supervisionSnapshot: () => policy?.snapshot(),

    previewStatus,

    async closeCompositionPreviews() {
      forgetDeclaredPreviews();
      try {
        await deps.frontendPreview?.closeDeclared();
      } catch {
        // Best effort: the composition is already stopped.
      }
    },

    async openCompositionPreview(result) {
      if (status.state !== 'running' || sessionId === undefined) return;
      const targets = new Map(
        previewTargets
          // A browser dev server opens its own window from its run: the composition must not take it.
          .filter((target) => target.mode !== 'BROWSER_DEV_SERVER')
          .map((target) => [target.alias.toLowerCase(), target]),
      );
      const order = result.components.map((component) => component.alias.toLowerCase());
      const list = result.previews.flatMap((preview) => {
        const alias = preview.alias.toLowerCase();
        const target = targets.get(alias);
        if (target === undefined) return [];
        return [
          {
            alias: preview.alias,
            order: Math.max(order.indexOf(alias), 0),
            host: preview.alias,
            port: preview.containerPort,
            internalNetwork: target.internalNetwork,
            ...(target.path === undefined ? {} : { path: target.path }),
          },
        ];
      });
      declaredPreviews = new Map(list.map((entry) => [componentPreviewId(entry.alias), entry]));
      if (list.length === 0) return;
      await deps.frontendPreview?.showDeclared(list);
      deps.publishPreview?.(previewStatus());
    },

    async reopenCompositionPreview(id) {
      const target = declaredPreviews.get(id);
      const alive = deps.frontendPreview?.statuses().some((entry) => entry.id === id) === true;
      if (target === undefined || alive) throw new Error('That preview cannot be reopened.');
      // The window may have been closed while the IDE keeps running: bring it back first.
      if ((await this.open()).state !== 'running') throw new Error('The editor is not running.');
      // The session may have ended while the window opened.
      if (declaredPreviews.get(id) !== target) throw new Error('That preview cannot be reopened.');
      await deps.frontendPreview?.showDeclared([target]);
      deps.publishPreview?.(previewStatus());
    },
  };
}
