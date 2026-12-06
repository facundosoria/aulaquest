// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mountApiClientView } from './api-client-view';
import { setLocale } from './i18n';
import type {
  ApiDiscovery,
  ApiEndpoint,
  ApiLanguage,
  ApiResponse,
  ApiState,
  ApiStatus,
} from '../shared/api';

const flush = async () => {
  for (let i = 0; i < 30; i += 1) await Promise.resolve();
};

const listStudents: ApiEndpoint = {
  method: 'GET',
  path: '/students',
  summary: 'List students',
  tag: 'students',
  parameters: [{ name: 'prefix', in: 'query', required: false, example: 'a' }],
};
const health: ApiEndpoint = {
  method: 'GET',
  path: '/health',
  summary: 'Health',
  tag: 'ops',
  parameters: [],
};
const createStudent: ApiEndpoint = {
  method: 'POST',
  path: '/students',
  summary: 'Create student',
  tag: 'students',
  parameters: [],
  bodyExample: '{\n  "name": "string"\n}',
};
const getStudent: ApiEndpoint = {
  method: 'GET',
  path: '/students/{id}',
  summary: 'Get student',
  tag: 'students',
  parameters: [{ name: 'id', in: 'path', required: true, example: '1' }],
};
const document3: ApiDiscovery = {
  kind: 'document',
  source: '/v3/api-docs',
  endpoints: [listStudents, createStudent, getStudent, health],
};

const okResponse = (body = '{"a":1}', status = 200): ApiResponse => ({
  ok: true,
  status,
  statusText: status === 200 ? 'OK' : 'Not Found',
  elapsedMs: 12,
  headers: [{ name: 'content-type', value: 'application/json' }],
  body,
  truncated: false,
});

/** El estado de un desafío con un solo backend, que es el que main publica hoy en esos casos. */
const status = (
  state: ApiStatus['state'],
  extra: { language?: ApiLanguage; choices?: ApiStatus['choices'] } = {},
): ApiStatus => ({
  state,
  available: true,
  targets: [
    {
      id: 'api',
      name: 'api',
      role: 'backend',
      ...(extra.language === undefined ? {} : { language: extra.language }),
      state,
      selectable: true,
    },
  ],
  selected: 'api',
  ...(extra.choices === undefined ? {} : { choices: extra.choices }),
});

async function setup() {
  document.body.innerHTML = '<div id="api-panel"></div>';
  let push: (state: ApiState) => void = () => undefined;
  const stopState = vi.fn();
  const apiClient = {
    apiStatus: vi.fn(() => Promise.resolve(status('ready'))),
    apiEndpoints: vi.fn(() => Promise.resolve({ kind: 'none' } as ApiDiscovery)),
    apiSend: vi.fn<(request: unknown) => Promise<ApiResponse>>(() => Promise.resolve(okResponse())),
    apiCancel: vi.fn(() => Promise.resolve()),
    apiChoose: vi.fn(() => Promise.resolve()),
    apiSelect: vi.fn(() => Promise.resolve()),
    onApiState: vi.fn((listener: (state: ApiState) => void) => {
      push = listener;
      return stopState;
    }),
  };
  const view = mountApiClientView(document, apiClient);
  await flush();
  return {
    apiClient,
    view,
    emit: async (state: ApiState) => {
      push(state);
      await flush();
    },
    stopState,
  };
}

const ready = (discovery: ApiDiscovery): ApiState => ({
  status: status('ready'),
  discovery,
});

// Ayuda de test: el parámetro de tipo sólo fija el tipo del elemento esperado.
// eslint-disable-next-line @typescript-eslint/no-unnecessary-type-parameters
const q = <T extends Element>(selector: string): T => {
  const node = document.querySelector<T>(selector);
  if (node === null) throw new Error(`missing ${selector}`);
  return node;
};
const rows = () => [...document.querySelectorAll<HTMLButtonElement>('.api-endpoint')];
const click = async (node: Element) => {
  node.dispatchEvent(new MouseEvent('click', { bubbles: true }));
  await flush();
};

