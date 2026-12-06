import { describe, expect, it, vi } from 'vitest';
import type { FrontendRunSnapshot } from '@tpi/core';
import { parseStack, stackFromWire, type Stack } from '@tpi/contracts';
import { createApiClientController } from './api-client-controller';
import { createEngineBackendProbe } from './api-backend-probe';
import { backendsOf, resolveApiAssociation } from './api-target';
import { createFrontendPreviewController } from './frontend-preview-controller';
import { frontendDeclarationsOf, resolvePreviewTargets } from './ide-controller';
import type { IntegratedEditorWindow } from './integrated-editor-window';
import type { RunnerAwareIdeProvider } from './runner-session';
import type { ApiHttp } from './api-http';
import type { ContainerEnginePort, ContainerInfo } from '@tpi/core';

const hash = (letter: string) => letter.repeat(64);
const limits = { cpus: 1, memory_mb: 512, timeout_sec: 60, pids: 128 };

/** Composición v2 de un desafío con backend web (api) y front (web), como las que arma Practical. */
function composition(apiImage: string, profile: 'maven' | 'dotnet'): Stack {
  const parsed = parseStack(
    stackFromWire({
      schema_version: 2,
      toolchains: [
        {
          alias: 'api',
          image: apiImage,
          workdir: '/workspace/components/api',
          kinds: ['RUN'],
          runner_profile: profile,
          component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
          readiness: { kind: 'HTTP', path: '/health', timeout_sec: 45 },
          limits,
        },
        {
          alias: 'web',
          image: `node@sha256:${hash('c')}`,
          workdir: '/workspace/components/web',
          kinds: ['RUN'],
          runner_profile: 'node',
          component: { function: 'FRONTEND', mode: 'BROWSER_DEV_SERVER' },
          depends_on: [{ component_id: 'api' }],
          limits,
        },
      ],
      services: [],
      ports: [
        { name: 'api', container_port: 8080, host_port: 18080, protocol: 'tcp', toolchain: 'api' },
        {
          name: 'web',
          container_port: 4200,
          host_port: 14200,
          protocol: 'tcp',
          toolchain: 'web',
          preview: true,
        },
      ],
      network: { egress: 'NONE', hosts: [] },
    }),
  );
  if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));
  return parsed.value;
}

const STACKS = [
  ['spring-boot', composition(`maven@sha256:${hash('a')}`, 'maven')],
  [
    'aspnet-core-efcore-sqlite',
    composition(`mcr.microsoft.com/dotnet/sdk@sha256:${hash('b')}`, 'dotnet'),
  ],
] as const;

const flush = async () => {
  for (let i = 0; i < 60; i += 1) await Promise.resolve();
};

/** Dos gateways falsos, uno por rol, para comprobar que cada controller toca sólo el suyo. */
function harness(stack: Stack) {
  const apiDispose = vi.fn(() => Promise.resolve());
  const apiGateway = {
    start: vi.fn(() => Promise.resolve({ containerId: 'api-gw', port: 4501, dispose: apiDispose })),
  };
  const previewDispose = vi.fn(() => Promise.resolve());
  const previewGateway = {
    start: vi.fn(() =>
      Promise.resolve({ containerId: 'preview-gw', port: 4500, dispose: previewDispose }),
    ),
  };
  const request = vi.fn<ApiHttp>(() =>
    Promise.resolve({
      status: 200,
      statusText: 'OK',
      headers: [],
      body: '{"status":"UP"}',
      truncated: false,
    }),
  );
  const api = createApiClientController({
    gateway: apiGateway,
    request,
    probe: () => Promise.resolve(true),
    deadlineMs: 5_000,
  });

  const listeners = new Set<(run: FrontendRunSnapshot) => void>();
  let editorState = {
    selected: 'ide',
    hasPreview: false,
    status: 'idle',
    error: null,
  } as { selected: string; hasPreview: boolean; status: string; error: string | null };
  const editor = {
    open: vi.fn(() => Promise.resolve()),
    close: vi.fn(),
    state: () => editorState,
    setStatus: vi.fn(),
    removePreview: vi.fn(() => {
      editorState = { selected: 'ide', hasPreview: false, status: 'idle', error: null };
    }),
    showPreview: vi.fn(() => {
      editorState = {
        ...editorState,
        selected: 'preview:web',
        hasPreview: true,
        status: 'available',
      };
      return Promise.resolve();
    }),
  };
  const provider = {
    subscribeFrontendRuns: vi.fn<RunnerAwareIdeProvider['subscribeFrontendRuns']>(
      (_id, listener) => {
        listeners.add(listener);
        return () => {
          listeners.delete(listener);
        };
      },
    ),
    cancelFrontendRun: vi.fn<RunnerAwareIdeProvider['cancelFrontendRun']>(() => false),
    discoverFrontendListener: vi.fn(() =>
      Promise.resolve({
        host: '172.18.0.3',
        port: 4200,
        internalNetwork: 'tpi-egt-s',
        sessionId: 's',
        runId: 'r',
        containerId: 'private',
      }),
    ),
  };
  const preview = createFrontendPreviewController({
    provider,
    editor: editor as unknown as IntegratedEditorWindow,
    gateway: previewGateway,
    probe: () => Promise.resolve(true),
    attempts: 2,
    deadlineMs: 5_000,
    sleep: () => Promise.resolve(),
  });
  const startFront = (): void => {
    const targets = resolvePreviewTargets(stack, 's');
    preview.start('s', frontendDeclarationsOf(stack, targets));
    const run: FrontendRunSnapshot = {
      sessionId: 's',
      attemptKey: 'a',
      runId: 'r',
      generation: 1,
      alias: 'web',
      command: ['npm', 'start'],
      workdir: '/workspace/components/web',
      status: 'running',
      intentionalStop: false,
      toolchain: {} as FrontendRunSnapshot['toolchain'],
    };
    for (const receive of [...listeners]) receive(run);
  };
  return {
    api,
    preview,
    apiGateway,
    apiDispose,
    previewGateway,
    previewDispose,
    editor,
    request,
    startFront,
  };
}

