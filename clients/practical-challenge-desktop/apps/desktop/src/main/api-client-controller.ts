import { createHash } from 'node:crypto';
import type { EditorGatewayHandle, EditorGatewayPort } from '@tpi/core';
import {
  noDocumentDiscovery,
  refusedApiResponse,
  type ApiDiscovery,
  type ApiEndpoint,
  type ApiListenerChoice,
  type ApiPair,
  type ApiReadiness,
  type ApiResponse,
  type ApiState,
  type ApiStatus,
  type ApiTarget,
} from '../shared/api';
import { MAX_RESPONSE_BODY_BYTES, buildUrl, capUtf8, validateRequest } from './api-request-policy';
import { discoverEndpoints } from './openapi-discovery';
import { httpRequest, type ApiHttp } from './api-http';
import { backendsOf, type ApiAssociation, type ApiTargetSpec } from './api-target';
import type { ApiBackendProbe, BackendListener } from './api-backend-probe';
import { mergeEndpoints } from './api-endpoint-merge';
import type { ScannedRoute, SourceFile } from './api-scanner/route-types';
import type { RouteScanner } from './api-scanner/scanner';
import type { ApiSourceReader } from './api-source-reader';

/**
 * Controller hermano del de la vista previa. Deriva los destinos únicamente de la asociación activa y de
 * lo que hace el programa del alumno (el puerto que el stack declara o los puertos en los que escucha);
 * cada backend tiene su propia ruta con rol `api` (un gateway por componente cuando hay varios) sin tocar
 * la de la vista previa ni la del editor. Nunca arranca ni detiene procesos del alumno: sólo observa.
 */
export interface ApiClientController {
  /** `undefined` desasocia (cierra las rutas api); un valor nuevo invalida la generación anterior. */
  setAssociation(target: ApiAssociation | undefined): void;
  /** Teardown idempotente: sesión cerrada, entrega o salida de la app. */
  stop(): Promise<void>;
  status(): ApiStatus;
  /** Refresca el discovery y devuelve el resultado del destino elegido (modo manual si no hay documento). */
  endpoints(): Promise<ApiDiscovery>;
  /** Valida con la política, envía por loopback al destino y devuelve la respuesta como datos. */
  send(request: unknown): Promise<ApiResponse>;
  /** Cancela el request en vuelo, si lo hay. */
  cancel(): void;
  /** Elige entre varios listeners de un destino; el id viene del renderer y sólo vale si se ofreció. */
  choose(id: unknown): Promise<void>;
  /** Elige el backend al que va la pestaña; el id viene del renderer y sólo vale si es un backend del desafío. */
  select(id: unknown): Promise<void>;
  /**
   * La pestaña API se ve (o dejó de verse). Con la pestaña cerrada el ciclo corre despacio, porque cada
   * ciclo ejecuta comandos en los contenedores; al abrirla corre un ciclo en el acto.
   */
  setVisible(visible: boolean): void;
}

export interface ApiClientDeps {
  /** Gateway ya ligado al rol `api` (instancia propia, aislada de editor y preview). */
  readonly gateway: Pick<EditorGatewayPort, 'start'>;
  /** Transporte para send y discovery; por defecto `httpRequest` (fetch acotado). */
  readonly request?: ApiHttp;
  /** Readiness del backend; por defecto un GET a la raíz vía `request`. */
  readonly probe?: (url: string, signal: AbortSignal) => Promise<boolean>;
  /** Dónde escucha el programa del alumno; sin esto sólo se usa el puerto declarado. */
  readonly backend?: ApiBackendProbe;
  /** El código del alumno y el escáner que lo lee: sin ellos la lista sale sólo del OpenAPI. */
  readonly sources?: ApiSourceReader;
  readonly scanner?: RouteScanner;
  readonly schedule?: (callback: () => void, ms: number) => () => void;
  readonly publish?: (state: ApiState) => void;
  readonly now?: () => number;
  readonly deadlineMs?: number;
  readonly probeIntervalMs?: number;
  /** Cadencia del ciclo mientras la pestaña no se ve; por defecto 10 s. */
  readonly idleIntervalMs?: number;
  /** Rutas extra de OpenAPI, probadas después de las conocidas (la que declara el componente va antes). */
  readonly discoveryCandidates?: readonly string[];
}