describe('api client view', () => {
  beforeEach(() => {
    setLocale('es');
  });
  afterEach(() => {
    document.body.innerHTML = '';
    setLocale('es');
  });

  it('is inert without the bridge or without the panel', () => {
    document.body.innerHTML = '';
    expect(() => {
      mountApiClientView(document, undefined).dispose();
    }).not.toThrow();
    document.body.innerHTML = '<div id="api-panel"></div>';
    const view = mountApiClientView(document, undefined);
    expect(document.querySelector('.api-bar')).toBeNull();
    view.dispose();
  });

  it('shows a friendly waiting card until the backend answers', async () => {
    const f = await setup();
    await f.emit({
      status: status('waiting-backend'),
      discovery: { kind: 'none' },
    });
    expect(q<HTMLElement>('.api-waiting').hidden).toBe(false);
    expect(q<HTMLElement>('.api-layout').hidden).toBe(true);
    expect(q('.api-waiting-title').textContent).toBe('Levantá tu backend para probar la API');
    expect(q<HTMLElement>('.api-dot').dataset['state']).toBe('waiting-backend');
    await f.emit(ready(document3));
    expect(q<HTMLElement>('.api-waiting').hidden).toBe(true);
    expect(q('.api-status').textContent).toBe('Conectado');
    f.view.dispose();
    expect(f.stopState).toHaveBeenCalledOnce();
  });

  it('lists the endpoints grouped by tag with one badge per method', async () => {
    const f = await setup();
    await f.emit(ready(document3));
    expect([...document.querySelectorAll('.api-group')].map((n) => n.textContent)).toEqual([
      'students',
      'ops',
    ]);
    expect(rows()).toHaveLength(4);
    expect(rows()[1]?.querySelector<HTMLElement>('.api-method')?.dataset['method']).toBe('POST');
    expect(q('.api-pick').textContent).toContain('Elegí un endpoint');
    // El buscador filtra por método, ruta, resumen o tag.
    const search = q<HTMLInputElement>('.api-search');
    search.value = 'health';
    search.dispatchEvent(new Event('input'));
    expect(rows()).toHaveLength(1);
    f.view.dispose();
  });

  it('runs a GET without required parameters as soon as it is selected', async () => {
    const f = await setup();
    await f.emit(ready(document3));
    await click(rows()[3] as Element);
    expect(f.apiClient.apiSend).toHaveBeenCalledWith({
      method: 'GET',
      path: '/health',
      query: [],
      headers: [],
      body: '',
    });
    expect(q('.api-badge').textContent).toBe('200 OK');
    expect(q('.api-json').textContent).toContain('"a": 1');
    expect(document.querySelector('.api-json-key')?.textContent).toBe('"a":');
    expect(document.querySelectorAll('.api-history-item')).toHaveLength(1);
    expect(rows()[3]?.getAttribute('aria-pressed')).toBe('true');
    f.view.dispose();
  });

  it('runs a GET with only optional parameters at once, using the values of its fields', async () => {
    const f = await setup();
    await f.emit(ready(document3));
    await click(rows()[0] as Element);
    expect(f.apiClient.apiSend).toHaveBeenCalledWith({
      method: 'GET',
      path: '/students',
      query: [{ name: 'prefix', value: 'a' }],
      headers: [],
      body: '',
    });
    expect(document.querySelectorAll('.api-params input')).toHaveLength(1);
    expect(document.querySelector('.api-body')).toBeNull();
    expect(document.querySelector('.api-method-select')).toBeNull();
    const input = q<HTMLInputElement>('.api-params input');
    input.value = 'b';
    await click(q('.api-send'));
    expect(f.apiClient.apiSend).toHaveBeenLastCalledWith({
      method: 'GET',
      path: '/students',
      query: [{ name: 'prefix', value: 'b' }],
      headers: [],
      body: '',
    });
    f.view.dispose();
  });

  it('preloads the example body of a POST and sends it only on Probar', async () => {
    const f = await setup();
    await f.emit(ready(document3));
    await click(rows()[1] as Element);
    expect(f.apiClient.apiSend).not.toHaveBeenCalled();
    const body = q<HTMLTextAreaElement>('.api-body');
    expect(body.value).toBe('{\n  "name": "string"\n}');
    body.value = '{"name":"Ana"}';
    await click(q('.api-send'));
    expect(f.apiClient.apiSend).toHaveBeenCalledWith({
      method: 'POST',
      path: '/students',
      query: [],
      headers: [],
      body: '{"name":"Ana"}',
    });
    f.view.dispose();
  });

  it('puts the path parameter in the route, encoded', async () => {
    const f = await setup();
    await f.emit(ready(document3));
    await click(rows()[2] as Element);
    expect(f.apiClient.apiSend).not.toHaveBeenCalled();
    const input = q<HTMLInputElement>('.api-params input');
    input.value = 'a b/1';
    await click(q('.api-send'));
    expect(f.apiClient.apiSend).toHaveBeenCalledWith(
      expect.objectContaining({ path: '/students/a%20b%2F1' }),
    );
    f.view.dispose();
  });

  it('colours the status of an error and keeps the response readable', async () => {
    const f = await setup();
    f.apiClient.apiSend.mockResolvedValueOnce(okResponse('not json', 404));
    await f.emit(ready(document3));
    await click(rows()[3] as Element);
    expect(q<HTMLElement>('.api-badge').dataset['kind']).toBe('warn');
    expect(q('.api-json').textContent).toBe('not json');
    f.view.dispose();
  });

  it('reports a transport failure without a stack trace', async () => {
    const f = await setup();
    f.apiClient.apiSend.mockRejectedValueOnce(new Error('boom'));
    await f.emit(ready(document3));
    await click(rows()[3] as Element);
    expect(q('.api-error').textContent).toBe('No se pudo completar el envío');
    expect(q('.api-error-code').textContent).toBe('network-error');
    f.view.dispose();
  });

  it('falls back to a manual request when there is no OpenAPI document', async () => {
    const f = await setup();
    await f.emit(ready({ kind: 'none' }));
    expect(q<HTMLElement>('.api-layout').dataset['mode']).toBe('manual');
    expect(q('.api-stage .api-hint').textContent).toContain('No se detectó un documento OpenAPI');
    q<HTMLSelectElement>('.api-method-select').value = 'POST';
    q<HTMLSelectElement>('.api-method-select').dispatchEvent(new Event('change'));
    const path = document.querySelectorAll<HTMLInputElement>('.api-manual-row input')[0];
    (path as HTMLInputElement).value = '/students?prefix=a';
    q<HTMLTextAreaElement>('.api-body').value = '{"name":"x"}';
    await click(q('.api-send'));
    expect(f.apiClient.apiSend).toHaveBeenCalledWith({
      method: 'POST',
      path: '/students',
      query: [{ name: 'prefix', value: 'a' }],
      headers: [],
      body: '{"name":"x"}',
    });
    f.view.dispose();
  });

  it('keeps the form when a refresh brings the same document', async () => {
    const f = await setup();
    await f.emit(ready(document3));
    await click(rows()[1] as Element);
    q<HTMLTextAreaElement>('.api-body').value = 'draft';
    await f.emit(ready({ ...document3, endpoints: [...document3.endpoints] }));
    expect(q<HTMLTextAreaElement>('.api-body').value).toBe('draft');
    expect(f.apiClient.apiSend).not.toHaveBeenCalled();
    f.view.dispose();
  });

  it('refreshes discovery on demand and relabels when the language changes', async () => {
    const f = await setup();
    await f.emit(ready(document3));
    await click(q('.api-refresh'));
    expect(f.apiClient.apiEndpoints).toHaveBeenCalledTimes(2);
    setLocale('en');
    await flush();
    expect(q('.api-status').textContent).toBe('Connected');
    expect(q('.api-search').getAttribute('placeholder')).toBe('Find an endpoint');
    f.view.dispose();
  });
});

