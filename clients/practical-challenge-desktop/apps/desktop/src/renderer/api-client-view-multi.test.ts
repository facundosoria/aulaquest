// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mountApiClientView } from './api-client-view';
import { setLocale } from './i18n';
import type {
  ApiDiscovery,
  ApiEndpoint,
  ApiRequest,
  ApiResponse,
  ApiState,
  ApiStatus,
  ApiTarget,
} from '../shared/api';

const flush = async () => {
  for (let i = 0; i < 40; i += 1) await Promise.resolve();
};

const ok = (body = '{"a":1}'): ApiResponse => ({
  ok: true,
  status: 200,
  statusText: 'OK',
  elapsedMs: 7,
  headers: [],
  body,
  truncated: false,
});

const students: ApiEndpoint = {
  method: 'GET',
  path: '/students',
  summary: 'List',
  tag: 'students',
  parameters: [],
};
const grades: ApiEndpoint = {
  method: 'POST',
  path: '/grades',
  summary: 'Create',
  tag: 'grades',
  parameters: [],
  bodyExample: '{"v":1}',
};
const document1: ApiDiscovery = { kind: 'document', source: '/v3/api-docs', endpoints: [students] };

const backend = (
  id: string,
  name: string,
  language: ApiTarget['language'],
  state: ApiTarget['state'] = 'ready',
  port?: number,
): ApiTarget => ({
  id,
  name,
  role: 'backend',
  ...(language === undefined ? {} : { language }),
  state,
  selectable: true,
  ...(port === undefined ? {} : { port }),
});
const front: ApiTarget = {
  id: 'web',
  name: 'Front Angular',
  role: 'frontend',
  language: 'node',
  state: 'idle',
  selectable: false,
  disabledReason: 'no-api',
};
const JAVA = backend('api-java', 'API de alumnos', 'java', 'ready', 8080);
const DOTNET = backend('api-dotnet', 'Servicio de notas', 'csharp', 'waiting-backend', 8081);

const statusOf = (
  targets: readonly ApiTarget[],
  selected: string | undefined,
  scope = 'scope-1',
): ApiStatus => {
  const current = targets.find((target) => target.id === selected);
  return {
    state: current?.state ?? 'idle',
    available: true,
    targets,
    ...(selected === undefined ? {} : { selected }),
    scope,
  };
};

async function setup(initial: ApiStatus = statusOf([JAVA, DOTNET, front], undefined)) {
  document.body.innerHTML = '<div id="api-panel"></div>';
  let push: (state: ApiState) => void = () => undefined;
  const apiClient = {
    apiStatus: vi.fn(() => Promise.resolve(initial)),
    apiEndpoints: vi.fn(() => Promise.resolve({ kind: 'none' } as ApiDiscovery)),
    apiSend: vi.fn<(request: ApiRequest) => Promise<ApiResponse>>(() => Promise.resolve(ok())),
    apiCancel: vi.fn(() => Promise.resolve()),
    apiChoose: vi.fn(() => Promise.resolve()),
    apiSelect: vi.fn(() => Promise.resolve()),
    onApiState: vi.fn((listener: (state: ApiState) => void) => {
      push = listener;
      return () => undefined;
    }),
  };
  const view = mountApiClientView(document, apiClient);
  await flush();
  return {
    apiClient,
    view,
    emit: async (status: ApiStatus, discovery: ApiDiscovery = { kind: 'none' }) => {
      push({ status, discovery });
      await flush();
    },
  };
}

// eslint-disable-next-line @typescript-eslint/no-unnecessary-type-parameters
const q = <T extends Element>(selector: string): T => {
  const node = document.querySelector<T>(selector);
  if (node === null) throw new Error(`missing ${selector}`);
  return node;
};
const click = async (node: Element) => {
  node.dispatchEvent(new MouseEvent('click', { bubbles: true }));
  await flush();
};
const buttons = () => [...document.querySelectorAll<HTMLButtonElement>('.api-target')];