interface RouteTarget {
  readonly host: string;
  readonly port: number;
}

interface Decision {
  readonly target?: RouteTarget;
  readonly choices?: readonly BackendListener[];
}

/** Todo lo que el controller sabe de un backend mientras corre: su ruta, su estado y su lista de endpoints. */
interface Runtime {
  readonly spec: ApiTargetSpec;
  route: EditorGatewayHandle | undefined;
  routeTarget: RouteTarget | undefined;
  origin: string;
  readiness: ApiReadiness;
  /** Las dos fuentes de la lista: el OpenAPI del backend que corre y las rutas del código. */
  openapi: { source: string; endpoints: readonly ApiEndpoint[] } | undefined;
  openapiStale: boolean;
  discovery: ApiDiscovery;
  choices: readonly ApiListenerChoice[];
  chosenId: string | undefined;
  failures: number;
}

const MAX_RETRY_MS = 10_000;
/** Cadencia del ciclo con la pestaña cerrada: nada que mostrar justifica un comando cada 2 s. */
const IDLE_INTERVAL_MS = 10_000;
/** Plazo de un sondeo de readiness: más corto que el de un request del alumno. */
const PROBE_TIMEOUT_MS = 5_000;
/** Carpeta raíz de los componentes dentro del workspace. */
const WORKSPACE = '/workspace';

/** El body es JSON: sin Content-Type, fetch lo manda como text/plain y los frameworks lo rechazan. */
function withJsonContentType(headers: readonly ApiPair[]): readonly ApiPair[] {
  const declared = headers.some((pair) => pair.name.toLowerCase() === 'content-type');
  return declared ? headers : [...headers, { name: 'Content-Type', value: 'application/json' }];
}

/**
 * El gateway sigue en pie aunque el backend del alumno esté apagado: en ese caso contesta 502 con este
 * texto. Eso no es una respuesta del backend, así que no cuenta como "backend vivo".
 */
const GATEWAY_DOWN_BODY = 'The editor is not answering.';
function gatewayCannotReach(response: { status: number; body: string }): boolean {
  return (
    (response.status === 502 || response.status === 504) &&
    response.body.startsWith(GATEWAY_DOWN_BODY)
  );
}

/**
 * A qué puerto ir con un componente. Con puerto declarado (v2) y sin listeners visibles, o con uno
 * escuchando ahí, se usa el declarado. Si el declarado no escucha pero otro puerto del MISMO componente sí,
 * o no hay puerto declarado (v1), manda lo que el programa hace: un único listener ⇒ ese; varios ⇒ falla
 * cerrado hasta que el alumno elija uno. Los listeners son siempre los del contenedor de este componente
 * (se reconocen por su alias), así que un backend nunca termina apuntando al puerto de otro.
 */
function decide(
  spec: ApiTargetSpec,
  listeners: readonly BackendListener[],
  chosenId: string | undefined,
): Decision {
  const declared = spec.declared;
  const declaredListens = declared !== undefined && listeners.some((l) => l.port === declared.port);
  if (declared !== undefined && (listeners.length === 0 || declaredListens)) {
    return { target: { host: declared.host, port: declared.port } };
  }
  const [only] = listeners;
  if (only === undefined) return {};
  if (listeners.length === 1) return { target: { host: only.host, port: only.port } };
  const chosen = listeners.find((listener) => listener.id === chosenId);
  return chosen === undefined
    ? { choices: listeners }
    : { target: { host: chosen.host, port: chosen.port }, choices: listeners };
}

/** Clave opaca del intento: el renderer guarda sus colecciones bajo ella y nunca ve el id real. */
function scopeOf(association: ApiAssociation): string {
  return createHash('sha256')
    .update(association.attemptKey ?? association.sessionId)
    .digest('hex')
    .slice(0, 16);
}

/**
 * Los archivos que son de un componente: los que están bajo su carpeta del workspace. Con varios backends la
 * carpeta tiene que poder aislarse: una que no se puede (v1, `/workspace`) no le da archivos a ninguno, porque
 * devolver el workspace entero le atribuiría a cada backend los endpoints del otro.
 */
