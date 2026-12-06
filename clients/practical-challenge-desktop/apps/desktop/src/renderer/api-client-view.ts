import { onLocaleChange, t, type MessageKey } from './i18n';
import type { EditorShellApiClient } from '../preload/editor-shell';
import {
  API_METHODS,
  type ApiDiscovery,
  type ApiEndpoint,
  type ApiLanguage,
  type ApiListenerChoice,
  type ApiMethod,
  type ApiPair,
  type ApiParameter,
  type ApiRequest,
  type ApiResponse,
  type ApiState,
  type ApiStatus,
  type ApiTarget,
} from '../shared/api';
import { REDACTED, toCurl } from './api-tools/curl';
import { errorKey } from './api-tools/errors';
import type { SavedRequest } from './api-tools/store';
import { mountApiTools, type CurrentRequest } from './api-tools/tools-panel';

export interface ApiClientView {
  dispose(): void;
}

const noopView: ApiClientView = { dispose: () => undefined };

/** Ejemplos mínimos de un servidor con `GET /ping`, para el alumno que todavía no tiene ninguno. */
const EXAMPLES: Readonly<Record<ApiLanguage, string>> = {
  java: [
    'HttpServer server = HttpServer.create(new InetSocketAddress(8080), 0);',
    'server.createContext("/ping", exchange -> {',
    '    byte[] body = "pong".getBytes();',
    '    exchange.sendResponseHeaders(200, body.length);',
    '    exchange.getResponseBody().write(body);',
    '    exchange.close();',
    '});',
    'server.start();',
  ].join('\n'),
  csharp: [
    '// Minimal API (proyecto con Microsoft.NET.Sdk.Web)',
    'var app = WebApplication.CreateBuilder(args).Build();',
    'app.MapGet("/ping", () => "pong");',
    'app.Run("http://0.0.0.0:8080");',
    '',
    '// o con HttpListener',
    'var listener = new HttpListener();',
    'listener.Prefixes.Add("http://+:8080/");',
    'listener.Start();',
    'while (true)',
    '{',
    '    var context = listener.GetContext();',
    '    if (context.Request.Url?.AbsolutePath == "/ping")',
    '    {',
    '        context.Response.OutputStream.Write("pong"u8);',
    '    }',
    '    context.Response.Close();',
    '}',
  ].join('\n'),
  node: [
    "import { createServer } from 'node:http';",
    '',
    'createServer((request, response) => {',
    "  if (request.url === '/ping') {",
    "    response.end('pong');",
    '    return;',
    '  }',
    '  response.statusCode = 404;',
    '  response.end();',
    '}).listen(8080);',
  ].join('\n'),
};
const LANGUAGE_KEYS: Readonly<Record<ApiLanguage, MessageKey>> = {
  java: 'api.language.java',
  csharp: 'api.language.csharp',
  node: 'api.language.node',
};
const BODY_METHODS: readonly ApiMethod[] = ['POST', 'PUT', 'PATCH'];
const JSON_TOKEN =
  /("(?:\\.|[^"\\])*"(\s*:)?|\b(?:true|false|null)\b|-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)/g;

const hasBody = (method: ApiMethod): boolean => BODY_METHODS.includes(method);

function prettyJson(text: string): string {
  try {
    return JSON.stringify(JSON.parse(text) as unknown, null, 2);
  } catch {
    return text;
  }
}

function formatSize(text: string): string {
  const bytes = new TextEncoder().encode(text).length;
  return bytes < 1024 ? `${String(bytes)} B` : `${(bytes / 1024).toFixed(1)} KB`;
}

const statusKind = (status: number): 'ok' | 'warn' | 'error' =>
  status >= 500 ? 'error' : status >= 400 ? 'warn' : 'ok';

function parseHeaderLines(text: string): ApiPair[] {
  const pairs: ApiPair[] = [];
  for (const line of text.split('\n')) {
    const colon = line.indexOf(':');
    const name = colon === -1 ? '' : line.slice(0, colon).trim();
    if (name !== '') pairs.push({ name, value: line.slice(colon + 1).trim() });
  }
  return pairs;
}

/** Arma el request de un endpoint: el path con sus valores, el query y los headers que declara. */
function requestOf(
  endpoint: ApiEndpoint,
  values: ReadonlyMap<ApiParameter, string>,
  headersText: string,
  body: string,
): ApiRequest {
  let path = endpoint.path;
  const query: ApiPair[] = [];
  const headers = parseHeaderLines(headersText);
  for (const [parameter, raw] of values) {
    const value = raw.trim();
    if (parameter.in === 'path') {
      path = path.replace(`{${parameter.name}}`, encodeURIComponent(value));
    } else if (value !== '') {
      (parameter.in === 'query' ? query : headers).push({ name: parameter.name, value });
    }
  }
  return {
    method: endpoint.method,
    path,
    query,
    headers,
    body: hasBody(endpoint.method) ? body : '',
  };
}