describe.each(STACKS)('composition %s: backend web + front', (_name, stack) => {
  it('the API tab points at the port of the api component, not at the front', () => {
    const association = resolveApiAssociation(stack, 's', 'a');
    expect(backendsOf(association as NonNullable<typeof association>)[0]).toMatchObject({
      declared: { host: 'api', port: 8080 },
      excludedPorts: [4200],
    });
    expect(
      backendsOf(resolveApiAssociation(stack, 's') as NonNullable<typeof association>)[0]?.language,
    ).toBe(_name === 'spring-boot' ? 'java' : 'csharp');
    // El destino de la vista previa es otro componente y otro puerto.
    expect(resolvePreviewTargets(stack, 's')[0]).toMatchObject({
      host: 'web',
      port: 4200,
      mode: 'BROWSER_DEV_SERVER',
    });
  });

  it('opens the API route to the api port while the preview stays available for the web', async () => {
    const h = harness(stack);
    const association = resolveApiAssociation(stack, 's', 'a');
    h.api.setAssociation(association);
    h.startFront();
    await flush();
    expect(h.apiGateway.start).toHaveBeenCalledWith(
      expect.objectContaining({ upstream: { host: 'api', port: 8080 } }),
    );
    expect(h.api.status().state).toBe('ready');
    expect(h.editor.showPreview).toHaveBeenCalledWith(
      expect.objectContaining({ port: 4500, serverPort: 4200 }),
      true,
    );
    expect(h.previewGateway.start).toHaveBeenCalledWith(
      expect.objectContaining({ upstream: { host: '172.18.0.3', port: 4200 } }),
    );
    // Cada rol usa su propio gateway: la API nunca recibe el del front ni al revés.
    expect(h.apiGateway.start).not.toHaveBeenCalledWith(
      expect.objectContaining({ upstream: { host: '172.18.0.3', port: 4200 } }),
    );
    await h.api.stop();
    await h.preview.stop();
  });

  it('closing the API does not close the preview, and closing the preview does not close the API', async () => {
    const h = harness(stack);
    h.api.setAssociation(resolveApiAssociation(stack, 's', 'a'));
    h.startFront();
    await flush();

    await h.api.stop();
    expect(h.apiDispose).toHaveBeenCalledOnce();
    expect(h.previewDispose).not.toHaveBeenCalled();
    expect(h.editor.removePreview).not.toHaveBeenCalled();
    expect(h.editor.state().hasPreview).toBe(true);

    h.api.setAssociation(resolveApiAssociation(stack, 's', 'a'));
    await flush();
    expect(h.api.status().state).toBe('ready');

    await h.preview.closePreview('preview:web');
    expect(h.previewDispose).toHaveBeenCalled();
    expect(h.editor.state().hasPreview).toBe(false);
    expect(h.apiDispose).toHaveBeenCalledOnce();
    expect(h.api.status().state).toBe('ready');
    expect(
      await h.api.send({ method: 'GET', path: '/health', query: [], headers: [], body: '' }),
    ).toMatchObject({ ok: true, status: 200 });
    await h.api.stop();
    await h.preview.stop();
  });

  it('listener inspection never mistakes the dev server of the front for the API', async () => {
    const container = (id: string, image: string): ContainerInfo => ({
      id,
      name: id,
      image,
      state: 'running',
      addresses: { 'tpi-egt-s': id === 'apiapiapiapi' ? '172.18.0.5' : '172.18.0.3' },
      labels: { 'tpi.session': 's', 'tpi.role': 'toolchain', 'tpi.run': `r-${id}` },
    });
    const association = resolveApiAssociation(stack, 's', 'a');
    const api = association === undefined ? undefined : backendsOf(association)[0];
    const apiImage = api?.image ?? '';
    const table = (...ports: string[]): string =>
      [
        '  sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode',
        ...ports.map(
          (port, index) =>
            `   ${String(index)}: 00000000:${port} 00000000:0000 0A 00000000:00000000 00:00000000 00000000  1000        0 1 1 0000000000000000 100 0 0 10 0`,
        ),
      ].join('\n');
    const containers = [
      container('apiapiapiapi', apiImage),
      container('webwebwebweb', `node@sha256:${hash('c')}`),
    ];
    const engine = {
      listContainers: vi.fn(() => Promise.resolve(containers)),
      inspectContainer: vi.fn((id: string) =>
        Promise.resolve(containers.find((c) => c.id === id) as ContainerInfo),
      ),
      attachProcess: vi.fn((request: { containerId: string; onStdout: (text: string) => void }) => {
        // El contenedor del api escucha en 8080 y además en 4200 (que es del front).
        request.onStdout(
          request.containerId === 'apiapiapiapi' ? table('1F90', '1068') : table('1068'),
        );
        return Promise.resolve({
          write: vi.fn(),
          endInput: vi.fn(),
          stop: vi.fn(),
          done: Promise.resolve({ exitCode: 0 }),
        });
      }),
    } as unknown as ContainerEnginePort;
    const found = await createEngineBackendProbe(engine).listeners({
      sessionId: 's',
      internalNetwork: 'tpi-egt-s',
      alias: api?.id ?? '',
      image: apiImage,
      matchByImage: true,
      excludedPorts: api?.excludedPorts ?? [],
    });
    expect(found.map((listener) => listener.port)).toEqual([8080]);
  });
});