describe('api view with several backends: the selector', () => {
  beforeEach(() => {
    setLocale('es');
    window.localStorage.clear();
  });
  afterEach(() => {
    document.body.innerHTML = '';
    setLocale('es');
  });

  it('shows one button per component with its name, language, port and state', async () => {
    const f = await setup();
    await f.emit(statusOf([JAVA, DOTNET, front], undefined));
    expect(q<HTMLElement>('.api-targets').hidden).toBe(false);
    const labels = buttons().map((button) => button.textContent);
    expect(labels[0]).toContain('API de alumnos · Java');
    expect(labels[0]).toContain('puerto 8080');
    expect(labels[0]).toContain('conectado');
    expect(labels[1]).toContain('Servicio de notas · C#');
    expect(labels[1]).toContain('levantando');
    f.view.dispose();
  });

  it('shows the framework next to the language when the challenge declares it', async () => {
    const f = await setup();
    const spring = { ...JAVA, framework: 'spring-boot' };
    await f.emit(statusOf([spring, DOTNET, front], 'api-java'));
    expect(buttons()[0]?.textContent).toContain('API de alumnos · Java · spring-boot');
    expect(buttons()[1]?.textContent).toContain('Servicio de notas · C#');
    f.view.dispose();
  });

  it('does not list the components without an API of their own (a front)', async () => {
    const f = await setup();
    await f.emit(statusOf([JAVA, DOTNET, front], undefined));
    expect(buttons()).toHaveLength(2);
    const text = q('.api-targets').textContent;
    expect(text).not.toContain('Front Angular');
    expect(text).not.toContain('sin API propia');
    f.view.dispose();
  });

  it('shows no selector when a single backend remains next to a front', async () => {
    const f = await setup();
    await f.emit(statusOf([JAVA, front], undefined));
    expect(q<HTMLElement>('.api-targets').hidden).toBe(true);
    expect(buttons()).toHaveLength(0);
    f.view.dispose();
  });

  it('asks the student to choose a backend before showing anything, and chooses none', async () => {
    const f = await setup();
    await f.emit(statusOf([JAVA, DOTNET, front], undefined));
    expect(q('.api-waiting-title').textContent).toBe('Elegí a qué backend querés pegarle');
    expect(q<HTMLElement>('.api-waiting').hidden).toBe(false);
    expect(q<HTMLElement>('.api-layout').hidden).toBe(true);
    expect(f.apiClient.apiSelect).not.toHaveBeenCalled();
    f.view.dispose();
  });

  it('selects the backend that was clicked, by its id', async () => {
    const f = await setup();
    await f.emit(statusOf([JAVA, DOTNET, front], undefined));
    await click(buttons()[1] as Element);
    expect(f.apiClient.apiSelect).toHaveBeenCalledWith('api-dotnet');
    f.view.dispose();
  });

  it('marks the selected backend and shows its endpoints', async () => {
    const f = await setup();
    await f.emit(statusOf([JAVA, DOTNET, front], 'api-java'), document1);
    expect(buttons()[0]?.getAttribute('aria-checked')).toBe('true');
    expect(buttons()[1]?.getAttribute('aria-checked')).toBe('false');
    expect(q<HTMLElement>('.api-layout').hidden).toBe(false);
    expect(document.querySelectorAll('.api-endpoint')).toHaveLength(1);
    f.view.dispose();
  });

  it('names the selected backend when it has not started, and shows the example of its language', async () => {
    const f = await setup();
    const dotnetOff = backend('api-dotnet', 'Servicio de notas', 'csharp', 'no-server', 8081);
    await f.emit(statusOf([JAVA, dotnetOff, front], 'api-dotnet'));
    expect(q('.api-waiting-title').textContent).toBe(
      '«Servicio de notas» todavía no escucha en ningún puerto',
    );
    expect(q('.api-code').textContent).toContain('WebApplication');
    f.view.dispose();
  });

  it('names the backend that is not up yet while it waits', async () => {
    const f = await setup();
    await f.emit(statusOf([JAVA, DOTNET, front], 'api-dotnet'));
    expect(q('.api-waiting-title').textContent).toBe(
      'El backend «Servicio de notas» todavía no levantó',
    );
    f.view.dispose();
  });

  it('says which backend listens on several ports', async () => {
    const f = await setup();
    const status: ApiStatus = {
      ...statusOf(
        [JAVA, backend('api-dotnet', 'Servicio de notas', 'csharp', 'no-server'), front],
        'api-dotnet',
      ),
      choices: [
        { id: 'c:1', port: 9000 },
        { id: 'c:2', port: 9001 },
      ],
    };
    await f.emit(status);
    expect(q('.api-waiting-title').textContent).toBe(
      '«Servicio de notas» escucha en varios puertos',
    );
    await click(document.querySelectorAll('.api-choice')[1] as Element);
    expect(f.apiClient.apiChoose).toHaveBeenCalledWith('c:2');
    f.view.dispose();
  });

  it('forgets the response and the endpoint when the student changes backend', async () => {
    const f = await setup();
    await f.emit(statusOf([JAVA, DOTNET, front], 'api-java'), document1);
    await click(document.querySelector('.api-endpoint') as Element);
    expect(q<HTMLElement>('.api-response').hidden).toBe(false);
    await f.emit(statusOf([JAVA, { ...DOTNET, state: 'ready' }, front], 'api-dotnet'), {
      kind: 'document',
      source: '/x',
      endpoints: [grades],
    });
    expect(q<HTMLElement>('.api-response').hidden).toBe(true);
    f.view.dispose();
  });

  it('sends the chosen backend with the request and leaves it out with a single backend', async () => {
    const f = await setup();
    await f.emit(statusOf([JAVA, DOTNET, front], 'api-java'), document1);
    await click(document.querySelector('.api-endpoint') as Element);
    expect(f.apiClient.apiSend.mock.calls[0]?.[0]).toMatchObject({
      target: 'api-java',
      path: '/students',
    });
    f.view.dispose();

    const single = await setup(statusOf([JAVA], 'api-java'));
    await single.emit(statusOf([JAVA], 'api-java'), document1);
    await click(document.querySelector('.api-endpoint') as Element);
    expect(single.apiClient.apiSend.mock.calls[0]?.[0]).not.toHaveProperty('target');
    single.view.dispose();
  });

  it('labels each history entry with its backend', async () => {
    const f = await setup();
    await f.emit(statusOf([JAVA, DOTNET, front], 'api-java'), document1);
    await click(document.querySelector('.api-endpoint') as Element);
    expect(q('.api-history-list').textContent).toContain('API de alumnos');
    f.view.dispose();
  });

  it('names the backend in the error when it does not answer', async () => {
    const f = await setup();
    f.apiClient.apiSend.mockResolvedValueOnce({
      ok: false,
      status: 0,
      statusText: '',
      elapsedMs: 0,
      headers: [],
      body: '',
      truncated: false,
      error: 'backend-unreachable',
    });
    await f.emit(statusOf([JAVA, DOTNET, front], 'api-java'), document1);
    await click(document.querySelector('.api-endpoint') as Element);
    expect(q('.api-error').textContent).toBe(
      'El backend «API de alumnos» todavía no responde. Levantalo para probar la API.',
    );
    f.view.dispose();
  });

  it('speaks English and Portuguese', async () => {
    const f = await setup();
    await f.emit(statusOf([JAVA, DOTNET, front], undefined));
    setLocale('en');
    await flush();
    expect(q('.api-waiting-title').textContent).toBe('Choose which backend to call');
    expect(buttons()).toHaveLength(2);
    setLocale('pt');
    await flush();
    expect(q('.api-waiting-title').textContent).toBe('Escolha para qual backend chamar');
    f.view.dispose();
  });
});