/** Request manual: la ruta puede traer un query string, que se separa del path. */
function manualRequest(
  method: ApiMethod,
  rawPath: string,
  headersText: string,
  body: string,
): ApiRequest {
  const raw = rawPath.trim() === '' ? '/' : rawPath.trim();
  const q = raw.indexOf('?');
  const bare = (q === -1 ? raw : raw.slice(0, q)) || '/';
  const query: ApiPair[] = [];
  if (q !== -1) {
    new URLSearchParams(raw.slice(q + 1)).forEach((value, name) => {
      query.push({ name, value });
    });
  }
  return {
    method,
    path: bare.startsWith('/') ? bare : `/${bare}`,
    query,
    headers: parseHeaderLines(headersText),
    body: hasBody(method) ? body : '',
  };
}

const needsInput = (endpoint: ApiEndpoint): boolean =>
  endpoint.parameters.some((parameter) => parameter.required || parameter.in === 'path');

/**
 * Monta el panel de la pestaña API dentro del shell confiable. Todo el HTTP va por IPC (`apiSend`):
 * el renderer describe el request en términos relativos y jamás conoce host, puerto ni contenedor.
 * Si falta el contenedor o el bridge (sabor web / tests), devuelve un view inerte.
 */
export function mountApiClientView(
  root: Document,
  apiClient: EditorShellApiClient | undefined,
): ApiClientView {
  const panel = root.getElementById('api-panel');
  if (apiClient === undefined || !panel) return noopView;
  const bridge = apiClient;

  function make<K extends keyof HTMLElementTagNameMap>(
    tag: K,
    className?: string,
    text?: string,
  ): HTMLElementTagNameMap[K] {
    const node = root.createElement(tag);
    if (className !== undefined) node.className = className;
    if (text !== undefined) node.textContent = text;
    return node;
  }

  // --- Estructura fija ----------------------------------------------------------------------
  const bar = make('div', 'api-bar');
  const dot = make('span', 'api-dot');
  dot.setAttribute('aria-hidden', 'true');
  const statusText = make('span', 'api-status');
  statusText.setAttribute('role', 'status');
  const refresh = make('button', 'api-refresh', '↻');
  refresh.type = 'button';
  bar.append(dot, statusText, refresh);

  const waiting = make('div', 'api-waiting');
  const waitingTitle = make('p', 'api-waiting-title');
  const waitingHint = make('p', 'api-waiting-hint');
  const choiceBox = make('div', 'api-choices');
  const example = make('details', 'api-example');
  const exampleSummary = make('summary');
  const exampleCode = make('pre', 'api-code');
  example.append(exampleSummary, exampleCode);
  waiting.append(waitingTitle, waitingHint, choiceBox, example);
  const offline = make('div', 'api-offline');
  const offlineText = make('p', 'api-offline-text');
  offline.append(offlineText);

  const layout = make('div', 'api-layout');
  const side = make('aside', 'api-side');
  const search = make('input', 'api-search');
  search.type = 'search';
  const list = make('div', 'api-list');
  side.append(search, list);
  const main = make('section', 'api-main');
  const stage = make('div', 'api-stage');
  const responseBox = make('div', 'api-response');
  responseBox.hidden = true;
  const historyBox = make('details', 'api-history');
  const historySummary = make('summary');
  const historyList = make('div', 'api-history-list');
  historyBox.append(historySummary, historyList);
  // El selector de backend sólo existe cuando el desafío tiene más de uno.
  const targetBar = make('div', 'api-targets');
  targetBar.setAttribute('role', 'radiogroup');
  targetBar.hidden = true;
  const targetNote = make('p', 'api-hint api-target-note');
  targetNote.hidden = true;

  // --- Estado local -------------------------------------------------------------------------
  let discovery: ApiDiscovery = { kind: 'none' };
  let state: ApiStatus['state'] = 'idle';
  let targets: readonly ApiTarget[] = [];
  let selectedTarget: string | undefined;
  let choices: readonly ApiListenerChoice[] = [];
  let selected: ApiEndpoint | undefined;
  let lastResponse: ApiResponse | undefined;
  let lastMissing: readonly string[] = [];
  /** Lo que el formulario de la pantalla describe ahora, para guardarlo o copiarlo como cURL. */
  let buildCurrent: (() => CurrentRequest) | undefined;
  let pendingManual: SavedRequest | undefined;
  let sendButton: HTMLButtonElement | undefined;
  let detailNote: HTMLElement | undefined;
  let sending = false;
  let stageMode: 'explorer' | 'manual' | undefined;
  const endpoints = (): readonly ApiEndpoint[] =>
    discovery.kind === 'none' ? [] : discovery.endpoints;
  const live = (): boolean => state === 'ready';
  let manualPinned = false;

  // --- Destinos -----------------------------------------------------------------------------
  const backends = (): readonly ApiTarget[] =>
    targets.filter((target) => target.role === 'backend');
  /** El selector sólo aparece con más de un backend: con uno solo la pestaña es la de siempre. */
  const multi = (): boolean => backends().length > 1;
  const targetById = (id: string | undefined): ApiTarget | undefined =>
    targets.find((target) => target.id === id);
  const chosen = (): ApiTarget | undefined => targetById(selectedTarget);
  /** Con varios backends y ninguno elegido, la pestaña pide elegir antes de mostrar nada. */
  const needsChoice = (): boolean => multi() && chosen() === undefined;
  const languageLabel = (target: ApiTarget | undefined): string =>
    target?.language === undefined ? '' : t(LANGUAGE_KEYS[target.language]);
  /**
   * «Nombre · Java · spring-boot»: el nombre legible (o el id), el lenguaje y, cuando el contrato lo declara, el
   * framework; nunca un id crudo solo.
   */
  const titleOf = (target: ApiTarget): string =>
    [target.name, languageLabel(target), target.framework ?? '']
      .filter((part) => part !== '')
      .join(' · ');

  const storage = ((): Storage | undefined => {
    try {
      return root.defaultView?.localStorage;
    } catch {
      return undefined;
    }
  })();
  const tools = mountApiTools(root, {
    storage,
    current: () => buildCurrent?.(),
    load: loadSaved,
    copy: copyText,
    changed: () => {
      renderHistory();
    },
  });
  main.append(stage, responseBox, tools.element, historyBox);
  layout.append(side, main);
  panel.append(bar, targetBar, targetNote, waiting, offline, layout);

  // --- Envío --------------------------------------------------------------------------------
  function failure(error: string): ApiResponse {
    return {
      ok: false,
      status: 0,
      statusText: '',
      elapsedMs: 0,
      headers: [],
      body: '',
      truncated: false,
      error,
    };
  }

  function setSending(value: boolean): void {
    sending = value;
    if (sendButton === undefined) return;
    sendButton.disabled = value || !live();
    sendButton.textContent = value ? t('api.request.sending') : t('api.request.try');
  }

  /**
   * Manda un request. Las variables y la autenticación se aplican acá, en el renderer; main igual lo
   * valida de nuevo. Con varios backends el request lleva el destino elegido; con uno solo no lleva nada
   * y main usa el único backend, como siempre.
   */
  function run(draft: ApiRequest): void {
    if (sending) return;
    const target = multi() ? selectedTarget : undefined;
    // Las variables y la autenticación son del backend elegido, también cuando es el único.
    const prepared = tools.prepare(draft, selectedTarget);
    const request: ApiRequest =
      target === undefined ? prepared.request : { ...prepared.request, target };
    lastMissing = prepared.missing;
    setSending(true);
    void bridge
      .apiSend(request)
      .catch(() => failure('network-error'))
      .then((response) => {
        lastResponse = response;
        renderResponse();
        // El historial guarda lo que el alumno escribió (con sus {{variables}}), nunca el body ni los headers.
        tools.recordHistory({
          ...(target === undefined ? {} : { target }),
          method: draft.method,
          path: draft.path,
          status: response.status,
          elapsedMs: response.elapsedMs,
        });
        renderHistory();
      })
      .finally(() => {
        setSending(false);
      });
  }

  // --- Respuesta ----------------------------------------------------------------------------
  /** Colorea el JSON con spans (sin innerHTML): claves, strings, números y literales. */
  function highlight(text: string): DocumentFragment {
    const fragment = root.createDocumentFragment();
    let last = 0;
    for (const match of text.matchAll(JSON_TOKEN)) {
      const token = match[0];
      const at = match.index;
      if (at > last) fragment.append(text.slice(last, at));
      const kind = match[2] !== undefined ? 'key' : token.startsWith('"') ? 'string' : 'literal';
      fragment.append(make('span', `api-json-${kind}`, token));
      last = at + token.length;
    }
    if (last < text.length) fragment.append(text.slice(last));
    return fragment;
  }

  /** Copia con la API del portapapeles y, si la ventana no la permite, con un textarea temporal. */
  async function copyText(text: string): Promise<boolean> {
    const clipboard: Clipboard | undefined = root.defaultView?.navigator.clipboard;
    try {
      if (clipboard !== undefined) {
        await clipboard.writeText(text);
        return true;
      }
    } catch {
      /* Sin permiso o sin foco: se prueba con el respaldo. */
    }
    const area = make('textarea');
    area.value = text;
    area.setAttribute('readonly', '');
    area.style.position = 'fixed';
    area.style.opacity = '0';
    root.body.append(area);
    area.select();
    try {
      // eslint-disable-next-line @typescript-eslint/no-deprecated -- respaldo cuando clipboard.writeText no está permitido
      return typeof root.execCommand === 'function' && root.execCommand('copy');
    } catch {
      return false;
    } finally {
      area.remove();
    }
  }

  function copyButton(text: string): HTMLButtonElement {
    const button = make('button', 'api-copy', t('api.response.copy'));
    button.type = 'button';
    button.addEventListener('click', () => {
      void copyText(text).then((copied) => {
        button.textContent = t(copied ? 'api.response.copied' : 'api.response.copyFailed');
      });
    });
    return button;
  }

  /**
   * Qué le decimos al alumno de un envío que no se completó. Un backend que no responde se nombra cuando
   * hay varios; con uno solo queda el mensaje de siempre. Un código de política se explica en palabras.
   */
  function errorText(code: string | undefined): string {
    const down = code === 'backend-unreachable' || code === 'no-backend';
    const target = chosen();
    if (down && multi() && target !== undefined) {
      return t('api.error.componentDown', { name: target.name });
    }
    if (code === 'backend-unreachable') return t('api.status.waiting');
    const key = errorKey(code);
    return key === undefined ? t('api.response.failed') : t(key);
  }

  function renderResponse(): void {
    responseBox.replaceChildren();
    responseBox.hidden = lastResponse === undefined;
    const response = lastResponse;
    if (response === undefined) return;
    if (lastMissing.length > 0) {
      responseBox.append(
        make('p', 'api-warn', t('api.vars.missing', { names: lastMissing.join(', ') })),
      );
    }
    if (!response.ok) {
      responseBox.append(
        make('p', 'api-error', errorText(response.error)),
        make('code', 'api-error-code', response.error ?? ''),
      );
      return;
    }
    const head = make('div', 'api-response-head');
    const badge = make('span', 'api-badge', `${String(response.status)} ${response.statusText}`);
    badge.dataset['kind'] = statusKind(response.status);
    const meta = make(
      'span',
      'api-meta',
      `${String(response.elapsedMs)} ms · ${formatSize(response.body)}`,
    );
    head.append(
      make('h3', 'api-section-title', t('api.response.title')),
      badge,
      meta,
      copyButton(prettyJson(response.body)),
    );
    responseBox.append(head);
    if (response.truncated) responseBox.append(make('p', 'api-warn', t('api.response.truncated')));
    const body = make('pre', 'api-json');
    body.append(highlight(prettyJson(response.body)));
    const headers = make('details', 'api-fold');
    headers.append(
      make('summary', undefined, t('api.response.headers')),
      make(
        'pre',
        'api-json',
        response.headers.map((pair) => `${pair.name}: ${pair.value}`).join('\n'),
      ),
    );
    responseBox.append(body, headers);
  }

  function renderHistory(): void {
    historySummary.textContent = t('api.history.title');
    historyList.replaceChildren();
    const entries = tools.history();
    if (entries.length === 0) {
      historyList.append(make('p', 'api-hint', t('api.history.empty')));
      return;
    }
    for (const entry of entries) {
      const row = make('div', 'api-history-item');
      const verb = make('span', 'api-method', entry.method);
      verb.dataset['method'] = entry.method;
      const badge = make('span', 'api-badge', String(entry.status));
      badge.dataset['kind'] = statusKind(entry.status);
      row.append(verb);
      // Con varios backends cada entrada dice a cuál fue.
      const owner = multi() ? targetById(entry.target) : undefined;
      if (owner !== undefined) row.append(make('span', 'api-source', owner.name));
      row.append(
        make('span', 'api-path', entry.path),
        badge,
        make('span', 'api-meta', `${String(entry.elapsedMs)} ms`),
      );
      historyList.append(row);
    }
    historyList.append(make('p', 'api-hint', t('api.history.persisted')));
  }

  // --- Formularios --------------------------------------------------------------------------
  function field(label: string, input: HTMLElement, hint?: string): HTMLLabelElement {
    const wrapper = make('label', 'api-field');
    wrapper.append(make('span', 'api-field-label', label), input);
    if (hint !== undefined) wrapper.append(make('span', 'api-hint', hint));
    return wrapper;
  }

  function headersFold(): { fold: HTMLDetailsElement; input: HTMLTextAreaElement } {
    const input = make('textarea', 'api-input api-headers');
    input.rows = 2;
    input.spellcheck = false;
    const fold = make('details', 'api-fold');
    fold.append(
      make('summary', undefined, t('api.request.headers')),
      field(t('api.request.headers'), input, t('api.request.headersHint')),
    );
    return { fold, input };
  }

  function bodyField(initial: string): HTMLTextAreaElement {
    const input = make('textarea', 'api-input api-body');
    input.rows = 6;
    input.spellcheck = false;
    input.value = initial;
    return input;
  }

  function submitButton(onClick: () => void): HTMLDivElement {
    const actions = make('div', 'api-actions');
    const button = make('button', 'api-send', t('api.request.try'));
    button.type = 'button';
    button.disabled = !live();
    button.addEventListener('click', onClick);
    const cancel = make('button', 'api-cancel', t('api.request.cancel'));
    cancel.type = 'button';
    cancel.addEventListener('click', () => {
      void bridge.apiCancel();
    });
    sendButton = button;
    actions.append(button, cancel, curlButton());
    return actions;
  }

  /** Copia el request armado como cURL, para correrlo contra el programa en la máquina del alumno. */
  function curlButton(): HTMLButtonElement {
    const button = make('button', 'api-cancel api-curl', t('api.curl.copy'));
    button.type = 'button';
    button.addEventListener('click', () => {
      const current = buildCurrent?.();
      if (current === undefined) return;
      const port = chosen()?.port ?? 8080;
      const prepared = tools.prepare(current.request, current.target);
      void copyText(toCurl(prepared.request, `http://localhost:${String(port)}`)).then((copied) => {
        button.textContent = t(copied ? 'api.curl.copied' : 'api.response.copyFailed');
      });
    });
    return button;
  }

  /** Un request guardado vuelve al formulario manual, con su destino si ese backend sigue en el desafío. */
  function loadSaved(saved: SavedRequest): void {
    const owner = saved.target;
    if (owner !== undefined && owner !== selectedTarget && backends().some((b) => b.id === owner)) {
      void bridge.apiSelect(owner);
    }
    pendingManual = saved;
    manualPinned = true;
    selected = undefined;
    renderList();
    renderStage();
  }

  /** Texto discreto de dónde sale el endpoint: el código del alumno o la API que publica. */
  function sourceLabel(endpoint: ApiEndpoint): string {
    if (endpoint.source === 'code') return t('api.source.code');
    return t(endpoint.source === 'both' ? 'api.source.both' : 'api.source.api');
  }

  function endpointHead(
    endpoint: ApiEndpoint,
    pickers: { method?: HTMLSelectElement | undefined; path?: HTMLInputElement | undefined },
  ): HTMLDivElement {
    const head = make('div', 'api-detail-head');
    if (pickers.method === undefined) {
      const verb = make('span', 'api-method', endpoint.method);
      verb.dataset['method'] = endpoint.method;
      head.append(verb);
    } else {
      head.append(pickers.method);
    }
    head.append(pickers.path ?? make('code', 'api-path', endpoint.path));
    if (endpoint.summary !== '') head.append(make('p', 'api-summary', endpoint.summary));
    const where =
      endpoint.location === undefined
        ? ''
        : `${endpoint.location.file}:${String(endpoint.location.line)}`;
    const origin = [sourceLabel(endpoint), where].filter((part) => part !== '').join(' · ');
    head.append(make('p', 'api-origin', origin));
    if (endpoint.needsRestart === true) head.append(make('p', 'api-warn', t('api.restart')));
    if (pickers.path !== undefined) head.append(make('p', 'api-hint', t('api.partial.hint')));
    return head;
  }

  function methodSelect(initial: ApiMethod): HTMLSelectElement {
    const select = make('select', 'api-input api-method-select');
    select.setAttribute('aria-label', t('api.request.method'));
    for (const verb of API_METHODS) {
      const option = make('option', undefined, verb);
      option.value = verb;
      select.append(option);
    }
    select.value = initial;
    return select;
  }

  function parameterInput(parameter: ApiParameter): HTMLInputElement {
    const input = make('input', 'api-input');
    input.type = 'text';
    input.spellcheck = false;
    input.value = parameter.example ?? '';
    input.placeholder = parameter.example ?? '';
    input.required = parameter.required || parameter.in === 'path';
    return input;
  }

  function renderDetail(endpoint: ApiEndpoint): void {
    const detail = make('div', 'api-detail');
    // El código que acepta cualquier método deja elegirlo; una ruta con partes sin resolver, editarla.
    const chooser = endpoint.anyMethod === true ? methodSelect(endpoint.method) : undefined;
    const pathInput =
      endpoint.partial === true ? make('input', 'api-input api-path-input') : undefined;
    if (pathInput !== undefined) {
      pathInput.type = 'text';
      pathInput.spellcheck = false;
      pathInput.value = endpoint.path;
    }
    detail.append(endpointHead(endpoint, { method: chooser, path: pathInput }));
    const inputs = new Map<ApiParameter, HTMLInputElement>();
    const visible = endpoint.parameters.filter((parameter) => parameter.in !== 'header');
    const hidden = endpoint.parameters.filter((parameter) => parameter.in === 'header');
    if (visible.length > 0) {
      const group = make('div', 'api-params');
      group.append(make('h3', 'api-section-title', t('api.params.title')));
      for (const parameter of visible) {
        const input = parameterInput(parameter);
        inputs.set(parameter, input);
        const required =
          parameter.required || parameter.in === 'path' ? t('api.params.required') : undefined;
        group.append(field(`${parameter.name} · ${parameter.in}`, input, required));
      }
      detail.append(group);
    }
    for (const parameter of hidden) inputs.set(parameter, parameterInput(parameter));
    const currentMethod = (): ApiMethod =>
      (chooser?.value as ApiMethod | undefined) ?? endpoint.method;
    // El cuerpo sólo existe si el método lo lleva, o si puede llegar a llevarlo (cualquier método).
    const body =
      chooser !== undefined || hasBody(endpoint.method)
        ? bodyField(endpoint.bodyExample ?? '')
        : undefined;
    if (body !== undefined) {
      const bodyLabel = field(t('api.request.body'), body);
      const syncBody = (): void => {
        bodyLabel.hidden = !hasBody(currentMethod());
      };
      chooser?.addEventListener('change', syncBody);
      syncBody();
      detail.append(bodyLabel);
    }
    const headers = headersFold();
    detail.append(headers.fold);
    const build = (): ApiRequest => {
      const values = new Map([...inputs].map(([parameter, input]) => [parameter, input.value]));
      const target = {
        ...endpoint,
        method: currentMethod(),
        path: pathInput?.value ?? endpoint.path,
      };
      return requestOf(target, values, headers.input.value, body?.value ?? '');
    };
    buildCurrent = () => ({ request: build(), target: selectedTarget });
    const submit = (): void => {
      run(build());
    };
    detailNote = make('p', 'api-offline-note', t('api.detail.offline'));
    detailNote.hidden = live();
    detail.append(detailNote, submitButton(submit));
    stage.replaceChildren(detail);
    // Un GET que no exige datos se ejecuta solo, con los valores que muestran sus campos.
    const automatic =
      endpoint.method === 'GET' && !needsInput(endpoint) && endpoint.partial !== true;
    if (live() && automatic) submit();
  }

  function renderManual(preset?: SavedRequest): void {
    const form = make('div', 'api-detail');
    form.append(make('h3', 'api-section-title', t('api.manual.title')));
    form.append(make('p', 'api-hint', t('api.manual.hint')));
    const method = make('select', 'api-input api-method-select');
    for (const verb of API_METHODS) {
      const option = make('option', undefined, verb);
      option.value = verb;
      method.append(option);
    }
    method.value = preset?.method ?? 'GET';
    const path = make('input', 'api-input');
    path.type = 'text';
    path.value = preset?.path ?? '/';
    path.spellcheck = false;
    const row = make('div', 'api-manual-row');
    row.append(field(t('api.request.method'), method), field(t('api.request.path'), path));
    const body = bodyField(preset?.body ?? '');
    const bodyLabel = field(t('api.request.body'), body);
    const syncBody = (): void => {
      bodyLabel.hidden = !hasBody(method.value as ApiMethod);
    };
    method.addEventListener('change', syncBody);
    syncBody();
    const headers = headersFold();
    if (preset !== undefined) {
      // Un header con la credencial redactada no se carga: la autenticación se arma en su propio panel.
      headers.input.value = preset.headers
        .filter((pair) => pair.value !== REDACTED)
        .map((pair) => `${pair.name}: ${pair.value}`)
        .join('\n');
    }
    const build = (): ApiRequest =>
      manualRequest(method.value as ApiMethod, path.value, headers.input.value, body.value);
    buildCurrent = () => ({ request: build(), target: selectedTarget });
    const actions = submitButton(() => {
      run(build());
    });
    const ping = make('button', 'api-cancel api-ping', t('api.manual.ping'));
    ping.type = 'button';
    ping.disabled = !live();
    ping.addEventListener('click', () => {
      method.value = 'GET';
      path.value = '/ping';
      syncBody();
      run(manualRequest('GET', '/ping', headers.input.value, ''));
    });
    actions.append(ping);
    form.append(row, bodyLabel, headers.fold, actions);
    stage.replaceChildren(form);
  }

  function renderStage(): void {
    sendButton = undefined;
    detailNote = undefined;
    buildCurrent = undefined;
    // Un request que el alumno cargó de una colección se muestra en el formulario manual y se queda ahí
    // hasta que elija un endpoint de la lista.
    if (manualPinned) {
      stageMode = 'manual';
      renderManual(pendingManual);
      return;
    }
    stageMode = endpoints().length > 0 ? 'explorer' : 'manual';
    if (endpoints().length === 0) {
      renderManual();
    } else if (selected === undefined) {
      stage.replaceChildren(make('p', 'api-pick', t('api.pick')));
    } else {
      renderDetail(selected);
    }
  }

  // --- Lista de endpoints -------------------------------------------------------------------
  function matches(endpoint: ApiEndpoint): boolean {
    const needle = search.value.trim().toLowerCase();
    return (
      needle === '' ||
      [endpoint.path, endpoint.method, endpoint.summary, endpoint.tag].some((text) =>
        text.toLowerCase().includes(needle),
      )
    );
  }

  function select(endpoint: ApiEndpoint): void {
    manualPinned = false;
    pendingManual = undefined;
    selected = endpoint;
    lastResponse = undefined;
    renderResponse();
    renderList();
    renderStage();
  }

  function endpointRow(endpoint: ApiEndpoint): HTMLButtonElement {
    const button = make('button', 'api-endpoint');
    button.type = 'button';
    button.setAttribute('aria-pressed', String(endpoint === selected));
    const shown = endpoint.anyMethod === true ? 'ANY' : endpoint.method;
    const verb = make('span', 'api-method', shown);
    verb.dataset['method'] = shown;
    button.append(verb, make('span', 'api-path', endpoint.path));
    if (endpoint.summary !== '') button.append(make('span', 'api-summary', endpoint.summary));
    button.append(make('span', 'api-source', sourceLabel(endpoint)));
    button.addEventListener('click', () => {
      select(endpoint);
    });
    return button;
  }

  function renderList(): void {
    list.replaceChildren();
    const groups = new Map<string, ApiEndpoint[]>();
    for (const endpoint of endpoints().filter(matches)) {
      groups.set(endpoint.tag, [...(groups.get(endpoint.tag) ?? []), endpoint]);
    }
    if (groups.size === 0) list.append(make('p', 'api-hint', t('api.endpoints.none')));
    for (const [tag, items] of groups) {
      list.append(make('h3', 'api-group', tag));
      for (const endpoint of items) list.append(endpointRow(endpoint));
    }
  }

  // --- Estado general -----------------------------------------------------------------------
  /** Qué le decimos al alumno según lo que hace su programa. */
  function waitingCopy(): { title: string; hint: string } {
    const target = chosen();
    // Varios backends y ninguno elegido: primero hay que elegir. No se toma uno solo.
    if (needsChoice()) {
      return { title: t('api.target.choose.title'), hint: t('api.target.choose.hint') };
    }
    // Con varios backends los mensajes nombran al backend; con uno solo quedan los de siempre.
    const named = multi() && target !== undefined ? target.name : undefined;
    if (choices.length > 1) {
      return {
        title:
          named === undefined ? t('api.choose.title') : t('api.choose.titleFor', { name: named }),
        hint: t('api.choose.hint'),
      };
    }
    switch (state) {
      case 'no-server':
        return {
          title:
            named === undefined
              ? t('api.noServer.title')
              : t('api.component.noServer', { name: named }),
          hint: t('api.noServer.hint'),
        };
      case 'connecting':
        return {
          title:
            named === undefined
              ? t('api.status.connecting')
              : t('api.component.connecting', { name: named }),
          hint: '',
        };
      case 'error':
        return { title: t('api.status.error'), hint: '' };
      case 'waiting-backend':
        return {
          title:
            named === undefined
              ? t('api.status.waiting')
              : t('api.component.waiting', { name: named }),
          hint: t('api.waiting.hint'),
        };
      default:
        return { title: t('api.status.idle'), hint: '' };
    }
  }

  function statusKey(): Parameters<typeof t>[0] {
    if (needsChoice()) return 'api.target.choose.title';
    if (choices.length > 1) return 'api.choose.title';
    switch (state) {
      case 'ready':
        return 'api.status.ready';
      case 'connecting':
        return 'api.status.connecting';
      case 'no-server':
        return 'api.status.noServer';
      case 'waiting-backend':
        return 'api.status.waiting';
      case 'error':
        return 'api.status.error';
      default:
        return 'api.status.idle';
    }
  }

  function renderChoices(): void {
    choiceBox.replaceChildren();
    if (choices.length <= 1) return;
    for (const choice of choices) {
      const button = make('button', 'api-choice', t('api.choose.port', { port: choice.port }));
      button.type = 'button';
      button.addEventListener('click', () => {
        void bridge.apiChoose(choice.id);
      });
      choiceBox.append(button);
    }
  }

  const STATE_KEYS: Readonly<Record<ApiStatus['state'], MessageKey>> = {
    ready: 'api.target.state.ready',
    'waiting-backend': 'api.target.state.waiting',
    'no-server': 'api.target.state.noServer',
    connecting: 'api.target.state.connecting',
    idle: 'api.target.state.idle',
    error: 'api.target.state.error',
  };

  /** El selector de backend: nombre legible, lenguaje, puerto y estado de cada componente. */
  function renderTargets(): void {
    targetBar.replaceChildren();
    targetBar.hidden = !multi();
    if (!multi()) return;
    targetBar.setAttribute('aria-label', t('api.target.label'));
    // Un front no tiene API propia: no es destino ni se lista (sólo estorbaba en la fila).
    for (const target of backends()) {
      const button = make('button', 'api-target');
      button.type = 'button';
      button.setAttribute('role', 'radio');
      button.setAttribute('aria-checked', String(target.id === selectedTarget));
      const light = make('span', 'api-dot');
      light.setAttribute('aria-hidden', 'true');
      light.dataset['state'] = target.state;
      const meta = [
        target.port === undefined ? '' : t('api.target.port', { port: target.port }),
        t(STATE_KEYS[target.state]),
      ]
        .filter((part) => part !== '')
        .join(' · ');
      button.append(
        light,
        make('span', 'api-target-name', titleOf(target)),
        make('span', 'api-target-meta', meta),
      );
      button.addEventListener('click', () => {
        void bridge.apiSelect(target.id);
      });
      targetBar.append(button);
    }
  }

  function renderStatus(): void {
    renderTargets();
    statusText.textContent = t(statusKey());
    dot.dataset['state'] = choices.length > 1 || needsChoice() ? 'connecting' : state;
    const copy = waitingCopy();
    waitingTitle.textContent = copy.title;
    waitingHint.textContent = copy.hint;
    waitingHint.hidden = copy.hint === '';
    renderChoices();
    const choosing = choices.length > 1 || needsChoice();
    const language = chosen()?.language ?? backends()[0]?.language;
    const sample = state === 'no-server' && !choosing ? language : undefined;
    const listed = endpoints().length > 0;
    // Un backend Node no tiene escáner de rutas: la lista sale sólo de su OpenAPI, y se dice.
    targetNote.hidden = !(language === 'node' && !listed && !choosing);
    targetNote.textContent = t('api.node.noScan');
    // Con endpoints detectados no se repite el mensaje: queda la barra y el aviso, y el ejemplo
    // pasa a ser un link chico dentro del aviso. Sin endpoints, el bloque grande con el ejemplo.
    const compact = listed && !live() && !choosing;
    example.hidden = sample === undefined;
    example.classList.toggle('api-example-inline', compact);
    (compact ? offline : waiting).append(example);
    exampleSummary.textContent = t('api.noServer.example');
    exampleCode.textContent = sample === undefined ? '' : EXAMPLES[sample];
    waiting.hidden = (live() || compact) && !needsChoice();
    // Con el código escaneado la lista se ve aunque el programa no corra: sólo falta ejecutarlo.
    layout.hidden = needsChoice() || !(live() || listed);
    offline.hidden = !compact;
    offlineText.textContent = t('api.listedOffline');
    if (detailNote !== undefined) detailNote.hidden = live();
    layout.dataset['mode'] = listed ? 'explorer' : 'manual';
    layout.dataset['live'] = String(live());
    if (sendButton !== undefined) sendButton.disabled = sending || !live();
  }

  function relabel(): void {
    search.setAttribute('aria-label', t('api.endpoints.search'));
    search.placeholder = t('api.endpoints.search');
    refresh.setAttribute('aria-label', t('api.endpoints.refresh'));
    refresh.title = t('api.endpoints.refresh');
    renderStatus();
    renderList();
    renderStage();
    renderResponse();
    renderHistory();
  }

  /** Mantiene la selección si el endpoint sigue en el documento nuevo. */
  function applyDiscovery(next: ApiDiscovery): void {
    const before = selected;
    discovery = next;
    selected = endpoints().find(
      (endpoint) => endpoint.method === before?.method && endpoint.path === before.path,
    );
    renderStatus();
    renderList();
    // Un request cargado de una colección no se pisa porque llegó una lista nueva.
    if (manualPinned) return;
    const mode = endpoints().length > 0 ? 'explorer' : 'manual';
    const lostSelection = before !== undefined && selected === undefined;
    if (mode !== stageMode || lostSelection) renderStage();
  }

  /** Toma el estado que empuja main: destinos, elegido, listeners y la clave del intento. */
  let currentScope: string | undefined;
  function applyStatus(status: ApiStatus): void {
    const before = selectedTarget;
    state = status.state;
    targets = status.targets;
    selectedTarget = status.selected;
    choices = status.choices ?? [];
    tools.setTargets(
      backends().map((target) => ({ id: target.id, name: target.name })),
      selectedTarget,
    );
    if (status.scope !== currentScope) {
      currentScope = status.scope;
      tools.setScope(status.scope);
    }
    // Otro backend es otra lista de endpoints y otra respuesta: lo anterior no vale.
    if (selectedTarget !== before) {
      selected = undefined;
      lastResponse = undefined;
      lastMissing = [];
      manualPinned = false;
      pendingManual = undefined;
      renderResponse();
      renderStage();
    }
  }

  const listeners: (() => void)[] = [];
  const on = (target: HTMLElement, type: string, listener: EventListener): void => {
    target.addEventListener(type, listener);
    listeners.push(() => {
      target.removeEventListener(type, listener);
    });
  };

  on(search, 'input', renderList);
  on(refresh, 'click', () => {
    void bridge.apiEndpoints().then(applyDiscovery);
  });

  const stopState = bridge.onApiState((next: ApiState) => {
    applyStatus(next.status);
    applyDiscovery(next.discovery);
  });
  const stopLocale = onLocaleChange(() => {
    tools.relabel();
    relabel();
  });

  relabel();
  void bridge.apiStatus().then((initial) => {
    applyStatus(initial);
    renderStatus();
  });
  void bridge.apiEndpoints().then(applyDiscovery);

  return {
    dispose() {
      stopState();
      stopLocale();
      tools.dispose();
      for (const remove of listeners) remove();
    },
  };
}
