/** Standalone real Electron probe; bundle with --external:electron. Never mock acceptance. */
import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { resolve } from 'node:path';
import {
  app,
  BaseWindow,
  WebContentsView,
  webContents,
  type WebContents,
  type Input,
} from 'electron';
import {
  componentPreviewId,
  createIntegratedEditorWindow,
  type PreviewId,
} from '../src/main/integrated-editor-window';
import { acceptanceReport, record, withinDeadline } from './fixtures/integrated-preview/harness';
import {
  assessNoExtraContents,
  assessPreviewContents,
  assessToolsPerPreview,
  judge,
  MULTI_BACKEND_IDS,
  previewTabSelectors,
} from './fixtures/integrated-preview/multi-backend';

const TOOLS_DIVIDER_WIDTH = 8;
/** The tab of a dev-server component: every preview is `preview:<alias lowercased>`. */
const frontendTab = (alias: string, order: number) =>
  ({ id: componentPreviewId(alias), alias, kind: 'frontend', order, swagger: false }) as const;
const backendTab = (alias: string, order: number) =>
  ({ id: componentPreviewId(alias), alias, kind: 'backend', order, swagger: true }) as const;
/** The one frontend of the single-preview cycles. */
const PROBE_FRONTEND = frontendTab('frontend', 0);
const report = acceptanceReport(`native-${process.pid}`, MULTI_BACKEND_IDS);
console.error(
  JSON.stringify({ probeStage: 'entry', ready: app.isReady(), module: 'electron-main' }),
);
app.once('ready', () => {
  console.error(JSON.stringify({ probeStage: 'ready-event' }));
});
// Keep the standalone probe alive long enough to emit its report after the last window closes.
app.on('window-all-closed', () => undefined);
let emitted = false;
const manualHold = process.env['TPI_NATIVE_PROBE_HOLD_OPEN'] === '1';
const emit = () => {
  if (!emitted) {
    emitted = true;
    console.log(JSON.stringify(report));
  }
};
// Includes readiness, navigation and cleanup, independent of Electron quit listeners.
const watchdog = manualHold
  ? undefined
  : setTimeout(() => {
      record(report, 'A17', 'failed', 'Total deadline exceeded; forced process exit.');
      emit();
      process.exit(1);
    }, 90_000);