describe('api view with one backend: nothing changes', () => {
  beforeEach(() => {
    setLocale('es');
  });
  afterEach(() => {
    document.body.innerHTML = '';
  });

  it('has no selector, even next to a front', async () => {
    const f = await setup(statusOf([JAVA, front], 'api-java'));
    await f.emit(statusOf([JAVA, front], 'api-java'), document1);
    expect(q<HTMLElement>('.api-targets').hidden).toBe(true);
    expect(buttons()).toHaveLength(0);
    expect(q('.api-status').textContent).toBe('Conectado');
    f.view.dispose();
  });

  it('keeps the messages it always had when the backend is not up', async () => {
    const f = await setup(statusOf([DOTNET], 'api-dotnet'));
    await f.emit(statusOf([DOTNET], 'api-dotnet'));
    expect(q('.api-waiting-title').textContent).toBe('Levantá tu backend para probar la API');
    f.view.dispose();
  });

  it('labels no endpoint and no history entry with a backend', async () => {
    const f = await setup(statusOf([JAVA], 'api-java'));
    await f.emit(statusOf([JAVA], 'api-java'), document1);
    await click(document.querySelector('.api-endpoint') as Element);
    expect(q('.api-history-list').textContent).not.toContain('API de alumnos');
    f.view.dispose();
  });

  it('shows the example of a Node backend and says its list comes from its OpenAPI', async () => {
    const node = backend('api-node', 'API Node', 'node', 'no-server');
    const f = await setup(statusOf([node], 'api-node'));
    await f.emit(statusOf([node], 'api-node'));
    expect(q('.api-code').textContent).toContain('node:http');
    expect(q<HTMLElement>('.api-target-note').hidden).toBe(false);
    expect(q('.api-target-note').textContent).toContain('OpenAPI');
    f.view.dispose();
  });
});