function filesOf(spec: ApiTargetSpec, files: readonly SourceFile[]): readonly SourceFile[] {
  const root = spec.workdir.startsWith(`${WORKSPACE}/`)
    ? `${spec.workdir.slice(WORKSPACE.length + 1).replace(/\/+$/, '')}/`
    : '';
  return root === '' ? [] : files.filter((file) => file.path.startsWith(root));
}

export function createApiClientController(deps: ApiClientDeps): ApiClientController {
  const request = deps.request ?? httpRequest;
  const probe =
    deps.probe ??
    ((url: string, signal: AbortSignal): Promise<boolean> =>
      request(url, {
        method: 'GET',
        headers: [],
        body: null,
        signal: AbortSignal.any([signal, AbortSignal.timeout(PROBE_TIMEOUT_MS)]),
      }).then((response) => !gatewayCannotReach(response)));
  const now = deps.now ?? (() => Date.now());
  const deadline = deps.deadlineMs ?? 30_000;
  const interval = deps.probeIntervalMs ?? 2_000;
  const idleInterval = deps.idleIntervalMs ?? IDLE_INTERVAL_MS;

  let association: ApiAssociation | undefined;
  let generation = 0;
  let runtimes = new Map<string, Runtime>();
  /** El backend que el alumno eligió; con un solo backend no hace falta elegir. */
  let chosenTarget: string | undefined;
  // El código del alumno se lee una vez para todos los componentes; cada uno recibe sus rutas.
  let scanned = new Map<string, readonly ScannedRoute[]>();
  // Archivos que el escáner no pudo leer, por componente: el total no dice de quién es el archivo.
  let skippedByComponent = new Map<string, number>();
  let sourceSignature: string | undefined;
  let visible = false;
  // Un ciclo nuevo (al abrir la pestaña) reemplaza al anterior: el viejo no vuelve a programarse.
  let loop = 0;
  let abort = new AbortController();
  let timer: (() => void) | undefined;
  let sendAbort: AbortController | undefined;
  let routeChain: Promise<void> = Promise.resolve();
  let reconcileChain: Promise<void> = Promise.resolve();
  let published = '';

  const multi = (): boolean => association !== undefined && backendsOf(association).length > 1;

  /** El destino al que va la pestaña: el único backend, o el que el alumno eligió. */
  function selectedId(): string | undefined {
    if (association === undefined) return undefined;
    const backends = backendsOf(association);
    if (backends.length === 1) return backends[0]?.id;
    return backends.some((spec) => spec.id === chosenTarget) ? chosenTarget : undefined;
  }

  function selectedRuntime(): Runtime | undefined {
    const id = selectedId();
    return id === undefined ? undefined : runtimes.get(id);
  }

  function runtimeFor(spec: ApiTargetSpec): Runtime {
    return {
      spec,
      route: undefined,
      routeTarget: undefined,
      origin: '',
      readiness: spec.declared === undefined ? 'no-server' : 'waiting-backend',
      openapi: undefined,
      openapiStale: false,
      discovery: noDocumentDiscovery(),
      choices: [],
      chosenId: undefined,
      failures: 0,
    };
  }

  /** La lista que ve el alumno de un backend: el OpenAPI fusionado con su código, sólo el código, o nada. */
  function combine(runtime: Runtime): ApiDiscovery {
    const label = multi() ? runtime.spec.id : undefined;
    const tag = (endpoints: readonly ApiEndpoint[]): readonly ApiEndpoint[] =>
      label === undefined
        ? endpoints
        : endpoints.map((endpoint) => ({ ...endpoint, component: label }));
    const endpoints = tag(
      mergeEndpoints(runtime.openapi?.endpoints, scanned.get(runtime.spec.id) ?? []),
    );
    if (endpoints.length === 0) return noDocumentDiscovery();
    const skipped = skippedByComponent.get(runtime.spec.id) ?? 0;
    const extra = skipped > 0 ? { skipped } : {};
    return runtime.openapi === undefined
      ? { kind: 'code', endpoints, ...extra }
      : { kind: 'document', source: runtime.openapi.source, endpoints, ...extra };
  }

  function targetOf(runtime: Runtime): ApiTarget {
    const { spec } = runtime;
    const port = runtime.routeTarget?.port ?? spec.declared?.port;
    return {
      id: spec.id,
      name: spec.name,
      role: 'backend',
      ...(spec.language === undefined ? {} : { language: spec.language }),
      ...(spec.framework === undefined ? {} : { framework: spec.framework }),
      state: runtime.readiness,
      selectable: true,
      ...(port === undefined ? {} : { port }),
    };
  }

  function frontendTarget(spec: ApiTargetSpec): ApiTarget {
    return {
      id: spec.id,
      name: spec.name,
      role: 'frontend',
      ...(spec.language === undefined ? {} : { language: spec.language }),
      ...(spec.framework === undefined ? {} : { framework: spec.framework }),
      state: 'idle',
      selectable: false,
      disabledReason: 'no-api',
    };
  }

  function snapshot(): ApiState {
    const current = association;
    const selected = selectedRuntime();
    const choices = selected?.choices ?? [];
    return {
      status: {
        state: selected?.readiness ?? 'idle',
        available: current !== undefined,
        targets:
          current === undefined
            ? []
            : current.targets.map((spec) => {
                const runtime = runtimes.get(spec.id);
                return spec.role === 'backend' && runtime !== undefined
                  ? targetOf(runtime)
                  : frontendTarget(spec);
              }),
        ...(selected === undefined ? {} : { selected: selected.spec.id }),
        ...(choices.length > 1 ? { choices } : {}),
        ...(current === undefined ? {} : { scope: scopeOf(current) }),
      },
      discovery: selected?.discovery ?? noDocumentDiscovery(),
    };
  }

  /** Publica sólo cuando algo cambió: el renderer no se redibuja en cada ciclo. */
  function publish(): void {
    const state = snapshot();
    const serialized = JSON.stringify(state);
    if (serialized === published) return;
    published = serialized;
    deps.publish?.(state);
  }

  /** Un cambio de generación aborta probes y requests en vuelo y cancela el ciclo. */
  function invalidate(): number {
    generation += 1;
    abort.abort();
    abort = new AbortController();
    timer?.();
    timer = undefined;
    return generation;
  }

  function bounded<T>(operation: Promise<T>): Promise<T> {
    return new Promise<T>((resolve, reject) => {
      const timeout = setTimeout(() => {
        reject(new Error('API operation timed out'));
      }, deadline);
      operation
        .then(resolve, reject)
        .finally(() => {
          clearTimeout(timeout);
        })
        .catch(() => undefined);
    });
  }

  function serial<T>(chain: 'route' | 'reconcile', operation: () => Promise<T>): Promise<T> {
    const previous = chain === 'route' ? routeChain : reconcileChain;
    const next = previous.then(operation);
    const settled = next.then(
      () => undefined,
      () => undefined,
    );
    if (chain === 'route') routeChain = settled;
    else reconcileChain = settled;
    return next;
  }

  /**
   * Suelta la ruta vigente de un backend al instante (así nadie la reutiliza) y la cierra en orden. Libera
   * únicamente las rutas de este controller; jamás la de la vista previa ni la del editor.
   */
  function release(runtime: Runtime): Promise<void> {
    const old = runtime.route;
    runtime.route = undefined;
    runtime.routeTarget = undefined;
    runtime.origin = '';
    return serial('route', async () => {
      await bounded(old?.dispose?.() ?? Promise.resolve());
    });
  }

  function releaseAll(): Promise<void> {
    return Promise.all([...runtimes.values()].map(release)).then(() => undefined);
  }

  async function openRoute(
    token: number,
    selected: ApiAssociation,
    runtime: Runtime,
    target: RouteTarget,
  ): Promise<void> {
    await serial('route', async () => {
      const old = runtime.route;
      runtime.route = undefined;
      runtime.routeTarget = undefined;
      runtime.origin = '';
      await bounded(old?.dispose?.() ?? Promise.resolve());
      if (token !== generation) return;
      let expired = false;
      const creation = deps.gateway.start({
        sessionId: selected.sessionId,
        upstream: { host: target.host, port: target.port },
        internalNetwork: selected.internalNetwork,
        preferredPort: 0,
        // Con varios backends cada uno tiene su gateway; con uno solo, el de siempre (mismo nombre).
        ...(multi() ? { instance: runtime.spec.id.toLowerCase() } : {}),
      });
      // Una creación que venció ya no es la ruta vigente: su handle tardío se libera aparte.
      void creation
        .then(async (late) => {
          if (expired) await bounded(late.dispose?.() ?? Promise.resolve());
        })
        .catch(() => undefined);
      const next = await bounded(creation).catch((error: unknown) => {
        expired = true;
        throw error;
      });
      if (token !== generation) {
        await bounded(next.dispose?.() ?? Promise.resolve());
        return;
      }
      runtime.route = next;
      runtime.routeTarget = target;
      runtime.origin = `http://127.0.0.1:${String(next.port)}`;
    });
  }

  async function fetchDoc(
    token: number,
    runtime: Runtime,
    path: string,
  ): Promise<string | undefined> {
    if (token !== generation || runtime.origin === '') return undefined;
    try {
      const response = await request(`${runtime.origin}${path}`, {
        method: 'GET',
        headers: [],
        body: null,
        signal: abort.signal,
      });
      if (token !== generation) return undefined;
      if (response.status < 200 || response.status >= 300) return undefined;
      return response.body;
    } catch {
      return undefined;
    }
  }

  /** Sin backend que responda no hay OpenAPI vigente; el código sigue siendo una fuente. */
  function clearPublished(runtime: Runtime): void {
    runtime.openapi = undefined;
    runtime.openapiStale = true;
    runtime.discovery = combine(runtime);
  }

  async function refreshEndpoints(token: number, runtime: Runtime): Promise<void> {
    // La ruta que el componente declara (`api.openapi_path`) se prueba primero; las conocidas y las extra
    // van después, como respaldo.
    const declared = runtime.spec.openapiPath;
    const result = await discoverEndpoints(
      (path) => fetchDoc(token, runtime, path),
      deps.discoveryCandidates ?? [],
      declared === undefined ? [] : [declared],
    );
    if (token !== generation) return;
    runtime.openapi =
      result.kind === 'document'
        ? { source: result.source, endpoints: result.endpoints }
        : undefined;
    runtime.openapiStale = false;
    runtime.discovery = combine(runtime);
  }

  /**
   * Lee el código del alumno y lo escanea cuando cambió desde la última vez (o siempre con `force`). Con
   * varios backends cada uno recibe sólo los archivos de su carpeta; los backends Node no tienen escáner
   * de rutas (sólo OpenAPI y modo manual). Un cambio marca el OpenAPI como viejo.
   */
  async function scanSources(
    token: number,
    selected: ApiAssociation,
    force: boolean,
  ): Promise<void> {
    const { sources, scanner } = deps;
    if (sources === undefined || scanner === undefined) return;
    const scope = { sessionId: selected.sessionId };
    const signature = await bounded(sources.signature(scope)).catch(() => undefined);
    if (token !== generation || signature === undefined) return;
    if (!force && signature === sourceSignature) return;
    const files = await bounded(sources.read(scope)).catch(() => undefined);
    if (token !== generation || files === undefined) return;
    const next = new Map<string, readonly ScannedRoute[]>();
    const nextSkipped = new Map<string, number>();
    const backends = backendsOf(selected);
    for (const spec of backends) {
      if (spec.language === 'node') continue;
      const own = backends.length === 1 ? files : filesOf(spec, files);
      const result = await bounded(scanner.scan(own)).catch(() => undefined);
      if (token !== generation || result === undefined) return;
      next.set(spec.id, result.routes);
      nextSkipped.set(spec.id, result.skipped.length);
    }
    sourceSignature = signature;
    scanned = next;
    skippedByComponent = nextSkipped;
    for (const runtime of runtimes.values()) {
      runtime.openapiStale = true;
      runtime.discovery = combine(runtime);
    }
    publish();
  }

  async function listenersOf(
    selected: ApiAssociation,
    spec: ApiTargetSpec,
  ): Promise<readonly BackendListener[]> {
    if (deps.backend === undefined) return [];
    try {
      return await bounded(
        deps.backend.listeners({
          sessionId: selected.sessionId,
          internalNetwork: selected.internalNetwork,
          alias: spec.id,
          image: spec.image,
          matchByImage: backendsOf(selected).length === 1,
          excludedPorts: spec.excludedPorts,
        }),
      );
    } catch {
      return [];
    }
  }

  /** Sin destino: se libera la ruta y se vuelve a "sin servidor" sin cerrar la pestaña. */
  async function withoutTarget(token: number, runtime: Runtime): Promise<void> {
    await release(runtime);
    if (token !== generation) return;
    runtime.readiness = runtime.spec.declared === undefined ? 'no-server' : 'waiting-backend';
    clearPublished(runtime);
    publish();
  }

  async function probeBackend(token: number, runtime: Runtime): Promise<void> {
    let reachable = false;
    try {
      reachable = await bounded(probe(`${runtime.origin}/`, abort.signal));
    } catch {
      /* El backend todavía no responde. */
    }
    if (token !== generation) return;
    if (reachable) {
      if (runtime.readiness !== 'ready' || runtime.openapiStale)
        await refreshEndpoints(token, runtime);
      if (token !== generation) return;
      runtime.readiness = 'ready';
    } else {
      runtime.readiness = runtime.spec.declared === undefined ? 'connecting' : 'waiting-backend';
      clearPublished(runtime);
    }
    publish();
  }

  /** Un ciclo de un backend: dónde escucha su programa, la ruta hacia ahí y si responde. */
  async function reconcileOne(
    token: number,
    selected: ApiAssociation,
    runtime: Runtime,
  ): Promise<void> {
    const listeners = await listenersOf(selected, runtime.spec);
    if (token !== generation) return;
    const decision = decide(runtime.spec, listeners, runtime.chosenId);
    runtime.choices = (decision.choices ?? []).map(({ id, port }) => ({ id, port }));
    const target = decision.target;
    if (target === undefined) {
      await withoutTarget(token, runtime);
      return;
    }
    if (runtime.routeTarget?.host !== target.host || runtime.routeTarget.port !== target.port) {
      runtime.readiness = 'connecting';
      clearPublished(runtime);
      publish();
      try {
        await openRoute(token, selected, runtime, target);
        runtime.failures = 0;
      } catch {
        // La red interna del toolchain la crea el Runner con la primera ejecución: hasta entonces
        // la ruta no se puede crear. No es un error del alumno: se espera y se reintenta.
        if (token !== generation) return;
        runtime.failures += 1;
        runtime.readiness = runtime.spec.declared === undefined ? 'connecting' : 'waiting-backend';
        publish();
        return;
      }
    }
    if (runtime.route === undefined) return;
    await probeBackend(token, runtime);
  }

  /** Un ciclo: el código del alumno una vez y después cada backend, uno no frena a otro. */
  async function reconcile(token: number): Promise<void> {
    const selected = association;
    if (selected === undefined || token !== generation) return;
    await scanSources(token, selected, false);
    if (token !== generation) return;
    await Promise.all(
      [...runtimes.values()].map((runtime) =>
        reconcileOne(token, selected, runtime).catch(() => undefined),
      ),
    );
  }

  function failures(): number {
    return Math.max(0, ...[...runtimes.values()].map((runtime) => runtime.failures));
  }

  function nextDelay(): number {
    const base = visible ? interval : idleInterval;
    const count = failures();
    return count === 0 ? base : Math.min(base * 2 ** Math.min(count, 4), MAX_RETRY_MS);
  }

  function scheduleNext(token: number, mine: number): void {
    if (deps.schedule === undefined || token !== generation || mine !== loop) return;
    timer = deps.schedule(() => {
      timer = undefined;
      void tick(token, mine);
    }, nextDelay());
  }

  async function tick(token: number, mine: number): Promise<void> {
    try {
      await serial('reconcile', () => bounded(reconcile(token)));
    } catch {
      /* Un ciclo fallido no corta el siguiente. */
    }
    scheduleNext(token, mine);
  }

  function resetSources(): void {
    scanned = new Map();
    skippedByComponent = new Map();
    sourceSignature = undefined;
  }

  async function teardown(): Promise<void> {
    invalidate();
    const closing = releaseAll();
    association = undefined;
    runtimes = new Map();
    chosenTarget = undefined;
    resetSources();
    publish();
    await closing;
  }

  /** Mismo desafío, mismos componentes: lo que se compara es lo que define destinos y rutas. */
  function sameAssociation(a: ApiAssociation, b: ApiAssociation): boolean {
    const shape = (value: ApiAssociation): string =>
      JSON.stringify([
        value.sessionId,
        value.attemptKey,
        value.internalNetwork,
        value.targets.map((spec) => [spec.id, spec.name, spec.role, spec.language, spec.declared]),
      ]);
    return shape(a) === shape(b);
  }

  return {
    setAssociation(target) {
      const current = association;
      if (target !== undefined && current !== undefined && sameAssociation(target, current)) return;
      if (target === undefined) {
        if (current !== undefined) void teardown();
        return;
      }
      const token = invalidate();
      // La ruta de la asociación anterior no se reutiliza aunque el destino coincida.
      void releaseAll().catch(() => undefined);
      association = target;
      runtimes = new Map(backendsOf(target).map((spec) => [spec.id, runtimeFor(spec)]));
      chosenTarget = undefined;
      resetSources();
      publish();
      loop += 1;
      void tick(token, loop);
    },
    stop: teardown,
    status: (): ApiStatus => snapshot().status,
    async endpoints() {
      const token = generation;
      const current = association;
      await serial('reconcile', async () => {
        if (current !== undefined) await scanSources(token, current, true);
        if (token !== generation) return;
        await Promise.all(
          [...runtimes.values()]
            .filter((runtime) => runtime.origin !== '')
            .map((runtime) => refreshEndpoints(token, runtime)),
        );
      }).catch(() => undefined);
      if (token === generation) publish();
      return selectedRuntime()?.discovery ?? noDocumentDiscovery();
    },
    async send(raw) {
      const validated = validateRequest(raw);
      if (!validated.ok) return refusedApiResponse(validated.error);
      const id = validated.request.target ?? selectedId();
      const runtime = id === undefined ? undefined : runtimes.get(id);
      if (runtime === undefined) {
        // Un destino que el renderer nombró y no existe es un request inválido; sin ninguno elegido
        // entre varios backends se pide elegir; con un solo backend sigue siendo "sin backend", como siempre.
        if (validated.request.target !== undefined) return refusedApiResponse('invalid-target');
        return refusedApiResponse(multi() ? 'no-target' : 'no-backend');
      }
      if (runtime.origin === '' || runtime.route === undefined)
        return refusedApiResponse('no-backend');
      let url: string;
      try {
        url = buildUrl(runtime.origin, validated.request);
      } catch {
        return refusedApiResponse('invalid-url');
      }
      const controller = new AbortController();
      sendAbort = controller;
      const signal = AbortSignal.any([abort.signal, controller.signal]);
      const start = now();
      const withBody =
        validated.request.method !== 'GET' &&
        validated.request.method !== 'HEAD' &&
        validated.request.body !== '';
      try {
        const response = await request(url, {
          method: validated.request.method,
          headers: withBody
            ? withJsonContentType(validated.request.headers)
            : validated.request.headers,
          body: withBody ? validated.request.body : null,
          signal,
        });
        if (gatewayCannotReach(response)) return refusedApiResponse('backend-unreachable');
        const capped = capUtf8(response.body, MAX_RESPONSE_BODY_BYTES);
        return {
          ok: true,
          status: response.status,
          statusText: response.statusText,
          elapsedMs: now() - start,
          headers: response.headers,
          body: capped.body,
          truncated: response.truncated || capped.truncated,
        };
      } catch {
        return refusedApiResponse('network-error');
      } finally {
        if (sendAbort === controller) sendAbort = undefined;
      }
    },
    cancel() {
      sendAbort?.abort();
    },
    setVisible(next) {
      if (next === visible) return;
      visible = next;
      if (!next || association === undefined) return;
      // Al abrir la pestaña se corre un ciclo ya, sin esperar el plazo lento, y sólo queda uno en pie.
      loop += 1;
      timer?.();
      timer = undefined;
      void tick(generation, loop);
    },
    async choose(id) {
      if (typeof id !== 'string') return;
      const owner = [...runtimes.values()].find((runtime) =>
        runtime.choices.some((choice) => choice.id === id),
      );
      if (owner === undefined) return;
      owner.chosenId = id;
      const token = generation;
      const current = association;
      if (current === undefined) return;
      await serial('reconcile', () => bounded(reconcileOne(token, current, owner))).catch(
        () => undefined,
      );
    },
    select(id) {
      const current = association;
      if (current === undefined || typeof id !== 'string') return Promise.resolve();
      if (!backendsOf(current).some((spec) => spec.id === id)) return Promise.resolve();
      chosenTarget = id;
      publish();
      return Promise.resolve();
    },
  };
}