const baseline = new Set(webContents.getAllWebContents().map((item) => item.id));
const server = createServer((request, response) => {
  if (request.url === '/login')
    response.writeHead(302, {
      'set-cookie': 'code-server-session=probe; HttpOnly; Path=/',
      location: '/',
    });
  else {
    response.setHeader('content-type', 'text/html');
    response.write('<!doctype html><input value="preserved">');
  }
  response.end();
});
let editor: ReturnType<typeof createIntegratedEditorWindow> | undefined;
const pause = (ms: number) => new Promise((done) => setTimeout(done, ms));
function snapshot(stage: string) {
  report.observations.push({
    stage,
    selected: editor?.state(),
    memory: process.memoryUsage(),
    contents: webContents.getAllWebContents().map((item) => ({
      id: item.id,
      type: item.getType(),
      focused: item.isFocused(),
      devToolsOpen: item.isDevToolsOpened(),
      devToolsId: item.devToolsWebContents?.id,
      osProcessId: item.getOSProcessId(),
    })),
    processMetrics: app.getAppMetrics(),
    windows: BaseWindow.getAllWindows().map((window) => ({
      id: window.id,
      bounds: window.getBounds(),
      children: window.contentView.children.map((view) => ({
        bounds: view.getBounds(),
        contentsId: 'webContents' in view ? (view.webContents as { id: number }).id : null,
      })),
    })),
  });
}
/** Observe real keyboard routing; never bypass it by opening or closing tools directly. */
async function exerciseF12(
  page: WebContents,
  target: WebContents,
  open: boolean,
  selectedId: string = PROBE_FRONTEND.id,
): Promise<void> {
  const windows = BaseWindow.getAllWindows();
  assert.equal(windows.length, 1, 'Probe must own exactly one native window');
  const window = windows[0];
  assert(window);
  const received: { type: string; key: string }[] = [];
  const expectedEvent = open ? 'devtools-opened' : 'devtools-closed';
  const closingToolsId = open ? undefined : target.id;
  let transitionReceived = false;
  const onInput = (_event: Electron.Event, input: Input): void => {
    if (input.key === 'F12') received.push({ type: input.type, key: input.key });
  };
  const onTransition = (): void => {
    transitionReceived = true;
  };
  target.on('before-input-event', onInput);
  page.on('devtools-opened', onTransition);
  page.on('devtools-closed', onTransition);
  let onExpected: (() => void) | undefined;
  try {
    window.focus();
    await withinDeadline(
      (async () => {
        while (!window.isFocused()) await pause(20);
      })(),
      2_000,
    );
    target.focus();
    await withinDeadline(
      (async () => {
        while (!target.isFocused()) await pause(20);
      })(),
      2_000,
    );
    const transitioned = open
      ? new Promise<void>((done) => {
          onExpected = done;
          page.once('devtools-opened', onExpected);
        })
      : undefined;
    target.sendInputEvent({ type: 'keyDown', keyCode: 'F12' });
    target.sendInputEvent({ type: 'keyUp', keyCode: 'F12' });
    if (transitioned !== undefined) await withinDeadline(transitioned, 3_000);
    const tools = open ? page.devToolsWebContents : target;
    assert(tools, 'Custom DevTools contents must exist');
    const toolsId = tools.id;
    if (!open) assert.equal(toolsId, closingToolsId);
    const toolsView = window.contentView.children.find(
      (view): view is WebContentsView =>
        view instanceof WebContentsView && view.webContents.id === toolsId,
    );
    const pageView = window.contentView.children.find(
      (view): view is WebContentsView =>
        view instanceof WebContentsView && view.webContents.id === page.id,
    );
    assert(toolsView);
    assert(pageView);
    await withinDeadline(
      (async () => {
        if (open) {
          while (
            !toolsView.getVisible() ||
            !tools.getURL().startsWith('devtools://') ||
            !tools.isFocused()
          )
            await pause(20);
        } else {
          while (
            toolsView.getVisible() ||
            toolsView.getBounds().width !== 0 ||
            pageView.getBounds().width !== window.getContentBounds().width ||
            !page.isFocused()
          )
            await pause(20);
        }
      })(),
      3_000,
    );
    if (open) assert(transitionReceived);
    assert.equal(editor?.state().selected, selectedId);
    assert.equal(toolsView.getVisible(), open);
    assert.equal(tools.isDestroyed(), false);
    assert.equal(page.devToolsWebContents?.id, toolsId);
    const toolsBounds = toolsView.getBounds();
    const pageBounds = pageView.getBounds();
    const contentBounds = window.getContentBounds();
    if (open) {
      assert(tools.getURL().startsWith('devtools://'));
      assert(tools.isFocused());
      assert(toolsBounds.width > 0 && toolsBounds.height > 0 && toolsBounds.x > 0);
      assert.equal(toolsBounds.x + toolsBounds.width, contentBounds.width);
      assert.equal(pageBounds.x + pageBounds.width + TOOLS_DIVIDER_WIDTH, toolsBounds.x);
    } else {
      assert.equal(toolsBounds.width, 0);
      assert.equal(pageBounds.width, contentBounds.width);
      assert(pageView.getVisible());
      assert(page.isFocused());
      assert(!tools.isFocused());
    }
    report.observations.push({
      stage: 'custom-tools-postcondition',
      open,
      toolsId,
      toolsUrl: tools.getURL(),
      visible: toolsView.getVisible(),
      toolsBounds,
      pageBounds,
    });
  } finally {
    report.observations.push({
      stage: 'f12-routing',
      expectedEvent,
      windowId: window.id,
      windowFocused: window.isFocused(),
      targetId: target.id,
      targetDestroyed: target.isDestroyed(),
      targetFocused: !target.isDestroyed() && target.isFocused(),
      pageId: page.id,
      toolsId: page.devToolsWebContents?.id,
      devToolsOpen: page.isDevToolsOpened(),
      selected: editor?.state(),
      received,
      transitionReceived,
    });
    target.removeListener('before-input-event', onInput);
    page.removeListener('devtools-opened', onTransition);
    page.removeListener('devtools-closed', onTransition);
    if (onExpected) page.removeListener('devtools-opened', onExpected);
  }
}
/** A loopback page that names itself, so each preview shows which server it reached. */
async function namedServer(name: string): Promise<{
  name: string;
  url: string;
  port: number;
  close: () => Promise<void>;
}> {
  const named = createServer((_request, response) => {
    response.setHeader('content-type', 'text/html');
    response.end(`<!doctype html><title>${name}</title><h1>${name}</h1>`);
  });
  await new Promise<void>((done) => named.listen(0, '127.0.0.1', done));
  const address = named.address();
  assert(address && typeof address === 'object');
  return {
    name,
    url: `http://127.0.0.1:${String(address.port)}`,
    port: address.port,
    close: () =>
      new Promise<void>((done) => {
        named.closeAllConnections();
        named.close(() => {
          done();
        });
      }),
  };
}
/**
 * Two frontend views (frontend, admin) plus two backend views (api, java-backend), driven the way a student drives
 * them: clicks on the real shell tabs, close buttons and reload button, which reach main through
 * the COMMAND channel. Window methods are only used to put the previews up and to remove them all.
 * Results: M01 distinct contents and sessions, M02 per-id select/reload/close, M03 tools per
 * preview, M04 nothing left after removeAllPreviews.
 */