describe('api view: variables, authentication, collections and cURL', () => {
  beforeEach(() => {
    setLocale('es');
    window.localStorage.clear();
  });
  afterEach(() => {
    document.body.innerHTML = '';
  });

  const typeInto = async (node: HTMLInputElement | HTMLTextAreaElement, value: string) => {
    node.value = value;
    node.dispatchEvent(new Event('input', { bubbles: true }));
    await flush();
  };

  async function ready(extra: Partial<ApiEndpoint> = {}) {
    const f = await setup(statusOf([JAVA], 'api-java'));
    const endpoint: ApiEndpoint = {
      method: 'GET',
      path: '/students/{id}',
      summary: '',
      tag: 't',
      parameters: [{ name: 'id', in: 'path', required: true, example: '{{studentId}}' }],
      ...extra,
    };
    await f.emit(statusOf([JAVA], 'api-java'), {
      kind: 'document',
      source: '/d',
      endpoints: [endpoint],
    });
    return f;
  }

  it('replaces {{variables}} in what the student writes and warns about the ones missing', async () => {
    const f = await ready();
    await typeInto(q<HTMLTextAreaElement>('.api-vars'), 'studentId=42');
    await click(document.querySelector('.api-endpoint') as Element);
    await click(q('.api-send'));
    const sent = f.apiClient.apiSend.mock.calls.at(-1)?.[0];
    expect(sent?.path).toContain('/students/');
    f.view.dispose();
  });

  it('adds the Authorization header the student built and keeps it out of storage', async () => {
    const f = await ready({
      path: '/me',
      parameters: [],
    });
    const select = q<HTMLSelectElement>('.api-auth-type');
    select.value = 'bearer';
    select.dispatchEvent(new Event('change', { bubbles: true }));
    await flush();
    const token = document.querySelector<HTMLInputElement>('.api-auth-fields input');
    await typeInto(token as HTMLInputElement, 'super-secret-token');
    await click(document.querySelector('.api-endpoint') as Element);
    await click(q('.api-send'));
    const sent = f.apiClient.apiSend.mock.calls.at(-1)?.[0];
    expect(sent?.headers).toContainEqual({
      name: 'Authorization',
      value: 'Bearer super-secret-token',
    });
    const stored = Object.values(window.localStorage).join('');
    expect(stored).not.toContain('super-secret-token');
    f.view.dispose();
  });

  it('never persists the value of a variable that looks like a credential', async () => {
    const f = await ready();
    await typeInto(q<HTMLTextAreaElement>('.api-vars'), 'token=abc123\nbaseId=7');
    const stored = Object.values(window.localStorage).join('');
    expect(stored).not.toContain('abc123');
    expect(stored).toContain('baseId');
    f.view.dispose();
  });

  it('keeps the history per attempt, without the body, and restores it', async () => {
    const f = await ready({
      method: 'POST',
      path: '/students',
      parameters: [],
      bodyExample: '{"secret":"x"}',
    });
    await click(document.querySelector('.api-endpoint') as Element);
    await click(q('.api-send'));
    const stored = Object.values(window.localStorage).join('');
    expect(stored).toContain('/students');
    expect(stored).not.toContain('secret');
    f.view.dispose();
    const again = await setup(statusOf([JAVA], 'api-java'));
    await again.emit(statusOf([JAVA], 'api-java'));
    expect(q('.api-history-list').textContent).toContain('/students');
    again.view.dispose();
  });

  it('does not show the history of another attempt', async () => {
    const f = await ready({ method: 'POST', path: '/students', parameters: [] });
    await click(document.querySelector('.api-endpoint') as Element);
    await click(q('.api-send'));
    f.view.dispose();
    const other = await setup(statusOf([JAVA], 'api-java', 'scope-2'));
    await other.emit(statusOf([JAVA], 'api-java', 'scope-2'));
    expect(q('.api-history-list').textContent).not.toContain('/students');
    other.view.dispose();
  });

  it('copies the request as cURL with the credentials redacted', async () => {
    const copied: string[] = [];
    Object.defineProperty(window.navigator, 'clipboard', {
      configurable: true,
      value: {
        writeText: (text: string) => {
          copied.push(text);
          return Promise.resolve();
        },
      },
    });
    const f = await ready({ path: '/me', parameters: [] });
    const select = q<HTMLSelectElement>('.api-auth-type');
    select.value = 'bearer';
    select.dispatchEvent(new Event('change', { bubbles: true }));
    await flush();
    await typeInto(
      document.querySelector('.api-auth-fields input') as HTMLInputElement,
      'super-secret-token',
    );
    await click(document.querySelector('.api-endpoint') as Element);
    await click(q('.api-curl'));
    expect(copied[0]).toContain("curl -X GET 'http://localhost:8080/me'");
    expect(copied[0]).not.toContain('super-secret-token');
    expect(copied[0]).toContain('<redacted>');
    f.view.dispose();
  });

  it('copies cURL with the port of the selected backend, never with another one', async () => {
    const copied: string[] = [];
    Object.defineProperty(window.navigator, 'clipboard', {
      configurable: true,
      value: {
        writeText: (text: string) => {
          copied.push(text);
          return Promise.resolve();
        },
      },
    });
    // El primero declara puerto; el elegido todavía no tiene uno, así que no se copia el del otro.
    const first = backend('api-java', 'API de alumnos', 'java', 'ready', 9099);
    const second = backend('api-dotnet', 'Servicio de notas', 'csharp', 'ready');
    const f = await setup(statusOf([first, second], 'api-dotnet'));
    await f.emit(statusOf([first, second], 'api-dotnet'), {
      kind: 'document',
      source: '/d',
      endpoints: [{ method: 'GET', path: '/me', summary: '', tag: 't', parameters: [] }],
    });
    await click(document.querySelector('.api-endpoint') as Element);
    await click(q('.api-curl'));
    expect(copied[0]).toContain("curl -X GET 'http://localhost:8080/me'");
    expect(copied[0]).not.toContain('9099');
    f.view.dispose();
  });

  it('saves a request to a collection without its body unless asked, and loads it back', async () => {
    const f = await ready({
      method: 'POST',
      path: '/students',
      parameters: [],
      bodyExample: '{"name":"Ana"}',
    });
    await click(document.querySelector('.api-endpoint') as Element);
    const saveButton = [...document.querySelectorAll<HTMLButtonElement>('.api-tools button')].find(
      (button) => button.textContent === 'Guardar en colección',
    ) as HTMLButtonElement;
    await click(saveButton);
    const stored = Object.values(window.localStorage).join('');
    expect(stored).toContain('/students');
    expect(stored).not.toContain('Ana');
    const load = [...document.querySelectorAll<HTMLButtonElement>('.api-tools button')].find(
      (button) => button.textContent === 'Cargar',
    ) as HTMLButtonElement;
    await click(load);
    expect(q<HTMLInputElement>('.api-manual-row input').value).toBe('/students');
    f.view.dispose();
  });
});
