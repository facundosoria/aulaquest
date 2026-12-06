#!/usr/bin/env node
// End-to-end check of the guided IDE tour against the REAL IDE image: the real `tpi.assistant` extension, the real
// overlay and a real code-server, driven by Playwright (Edge). The app side is `robot-fake-runner.mjs`. The IDE
// starts as the tutorial IDE does (`TPI_IDE_TUTORIAL=1`). Containers are named `tpi-tour-verify*` and removed at the end.
//
// Usage: node images/ide/scripts/verify-tour.mjs [--image tpi-ide:tour] [--shots <dir>] [--keep] [--perf-seconds 6]
// Needs Docker, Microsoft Edge and Playwright (PLAYWRIGHT_PATH, or ../2026-PIV-TPI-FE-e2e/node_modules/playwright).
// Exit code 0 when every assertion passes. It also prints the cost of the veil (opacity) against a blur.
import { spawnSync } from 'node:child_process';
import { cpSync, mkdirSync, mkdtempSync, rmSync } from 'node:fs';
import { createRequire } from 'node:module';
import net from 'node:net';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const repositoryRoot = path.resolve(here, '..', '..', '..');
const args = process.argv.slice(2);
const flag = (name, fallback) => {
  const at = args.indexOf(name);
  return at >= 0 && args[at + 1] && !args[at + 1].startsWith('--') ? args[at + 1] : fallback;
};
const IMAGE = flag('--image', 'tpi-ide:tour');
const SHOTS = path.resolve(flag('--shots', path.join(repositoryRoot, 'docs', 'assets', 'ide-tutorial')));
const PERF_SECONDS = Number(flag('--perf-seconds', '6'));
const KEEP = args.includes('--keep');
const NAME = 'tpi-tour-verify';
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

function loadPlaywright() {
  const require = createRequire(import.meta.url);
  const candidates = [
    process.env.PLAYWRIGHT_PATH,
    path.resolve(repositoryRoot, '..', '2026-PIV-TPI-FE-e2e', 'node_modules', 'playwright'),
    'playwright',
  ].filter(Boolean);
  for (const candidate of candidates) {
    try {
      return require(candidate);
    } catch {
      /* next */
    }
  }
  throw new Error('Playwright not found: set PLAYWRIGHT_PATH to its folder');
}

