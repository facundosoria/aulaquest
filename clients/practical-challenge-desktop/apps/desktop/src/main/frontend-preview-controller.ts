import type {
  EditorGatewayHandle,
  EditorGatewayPort,
  EditorGatewayRequest,
  FrontendRunSnapshot,
} from '@tpi/core';
import type { IntegratedEditorWindow } from './integrated-editor-window';
import type { RunnerAwareIdeProvider } from './runner-session';
import type { PreviewEntryStatus, PreviewStatus } from '../shared/ipc';
import { m } from '@tpi/core';
import { componentPreviewId } from './preview-id';

export interface FrontendPreviewController {
  /**
   * Follows the dev-server runs of `sessionId`; each component alias gets a preview entry of its own.
   * `frontends` lists the dev servers of the stack with the page each one declares for its preview
   * (`preview_path`); the window opens it inside that dev server's origin. A run of an alias the list
   * does not name (a terminal `npm start` of a v1 stack) still opens its own entry, at its root.
   */
  start(sessionId: string, frontends?: readonly FrontendDeclaration[]): void;
  /**
   * Opens the previews a composition declares for components that have no run to attach to (a Spring
   * backend and its Swagger UI), each through its own gateway instance and its own tab. They open
   * concurrently, next to a live dev server preview, and one failing never touches another. Only
   * the first by `order` takes the focus, and only when nothing else owns it.
   */
  showDeclared(targets: readonly DeclaredPreview[]): Promise<void>;
  /** Closes one preview by id. A frontend one also stops its run; a backend one stops nothing. */
  closePreview(id: string): Promise<void>;
  /** Closes every backend preview and leaves the frontend ones. */
  closeDeclared(): Promise<void>;
  stop(): Promise<void>;
  /** One status per live entry: the frontends, then the backends, each by composition order. */
  statuses(): readonly PreviewEntryStatus[];
}

/** A browser dev server of the stack: its preview tab, its place among the tabs and its route. */
export interface FrontendDeclaration {
  /** The component alias; its lowercase names the preview id and the gateway instance. */
  readonly alias: string;
  /** Position in composition order: the first dev server takes the focus, the tabs sort by it. */
  readonly order: number;
  /** The route the component declares (`preview_path`); absent means its application root. */
  readonly path?: string | undefined;
}

/** Where a composition's preview lives inside the session network, and the page it opens there. */
export interface DeclaredPreview {
  /** The component alias; its lowercase names the preview id and the gateway instance. */
  readonly alias: string;
  /** Position in composition order: the first declared takes the focus, the tabs sort by it. */
  readonly order: number;
  readonly host: string;
  readonly port: number;
  readonly internalNetwork: string;
  /** The route the component declares (`preview_path`); absent means its application root. */
  readonly path?: string | undefined;
}
interface Deps {
  provider: Pick<
    RunnerAwareIdeProvider,
    'subscribeFrontendRuns' | 'cancelFrontendRun' | 'discoverFrontendListener'
  >;
  editor: IntegratedEditorWindow;
  gateway: EditorGatewayPort;
  probe?: (url: string, signal: AbortSignal) => Promise<boolean>;
  sleep?: (ms: number) => Promise<void>;
  attempts?: number;
  deadlineMs?: number;
  publish?: (status: PreviewStatus) => void;
  schedule?: (callback: () => void, ms: number) => () => void;
  /** Why the preview could not be shown (a stage and the error text; never a secret). */
  warn?: (message: string) => void;
}
const RECOVERY = (): string => m('frontendPreviewController.no-se-pudo-mostrar-la');
const EXIT = (): string => m('frontendPreviewController.el-frontend-se-detuvo-vuelve');

/** Read the application, not the gateway health route. Never follow an off-origin redirect. */
export async function probeFrontendApplication(url: string, signal: AbortSignal): Promise<boolean> {
  const origin = new URL(url).origin;
  let current = url;
  for (let count = 0; count < 5; count++) {
    const response = await fetch(current, {
      redirect: 'manual',
      signal,
      headers: { Accept: 'text/html' },
    });
    await response.body?.cancel();
    if (response.status >= 200 && response.status < 300) return true;
    if (response.status < 300 || response.status >= 400) return false;
    const location = response.headers.get('location');
    if (location === null) return false;
    const next = new URL(location, current);
    if (next.origin !== origin || next.username || next.password) return false;
    current = next.href;
  }
  return false;
}

