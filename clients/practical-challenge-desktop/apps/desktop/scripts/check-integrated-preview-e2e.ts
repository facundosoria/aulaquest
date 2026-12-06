/**
 * Real-runtime acceptance driver for the integrated frontend preview (T0 gates, T5).
 *
 * Runs inside real Electron (bundle with --external:electron) against a REAL Docker daemon: the real
 * IDE image and gateways, the real Node toolchain container started by the Runner for `npm start`,
 * the real preview gateway, the real frontend preview controller and the real integrated window.
 * Nothing here is mocked. The "student terminal" is `docker exec` into the IDE container, exactly
 * as the Runner bridge integration test does it. Every resource carries the probe session label and
 * only resources of that session are ever removed. It reports each scenario as passed, failed,
 * blocked or not_run; a scenario is `passed` only when its whole expected result was observed.
 *
 * The preview window here is a host Electron window (runtime flavour: host). It is NOT the
 * container/WSLg mode, so A18 is never inferred from this driver.
 */
import assert from 'node:assert/strict';
import { spawn, execFileSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
import {
  app,
  BaseWindow,
  WebContentsView,
  nativeTheme,
  webContents,
  type WebContents,
} from 'electron';
import type { IdeHandle } from '@tpi/core';
import { createIdeRuntime } from '../src/main/runtime';
import { createDevIdeImageSource } from '../src/main/adapters/dev-ide-image';
import { runCommand } from '../src/main/adapters/exec';
import { loadExampleStack } from '../src/main/example-stack';
import {
  componentPreviewId,
  createIntegratedEditorWindow,
  hasPreviewTab,
} from '../src/main/integrated-editor-window';
import { createFrontendPreviewController } from '../src/main/frontend-preview-controller';
import type { PreviewEntryStatus } from '../src/shared/ipc';
import {
  acceptanceReport,
  record,
  type AcceptanceStatus,
} from './fixtures/integrated-preview/harness';
import { MULTI_BACKEND_IDS } from './fixtures/integrated-preview/multi-backend';
import { runTwoBackendGateways } from './fixtures/integrated-preview/multi-backend-gateways';

const sessionId = `pr97probe-${randomBytes(3).toString('hex')}`;
const report = acceptanceReport(sessionId, MULTI_BACKEND_IDS);
const only = (process.env['TPI_E2E_ONLY'] ?? '').split(',').filter(Boolean);
const cycles = Number(process.env['TPI_E2E_CYCLES'] ?? 5);
const reportFile = process.env['TPI_E2E_REPORT'];
const fixtureSource = readFileSync(
  resolve('apps/desktop/scripts/fixtures/integrated-preview/server.mjs'),
  'utf8',
);
const backendSource = readFileSync(
  resolve('apps/desktop/scripts/fixtures/integrated-preview/backend-server.cjs'),
  'utf8',
);
/** Sessions of the two-backend scenario: their own labels, never the IDE session's. */
const multiBackendSessions: string[] = [];
app.on('window-all-closed', () => undefined);
const pause = (ms: number) => new Promise<void>((done) => setTimeout(done, ms));
const t0 = Date.now();
const log = (event: string, data: Record<string, unknown> = {}): void => {
  console.error(JSON.stringify({ t: Date.now() - t0, event, ...data }));
};
const dockerSync = (...args: string[]): string => {
  try {
    return execFileSync('docker', args, { encoding: 'utf8', timeout: 60_000 }).trim();
  } catch {
    return '';
  }
};
/** Like dockerSync, but a failed command is `undefined`, so a scenario can tell it from no output. */
const dockerOrUndefined = (...args: string[]): string | undefined => {
  try {
    return execFileSync('docker', args, { encoding: 'utf8', timeout: 60_000 }).trim();
  } catch {
    return undefined;
  }
};

// ---------- observation helpers ----------
/** The dev server of the example stack is its `node` component: its preview tab is `preview:node`. */
const FRONTEND_ID = componentPreviewId('node');
/** The frontend preview entry (id `preview:node`) state; an absent entry is the old `unavailable`. */
type FrontendState = PreviewEntryStatus['state'] | 'unavailable';
const frontendState = (entries: readonly PreviewEntryStatus[]): FrontendState =>
  entries.find((e) => e.id === FRONTEND_ID)?.state ?? 'unavailable';
const frontendStatus = (controller: { statuses(): readonly PreviewEntryStatus[] }): FrontendState =>
  frontendState(controller.statuses());
/** The URL the frontend preview page loads (statuses no longer carry it). */
const frontendUrl = (): string => previewPage()?.getURL() ?? '';

interface Timeline {
  t: number;
  status: FrontendState;
  hasPreview: boolean;
  selected: string;
}
const timeline: Timeline[] = [];
const sessionContainers = () =>
  dockerSync(
    'ps',
    '-a',
    '--filter',
    `label=tpi.session=${sessionId}`,
    '--format',
    '{{.Names}}|{{.Label "tpi.role"}}|{{.ID}}',
  )
    .split('\n')
    .filter(Boolean);
const rolesOf = (rows: string[]) => {
  const counts: Record<string, number> = {};
  for (const row of rows) {
    const role = row.split('|')[1] || 'unlabelled';
    counts[role] = (counts[role] ?? 0) + 1;
  }
  return counts;
};
const gatewayPorts = (): string[] =>
  sessionContainers()
    .filter((row) => row.includes('preview') || row.split('|')[1] === 'preview-gateway')
    .map((row) => dockerSync('port', row.split('|')[0] ?? '').replace(/\n/g, ' '))
    .filter(Boolean);
const toolchainRows = () => sessionContainers().filter((row) => row.split('|')[1] === 'toolchain');
const webContentsView = () =>
  webContents.getAllWebContents().map((item) => ({
    id: item.id,
    type: item.getType(),
    url: item.getURL().slice(0, 60),
    destroyed: item.isDestroyed(),
  }));
const devtoolsTargets = () =>
  webContentsView().filter((item) => item.url.startsWith('devtools://'));
const sessionNetworks = () =>
  dockerSync('network', 'ls', '--filter', `label=tpi.session=${sessionId}`, '--format', '{{.Name}}')
    .split('\n')
    .filter(Boolean);
function counts(label: string) {
  const rows = sessionContainers();
  const snapshot = {
    label,
    containers: rows.length,
    byRole: rolesOf(rows),
    toolchainContainers: toolchainRows().length,
    previewGatewayPublishedPorts: gatewayPorts(),
    webContents: webContentsView().length,
    devtoolsTargets: devtoolsTargets().length,
    windows: BaseWindow.getAllWindows().length,
    networks: sessionNetworks().length,
    mainRssMb: Math.round(process.memoryUsage().rss / 1048576),
  };
  report.observations.push({ counts: snapshot });
  return snapshot;
}

// ---------- the real app wiring ----------
let editor: ReturnType<typeof createIntegratedEditorWindow>;
let preview: ReturnType<typeof createFrontendPreviewController>;
let ide: IdeHandle;
let runtime: ReturnType<typeof createIdeRuntime>;
let ideContainer = '';
const shellContents = (): WebContents => {
  const found = webContents.getAllWebContents().find((item) => item.getURL().startsWith('file:'));
  assert(found, 'shell contents');
  return found;
};
const previewPage = (): WebContents | undefined =>
  webContents
    .getAllWebContents()
    .find(
      (item) =>
        /^http:\/\/127\.0\.0\.1:\d+\/$/.test(item.getURL()) &&
        !item.getURL().includes(new URL(ide.url).host),
    );
async function waitFor<T>(
  what: string,
  probe: () => T | undefined | false,
  ms = 60_000,
): Promise<T> {
  const end = Date.now() + ms;
  for (;;) {
    const value = probe();
    if (value) return value;
    if (Date.now() > end) throw new Error(`timed out waiting for ${what}; ${diagnostics()}`);
    await pause(100);
  }
}
function diagnostics(): string {
  const rows = toolchainRows();
  return `status=${JSON.stringify(preview.statuses())}; editor=${JSON.stringify(editor.state())}; timeline=${JSON.stringify(timeline.slice(-6))}; toolchains=${JSON.stringify(rows)}; previewGatewayPorts=${JSON.stringify(gatewayPorts())}; terminalTail=${lastOutput()}`;
}
const lastStatus = () => timeline.at(-1)?.status ?? 'unavailable';

// ---------- student terminal ----------
let pidSeq = 0;
let lastOutput: () => string = () => '';
interface Terminal {
  stdout: () => string;
  stderr: () => string;
  exited: () => number | null | undefined;
  ctrlC: () => void;
  done: Promise<number | null>;
}
function putFile(path: string, content: string, mode?: string): void {
  const script = `mkdir -p "$(dirname "$1")" && cat > "$1"${mode ? ` && chmod ${mode} "$1"` : ''}`;
  execFileSync(
    'docker',
    ['exec', '-i', '-u', '1000:1000', ideContainer, 'sh', '-c', script, 'sh', path],
    {
      input: content,
      timeout: 60_000,
    },
  );
}
const student = (script: string) =>
  dockerSync('exec', '-u', '1000:1000', '-w', '/workspace/app', ideContainer, 'sh', '-c', script);
function terminal(command: string): Terminal {
  const pidFile = `/tmp/probe-client-${String(++pidSeq)}.pid`;
  let out = '';
  let err = '';
  let exit: number | null | undefined;
  const child = spawn(
    'docker',
    [
      'exec',
      '-u',
      '1000:1000',
      '-w',
      '/workspace/app',
      ideContainer,
      'sh',
      '-c',
      `echo $$ > ${pidFile}; exec ${command}`,
    ],
    { stdio: ['ignore', 'pipe', 'pipe'] },
  );
  child.stdout.on('data', (chunk: Buffer) => (out += chunk.toString()));
  child.stderr.on('data', (chunk: Buffer) => (err += chunk.toString()));
  lastOutput = () => `${out.slice(-300)} | ${err.slice(-500)}`;
  const done = new Promise<number | null>((done) =>
    child.once('exit', (code) => {
      exit = code;
      done(code);
    }),
  );
  return {
    stdout: () => out,
    stderr: () => err,
    exited: () => exit,
    ctrlC: () => {
      student(`kill -TERM "$(cat ${pidFile})" 2>/dev/null; true`);
    },
    done,
  };
}
const NPM_START = 'npm start';
/** A local `ng` executable that only starts the technical fixture; it is not Angular. */
const NG_STAND_IN = [
  '#!/usr/bin/env node',
  "import { spawn } from 'node:child_process';",
  "spawn(process.execPath, ['server.mjs'], { stdio: 'inherit' }).on('exit', (code) => {",
  '  process.exit(code ?? 1);',
  '});',
  '',
].join('\n');
function writePackage(scripts: Record<string, string>): void {
  putFile(
    '/workspace/app/package.json',
    JSON.stringify({ name: 'probe', type: 'module', scripts }),
  );
}
const reset = async (): Promise<void> => {
  // Per-scenario cleanup: stop only this session's frontend run if one is still live.
  student('for f in /tmp/probe-client-*.pid; do kill -TERM "$(cat $f)" 2>/dev/null; done; true');
  await waitFor('toolchain containers released', () => toolchainRows().length === 0, 60_000).catch(
    () => undefined,
  );
  await waitFor(
    'preview settled',
    () => !['starting', 'ready'].includes(frontendStatus(preview)),
    30_000,
  ).catch(() => undefined);
  await pause(300);
};

type Leg = { name: string; status: AcceptanceStatus; evidence: string };
const results = new Map<string, Leg[]>();
const leg = (id: string, name: string, status: AcceptanceStatus, evidence: string) => {
  const list = results.get(id) ?? [];
  list.push({ name, status, evidence });
  results.set(id, list);
  log('leg', { id, name, status });
};
async function scenario(id: string, body: () => Promise<void>): Promise<void> {
  if (only.length > 0 && !only.includes(id)) return;
  log('scenario-start', { id });
  try {
    await body();
  } catch (error) {
    leg(id, 'scenario body', 'failed', `Exception: ${String(error).slice(0, 2500)}`);
  }
  try {
    await reset();
  } catch (error) {
    log('reset-error', { error: String(error) });
  }
}
async function readyPreview(command = NPM_START, ms = 90_000): Promise<Terminal> {
  const run = terminal(command);
  await waitFor(
    'preview ready',
    () => lastStatus() === 'ready' && hasPreviewTab(editor.state()),
    ms,
  );
  return run;
}
const first = <T>(value: T | undefined): T => {
  assert(value !== undefined);
  return value;
};

const f12Attempts: string[] = [];
/** Real F12 through the contents' keyboard path; retried because the OS may withhold window focus. */
async function f12(page: WebContents, open: boolean): Promise<number | undefined> {
  const window = first(BaseWindow.getAllWindows()[0]);
  let failure = '';
  for (let attempt = 1; attempt <= 3; attempt++) {
    window.show();
    window.setAlwaysOnTop(true);
    window.focus();
    await waitFor('window focus', () => window.isFocused(), 3_000).catch(() => undefined);
    window.setAlwaysOnTop(false);
    const target = open ? page : page.devToolsWebContents;
    assert(target, 'target contents');
    let keyReceived = false;
    const onInput = (_event: Electron.Event, input: Electron.Input): void => {
      if (input.key === 'F12') keyReceived = true;
    };
    target.on('before-input-event', onInput);
    target.focus();
    await pause(150);
    const focusState = { windowFocused: window.isFocused(), targetFocused: target.isFocused() };
    target.sendInputEvent({ type: 'keyDown', keyCode: 'F12' });
    target.sendInputEvent({ type: 'keyUp', keyCode: 'F12' });
    try {
      if (open)
        await waitFor(
          'tools opened',
          () => page.devToolsWebContents?.getURL().startsWith('devtools://') && toolsVisible(page),
          6_000,
        );
      else await waitFor('tools hidden', () => !toolsVisible(page), 6_000);
      f12Attempts.push(
        `${open ? 'open' : 'hide'}:attempt${String(attempt)}:ok:${JSON.stringify(focusState)}`,
      );
      return page.devToolsWebContents?.id;
    } catch {
      failure = `F12 ${open ? 'open' : 'hide'} failed (attempt ${String(attempt)}): keyReceivedByBeforeInputEvent=${String(keyReceived)}; ${JSON.stringify(focusState)}; pageDevToolsOpened=${String(page.isDevToolsOpened())}; devtoolsUrl=${page.devToolsWebContents?.getURL().slice(0, 40) ?? 'none'}; editor=${JSON.stringify(editor.state())}`;
      f12Attempts.push(failure);
    } finally {
      target.removeListener('before-input-event', onInput);
    }
  }
  throw new Error(failure);
}
/** Right-docked layout: page, 8px divider, tools; tools end at the window content width. */
function dockGeometry(page: WebContents) {
  const window = first(BaseWindow.getAllWindows()[0]);
  const viewOf = (contents: WebContents | null) =>
    window.contentView.children.find(
      (item): item is WebContentsView =>
        item instanceof WebContentsView && item.webContents.id === contents?.id,
    );
  const pageBounds = viewOf(page)?.getBounds();
  const toolsBounds = viewOf(page.devToolsWebContents)?.getBounds();
  const content = window.getContentBounds();
  const dockedRight =
    pageBounds !== undefined &&
    toolsBounds !== undefined &&
    toolsBounds.width > 0 &&
    toolsBounds.x + toolsBounds.width === content.width &&
    pageBounds.x + pageBounds.width + 8 === toolsBounds.x;
  return { pageBounds, toolsBounds, contentWidth: content.width, dockedRight };
}
function toolsVisible(page: WebContents): boolean {
  const tools = page.devToolsWebContents;
  const window = BaseWindow.getAllWindows()[0];
  if (!tools || !window) return false;
  const view = window.contentView.children.find(
    (item): item is WebContentsView =>
      item instanceof WebContentsView && item.webContents.id === tools.id,
  );
  return view?.getVisible() === true && view.getBounds().width > 0;
}

async function main(): Promise<void> {
  await app.whenReady();
  const baselineContents = new Set(webContents.getAllWebContents().map((item) => item.id));
  const containersBefore = dockerSync('ps', '-a', '--format', '{{.Names}}|{{.Status}}')
    .split('\n')
    .filter(Boolean);
  report.observations.push({ containersBefore, sessionId });
  const stack = loadExampleStack('node');
  runtime = createIdeRuntime({
    image: createDevIdeImageSource({
      run: runCommand,
      contextDir: 'images/ide',
      tag: process.env['TPI_E2E_IDE_TAG'] ?? 'tpi-ide:dev',
      buildIfMissing: false,
    }),
    stack,
    previewGateway: { upstreamHost: 'node', upstreamPort: 4200 },
    onRunEvent: (event) => {
      log('run-event', { type: event.type });
    },
    onWarning: (message) => {
      log('warning', { message });
    },
  });
  assert(runtime.previewGateway, 'runtime must expose the preview gateway');
  const a = Date.now();
  ide = await runtime.provider.start({ sessionId });
  ideContainer = ide.containerId;
  log('ide-started', { ms: Date.now() - a, container: ide.containerId.slice(0, 12) });
  editor = createIntegratedEditorWindow({
    shellFile: resolve('apps/desktop/out/renderer/editor-shell.html'),
    shellPreload: resolve('apps/desktop/out/preload/editor-shell.js'),
    onClosePreview: (id) => void preview.closePreview(id),
    onClosed: () => void preview.stop(),
  });
  preview = createFrontendPreviewController({
    provider: runtime.provider,
    editor,
    gateway: runtime.previewGateway,
    schedule: (callback, ms) => {
      const timer = setTimeout(callback, ms);
      return () => {
        clearTimeout(timer);
      };
    },
    publish: (status) => {
      const s = editor.state();
      timeline.push({
        t: Date.now() - t0,
        status: frontendState(status.previews),
        hasPreview: hasPreviewTab(s),
        selected: s.selected,
      });
    },
  });
  await editor.open(ide);
  preview.start(sessionId);
  putFile('/workspace/app/server.mjs', fixtureSource);
  writePackage({ start: 'node server.mjs' });
  const baseline = counts('baseline-after-ide-start');

  // ===== A01: start variants =====
  await scenario('A01', async () => {
    for (const [name, command, scripts] of [
      ['npm start', NPM_START, { start: 'node server.mjs' }],
      ['npm run start', 'npm run start', { start: 'node server.mjs' }],
      [
        'npx ng serve (technical stand-in bin, NOT Angular)',
        'npx ng serve',
        { start: 'node server.mjs' },
      ],
    ] as const) {
      writePackage(scripts);
      putFile('/workspace/app/node_modules/.bin/ng', NG_STAND_IN, '755');
      const from = timeline.length;
      const run = terminal(command);
      await waitFor(
        `${name} ready`,
        () => lastStatus() === 'ready' && hasPreviewTab(editor.state()),
        90_000,
      );
      const seen = timeline.slice(from);
      const starting = seen.findIndex((row) => row.status === 'starting');
      const readyAt = seen.findIndex((row) => row.status === 'ready');
      const startingWithTab = seen.filter(
        (row) => row.status === 'starting' && row.hasPreview,
      ).length;
      const ok =
        starting >= 0 &&
        starting < readyAt &&
        startingWithTab === 0 &&
        editor.state().selected === FRONTEND_ID;
      leg(
        'A01',
        name,
        ok ? 'passed' : 'failed',
        `timeline=${JSON.stringify(seen.map((row) => `${row.status}/tab=${row.hasPreview}/${row.selected}`))}`,
      );
      assert(run.exited() === undefined);
      await reset();
    }
  });

  // ===== A02: startup error / timeout =====
  await scenario('A02', async () => {
    writePackage({ start: 'sh -c "echo boom-diagnostic >&2; exit 3"' });
    const from = timeline.length;
    const run = terminal(NPM_START);
    await run.done;
    await pause(4_000);
    const seen = timeline.slice(from);
    const tab = seen.some((row) => row.hasPreview) || hasPreviewTab(editor.state());
    leg(
      'A02',
      'startup exit before listening',
      !tab &&
        editor.state().selected === 'ide' &&
        /boom-diagnostic/.test(run.stderr() + run.stdout())
        ? 'passed'
        : 'failed',
      `exit=${String(run.exited())}; hasPreview=${String(tab)}; selected=${editor.state().selected}; terminalHasDiagnostic=${/boom-diagnostic/.test(run.stderr() + run.stdout())}; statuses=${JSON.stringify(seen.map((r) => r.status))}`,
    );
    writePackage({ start: 'node server.mjs' });
  });

  // ===== A03: Ctrl+C before readiness incl. late probe =====
  await scenario('A03', async () => {
    writePackage({ start: 'env START_DELAY_MS=6000 node server.mjs' });
    const from = timeline.length;
    const run = terminal(NPM_START);
    await waitFor('run is starting', () => lastStatus() === 'starting', 30_000);
    await pause(1_000);
    run.ctrlC();
    await run.done;
    await pause(12_000); // beyond the fixture delay: a late successful probe would open a tab here
    const seen = timeline.slice(from);
    const tab = hasPreviewTab(editor.state()) || seen.some((row) => row.hasPreview);
    const ok = !tab && toolchainRows().length === 0 && gatewayPorts().length === 0;
    leg(
      'A03',
      'Ctrl+C before readiness with delayed listener',
      ok ? 'passed' : 'failed',
      `hasPreview=${String(tab)}; toolchains=${toolchainRows().length}; gatewayPorts=${JSON.stringify(gatewayPorts())}; statuses=${JSON.stringify(seen.map((r) => r.status))}`,
    );
    writePackage({ start: 'node server.mjs' });
  });

  // ===== A04: close preview via the real shell control (IPC) =====
  await scenario('A04', async () => {
    const run = await readyPreview();
    const page = first(previewPage());
    const gatewayBefore = gatewayPorts();
    await f12(page, true);
    const toolsBefore = devtoolsTargets().length;
    await shellContents().executeJavaScript(
      'document.querySelector("#preview-tabs .tab-close").click()',
    );
    await waitFor('preview removed', () => !hasPreviewTab(editor.state()), 40_000);
    await waitFor('run stopped', () => run.exited() !== undefined, 40_000);
    await waitFor('toolchain gone', () => toolchainRows().length === 0, 40_000);
    const terminalOk = student('echo terminal-ok') === 'terminal-ok';
    const ok =
      page.isDestroyed() &&
      devtoolsTargets().length === 0 &&
      gatewayPorts().length === 0 &&
      terminalOk &&
      editor.state().selected === 'ide';
    leg(
      'A04',
      'close control with DevTools open',
      ok ? 'passed' : 'failed',
      `devtoolsBefore=${toolsBefore}; pageDestroyed=${page.isDestroyed()}; devtoolsAfter=${devtoolsTargets().length}; gatewayBefore=${JSON.stringify(gatewayBefore)}; gatewayAfter=${JSON.stringify(gatewayPorts())}; runExit=${String(run.exited())}; ideTerminalUsable=${terminalOk}; ideContainerStillRunning=${dockerSync('inspect', '-f', '{{.State.Running}}', ideContainer)}`,
    );
  });

  // ===== A05: Ctrl+C after readiness =====
  await scenario('A05', async () => {
    const run = await readyPreview();
    const from = timeline.length;
    run.ctrlC();
    await run.done;
    await waitFor('preview removed', () => !hasPreviewTab(editor.state()), 40_000);
    await pause(1_500);
    const seen = timeline.slice(from);
    const ok =
      !seen.some((row) => row.status === 'error') &&
      editor.state().status === 'idle' &&
      toolchainRows().length === 0 &&
      gatewayPorts().length === 0;
    leg(
      'A05',
      'Ctrl+C after readiness',
      ok ? 'passed' : 'failed',
      `runExit=${String(run.exited())}; statuses=${JSON.stringify(seen.map((r) => r.status))}; editorStatus=${editor.state().status}; toolchains=${toolchainRows().length}; gatewayPorts=${JSON.stringify(gatewayPorts())}`,
    );
  });

  // ===== A06 / A07: crash after readiness, manual restart incl. failed retry =====
  await scenario('A06', async () => {
    const run = await readyPreview();
    const url = first(frontendStatus(preview) === 'ready' ? frontendUrl() || undefined : undefined);
    editor.select('ide');
    const from = timeline.length;
    const crashed = await fetch(`${url}crash`, {
      method: 'POST',
      signal: AbortSignal.timeout(5_000),
    }).then(
      (r) => r.status,
      (e: unknown) => `fetch-error:${String(e)}`,
    );
    await waitFor('error status', () => lastStatus() === 'error', 40_000);
    await pause(3_000);
    const state = editor.state();
    const restarted = toolchainRows().length > 0;
    const seen = timeline.slice(from);
    const ok =
      state.status === 'error' && hasPreviewTab(state) && state.selected === 'ide' && !restarted;
    leg(
      'A06',
      'crash (process exit 23) after readiness, IDE selected',
      ok ? 'passed' : 'failed',
      `crashRequest=${String(crashed)}; editor=${JSON.stringify(state)}; autoRestart=${restarted}; statuses=${JSON.stringify(seen.map((r) => r.status))}; runExit=${String(run.exited())}`,
    );
    // OOM and run-timeout legs are not exercised by this driver.
    leg(
      'A06',
      'OOM and run-timeout after readiness',
      'not_run',
      'Only a process crash (exit 23) was driven; no OOM or timeoutSec expiry was provoked in this run.',
    );

    // ----- A07 continues from the crashed state: failed retry, then successful retry -----
    writePackage({ start: 'sh -c "echo retry-fail >&2; exit 4"' });
    const retryFail = terminal(NPM_START);
    await retryFail.done;
    await pause(3_000);
    const tabsAfterFailed = webContentsView().filter((c) =>
      c.url.startsWith('http://127.0.0.1'),
    ).length;
    writePackage({ start: 'node server.mjs' });
    const good = terminal(NPM_START);
    await waitFor(
      'retry ready',
      () => lastStatus() === 'ready' && editor.state().status === 'available',
      90_000,
    );
    const pages = webContentsView().filter(
      (c) => /^http:\/\/127\.0\.0\.1:\d+\/$/.test(c.url) && !c.url.includes(new URL(ide.url).host),
    );
    const okRetry =
      hasPreviewTab(editor.state()) &&
      editor.state().selected === FRONTEND_ID &&
      pages.length === 1;
    leg(
      'A07',
      'failed retry then successful retry',
      okRetry ? 'passed' : 'failed',
      `previewPagesAfterFailedRetry=${tabsAfterFailed}; afterSuccess editor=${JSON.stringify(editor.state())}; previewPages=${pages.length}; failedRetryExit=${String(retryFail.exited())}`,
    );
    good.ctrlC();
    await good.done;
  });

  // ===== A08 / A09 / A10 / A20 (native window behavior against a live frontend) =====
  await scenario('A08', async () => {
    const run = await readyPreview();
    const page = first(previewPage());
    await page.executeJavaScript('document.querySelector("input").value = "kept-state"');
    const toolsId = await f12(page, true);
    const pageId = page.id;
    editor.select('ide');
    const ideSelected = editor.state().selected;
    const terminalWhileIde = student('echo terminal-ok') === 'terminal-ok';
    await shellContents().executeJavaScript(
      'document.querySelector("#preview-tabs [role=tab]").click()',
    );
    await pause(500);
    const value = (await page.executeJavaScript('document.querySelector("input").value')) as string;
    const same = previewPage()?.id === pageId && page.devToolsWebContents?.id === toolsId;
    const ok =
      value === 'kept-state' &&
      same &&
      ideSelected === 'ide' &&
      terminalWhileIde &&
      editor.state().selected === FRONTEND_ID;
    leg(
      'A08',
      'switch IDE/preview with tools open (page state, identities)',
      ok ? 'passed' : 'failed',
      `inputValue=${value}; pageId=${pageId}; toolsId=${String(toolsId)}; sameIdentitiesAfterSwitch=${same}; ideTerminalUsable=${terminalWhileIde}`,
    );
    leg(
      'A08',
      'terminal output, breakpoints and selection inside code-server',
      'not_run',
      'Breakpoints and editor selection need interactive code-server input; not driven here.',
    );

    // A09
    const toolsAfterHide = await f12(page, false);
    const hiddenRetained = !page.devToolsWebContents?.isDestroyed();
    const reopened = await f12(page, true);
    const windows = BaseWindow.getAllWindows().length;
    const dock = dockGeometry(page);
    leg(
      'A09',
      'F12 from page and tools, retained tools, single window, tools docked right',
      hiddenRetained &&
        reopened === toolsId &&
        windows === 1 &&
        toolsAfterHide === toolsId &&
        dock.dockedRight
        ? 'passed'
        : 'failed',
      `toolsIdOpen=${String(toolsId)}; afterHide=${String(toolsAfterHide)}; reopened=${String(reopened)}; windows=${windows}; dock=${JSON.stringify(dock)}`,
    );
    leg(
      'A09',
      'F12 from IDE tab and IDE shortcut independence',
      'not_run',
      'F12 while the IDE tab is selected is intentionally ignored by the window; code-server shortcut independence was not driven.',
    );

    // A10
    const runIdBefore = dockerSync(
      'ps',
      '--filter',
      `label=tpi.session=${sessionId}`,
      '--filter',
      'label=tpi.role=toolchain',
      '--format',
      '{{.ID}}',
    );
    const loaded = new Promise<void>((done) => page.once('did-finish-load', done));
    await shellContents().executeJavaScript('document.getElementById("reload").click()');
    await Promise.race([loaded, pause(10_000)]);
    const runIdAfter = dockerSync(
      'ps',
      '--filter',
      `label=tpi.session=${sessionId}`,
      '--filter',
      'label=tpi.role=toolchain',
      '--format',
      '{{.ID}}',
    );
    leg(
      'A10',
      'reload with live frontend',
      runIdBefore === runIdAfter && runIdAfter !== '' && run.exited() === undefined
        ? 'passed'
        : 'failed',
      `toolchainBefore=${runIdBefore}; toolchainAfter=${runIdAfter}; terminalRunExited=${String(run.exited())}; ideRunning=${dockerSync('inspect', '-f', '{{.State.Running}}', ideContainer)}`,
    );

    // A20 (window resize + keyboard divider + theme), driven through the real shell
    const window0 = first(BaseWindow.getAllWindows()[0]);
    const beforeBounds = window0.getContentBounds();
    window0.setContentSize(1000, 700);
    await pause(500);
    const resized = window0.getContentBounds();
    const layout = (await shellContents().executeJavaScript(
      'JSON.stringify({sep: document.getElementById("tools-divider").getAttribute("aria-valuenow"), hidden: document.getElementById("tools-divider").hidden})',
    )) as string;
    await shellContents().executeJavaScript('document.getElementById("tools-divider").focus()');
    shellContents().sendInputEvent({ type: 'keyDown', keyCode: 'Left' });
    shellContents().sendInputEvent({ type: 'keyUp', keyCode: 'Left' });
    await pause(400);
    const afterKey = (await shellContents().executeJavaScript(
      'document.getElementById("tools-divider").getAttribute("aria-valuenow")',
    )) as string;
    nativeTheme.themeSource = 'dark';
    await pause(400);
    const dark = (await shellContents().executeJavaScript(
      'getComputedStyle(document.body).backgroundColor',
    )) as string;
    nativeTheme.themeSource = 'light';
    await pause(400);
    const light = (await shellContents().executeJavaScript(
      'getComputedStyle(document.body).backgroundColor',
    )) as string;
    nativeTheme.themeSource = 'system';
    const okLayout =
      resized.width < beforeBounds.width &&
      dark !== light &&
      afterKey !== (JSON.parse(layout) as { sep: string }).sep;
    leg(
      'A20',
      'resize, keyboard divider (Left), dark/light theme via real shell',
      okLayout ? 'passed' : 'failed',
      `content ${beforeBounds.width}x${beforeBounds.height} -> ${resized.width}x${resized.height}; divider ${layout}; afterLeftKey=${afterKey}; bodyBg dark=${dark} light=${light}`,
    );
    leg(
      'A20',
      'physical OS pointer hit-testing on the 8px divider',
      'blocked',
      'Requires a human with a real pointer (T5R). Synthetic IPC/keyboard events do not prove OS hit-testing.',
    );
    window0.setContentSize(beforeBounds.width, beforeBounds.height);
    run.ctrlC();
    await run.done;
  });

  // ===== A11: occupied normal port -> alternate listener =====
  await scenario('A11', async () => {
    writePackage({
      start:
        'sh -c "node -e \\"const s=require(\'net\').createServer().listen(4200,\'0.0.0.0\',()=>setTimeout(()=>s.close(),6000))\\" & sleep 1; exec node server.mjs"',
    });
    const run = terminal(NPM_START);
    await waitFor('preview ready on alternate port', () => lastStatus() === 'ready', 90_000).catch(
      () => undefined,
    );
    const status = frontendStatus(preview);
    const bound = toolchainRows().length === 1 ? student('true') : '';
    const row = toolchainRows()[0]?.split('|')[0] ?? '';
    const listeners = row
      ? dockerSync('exec', row, 'cat', '/proc/net/tcp')
          .split('\n')
          .filter((l) => / 0A /.test(l))
          .map((l) => l.trim().split(/\s+/)[1])
      : [];
    leg(
      'A11',
      'normal port 4200 temporarily occupied, fixture falls to 4201',
      status === 'ready' && listeners.some((l) => l?.endsWith(':1069')) ? 'passed' : 'failed',
      `status=${JSON.stringify(status)}; toolchainListenersHex=${JSON.stringify(listeners)} (1069 hex = 4201); ${bound}`,
    );
    run.ctrlC();
    await run.done.catch(() => undefined);
    writePackage({ start: 'node server.mjs' });
  });

  // ===== A12: hostile output, unrelated HTTP listener =====
  await scenario('A12', async () => {
    writePackage({
      start:
        'sh -c "echo http://evil.example:80/ ; echo Local: http://169.254.169.254/ ; exec node server.mjs"',
    });
    const run = terminal(NPM_START);
    await waitFor('ready', () => lastStatus() === 'ready', 90_000);
    const status = frontendStatus(preview);
    const pageUrl = frontendUrl();
    const loopback = /^http:\/\/127\.0\.0\.1:\d+\/$/.test(pageUrl) && status === 'ready';
    leg(
      'A12',
      'malicious URL printed in terminal output is ignored',
      loopback ? 'passed' : 'failed',
      `terminalPrinted=${JSON.stringify(
        run
          .stdout()
          .split('\n')
          .filter((l) => l.startsWith('http') || l.startsWith('Local')),
      )}; status=${status}; pagePointsTo=${pageUrl}`,
    );
    // An unrelated HTTP listener in its own BUILD run (a second Node server run would be refused
    // by the one-server-per-alias rule). It lives in another toolchain container of the session.
    const sibling = terminal(
      "tpi-run --kind BUILD node -- node -e \"require('http').createServer((q,s)=>s.end('x')).listen(4300,'0.0.0.0')\"",
    );
    await waitFor('second toolchain container', () => toolchainRows().length === 2, 30_000).catch(
      () => undefined,
    );
    await pause(4_000);
    const siblingLive = sibling.exited() === undefined && toolchainRows().length === 2;
    const stillSame = frontendStatus(preview) === 'ready' && previewPage()?.getURL() === pageUrl;
    leg(
      'A12',
      'unrelated second toolchain listener does not retarget or cancel the preview',
      !siblingLive ? 'not_run' : stillSame && run.exited() === undefined ? 'passed' : 'failed',
      `siblingLive=${String(siblingLive)} (the unrelated listener must really be running for this leg to count); siblingExit=${String(sibling.exited())}; siblingStderr=${sibling.stderr().slice(-160).trim()}; toolchains=${toolchainRows().length}; status=${JSON.stringify(preview.statuses())}; frontendRunExited=${String(run.exited())}`,
    );
    sibling.ctrlC();
    leg(
      'A12',
      'another session cannot attach to this session preview',
      'not_run',
      'A second live session was not started by this driver. Foreign-session rejection is covered by the hostile gateway integration test (see run record) and unit tests, not by this scenario.',
    );
    run.ctrlC();
    await run.done;
  });

  // ===== A13 / A19: HMR + automatic server restart with IDE selected; no /healthz =====
  await scenario('A13', async () => {
    writePackage({ start: 'sh -c "while true; do node server.mjs; sleep 1; done"' });
    const run = await readyPreview();
    const url = frontendUrl();
    const health = await fetch(`${url}healthz`).then(
      (r) => r.status,
      () => -1,
    );
    editor.select('ide');
    const page = first(previewPage());
    const update = await fetch(`${url}update`, { method: 'POST' }).then(
      (r) => r.status,
      () => -1,
    );
    await pause(1_500);
    const hmr = (await page.executeJavaScript(
      'document.querySelector("output").textContent',
    )) as string;
    const from = timeline.length;
    await fetch(`${url}crash`, { method: 'POST' }).catch(() => undefined);
    await pause(8_000);
    await waitFor('ready again', () => lastStatus() === 'ready', 40_000).catch(() => undefined);
    const seen = timeline.slice(from);
    const ok =
      hmr === '1' &&
      editor.state().selected === 'ide' &&
      lastStatus() === 'ready' &&
      run.exited() === undefined &&
      !seen.some((row) => row.status === 'error');
    leg(
      'A13',
      'HMR websocket update and automatic server restart while IDE selected',
      ok ? 'passed' : 'failed',
      `updateStatus=${update}; outputAfterUpdate=${hmr}; selectedAfterRestart=${editor.state().selected}; statuses=${JSON.stringify(seen.map((r) => r.status))}; runExit=${String(run.exited())}`,
    );
    leg(
      'A19',
      'readiness and monitoring without /healthz, with websocket HMR',
      health === 404 && ok ? 'passed' : 'failed',
      `GET /healthz through gateway -> ${health} (fixture returns 404); readiness reached and recovered through application root probe`,
    );
    run.ctrlC();
    await run.done;
  });

  // ===== A14: rapid start/close/start and repeated Ctrl+C =====
  await scenario('A14', async () => {
    const before = counts('A14-before');
    const run1 = terminal(NPM_START);
    await waitFor('starting', () => lastStatus() === 'starting', 30_000);
    run1.ctrlC();
    run1.ctrlC();
    await run1.done;
    const run2 = terminal(NPM_START);
    await waitFor('ready', () => lastStatus() === 'ready', 90_000);
    await shellContents().executeJavaScript(
      'const c = document.querySelector("#preview-tabs .tab-close"); c.click(); c.click()',
    );
    await waitFor('removed', () => !hasPreviewTab(editor.state()), 40_000);
    // Restart straight after the close: the Runner may still refuse a second Node server while the
    // closed run's container is being removed (server-already-running). That refusal is recorded,
    // then the start is retried once the previous container is gone; either way exactly one tab.
    let run3 = terminal(NPM_START);
    await waitFor(
      'ready again or immediate refusal',
      () =>
        (lastStatus() === 'ready' && hasPreviewTab(editor.state())) || run3.exited() !== undefined,
      90_000,
    );
    let immediateRestart = 'accepted';
    if (run3.exited() !== undefined) {
      immediateRestart = `refused exit=${String(run3.exited())}: ${run3.stderr().slice(-200).trim()}`;
      await waitFor('previous toolchain gone', () => toolchainRows().length === 0, 40_000);
      run3 = terminal(NPM_START);
      await waitFor(
        'ready again',
        () => lastStatus() === 'ready' && hasPreviewTab(editor.state()),
        90_000,
      );
    }
    const pagesLive = webContentsView().filter(
      (c) => /^http:\/\/127\.0\.0\.1:\d+\/$/.test(c.url) && !c.url.includes(new URL(ide.url).host),
    ).length;
    run3.ctrlC();
    run3.ctrlC();
    await run3.done;
    await waitFor('removed', () => !hasPreviewTab(editor.state()), 40_000);
    await pause(2_000);
    const after = counts('A14-after');
    const ok =
      after.toolchainContainers === 0 &&
      after.webContents === before.webContents &&
      pagesLive === 1 &&
      after.devtoolsTargets === 0 &&
      after.previewGatewayPublishedPorts.length === 0;
    leg(
      'A14',
      'rapid start/Ctrl+C, close double-click, start, double Ctrl+C',
      ok ? 'passed' : 'failed',
      `immediateRestartAfterClose=${immediateRestart}; previewPagesWhileLive=${String(pagesLive)}; before=${JSON.stringify(before)}; after=${JSON.stringify(after)}; run1Exit=${String(run1.exited())}; run2Exit=${String(run2.exited())}; run3Exit=${String(run3.exited())}; ideRunning=${dockerSync('inspect', '-f', '{{.State.Running}}', ideContainer)}`,
    );
  });

  // ===== A15: build/test alongside frontend =====
  await scenario('A15', async () => {
    const run = await readyPreview();
    const other = terminal('tpi-run node -- sleep 120');
    await waitFor('second toolchain', () => toolchainRows().length === 2, 40_000);
    await shellContents().executeJavaScript(
      'document.querySelector("#preview-tabs .tab-close").click()',
    );
    await waitFor('removed', () => !hasPreviewTab(editor.state()), 40_000);
    await waitFor('frontend run stopped', () => run.exited() !== undefined, 40_000);
    await pause(1_500);
    const unrelatedAlive = other.exited() === undefined && toolchainRows().length === 1;
    leg(
      'A15',
      'long-running sibling run survives closing the preview',
      unrelatedAlive ? 'passed' : 'failed',
      `frontendExit=${String(run.exited())}; siblingExit=${String(other.exited())}; toolchainsLeft=${toolchainRows().length}`,
    );
    other.ctrlC();
    await other.done;
  });

  // ===== A17: repeated cycles, counts only =====
  await scenario('A17', async () => {
    const base = counts('A17-baseline');
    const samples = [base];
    for (let cycle = 1; cycle <= cycles; cycle++) {
      const run = await readyPreview();
      const page = first(previewPage());
      await f12(page, true);
      const live = counts(`A17-cycle-${cycle}-live`);
      await shellContents().executeJavaScript(
        'document.querySelector("#preview-tabs .tab-close").click()',
      );
      await waitFor('removed', () => !hasPreviewTab(editor.state()), 40_000);
      await run.done;
      await waitFor('toolchains gone', () => toolchainRows().length === 0, 40_000);
      await pause(1_500);
      samples.push(live, counts(`A17-cycle-${cycle}-after-stop`));
    }
    const final = samples.at(-1);
    const stopped = samples.filter((s) => s.label.endsWith('after-stop'));
    const ok =
      stopped.length === cycles &&
      stopped.every(
        (s) =>
          s.toolchainContainers === base.toolchainContainers &&
          s.previewGatewayPublishedPorts.length === 0 &&
          s.webContents === base.webContents &&
          s.devtoolsTargets === 0 &&
          s.containers === base.containers &&
          s.networks === base.networks,
      );
    leg(
      'A17',
      `${cycles} open/F12/stop cycles: owned resource counts equal baseline`,
      ok ? 'passed' : 'failed',
      `baseline=${JSON.stringify(base)}; final=${JSON.stringify(final)}; RAM is informational only: mainRssMb ${samples.map((s) => s.mainRssMb).join(',')}`,
    );
  });

  // ===== M05-M07: two backend previews, one hardened gateway each (own session, own labels) =====
  await scenario('M05', async () => {
    const gateway = runtime.previewGateway;
    assert(gateway, 'runtime must expose the preview gateway');
    const mbSession = `pr97mb-${randomBytes(3).toString('hex')}`;
    multiBackendSessions.push(mbSession);
    const legs = await runTwoBackendGateways({
      sessionId: mbSession,
      aliases: ['api', 'java-backend'],
      serverSource: backendSource,
      upstreamImage: process.env['TPI_E2E_UPSTREAM_IMAGE'] ?? 'node:22-alpine',
      docker: dockerOrUndefined,
      gateway,
      get: (url) => fetch(url).then((response) => response.text()),
      cleanup: async () => {
        await runtime.cleaner.cleanup(mbSession);
      },
    });
    for (const item of legs) leg(item.id, item.name, item.status, item.evidence);
  });

  // ===== A16: stop session / close window (Docker loss is NOT simulated) =====
  await scenario('A16', async () => {
    const run = await readyPreview();
    const from = timeline.length;
    const started = Date.now();
    const window0 = first(BaseWindow.getAllWindows()[0]);
    window0.close(); // the real "close the application window" path -> onClosed -> preview.stop()
    await waitFor('no windows', () => BaseWindow.getAllWindows().length === 0, 20_000);
    await waitFor('run stopped', () => run.exited() !== undefined, 60_000);
    await pause(3_000);
    const seen = timeline.slice(from);
    const reopened = seen.some(
      (row) => row.hasPreview && row.status === 'ready' && row.t > started + 5_000,
    );
    const closeMs = Date.now() - started;
    leg(
      'A16',
      'close the editor window while preview is live',
      toolchainRows().length === 0 &&
        gatewayPorts().length === 0 &&
        !reopened &&
        webContentsView().length === baselineContents.size
        ? 'passed'
        : 'failed',
      `closeToRunStoppedMs~${closeMs}; toolchains=${toolchainRows().length}; gatewayPorts=${JSON.stringify(gatewayPorts())}; lateReopen=${reopened}; webContentsNow=${webContentsView().length} baseline=${baselineContents.size}`,
    );
    const s = Date.now();
    await runtime.provider.shutdown(sessionId);
    leg(
      'A16',
      'provider.shutdown(session) releases IDE, gateways and networks',
      sessionContainers().length === 0 && sessionNetworks().length === 0 ? 'passed' : 'failed',
      `shutdownMs=${Date.now() - s}; containersLeft=${JSON.stringify(sessionContainers())}; networksLeft=${JSON.stringify(sessionNetworks())}`,
    );
    leg(
      'A16',
      'lose Docker (daemon stopped)',
      'blocked',
      "Not simulated: stopping Docker Desktop would stop the maintainer's other running containers. Daemon-loss behavior stays covered only by unit tests.",
    );
  });

  report.observations.push({ f12Attempts });
  counts('final');
  report.observations.push({ baseline });
}

function finalize(): void {
  for (const [id, legs] of results) {
    const status: AcceptanceStatus = legs.some((l) => l.status === 'failed')
      ? 'failed'
      : legs.some((l) => l.status === 'blocked')
        ? 'blocked'
        : legs.some((l) => l.status === 'not_run')
          ? 'not_run'
          : 'passed';
    record(
      report,
      id,
      status,
      legs.map((l) => `[${l.status}] ${l.name}: ${l.evidence}`).join(' || '),
    );
  }
  for (const id of ['M01', 'M02', 'M03', 'M04'])
    record(
      report,
      id,
      'not_run',
      'Window scenario: run check-integrated-editor-window.ts (this driver opens one frontend preview only).',
    );
  record(
    report,
    'A18',
    'blocked',
    'This driver runs the host Electron window, not the container/WSLg runtime flavour; no relay path was exercised here.',
  );
  const out = JSON.stringify(report, null, 1);
  if (reportFile) writeFileSync(reportFile, out);
  console.log(out);
}

async function cleanup(): Promise<void> {
  try {
    editor.close();
  } catch {
    /* already closed */
  }
  try {
    await runtime.provider.shutdown(sessionId);
  } catch (error) {
    log('shutdown-error', { error: String(error) });
  }
  for (const id of multiBackendSessions)
    await runtime.cleaner.cleanup(id).catch((error: unknown) => {
      log('multi-backend-cleanup-error', { error: String(error) });
    });
  // Remove only resources carrying this probe's session label.
  for (const row of sessionContainers()) dockerSync('rm', '-f', row.split('|')[0] ?? '');
  for (const net of sessionNetworks()) dockerSync('network', 'rm', net);
  for (const volume of dockerSync(
    'volume',
    'ls',
    '--filter',
    `label=tpi.session=${sessionId}`,
    '--format',
    '{{.Name}}',
  )
    .split('\n')
    .filter(Boolean))
    dockerSync('volume', 'rm', '-f', volume);
  // Volumes of the IDE provider are named after the session id.
  for (const volume of dockerSync('volume', 'ls', '--format', '{{.Name}}')
    .split('\n')
    .filter((name) => name.includes(sessionId)))
    dockerSync('volume', 'rm', '-f', volume);
  report.observations.push({
    cleanup: {
      containersLeft: sessionContainers(),
      networksLeft: sessionNetworks(),
      containersAfter: dockerSync('ps', '-a', '--format', '{{.Names}}|{{.Status}}')
        .split('\n')
        .filter(Boolean),
    },
  });
}

const watchdog = setTimeout(
  () => {
    report.observations.push({ deadline: 'Total driver deadline exceeded.' });
    void cleanup().finally(() => {
      finalize();
      app.exit(1);
    });
  },
  Number(process.env['TPI_E2E_DEADLINE_MS'] ?? 1_500_000),
);

void main()
  .catch((error: unknown) => {
    report.observations.push({ fatal: String(error) });
    process.exitCode = 1;
  })
  .finally(async () => {
    clearTimeout(watchdog);
    await cleanup();
    finalize();
    app.exit(Number(process.exitCode ?? 0));
  });