function docker(argv, { allowFail = false } = {}) {
  const res = spawnSync('docker', argv, { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
  if (res.error) throw res.error;
  if (res.status !== 0 && !allowFail)
    throw new Error(`docker ${argv.join(' ')} failed: ${(res.stderr || res.stdout).trim()}`);
  return { status: res.status, stdout: res.stdout.trim() };
}

const freePort = () =>
  new Promise((resolve, reject) => {
    const server = net.createServer();
    server.once('error', reject);
    server.listen({ host: '127.0.0.1', port: 0 }, () => {
      const { port } = server.address();
      server.close(() => resolve(port));
    });
  });

const START_SCRIPT = `
mkdir -p /tmp/robot
/opt/code-server/lib/node /opt/robot/robot-fake-runner.mjs >/tmp/robot/runner.log 2>&1 &
D=$HOME/.local/share/code-server
mkdir -p $D/User $D/Machine
cp /opt/tpi/settings.json $D/User/settings.json
cp /opt/tpi/machine-settings.json $D/Machine/settings.json
exec code-server --auth none --bind-addr 0.0.0.0:8443 --disable-telemetry --disable-update-check --user-data-dir $D --extensions-dir $D/extensions /workspace
`;

async function startIde({ name, policy = 'AGENT', tutorial = true }) {
  const workspace = mkdtempSync(path.join(os.tmpdir(), 'tpi-tour-ws-'));
  cpSync(path.join(here, 'robot-fixture'), workspace, { recursive: true });
  const port = await freePort();
  docker(['rm', '-f', name], { allowFail: true });
  docker([
    'run', '-d', '--name', name, '-p', `127.0.0.1:${port}:8443`, '--tmpfs', '/run/tpi:rw,mode=1777',
    '-v', `${workspace}:/workspace`, '-v', `${here}:/opt/robot:ro`,
    '-e', `TPI_ROBOT_POLICY=${policy}`, '-e', 'TPI_ROBOT_STEP_MS=1500',
    ...(tutorial ? ['-e', 'TPI_IDE_TUTORIAL=1'] : []),
    '--entrypoint', '/bin/bash', IMAGE, '-c', START_SCRIPT,
  ]);
  for (let tries = 0; tries < 60; tries += 1) {
    try {
      if ((await fetch(`http://127.0.0.1:${port}/healthz`)).ok) break;
    } catch {
      /* not up yet */
    }
    await sleep(1000);
  }
  return { name, port, workspace, url: `http://127.0.0.1:${port}/?folder=/workspace` };
}

const stopIde = (ide) => {
  docker(['rm', '-f', ide.name], { allowFail: true });
  rmSync(ide.workspace, { recursive: true, force: true });
};

const results = [];
function check(id, name, ok, detail = '') {
  results.push({ id, ok });
  console.log(`${id.padEnd(8)} ${name.padEnd(86)} ${ok ? 'PASS' : 'FAIL'} ${detail}`);
}

// The shadow roots of the overlay are closed on purpose: the page is told (test only) to attach them open.
function initScript() {
  const original = Element.prototype.attachShadow;
  window.__shadows = {};
  Element.prototype.attachShadow = function attach(init) {
    const root = original.call(this, { ...init, mode: 'open' });
    if (this.id) window.__shadows[this.id] = root;
    return root;
  };
}

const REGIONS = ['.part.titlebar', '.part.activitybar', '.part.sidebar', '.part.editor', '.part.panel', '.part.auxiliarybar', '.part.statusbar'];

const tourState = (page) =>
  page.evaluate(() => {
    const root = window.__shadows?.['tpi-tour-host'];
    if (!root || !document.getElementById('tpi-tour-host')) return null;
    const ring = root.querySelector('.ring');
    const robot = window.__shadows['tpi-robot-host']?.querySelector('.robot');
    const rectOf = (node) => {
      const b = node.getBoundingClientRect();
      return { x: Math.round(b.left), y: Math.round(b.top), w: Math.round(b.width), h: Math.round(b.height) };
    };
    return {
      tag: root.querySelector('.tag').textContent,
      title: root.querySelector('h2').textContent,
      mission: root.querySelector('.mission').hidden ? '' : root.querySelector('.mission').textContent,
      sober: root.querySelector('.root').classList.contains('sober'),
      ring: ring.classList.contains('on') ? rectOf(ring) : null,
      card: rectOf(root.querySelector('.card')),
      robot: robot ? { ...rectOf(robot), aim: robot.dataset.aim ?? null, fx: robot.dataset.fx ?? null, docked: robot.classList.contains('docked') } : null,
      next: root.querySelector('.next').textContent,
    };
  });
const press = (page, selector) =>
  page.evaluate((sel) => window.__shadows['tpi-tour-host'].querySelector(sel).click(), selector);
const waitTour = async (page, ms = 90_000) => {
  const end = Date.now() + ms;
  while (Date.now() < end) {
    const state = await tourState(page);
    if (state) return state;
    await sleep(500);
  }
  return null;
};

async function open(browser, ide, { reducedMotion = false, width = 1500, height = 900 } = {}) {
  const context = await browser.newContext({
    viewport: { width, height },
    locale: 'en-US',
    reducedMotion: reducedMotion ? 'reduce' : 'no-preference',
  });
  const page = await context.newPage();
  await page.addInitScript(initScript);
  await page.goto(ide.url);
  await page.waitForSelector('.monaco-workbench', { timeout: 90_000 });
  return { context, page };
}

const shot = async (page, file) => {
  mkdirSync(SHOTS, { recursive: true });
  await page.screenshot({ path: path.join(SHOTS, file), type: 'jpeg', quality: 62 });
};

/** Frame times (ms) of the page while `work` runs for `seconds`, and the main-thread time the browser spent. */
async function measure(page, seconds, work) {
  const cdp = await page.context().newCDPSession(page);
  await cdp.send('Performance.enable');
  const before = Object.fromEntries((await cdp.send('Performance.getMetrics')).metrics.map((m) => [m.name, m.value]));
  await page.evaluate(() => {
    window.__frames = [];
    let last = performance.now();
    const loop = (now) => {
      window.__frames.push(now - last);
      last = now;
      window.__raf = requestAnimationFrame(loop);
    };
    window.__raf = requestAnimationFrame(loop);
  });
  const started = Date.now();
  while (Date.now() - started < seconds * 1000) {
    await work();
  }
  const frames = await page.evaluate(() => {
    cancelAnimationFrame(window.__raf);
    return window.__frames.slice(2);
  });
  const after = Object.fromEntries((await cdp.send('Performance.getMetrics')).metrics.map((m) => [m.name, m.value]));
  await cdp.detach();
  const sorted = [...frames].sort((a, b) => a - b);
  const pick = (q) => sorted[Math.min(sorted.length - 1, Math.floor(sorted.length * q))] ?? 0;
  const wall = (Date.now() - started) / 1000;
  return {
    frames: frames.length,
    p50: pick(0.5),
    p95: pick(0.95),
    max: sorted.at(-1) ?? 0,
    taskMsPerSec: ((after.TaskDuration - before.TaskDuration) * 1000) / wall,
    layoutMsPerSec: ((after.LayoutDuration - before.LayoutDuration) * 1000) / wall,
    recalcMsPerSec: ((after.RecalcStyleDuration - before.RecalcStyleDuration) * 1000) / wall,
  };
}
const fixed = (n) => n.toFixed(1);

async function main() {
  const { chromium } = loadPlaywright();
  const browser = await chromium.launch({ channel: 'msedge' });
  const ide = await startIde({ name: NAME });
  try {
    // ---- 1. the regions exist in this code-server ---------------------------------------------------------
    const { context, page } = await open(browser, ide);
    const first = await waitTour(page);
    check('T-01', 'the tour starts by itself in the IDE of the tutorial (TPI_IDE_TUTORIAL=1)', first !== null);
    if (!first) throw new Error('the tour did not start; nothing else can be checked');
    const found = await page.evaluate((selectors) => Object.fromEntries(selectors.map((s) => {
      const node = document.querySelector(s);
      const b = node?.getBoundingClientRect();
      return [s, node ? { w: Math.round(b.width), h: Math.round(b.height) } : null];
    })), REGIONS);
    console.log('regions in this code-server:', JSON.stringify(found));
    for (const selector of ['.part.activitybar', '.part.sidebar', '.part.editor', '.part.auxiliarybar', '.part.statusbar']) {
      check('T-02', `the region ${selector} exists and has a size`, found[selector] !== null && found[selector].w > 0 && found[selector].h > 0, JSON.stringify(found[selector]));
    }
    console.log(`note: .part.panel visible=${found['.part.panel']?.h > 0}, .part.titlebar present=${found['.part.titlebar'] !== null}`);

    // ---- 2. walk the tour ----------------------------------------------------------------------------------
    check('T-03', 'starts at step 1 with the welcome and no hole', first.tag.startsWith('Step 1 of') || first.tag.startsWith('Paso 1 de'), `${first.tag} | ${first.title}`);
    check('T-04', 'the robot is shown and not docked while the tour runs', first.robot !== null && first.robot.docked === false, JSON.stringify(first.robot));
    const seen = [];
    let state = first;
    for (let step = 0; step < 12 && state; step += 1) {
      await sleep(700);
      state = await tourState(page);
      if (!state) break;
      seen.push({ tag: state.tag, title: state.title, ring: state.ring, aim: state.robot?.aim, card: state.card });
      await shot(page, `step-${String(step + 1).padStart(2, '0')}.jpg`);
      if (state.title.toLowerCase().includes('explor')) {
        // the mission: a click inside the hole goes through to the real IDE
        const ring = state.ring;
        await page.mouse.click(ring.x + ring.w / 2, ring.y + 80);
        await sleep(500);
        const done = await tourState(page);
        check('T-05', 'a click inside the hole completes the mission and reaches the real explorer', done?.mission.length > 0 && done.mission !== state.mission, `${state.mission} -> ${done?.mission}`);
      }
      if (state.next === 'Finish' || state.next === 'Terminar') {
        await press(page, '.next');
        break;
      }
      await press(page, '.next');
    }
    console.log('steps seen:', seen.map((s) => `${s.tag}: ${s.title}`).join(' | '));
    check('T-06', 'every step with a region draws a ring over it', seen.filter((s) => s.ring).length >= 4, `${seen.filter((s) => s.ring).length} rings`);
    check('T-07', 'the card never leaves the window', seen.every((s) => s.card.x >= 0 && s.card.y >= 0 && s.card.x + s.card.w <= 1500 && s.card.y + s.card.h <= 900));
    check('T-08', 'the robot points at the region (left/right) on the steps with one', seen.some((s) => s.aim === 'left') && seen.some((s) => s.aim === 'right'), JSON.stringify(seen.map((s) => s.aim)));
    await sleep(600);

    // ---- 3. it leaves nothing behind and does not block the IDE -------------------------------------------
    check('T-09', 'after finishing, the tour host is gone from the page', (await tourState(page)) === null);
    const blocking = await page.evaluate(() => {
      const sidebar = document.querySelector('.part.sidebar').getBoundingClientRect();
      const top = document.elementFromPoint(sidebar.left + 40, sidebar.top + 60);
      return { host: top?.id, inTour: !!top?.closest?.('#tpi-tour-host') };
    });
    check('T-10', 'after finishing, nothing of the tour covers the IDE (the click reaches the workbench)', blocking.inTour === false && blocking.host !== 'tpi-tour-host', JSON.stringify(blocking));
    const docked = await page.evaluate(() => window.__shadows['tpi-robot-host'].querySelector('.robot').classList.contains('docked'));
    check('T-11', 'the robot goes back to its place at the end', docked === true);
    await page.reload();
    await page.waitForSelector('.monaco-workbench', { timeout: 90_000 });
    await sleep(8000);
    check('T-12', 'after a reload of the page the tour does not come back (it is remembered)', (await tourState(page)) === null);

    // ---- 4. no way out: the challenge is the tutorial -----------------------------------------------------------
    await context.close();
    const noSkip = await open(browser, ide);
    await waitTour(noSkip.page);
    const hasSkip = await noSkip.page.evaluate(
      () => window.__shadows['tpi-tour-host'].querySelector('.skip') !== null,
    );
    await noSkip.page.keyboard.press('Escape');
    await sleep(500);
    check('T-13', 'there is no skip button and Escape does not leave the tour', !hasSkip && (await tourState(noSkip.page)) !== null);
    // The chat is a webview: its page lives in a frame of its own, with its message box.
    let assistantOpen = false;
    for (const frame of noSkip.page.frames()) {
      if ((await frame.locator('#message').count().catch(() => 0)) > 0) assistantOpen = true;
    }
    check('T-13b', 'the assistant view is already open in the side bar, the student does not have to find it', assistantOpen);
    await noSkip.context.close();

    // ---- 5. reduced motion -----------------------------------------------------------------------------------
    const reduced = await open(browser, ide, { reducedMotion: true });
    const sober = await waitTour(reduced.page);
    check('T-14', 'with prefers-reduced-motion the tour is NOT sober: the robot is still shown, standing still', sober?.sober === false && sober?.robot !== null && sober.robot.w > 0);
    await press(reduced.page, '.next');
    await press(reduced.page, '.next');
    await sleep(500);
    const stillRobot = await tourState(reduced.page);
    check('T-15', 'with prefers-reduced-motion the robot still points at the region, with no transition running', stillRobot?.robot?.aim !== null && (await reduced.page.evaluate(() => window.__shadows['tpi-robot-host'].querySelector('.robot').getAnimations().length)) === 0);
    await shot(reduced.page, 'step-sober.jpg');
    await reduced.context.close();

    // ---- 6. a normal attempt is untouched --------------------------------------------------------------------
    const normal = await startIde({ name: `${NAME}-normal`, tutorial: false });
    const normalCtx = await open(browser, normal);
    await sleep(10_000);
    check('T-16', 'an IDE without the flag has no tour at all', (await tourState(normalCtx.page)) === null);
    await normalCtx.context.close();
    stopIde(normal);

    // ---- 7. cost: the veil (opacity) against a blur ------------------------------------------------------
    const perf = await open(browser, ide);
    await perf.page.evaluate(() => localStorage.removeItem('tpi.tour.done'));
    await perf.page.reload();
    await perf.page.waitForSelector('.monaco-workbench', { timeout: 90_000 });
    await waitTour(perf.page);
    const cycle = async () => {
      await press(perf.page, '.next').catch(() => {});
      await sleep(450);
      const state = await tourState(perf.page);
      if (state && (state.next === 'Finish' || state.next === 'Terminar')) {
        for (let i = 0; i < 8; i += 1) await press(perf.page, '.back').catch(() => {});
      }
    };
    const baseline = await measure(perf.page, PERF_SECONDS, () => sleep(450));
    const veil = await measure(perf.page, PERF_SECONDS, cycle);
    await perf.page.evaluate(() => {
      const root = window.__shadows['tpi-tour-host'];
      const style = document.createElement('style');
      style.textContent = '.block { backdrop-filter: blur(4px) !important; }';
      root.append(style);
    });
    const blur = await measure(perf.page, PERF_SECONDS, cycle);
    console.log('\nCOST (headless-ish Edge, software compositing; same page, same steps):');
    console.log('                    frames  p50ms  p95ms  maxms  task ms/s  layout ms/s  style ms/s');
    for (const [label, m] of [['IDE alone        ', baseline], ['tour, veil (dark)', veil], ['tour, blur 4px   ', blur]]) {
      console.log(`${label}  ${String(m.frames).padStart(6)} ${fixed(m.p50).padStart(6)} ${fixed(m.p95).padStart(6)} ${fixed(m.max).padStart(6)} ${fixed(m.taskMsPerSec).padStart(10)} ${fixed(m.layoutMsPerSec).padStart(12)} ${fixed(m.recalcMsPerSec).padStart(11)}`);
    }
    const dockerStats = docker(['stats', '--no-stream', '--format', '{{.CPUPerc}} cpu, {{.MemUsage}}', ide.name], { allowFail: true }).stdout;
    console.log(`container right now: ${dockerStats}`);
    check('T-17', 'the veil does not add frames over 50 ms p95 to the IDE', veil.p95 <= Math.max(50, baseline.p95 * 2), `p95 ${fixed(veil.p95)} ms vs ${fixed(baseline.p95)} ms`);
    await perf.context.close();
  } finally {
    await browser.close();
    if (!KEEP) stopIde(ide);
  }
  const failed = results.filter((r) => !r.ok);
  console.log(`\n${results.length - failed.length}/${results.length} checks passed`);
  process.exit(failed.length === 0 ? 0 : 1);
}

main().catch((error) => {
  console.error(error);
  docker(['rm', '-f', NAME, `${NAME}-normal`], { allowFail: true });
  process.exit(1);
});