async function multiBackendScenario(): Promise<void> {
  const current = editor;
  assert(current, 'Editor window must be open');
  const window = BaseWindow.getAllWindows()[0];
  assert(window);
  const frontendId = componentPreviewId('frontend');
  const adminId = componentPreviewId('admin');
  const apiId = componentPreviewId('api');
  const javaId = componentPreviewId('java-backend');
  const ids = [frontendId, adminId, apiId, javaId];
  const servers = await Promise.all(['frontend', 'admin', 'api', 'java-backend'].map(namedServer));
  const before = new Set(webContents.getAllWebContents().map((item) => item.id));
  const failedAt: string[] = [];
  const step = async (id: string, body: () => Promise<void>): Promise<void> => {
    if (failedAt.length > 0) {
      record(report, id, 'blocked', `Not attempted: ${failedAt[0] ?? ''} failed first.`);
      return;
    }
    try {
      await body();
    } catch (error) {
      failedAt.push(id);
      record(report, id, 'failed', `Exception: ${String(error).slice(0, 1500)}`);
    }
  };
  const tabOf = (id: PreviewId) => {
    if (id === frontendId) return frontendTab('frontend', 0);
    if (id === adminId) return frontendTab('admin', 1);
    if (id === apiId) return backendTab('api', 0);
    return backendTab('java-backend', 1);
  };
  const show = async (id: PreviewId): Promise<void> => {
    const server = servers[ids.indexOf(id)];
    assert(server);
    await current.showPreview({
      url: server.url,
      sessionId: report.sessionId,
      port: server.port,
      tab: tabOf(id),
    });
    current.setStatus('available', undefined, id);
  };
  const pageOf = (id: PreviewId): WebContents => {
    const server = servers[ids.indexOf(id)];
    const found = webContents
      .getAllWebContents()
      .find((item) => !before.has(item.id) && item.getURL() === `${server?.url ?? ''}/`);
    assert(found, `No contents for ${id}`);
    return found;
  };
  const shell = (): WebContents => {
    const found = webContents.getAllWebContents().find((item) => item.getURL().startsWith('file:'));
    assert(found, 'Shell contents');
    return found;
  };
  const click = (selector: string) =>
    shell().executeJavaScript(`document.querySelector(${JSON.stringify(selector)}).click()`);
  const until = (probe: () => boolean, ms = 3_000) =>
    withinDeadline(
      (async () => {
        while (!probe()) await pause(20);
      })(),
      ms,
    );
  const viewOf = (contents: WebContents) =>
    window.contentView.children.find(
      (view): view is WebContentsView =>
        view instanceof WebContentsView && view.webContents.id === contents.id,
    );
  const visiblePages = () =>
    ids.filter((id) => {
      const page = pageOf(id);
      return viewOf(page)?.getVisible() === true;
    });
  const tabIds = () => (current.state().previews ?? []).map((tab) => tab.id);
  const selectByClick = async (id: PreviewId): Promise<void> => {
    await click(previewTabSelectors(tabIds().indexOf(id)).tab);
    await until(() => current.state().selected === id);
  };

  await step('M01', async () => {
    for (const id of ids) await show(id);
    const pages = ids.map(pageOf);
    const contents = assessPreviewContents({
      contentIds: pages.map((page) => page.id),
      sessionCount: new Set(pages.map((page) => page.session)).size,
    });
    const order = JSON.stringify(tabIds()) === JSON.stringify(ids);
    const verdict = judge(
      [
        ['contents or sessions check failed', contents.status === 'passed'],
        ['tabs are not frontend, admin, api, java-backend in order', order],
      ],
      `${contents.evidence}; tabs=${JSON.stringify(tabIds())}`,
    );
    record(report, 'M01', verdict.status, verdict.evidence);
    snapshot('multi-backend-shown');
  });

  await step('M03', async () => {
    const pages = ids.map(pageOf);
    const toolsIds: (number | undefined)[] = [];
    for (const id of ids) {
      await selectByClick(id);
      const page = pageOf(id);
      await exerciseF12(page, page, true, id);
      toolsIds.push(page.devToolsWebContents?.id);
    }
    const assessed = assessToolsPerPreview({
      pageIds: pages.map((page) => page.id),
      toolsIds,
    });
    // Selecting a preview again shows its own tools alone, with the tools contents it already had.
    await selectByClick(frontendId);
    const visibleTools = pages.map((page) => {
      const toolsId = page.devToolsWebContents?.id;
      const view = window.contentView.children.find(
        (item): item is WebContentsView =>
          item instanceof WebContentsView && item.webContents.id === toolsId,
      );
      return view?.getVisible() === true;
    });
    const retained =
      pages[0]?.devToolsWebContents?.id === toolsIds[0] &&
      pages.every((page) => page.devToolsWebContents?.isDestroyed() === false);
    const verdict = judge(
      [
        ['tools check failed', assessed.status === 'passed'],
        [
          'only the selected preview shows its tools',
          JSON.stringify(visibleTools) === '[true,false,false,false]',
        ],
        ['tools were not retained across selection', retained],
      ],
      `${assessed.evidence}; visibleTools=${JSON.stringify(visibleTools)}`,
    );
    record(report, 'M03', verdict.status, verdict.evidence);
    snapshot('multi-backend-tools');
  });

  await step('M02', async () => {
    const evidence: string[] = [];
    const loads = new Map<string, number>();
    for (const id of ids) {
      loads.set(id, 0);
      pageOf(id).on('did-finish-load', () => loads.set(id, (loads.get(id) ?? 0) + 1));
    }
    for (const id of ids) {
      await selectByClick(id);
      assert.deepEqual(visiblePages(), [id], `Only ${id} may be visible`);
      const base = new Map(loads);
      await click('#reload');
      await until(() => (loads.get(id) ?? 0) === (base.get(id) ?? 0) + 1);
      await pause(200);
      for (const other of ids.filter((item) => item !== id))
        assert.equal(loads.get(other), base.get(other), `${other} must not reload with ${id}`);
      evidence.push(`${id}: selected, sole visible view, reloaded alone`);
    }
    // Closing the selected backend returns to the IDE and destroys its page and tools only.
    await selectByClick(javaId);
    const java = pageOf(javaId);
    const javaTools = java.devToolsWebContents;
    await click(previewTabSelectors(tabIds().indexOf(javaId)).close);
    await until(() => !tabIds().includes(javaId));
    await until(() => java.isDestroyed());
    assert.equal(javaTools?.isDestroyed(), true, 'java-backend tools must be destroyed');
    assert.equal(current.state().selected, 'ide');
    assert(
      !pageOf(apiId).isDestroyed() &&
        !pageOf(frontendId).isDestroyed() &&
        !pageOf(adminId).isDestroyed(),
    );
    evidence.push(
      'closing java-backend destroyed its page and tools, kept the others, selected the IDE',
    );
    // Closing an unselected preview keeps the selection.
    await selectByClick(frontendId);
    const api = pageOf(apiId);
    await click(previewTabSelectors(tabIds().indexOf(apiId)).close);
    await until(() => !tabIds().includes(apiId));
    await until(() => api.isDestroyed());
    assert.equal(current.state().selected, frontendId);
    assert.deepEqual(tabIds(), [frontendId, adminId]);
    evidence.push('closing the unselected api left the frontend selected');
    // The two frontends close independently: closing admin keeps the other frontend alive.
    const frontendPage = pageOf(frontendId);
    const admin = pageOf(adminId);
    await click(previewTabSelectors(tabIds().indexOf(adminId)).close);
    await until(() => !tabIds().includes(adminId));
    await until(() => admin.isDestroyed());
    assert(!frontendPage.isDestroyed(), 'The frontend must survive closing admin');
    assert.equal(current.state().selected, frontendId);
    assert.deepEqual(tabIds(), [frontendId]);
    evidence.push('closing the admin frontend left the other frontend alive and selected');
    record(report, 'M02', 'passed', evidence.join('; '));
  });

  await step('M04', async () => {
    await show(adminId);
    await show(apiId);
    await show(javaId);
    assert.deepEqual(tabIds(), ids, 'The closed previews reopen next to the frontend');
    assert.equal(
      webContents.getAllWebContents().filter((item) => !before.has(item.id)).length >= 4,
      true,
    );
    current.removeAllPreviews();
    await pause(150);
    const left = webContents
      .getAllWebContents()
      .filter((item) => !before.has(item.id))
      .map((item) => item.id);
    const verdict = assessNoExtraContents(left);
    record(
      report,
      'M04',
      verdict.status === 'passed' && tabIds().length === 0 ? 'passed' : 'failed',
      `${verdict.evidence}; tabsLeft=${JSON.stringify(tabIds())}`,
    );
    snapshot('multi-backend-removed');
  });
  await Promise.all(servers.map((server) => server.close()));
}
// Electron must finish evaluating its entry before the ready event can be emitted.
// Never await app.whenReady() at module scope, even when bundling this probe as ESM.
async function main(): Promise<void> {
  try {
    const scenario = (async () => {
      console.error(JSON.stringify({ probeStage: 'waiting-for-ready', ready: app.isReady() }));
      await app.whenReady();
      snapshot('baseline');
      await new Promise<void>((done) => server.listen(0, '127.0.0.1', done));
      const address = server.address();
      assert(address && typeof address === 'object');
      const url = `http://127.0.0.1:${String(address.port)}`;
      editor = createIntegratedEditorWindow({
        shellFile: resolve('apps/desktop/out/renderer/editor-shell.html'),
        shellPreload: resolve('apps/desktop/out/preload/editor-shell.js'),
        onClosePreview: (id) => editor?.removePreview(id),
      });
      await editor.open({
        url,
        secret: 'probe',
        sessionId: report.sessionId,
        port: address.port,
        containerId: 'probe',
      });
      const editorIds = new Set(webContents.getAllWebContents().map((item) => item.id));
      for (let cycle = 0; cycle < 3; cycle++) {
        await editor.showPreview({
          url,
          sessionId: report.sessionId,
          port: address.port,
          tab: PROBE_FRONTEND,
        });
        const page = webContents
          .getAllWebContents()
          .find((item) => !editorIds.has(item.id) && item.getURL() === `${url}/`);
        assert(page);
        await page.executeJavaScript('document.querySelector("input").value = "preserved-state"');
        await exerciseF12(page, page, true);
        const tools = page.devToolsWebContents;
        assert(tools);
        snapshot(`cycle-${cycle}-tools-open`);
        editor.select('ide');
        snapshot(`cycle-${cycle}-ide-selected`);
        editor.select(PROBE_FRONTEND.id);
        assert.equal(
          await page.executeJavaScript('document.querySelector("input").value'),
          'preserved-state',
        );
        assert.equal(page.devToolsWebContents.id, tools.id);
        await exerciseF12(page, tools, false);
        const loaded = new Promise<void>((done) => page.once('did-finish-load', done));
        page.reload();
        await loaded;
        snapshot(`cycle-${cycle}-reloaded`);
        editor.removePreview(PROBE_FRONTEND.id);
        await pause(100);
        assert(page.isDestroyed());
        assert(tools.isDestroyed());
        assert.deepEqual(
          webContents
            .getAllWebContents()
            .filter((item) => !editorIds.has(item.id))
            .map((item) => item.id),
          [],
        );
        snapshot(`cycle-${cycle}-removed`);
      }
      await multiBackendScenario();
      record(
        report,
        'A08',
        'not_run',
        'Three cycles preserve input/tools identity; terminal and breakpoints need interactive evidence.',
      );
      record(
        report,
        'A09',
        'not_run',
        'Page/tools F12 observed and bounds captured; IDE shortcut independence unverified.',
      );
      record(
        report,
        'A10',
        'not_run',
        'Preview reload observed; no real Runner frontend attached.',
      );
      record(
        report,
        'A20',
        'not_run',
        'Bounds captured; resize/themes/keyboard need interactive verification.',
      );
      if (manualHold) {
        await editor.showPreview({
          url,
          sessionId: report.sessionId,
          port: address.port,
          tab: PROBE_FRONTEND,
        });
        const window = BaseWindow.getAllWindows()[0];
        assert(window);
        report.observations.push({
          stage: 'manual-inspection-ready',
          selected: editor.state(),
          instruction:
            'Use F12 to show or hide retained tools, close the preview tab to destroy them, then close the window to finish.',
        });
        console.error(JSON.stringify({ probeStage: 'manual-inspection-ready' }));
        await new Promise<void>((done) => window.once('closed', done));
      } else {
        editor.close();
        await pause(100);
      }
      assert.deepEqual(
        webContents
          .getAllWebContents()
          .filter((item) => !baseline.has(item.id))
          .map((item) => item.id),
        [],
      );
      record(
        report,
        'A17',
        'not_run',
        'Three native cycles released owned contents/tools; Runner timers/listeners/gateways unmeasured. RAM is informational.',
      );
    })();
    if (manualHold) await scenario;
    else await withinDeadline(scenario, 85_000);
  } catch (error) {
    record(report, 'A17', 'failed', String(error));
    process.exitCode = 1;
  } finally {
    try {
      editor?.close();
      for (const item of webContents.getAllWebContents())
        if (!baseline.has(item.id)) item.close({ waitForBeforeUnload: false });
      server.closeAllConnections();
      await withinDeadline(
        new Promise<void>((done) =>
          server.close(() => {
            done();
          }),
        ),
        1_000,
      );
    } catch (error) {
      report.observations.push({ cleanupError: String(error) });
      process.exitCode = 1;
    }
    emit();
    if (watchdog !== undefined) clearTimeout(watchdog);
    app.exit(process.exitCode === 1 ? 1 : 0);
  }
}
void main().catch((error: unknown) => {
  record(report, 'A17', 'failed', `Unhandled probe failure: ${String(error)}`);
  emit();
  app.exit(1);
});