const codeEndpoint = (overrides: Partial<ApiEndpoint> = {}): ApiEndpoint => ({
  method: 'GET',
  path: '/ping',
  summary: '',
  tag: 'ping',
  parameters: [],
  source: 'code',
  location: { file: 'src/Main.java', line: 12 },
  ...overrides,
});
const codeOnly = (...endpoints: ApiEndpoint[]): ApiDiscovery => ({ kind: 'code', endpoints });

describe('api client view: what the program of the student does', () => {
  beforeEach(() => {
    setLocale('es');
  });
  afterEach(() => {
    document.body.innerHTML = '';
    setLocale('es');
  });

  it('says there is no server and shows a minimal example for the language of the backend', async () => {
    const f = await setup();
    await f.emit({
      status: status('no-server', { language: 'java' }),
      discovery: { kind: 'none' },
    });
    expect(q('.api-waiting-title').textContent).toBe(
      'Tu programa todavía no escucha en ningún puerto',
    );
    expect(q('.api-waiting-hint').textContent).toContain('GET /ping');
    expect(q<HTMLElement>('.api-example').hidden).toBe(false);
    expect(q('.api-example pre').textContent).toContain('HttpServer.create');
    await f.emit({
      status: status('no-server', { language: 'csharp' }),
      discovery: { kind: 'none' },
    });
    expect(q('.api-example pre').textContent).toContain('app.MapGet("/ping"');
    expect(q('.api-example pre').textContent).toContain('HttpListener');
    f.view.dispose();
  });

  it('shows no example when the program is already running or the tab has no language', async () => {
    const f = await setup();
    await f.emit({
      status: status('connecting', { language: 'java' }),
      discovery: { kind: 'none' },
    });
    expect(q('.api-waiting-title').textContent).toBe('Conectando con tu programa…');
    expect(q<HTMLElement>('.api-example').hidden).toBe(true);
    await f.emit({ status: status('no-server'), discovery: { kind: 'none' } });
    expect(q<HTMLElement>('.api-example').hidden).toBe(true);
    f.view.dispose();
  });

  it('with several listeners it asks which one is the API and sends only the opaque id', async () => {
    const f = await setup();
    await f.emit({
      status: status('no-server', {
        language: 'java',
        choices: [
          { id: 'c1:8080', port: 8080 },
          { id: 'c1:9090', port: 9090 },
        ],
      }),
      discovery: { kind: 'none' },
    });
    expect(q('.api-waiting-title').textContent).toBe('Tu programa escucha en varios puertos');
    const buttons = [...document.querySelectorAll<HTMLButtonElement>('.api-choice')];
    expect(buttons.map((button) => button.textContent)).toEqual(['Puerto 8080', 'Puerto 9090']);
    expect(q<HTMLElement>('.api-example').hidden).toBe(true);
    await click(buttons[1] as Element);
    expect(f.apiClient.apiChoose).toHaveBeenCalledWith('c1:9090');
    f.view.dispose();
  });

  it('lists the endpoints of the code even before the program runs, without letting the student send', async () => {
    const f = await setup();
    await f.emit({
      status: status('no-server', { language: 'java' }),
      discovery: codeOnly(codeEndpoint()),
    });
    expect(q<HTMLElement>('.api-layout').hidden).toBe(false);
    expect(q<HTMLElement>('.api-offline').hidden).toBe(false);
    expect(q('.api-offline').textContent).toContain('Ejecutá tu programa');
    await click(rows()[0] as Element);
    expect(f.apiClient.apiSend).not.toHaveBeenCalled();
    expect(q<HTMLButtonElement>('.api-send').disabled).toBe(true);
    await f.emit({
      status: status('ready', { language: 'java' }),
      discovery: codeOnly(codeEndpoint()),
    });
    expect(q<HTMLElement>('.api-offline').hidden).toBe(true);
    expect(q<HTMLButtonElement>('.api-send').disabled).toBe(false);
    f.view.dispose();
  });

  it('labels each endpoint with where it comes from and shows its place in the code', async () => {
    const f = await setup();
    await f.emit({
      status: status('ready'),
      discovery: {
        kind: 'document',
        source: '/v3/api-docs',
        endpoints: [
          codeEndpoint({ path: '/a', source: 'code' }),
          codeEndpoint({ path: '/b', source: 'both' }),
          {
            method: 'GET',
            path: '/c',
            summary: '',
            tag: 'ping',
            parameters: [],
            source: 'openapi',
          },
        ],
      },
    });
    expect(
      [...document.querySelectorAll('.api-endpoint .api-source')].map((n) => n.textContent),
    ).toEqual(['en tu código', 'en tu código y publicado por tu API', 'publicado por tu API']);
    await click(rows()[1] as Element);
    expect(q('.api-origin').textContent).toBe(
      'en tu código y publicado por tu API · src/Main.java:12',
    );
    f.view.dispose();
  });

  it('asks to restart for an endpoint that is only in the code of a running backend', async () => {
    const f = await setup();
    await f.emit({
      status: status('ready'),
      discovery: {
        kind: 'document',
        source: '/v3/api-docs',
        endpoints: [codeEndpoint({ needsRestart: true })],
      },
    });
    await click(rows()[0] as Element);
    expect(q('.api-detail .api-warn').textContent).toBe(
      'Reiniciá tu programa para probar este endpoint',
    );
    f.view.dispose();
  });

  it('an endpoint that accepts any method lets the student pick it', async () => {
    const f = await setup();
    await f.emit({
      status: status('ready'),
      discovery: codeOnly(codeEndpoint({ path: '/echo', anyMethod: true })),
    });
    expect(q('.api-endpoint .api-method').textContent).toBe('ANY');
    await click(rows()[0] as Element);
    f.apiClient.apiSend.mockClear();
    const select = q<HTMLSelectElement>('.api-detail-head select');
    select.value = 'POST';
    select.dispatchEvent(new Event('change'));
    expect(q<HTMLElement>('.api-body').closest('label')?.hidden).toBe(false);
    q<HTMLTextAreaElement>('.api-body').value = '{"a":1}';
    await click(q('.api-send'));
    expect(f.apiClient.apiSend).toHaveBeenCalledWith(
      expect.objectContaining({ method: 'POST', path: '/echo', body: '{"a":1}' }),
    );
    f.view.dispose();
  });

  it('a route with an unresolved part is editable and is not sent on its own', async () => {
    const f = await setup();
    await f.emit({
      status: status('ready'),
      discovery: codeOnly(codeEndpoint({ path: '/students/*', partial: true })),
    });
    await click(rows()[0] as Element);
    expect(f.apiClient.apiSend).not.toHaveBeenCalled();
    const path = q<HTMLInputElement>('.api-path-input');
    expect(path.value).toBe('/students/*');
    path.value = '/students/7';
    await click(q('.api-send'));
    expect(f.apiClient.apiSend).toHaveBeenCalledWith(
      expect.objectContaining({ path: '/students/7' }),
    );
    f.view.dispose();
  });

  it('manual mode starts on GET / and has a button that tries /ping', async () => {
    const f = await setup();
    await f.emit({ status: status('ready', { language: 'java' }), discovery: { kind: 'none' } });
    const path = document.querySelectorAll<HTMLInputElement>('.api-manual-row input')[0];
    expect(path?.value).toBe('/');
    expect(q<HTMLSelectElement>('.api-method-select').value).toBe('GET');
    await click(q('.api-ping'));
    expect(f.apiClient.apiSend).toHaveBeenCalledWith({
      method: 'GET',
      path: '/ping',
      query: [],
      headers: [],
      body: '',
    });
    expect(path?.value).toBe('/ping');
    f.view.dispose();
  });

  it('speaks English and Portuguese', async () => {
    const f = await setup();
    await f.emit({
      status: status('no-server', { language: 'java' }),
      discovery: { kind: 'none' },
    });
    setLocale('en');
    await flush();
    expect(q('.api-waiting-title').textContent).toBe(
      'Your program is not listening on any port yet',
    );
    setLocale('pt');
    await flush();
    expect(q('.api-waiting-title').textContent).toBe(
      'Seu programa ainda não está escutando em nenhuma porta',
    );
    f.view.dispose();
  });
});