/** What one entry knows about itself; the `url` never leaves main. */
type EntryState =
  | { readonly state: 'unavailable' }
  | { readonly state: 'starting' }
  | { readonly state: 'ready'; readonly url: string }
  | { readonly state: 'error'; readonly message: string };

interface Entry {
  readonly id: string;
  readonly kind: 'frontend' | 'backend';
  alias: string;
  order: number;
  generation: number;
  abort: AbortController;
  timer: (() => void) | undefined;
  route: EditorGatewayHandle | undefined;
  pending: Promise<void>;
  status: EntryState;
  /** The dev-server run a frontend entry follows; a backend entry has none. */
  run: FrontendRunSnapshot | undefined;
  /** Wakes the discovery of the followed run when its status changes. */
  readonly runChanged: Set<() => void>;
}

/** The tab order: frontends first, then backends, each by composition order. */
const byTabOrder = (a: Entry, b: Entry): number =>
  Number(a.kind === 'backend') - Number(b.kind === 'backend') || a.order - b.order;

/** Owns only frontend association and preview-role routes; it cannot stop the IDE or sibling work. */
export function createFrontendPreviewController(deps: Deps): FrontendPreviewController {
  let session: string | undefined;
  let unsubscribe: (() => void) | undefined;
  /** The dev servers of the stack, by lowercase alias: their route and their place in the order. */
  let declarations = new Map<string, FrontendDeclaration>();
  const newEntry = (id: string, kind: Entry['kind'], alias: string, order: number): Entry => ({
    id,
    kind,
    alias,
    order,
    generation: 0,
    abort: new AbortController(),
    timer: undefined,
    route: undefined,
    pending: Promise.resolve(),
    status: { state: 'unavailable' },
    run: undefined,
    runChanged: new Set(),
  });
  const entries = new Map<string, Entry>();
  const aliasOf = (id: string): string => id.slice('preview:'.length);
  // One listener discovery performs inspect, attach and identity revalidation. Docker Desktop can
  // take several seconds per daemon operation, so the outer bound must contain that full sequence.
  const deadline = deps.deadlineMs ?? 30_000;
  const probe = deps.probe ?? probeFrontendApplication;
  const sleep =
    deps.sleep ??
    ((ms) =>
      new Promise((resolve) => {
        setTimeout(resolve, ms);
      }));
  function statuses(): readonly PreviewEntryStatus[] {
    return [...entries.values()].sort(byTabOrder).flatMap((e): PreviewEntryStatus[] => {
      const s = e.status;
      if (s.state === 'unavailable') return [];
      const base = { id: e.id, alias: e.alias, kind: e.kind };
      return [
        s.state === 'error'
          ? { ...base, state: 'error', message: s.message }
          : { ...base, state: s.state },
      ];
    });
  }
  const publish = (entry: Entry, next: EntryState) => {
    entry.status = next;
    deps.publish?.({ previews: statuses() });
  };
  function setEditorStatus(
    entry: Entry,
    status: Parameters<IntegratedEditorWindow['setStatus']>[0],
    error?: string,
  ): void {
    deps.editor.setStatus(status, error, entry.id);
  }
  function removeFromEditor(entry: Entry): void {
    deps.editor.removePreview(entry.id);
  }
  const frontends = (): Entry[] => [...entries.values()].filter((e) => e.kind === 'frontend');
  const backends = (): Entry[] => [...entries.values()].filter((e) => e.kind === 'backend');
  /** The first dev server in composition order, among the declared ones and the runs seen so far. */
  function firstFrontendId(): string | undefined {
    const known = [
      ...[...declarations.values()].map((d) => ({
        id: componentPreviewId(d.alias),
        order: d.order,
      })),
      ...frontends()
        .filter((e) => e.run !== undefined)
        .map((e) => ({ id: e.id, order: e.order })),
    ];
    return known.reduce<{ id: string; order: number } | undefined>(
      (best, next) => (best === undefined || next.order < best.order ? next : best),
      undefined,
    )?.id;
  }
  function invalidate(entry: Entry): number {
    entry.generation++;
    entry.abort.abort();
    entry.abort = new AbortController();
    entry.timer?.();
    entry.timer = undefined;
    return entry.generation;
  }
  /** Resolves when the followed run reports a new status, or when the entry is invalidated. */
  function untilRunChanges(entry: Entry): Promise<void> {
    return new Promise((resolve) => {
      const signal = entry.abort.signal;
      const done = (): void => {
        entry.runChanged.delete(done);
        signal.removeEventListener('abort', done);
        resolve();
      };
      entry.runChanged.add(done);
      signal.addEventListener('abort', done, { once: true });
    });
  }
  function bounded<T>(operation: Promise<T>): Promise<T> {
    return new Promise((resolve, reject) => {
      const timeout = setTimeout(() => {
        reject(new Error('Preview operation timed out'));
      }, deadline);
      operation
        .then(resolve, reject)
        .finally(() => {
          clearTimeout(timeout);
        })
        .catch(() => undefined);
    });
  }
  function exclusive<T>(entry: Entry, operation: () => Promise<T>): Promise<T> {
    const next = entry.pending.then(operation);
    entry.pending = next.then(
      () => undefined,
      () => undefined,
    );
    return next;
  }
  function release(entry: Entry): Promise<void> {
    return exclusive(entry, async () => {
      const old = entry.route;
      entry.route = undefined;
      await bounded(old?.dispose?.() ?? Promise.resolve());
    });
  }
  /**
   * Replaces the route of an entry with a fresh gateway. `valid` is the entry's generation guard: a
   * handle that arrives after it turned false is disposed and never returned.
   */
  function install(
    entry: Entry,
    request: EditorGatewayRequest,
    valid: () => boolean,
  ): Promise<EditorGatewayHandle | undefined> {
    return exclusive(entry, async () => {
      const old = entry.route;
      entry.route = undefined;
      await bounded(old?.dispose?.() ?? Promise.resolve());
      if (!valid()) return undefined;
      let expired = false;
      const creation = deps.gateway.start(request);
      // A timed-out creation no longer owns the queue, but still owns its eventual handle.
      // Its late cleanup never reads or mutates the current route.
      void creation
        .then(async (late) => {
          if (expired) await bounded(late.dispose?.() ?? Promise.resolve());
        })
        .catch(() => undefined);
      const next = await bounded(creation).catch((error: unknown) => {
        expired = true;
        throw error;
      });
      if (!valid()) {
        await bounded(next.dispose?.() ?? Promise.resolve());
        return undefined;
      }
      entry.route = next;
      return next;
    });
  }
  function current(entry: Entry, token: number, selected: FrontendRunSnapshot): boolean {
    return (
      token === entry.generation &&
      session === selected.sessionId &&
      entry.run?.runId === selected.runId &&
      entry.run.generation === selected.generation
    );
  }
  function fail(entry: Entry, message: string): void {
    setEditorStatus(entry, 'error', message);
    publish(entry, { state: 'error', message });
  }
  /** Closes one frontend entry; `cancel` also stops the run it follows (and only that run). */
  async function teardown(entry: Entry, cancel: boolean): Promise<void> {
    const selected = entry.run;
    const token = invalidate(entry);
    entry.run = undefined;
    removeFromEditor(entry);
    publish(entry, { state: 'unavailable' });
    let confirmation = Promise.resolve();
    let unwatch: (() => void) | undefined;
    if (cancel && selected !== undefined && selected.status !== 'finished') {
      const terminal = new Promise<void>((resolve) => {
        unwatch = deps.provider.subscribeFrontendRuns(selected.sessionId, (state) => {
          if (
            state.runId === selected.runId &&
            state.generation === selected.generation &&
            state.status === 'finished'
          )
            resolve();
        });
      });
      if (deps.provider.cancelFrontendRun(selected.sessionId, selected.runId, selected.generation))
        confirmation = terminal;
    }
    try {
      await bounded(Promise.all([release(entry), confirmation]));
    } catch {
      if (token === entry.generation)
        fail(entry, m('frontendPreviewController.no-se-pudo-completar-el'));
    } finally {
      unwatch?.();
    }
  }
  /** Disposes the route and the view of one backend entry. It never cancels a run. */
  async function closeBackend(entry: Entry): Promise<void> {
    const token = invalidate(entry);
    removeFromEditor(entry);
    publish(entry, { state: 'unavailable' });
    try {
      await bounded(release(entry));
    } catch {
      if (token === entry.generation)
        fail(
          entry,
          m('frontendPreviewController.no-se-pudo-cerrar-la-vista-de-component', {
            component: entry.alias,
          }),
        );
    }
  }
  function monitor(entry: Entry, token: number, selected: FrontendRunSnapshot, url: string): void {
    if (deps.schedule === undefined || !current(entry, token, selected)) return;
    entry.timer = deps.schedule(() => {
      entry.timer = undefined;
      void bounded(probe(url, AbortSignal.any([entry.abort.signal, AbortSignal.timeout(deadline)])))
        .then(
          (ready) => {
            if (!current(entry, token, selected)) return;
            // Transport loss is not authoritative termination. Keep the page and selected tab alive.
            setEditorStatus(entry, ready ? 'available' : 'starting');
            publish(entry, ready ? { state: 'ready', url } : { state: 'starting' });
          },
          () => {
            if (current(entry, token, selected)) {
              setEditorStatus(entry, 'starting');
              publish(entry, { state: 'starting' });
            }
          },
        )
        .finally(() => {
          if (current(entry, token, selected)) monitor(entry, token, selected, url);
        });
    }, 2_000);
  }
  async function activate(
    entry: Entry,
    selected: FrontendRunSnapshot,
    token: number,
  ): Promise<void> {
    let stage = 'discovery';
    let lastError: unknown;
    try {
      let target: Awaited<ReturnType<Deps['provider']['discoverFrontendListener']>> | undefined;
      for (let attempt = 0; attempt < (deps.attempts ?? 20); attempt++) {
        if (!current(entry, token, selected)) return;
        if (entry.run?.status === 'starting') {
          // The Runner holds a run that waits for its dependencies or its container: it answers
          // "stale" until it runs. Waiting is not an attempt; the run's own change or end wakes it.
          attempt--;
          await untilRunChanges(entry);
          continue;
        }
        try {
          target = await bounded(
            deps.provider.discoverFrontendListener(
              selected.sessionId,
              selected.runId,
              selected.generation,
            ),
          );
        } catch (error) {
          /* The run may still be starting its listener. */
          lastError = error;
        }
        if (!current(entry, token, selected)) return;
        if (target !== undefined) break;
        await bounded(sleep(250));
      }
      if (target === undefined)
        throw lastError instanceof Error ? lastError : new Error('No owned listener');
      const listener = target;
      stage = 'gateway';
      const installed = await install(
        entry,
        {
          sessionId: selected.sessionId,
          upstream: { host: listener.host, port: listener.port },
          internalNetwork: listener.internalNetwork,
          preferredPort: 0,
          // One gateway and relay per component: two dev servers never replace each other's.
          instance: aliasOf(entry.id),
        },
        () => current(entry, token, selected),
      );
      if (!current(entry, token, selected) || installed === undefined) return;
      const url = `http://127.0.0.1:${String(installed.port)}/`;
      stage = 'application probe';
      let ready = false;
      for (let attempt = 0; attempt < (deps.attempts ?? 20); attempt++) {
        try {
          ready = await bounded(
            probe(url, AbortSignal.any([entry.abort.signal, AbortSignal.timeout(deadline)])),
          );
        } catch (error) {
          /* Bounded retry, never infer an exit from HTTP. */
          lastError = error;
        }
        if (!current(entry, token, selected)) return;
        if (ready) break;
        await bounded(sleep(250));
        if (!current(entry, token, selected)) return;
      }
      if (!ready)
        throw lastError instanceof Error ? lastError : new Error('Application unavailable');
      stage = 'show';
      const declaredPath = declarations.get(aliasOf(entry.id))?.path;
      const activateTab =
        firstFrontendId() === entry.id && !deps.editor.state().selected.startsWith('preview');
      await bounded(
        deps.editor.showPreview(
          {
            sessionId: selected.sessionId,
            url,
            port: installed.port,
            serverPort: listener.port,
            ...(declaredPath === undefined ? {} : { path: declaredPath }),
            tab: {
              id: entry.id,
              alias: entry.alias,
              kind: 'frontend',
              order: entry.order,
              swagger: false,
            },
          },
          // Only the first dev server takes the focus, and only while no preview tab is selected.
          activateTab,
        ),
      );
      if (!current(entry, token, selected)) return;
      setEditorStatus(entry, 'available');
      publish(entry, { state: 'ready', url });
      monitor(entry, token, selected, url);
    } catch (error) {
      if (!current(entry, token, selected)) return;
      deps.warn?.(
        `The frontend preview of run ${selected.runId} failed at ${stage}: ${error instanceof Error ? error.message : 'unknown error'}`,
      );
      invalidate(entry);
      fail(entry, RECOVERY());
      void bounded(release(entry)).catch(() => {
        if (entry.run === selected)
          fail(entry, m('frontendPreviewController.no-se-pudo-liberar-la'));
      });
    }
  }
  /** The entry of a frontend alias, created on the first run it reports. */
  function frontendEntry(alias: string): Entry {
    const id = componentPreviewId(alias);
    let entry = entries.get(id);
    if (entry === undefined) {
      entry = newEntry(id, 'frontend', alias, Number.MAX_SAFE_INTEGER);
      entries.set(id, entry);
    }
    entry.alias = alias;
    entry.order = declarations.get(aliasOf(id))?.order ?? Number.MAX_SAFE_INTEGER;
    return entry;
  }
  function receive(next: FrontendRunSnapshot): void {
    if (next.sessionId !== session) return;
    const known = entries.get(componentPreviewId(next.alias));
    const followed = known?.run;
    if (followed !== undefined && next.generation < followed.generation) return;
    if (next.intentionalStop || next.terminatedBy === 'CANCELLED') {
      if (known !== undefined && followed?.runId === next.runId) void teardown(known, false);
      return;
    }
    if (next.status === 'finished') {
      if (known === undefined || followed?.runId !== next.runId) return;
      const token = invalidate(known);
      known.run = next;
      fail(known, EXIT());
      void bounded(release(known)).catch(() => {
        if (token === known.generation) fail(known, RECOVERY());
      });
      return;
    }
    if (
      known !== undefined &&
      followed?.runId === next.runId &&
      followed.generation === next.generation
    ) {
      // Same run: only its status moved (starting -> running). Keep the attempt going.
      known.run = next;
      for (const wake of [...known.runChanged]) wake();
      return;
    }
    const entry = frontendEntry(next.alias);
    const token = invalidate(entry);
    entry.run = next;
    setEditorStatus(entry, 'starting');
    publish(entry, { state: 'starting' });
    void activate(entry, next, token);
  }
  /**
   * A component with no run of its own (a Spring backend) has no snapshot to wait for: the route goes
   * straight to its own gateway instance once the composition says the component is ready. It is
   * never monitored: the composition owns the component's lifecycle, not this window.
   */
  async function declared(id: string, target: DeclaredPreview, first: boolean): Promise<void> {
    const key = componentPreviewId(target.alias);
    let existing = entries.get(key);
    if (existing === undefined) {
      existing = newEntry(key, 'backend', target.alias, target.order);
      entries.set(key, existing);
    }
    const own = existing;
    own.alias = target.alias;
    own.order = target.order;
    const token = invalidate(own);
    const valid = () => token === own.generation;
    setEditorStatus(own, 'starting');
    publish(own, { state: 'starting' });
    let stage = 'gateway';
    try {
      const installed = await install(
        own,
        {
          sessionId: id,
          upstream: { host: target.host, port: target.port },
          internalNetwork: target.internalNetwork,
          preferredPort: 0,
          instance: target.alias.toLowerCase(),
        },
        valid,
      );
      if (!valid() || installed === undefined) return;
      const origin = `http://127.0.0.1:${String(installed.port)}`;
      const url = `${origin}/`;
      const page = `${origin}${target.path ?? '/'}`;
      stage = 'application probe';
      let ready = false;
      for (let attempt = 0; attempt < (deps.attempts ?? 20); attempt++) {
        if (!valid()) return;
        try {
          ready = await bounded(
            probe(page, AbortSignal.any([own.abort.signal, AbortSignal.timeout(deadline)])),
          );
        } catch {
          /* The component may still be settling; the composition says it is ready, the page may lag. */
        }
        if (!valid()) return;
        if (ready) break;
        await bounded(sleep(250));
      }
      if (!ready) throw new Error('Application unavailable');
      stage = 'show';
      // The frontend selects itself at readiness; among backends only the first declared takes the
      // focus, and only while no frontend entry exists and no preview tab is already selected.
      const activateTab =
        first &&
        !frontends().some((e) => e.run !== undefined) &&
        !deps.editor.state().selected.startsWith('preview');
      await bounded(
        deps.editor.showPreview(
          {
            sessionId: id,
            url,
            port: installed.port,
            ...(target.path === undefined ? {} : { path: target.path }),
            tab: {
              id: own.id,
              alias: target.alias,
              kind: 'backend',
              order: target.order,
              swagger: /swagger/i.test(target.path ?? ''),
            },
          },
          activateTab,
        ),
      );
      if (!valid()) return;
      setEditorStatus(own, 'available');
      publish(own, { state: 'ready', url });
    } catch (error) {
      if (!valid()) return;
      deps.warn?.(
        `The preview of component ${target.alias} failed at ${stage}: ${error instanceof Error ? error.message : 'unknown error'}`,
      );
      invalidate(own);
      fail(
        own,
        m('frontendPreviewController.no-se-pudo-mostrar-la-vista-de-component', {
          component: target.alias,
        }),
      );
      void bounded(release(own)).catch(() => {
        if (own.status.state === 'error')
          fail(own, m('frontendPreviewController.no-se-pudo-liberar-la'));
      });
    }
  }
  async function closeDeclared(): Promise<void> {
    await Promise.all(
      backends()
        .filter((e) => e.status.state !== 'unavailable' || e.route !== undefined)
        .map(closeBackend),
    );
  }
  return {
    statuses,
    async showDeclared(targets) {
      const id = session;
      if (id === undefined || targets.length === 0) return;
      const first = targets.reduce((a, b) => (b.order < a.order ? b : a));
      await Promise.all(targets.map((target) => declared(id, target, target === first)));
    },
    start(id, list = []) {
      declarations = new Map(list.map((d) => [d.alias.toLowerCase(), d]));
      // Focusing an existing editor must not invalidate its live page or lifecycle observers.
      if (session === id && unsubscribe !== undefined) {
        for (const entry of frontends())
          entry.order = declarations.get(aliasOf(entry.id))?.order ?? entry.order;
        return;
      }
      unsubscribe?.();
      session = id;
      // Previews of another session never outlive it.
      for (const entry of entries.values()) {
        invalidate(entry);
        entry.run = undefined;
        removeFromEditor(entry);
        void bounded(release(entry)).catch(() => undefined);
        entries.delete(entry.id);
      }
      // Replay must be registered before provider startup can produce a terminal result.
      unsubscribe = deps.provider.subscribeFrontendRuns(id, receive);
    },
    async closePreview(id) {
      const entry = entries.get(id);
      if (entry === undefined) return;
      if (entry.kind === 'frontend') return teardown(entry, true);
      await closeBackend(entry);
    },
    closeDeclared,
    async stop() {
      unsubscribe?.();
      unsubscribe = undefined;
      session = undefined;
      await Promise.all([...frontends().map((entry) => teardown(entry, true)), closeDeclared()]);
    },
  };
}