describe('api client view: tidy empty and offline states', () => {
  beforeEach(() => {
    setLocale('es');
  });
  afterEach(() => {
    document.body.innerHTML = '';
    setLocale('es');
  });

  it('with no endpoints detected it shows the big block with the example and no notice', async () => {
    const f = await setup();
    await f.emit({
      status: status('no-server', { language: 'java' }),
      discovery: { kind: 'none' },
    });
    expect(q<HTMLElement>('.api-waiting').hidden).toBe(false);
    expect(q<HTMLElement>('.api-offline').hidden).toBe(true);
    expect(q<HTMLElement>('.api-layout').hidden).toBe(true);
    const example = q<HTMLElement>('.api-example');
    expect(example.hidden).toBe(false);
    expect(example.parentElement?.classList.contains('api-waiting')).toBe(true);
    expect(example.classList.contains('api-example-inline')).toBe(false);
    f.view.dispose();
  });

  it('with endpoints detected it shows only the status bar and the notice, with a small example link', async () => {
    const f = await setup();
    await f.emit({
      status: status('no-server', { language: 'java' }),
      discovery: codeOnly(codeEndpoint()),
    });
    // Ni bloque grande ni mensaje repetido: la barra de estado y el aviso.
    expect(q<HTMLElement>('.api-waiting').hidden).toBe(true);
    expect(q('.api-status').textContent).toBe('Tu programa no escucha en ningún puerto');
    expect(q<HTMLElement>('.api-offline').hidden).toBe(false);
    expect(q('.api-offline-text').textContent).toContain('Ejecutá tu programa para probarlos');
    // El ejemplo pasa a ser un link chico dentro del aviso.
    const example = q<HTMLElement>('.api-example');
    expect(example.parentElement?.classList.contains('api-offline')).toBe(true);
    expect(example.hidden).toBe(false);
    expect(example.classList.contains('api-example-inline')).toBe(true);
    expect(example.querySelector('summary')?.textContent).toBe('Ver un ejemplo mínimo');
    expect(example.querySelector('pre')?.textContent).toContain('HttpServer.create');
    // La lista ocupa el lugar que dejó el bloque.
    expect(q<HTMLElement>('.api-layout').hidden).toBe(false);
    f.view.dispose();
  });

  it('moves the example back into the big block when the endpoints disappear, and out when they come', async () => {
    const f = await setup();
    await f.emit({
      status: status('no-server', { language: 'csharp' }),
      discovery: codeOnly(codeEndpoint()),
    });
    expect(q('.api-example').parentElement?.classList.contains('api-offline')).toBe(true);
    await f.emit({
      status: status('no-server', { language: 'csharp' }),
      discovery: { kind: 'none' },
    });
    expect(q('.api-example').parentElement?.classList.contains('api-waiting')).toBe(true);
    expect(q<HTMLElement>('.api-offline').hidden).toBe(true);
    f.view.dispose();
  });

  it('with several listeners the student still gets the block to choose, even with endpoints', async () => {
    const f = await setup();
    await f.emit({
      status: status('no-server', {
        language: 'java',
        choices: [
          { id: 'c1:8080', port: 8080 },
          { id: 'c1:9090', port: 9090 },
        ],
      }),
      discovery: codeOnly(codeEndpoint()),
    });
    expect(q<HTMLElement>('.api-waiting').hidden).toBe(false);
    expect(document.querySelectorAll('.api-choice')).toHaveLength(2);
    expect(q<HTMLElement>('.api-offline').hidden).toBe(true);
    f.view.dispose();
  });

  it('a click on an endpoint without a server shows its detail with Try disabled and says why', async () => {
    const f = await setup();
    await f.emit({
      status: status('no-server', { language: 'java' }),
      discovery: codeOnly(
        codeEndpoint({
          path: '/students/{id}',
          parameters: [{ name: 'id', in: 'path', required: true }],
        }),
      ),
    });
    await click(rows()[0] as Element);
    const detail = q('.api-stage .api-detail');
    expect(detail.querySelector('.api-method')?.textContent).toBe('GET');
    expect(detail.querySelector('.api-path')?.textContent).toBe('/students/{id}');
    expect(detail.textContent).toContain('id · path');
    expect(q('.api-origin').textContent).toBe('en tu código · src/Main.java:12');
    expect(q<HTMLButtonElement>('.api-send').disabled).toBe(true);
    expect(q<HTMLElement>('.api-offline-note').hidden).toBe(false);
    expect(q('.api-offline-note').textContent).toBe('Ejecutá tu programa para probarlo');
    expect(f.apiClient.apiSend).not.toHaveBeenCalled();
    f.view.dispose();
  });

  it('the note goes away and Try is enabled when the program starts, without losing the detail', async () => {
    const f = await setup();
    await f.emit({
      status: status('no-server', { language: 'java' }),
      discovery: codeOnly(codeEndpoint({ method: 'POST', path: '/students' })),
    });
    await click(rows()[0] as Element);
    expect(q<HTMLElement>('.api-offline-note').hidden).toBe(false);
    await f.emit({
      status: status('ready', { language: 'java' }),
      discovery: codeOnly(codeEndpoint({ method: 'POST', path: '/students' })),
    });
    expect(q<HTMLElement>('.api-offline-note').hidden).toBe(true);
    expect(q<HTMLButtonElement>('.api-send').disabled).toBe(false);
    expect(q('.api-detail-head .api-path').textContent).toBe('/students');
    f.view.dispose();
  });

  it('speaks English and Portuguese in the offline detail', async () => {
    const f = await setup();
    await f.emit({
      status: status('no-server', { language: 'java' }),
      discovery: codeOnly(codeEndpoint()),
    });
    await click(rows()[0] as Element);
    setLocale('en');
    await flush();
    expect(q('.api-offline-note').textContent).toBe('Run your program to try it');
    setLocale('pt');
    await flush();
    expect(q('.api-offline-note').textContent).toBe('Execute seu programa para testá-lo');
    f.view.dispose();
  });
});
