#!/usr/bin/env node
// End-to-end check of the wear of the robot and the ring of the chat against the REAL IDE image: the real
// `tpi.assistant` extension, the real overlay and a real code-server, driven by Playwright (Edge). The app side is
// `robot-fake-runner.mjs`, whose `budget.json` (the attempt's consultation budget) this script changes while the IDE
// runs. Containers are named `tpi-wear-verify*` and removed at the end.
//
// Usage: node images/ide/scripts/verify-wear.mjs [--image tpi-ide:wear] [--shots <dir>] [--keep] [--perf-seconds 6]
// Needs Docker, Microsoft Edge and Playwright (PLAYWRIGHT_PATH, or ../2026-PIV-TPI-FE-e2e/node_modules/playwright).
// Exit code 0 when every assertion passes. It also prints the cost of the moving effects (sparks, smoke, shiver).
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
const IMAGE = flag('--image', 'tpi-ide:wear');
const SHOTS = path.resolve(flag('--shots', path.join(repositoryRoot, 'docs', 'assets', 'robot-wear')));
const PERF_SECONDS = Number(flag('--perf-seconds', '6'));
const KEEP = args.includes('--keep');
const NAME = 'tpi-wear-verify';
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

function docker(argv, { allowFail = false, input } = {}) {
  const res = spawnSync('docker', argv, { encoding: 'utf8', input, maxBuffer: 64 * 1024 * 1024 });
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

async function startIde() {
  const workspace = mkdtempSync(path.join(os.tmpdir(), 'tpi-wear-ws-'));
  cpSync(path.join(here, 'robot-fixture'), workspace, { recursive: true });
  const port = await freePort();
  docker(['rm', '-f', NAME], { allowFail: true });
  docker([
    'run', '-d', '--name', NAME, '-p', `127.0.0.1:${port}:8443`, '--tmpfs', '/run/tpi:rw,mode=1777',
    '-v', `${workspace}:/workspace`, '-v', `${here}:/opt/robot:ro`,
    '-e', 'TPI_ROBOT_POLICY=AGENT', '-e', 'TPI_ROBOT_STEP_MS=1500',
    // The tutorial IDE opens the assistant view by itself, so the ring is in front.
    '-e', 'TPI_IDE_TUTORIAL=1',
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
  return { port, workspace, url: `http://127.0.0.1:${port}/?folder=/workspace` };
}

/** The attempt's budget as the platform reports it; `null` removes it (no budget at all). */
const setBudget = (used, max) =>
  docker(['exec', '-i', NAME, 'sh', '-c', 'cat > /tmp/robot/budget.json'], {
    input: JSON.stringify(max === undefined ? null : { turnsUsed: used, turnsMax: max, stepsUsed: 120 }),
  });

const results = [];
function check(id, name, ok, detail = '') {
  results.push({ id, ok });
  console.log(`${id.padEnd(7)} ${name.padEnd(90)} ${ok ? 'PASS' : 'FAIL'} ${detail}`);
}

// The shadow roots of the overlay are closed on purpose: the page is told (test only) to attach them open. The tour
// is marked as done so the guided wizard does not cover the robot.
function initScript() {
  localStorage.setItem('tpi.tour.done', '1');
  const original = Element.prototype.attachShadow;
  window.__shadows = {};
  Element.prototype.attachShadow = function attach(init) {
    const root = original.call(this, { ...init, mode: 'open' });
    if (this.id) window.__shadows[this.id] = root;
    return root;
  };
}

const robotState = (page) =>
  page.evaluate(() => {
    const robot = window.__shadows?.['tpi-robot-host']?.querySelector('.robot');
    if (!robot) return null;
    const moving = robot.getAnimations({ subtree: true }).filter((a) => {
      const t = a.effect?.target;
      return t?.matches?.('.springSway, .shake, .spark, .puff');
    });
    return {
      wear: robot.dataset.wear ?? null,
      bend: robot.style.getPropertyValue('--bend'),
      moving: moving.length,
      shown: document.getElementById('tpi-robot-host')?.style.display !== 'none',
    };
  });

async function waitRobot(page, wanted, ms = 25_000) {
  const end = Date.now() + ms;
  let state = null;
  while (Date.now() < end) {
    state = await robotState(page);
    if (state && wanted(state)) return state;
    await sleep(500);
  }
  return state;
}

/** The ring lives in the chat page, a webview inside nested frames: find the frame that has it. */
async function chatFrame(page, ms = 45_000) {
  const end = Date.now() + ms;
  while (Date.now() < end) {
    for (const frame of page.frames()) {
      try {
        if ((await frame.locator('#ring').count()) > 0) return frame;
      } catch {
        /* frame is gone */
      }
    }
    await sleep(500);
  }
  return null;
}

const ringState = (frame) =>
  frame.evaluate(() => {
    const ring = document.getElementById('ring');
    const tip = document.getElementById('ring-tip');
    return {
      hidden: ring.hidden,
      num: document.getElementById('ring-num').textContent,
      color: ring.dataset.color ?? null,
      label: ring.getAttribute('aria-label'),
      tip: tip.textContent,
      tipOpacity: getComputedStyle(tip).opacity,
      focusable: ring.tabIndex === 0,
    };
  });

async function open(browser, ide, { reducedMotion = false } = {}) {
  const context = await browser.newContext({
    viewport: { width: 1500, height: 900 },
    deviceScaleFactor: 2,
    locale: 'en-US',
    reducedMotion: reducedMotion ? 'reduce' : 'no-preference',
  });
  const page = await context.newPage();
  await page.addInitScript(initScript);
  await page.goto(ide.url);
  await page.waitForSelector('.monaco-workbench', { timeout: 90_000 });
  return { context, page };
}

/** A picture of the robot and, next to it, of the top of the chat with the ring. */
async function shotStage(page, file) {
  mkdirSync(SHOTS, { recursive: true });
  const box = await page.evaluate(() => {
    const b = window.__shadows['tpi-robot-host'].querySelector('.art').getBoundingClientRect();
    return { x: Math.max(0, b.left - 24), y: Math.max(0, b.top - 24), width: b.width + 48, height: b.height + 48 };
  });
  await page.screenshot({ path: path.join(SHOTS, `${file}-robot.png`), clip: box });
  const aux = await page.locator('.part.auxiliarybar').boundingBox();
  if (aux) {
    await page.screenshot({
      path: path.join(SHOTS, `${file}-chat.png`),
      clip: { x: aux.x, y: aux.y, width: aux.width, height: Math.min(120, aux.height) },
    });
  }
}

/** Frame times (ms) of the page for `seconds`, and the main-thread time the browser spent. */
async function measure(page, seconds) {
  const cdp = await page.context().newCDPSession(page);
  await cdp.send('Performance.enable');
  const read = async () => Object.fromEntries((await cdp.send('Performance.getMetrics')).metrics.map((m) => [m.name, m.value]));
  const before = await read();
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
  await sleep(seconds * 1000);
  const frames = await page.evaluate(() => {
    cancelAnimationFrame(window.__raf);
    return window.__frames.slice(2);
  });
  const after = await read();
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
    styleMsPerSec: ((after.RecalcStyleDuration - before.RecalcStyleDuration) * 1000) / wall,
  };
}
const fixed = (n) => n.toFixed(1);

async function main() {
  const { chromium } = loadPlaywright();
  const browser = await chromium.launch({ channel: 'msedge', headless: true });
  let ide;
  try {
    setBudgetPlaceholder();
    ide = await startIde();
    await setBudget(0, 5);
    const { context, page } = await open(browser, ide);
    await waitRobot(page, (s) => s.shown, 90_000);
    const frame = await chatFrame(page);
    check('W-01', 'the chat of the assistant is there and the page has the ring', frame !== null);

    // ---- the five stages with 5 consultations, from 5 of 5 down to 0 ----
    const stages = {};
    for (const left of [5, 4, 3, 2, 1, 0]) {
      await setBudget(5 - left, 5);
      const expected = { 5: null, 4: null, 3: 'tired', 2: 'worn', 1: 'worn', 0: 'empty' }[left];
      stages[left] = await waitRobot(page, (s) => s.wear === expected);
      await sleep(900); // the transitions settle
      await shotStage(page, `5-${left}-of-5`);
    }
    check('W-02', '5 and 4 of 5 left: the robot is healthy (no wear at all, nothing moving)',
      stages[5].wear === null && stages[4].wear === null && stages[5].moving === 0 && stages[4].moving === 0);
    check('W-03', '3 of 5: tired (static), 2 and 1 of 5: worn with the spring shaking',
      stages[3].wear === 'tired' && stages[3].moving === 0 && stages[2].wear === 'worn' && stages[1].wear === 'worn' && stages[2].moving >= 1,
      `moving ${stages[3].moving}/${stages[2].moving}`);
    check('W-04', '0 of 5: switched off, bent antenna, smoke and shiver, no sparks',
      stages[0].wear === 'empty' && parseFloat(stages[0].bend) > 15 && stages[0].moving >= 3, `bend ${stages[0].bend} moving ${stages[0].moving}`);

    // ---- the almost-dead stage needs a bigger maximum (<= 0.15) ----
    await setBudget(17, 20);
    const critical = await waitRobot(page, (s) => s.wear === 'critical');
    await sleep(900);
    await shotStage(page, '3-of-20');
    check('W-05', '3 of 20 (0.15): almost dead, with sparks, smoke, shiver and the spring all moving',
      critical?.wear === 'critical' && critical.moving >= 7, `moving ${critical?.moving}`);

    // ---- the ring of the chat ----
    if (frame) {
      await setBudget(2, 5);
      await waitRobot(page, (s) => s.wear === 'worn' || s.wear === 'tired');
      await sleep(2500);
      const ring = await ringState(frame);
      check('W-06', 'the ring shows 3 of 5 in amber, with its label', !ring.hidden && ring.num === '3' && ring.color === 'amber' && /3 of 5/.test(ring.label), JSON.stringify(ring));
      await frame.hover('#ring');
      await sleep(300);
      const hovered = await ringState(frame);
      check('W-07', 'the tooltip shows with the mouse: "You have 3 of 5 queries left"', hovered.tipOpacity === '1' && /3 of 5 queries/.test(hovered.tip), hovered.tipOpacity);
      await page.mouse.move(5, 5);
      await frame.focus('#ring');
      await sleep(300);
      const focused = await ringState(frame);
      check('W-08', 'the tooltip also shows with the keyboard focus, and the ring is focusable', focused.tipOpacity === '1' && focused.focusable);
      await shotStage(page, 'ring-hover');
      await setBudget(5, 5);
      await sleep(2800);
      const red = await ringState(frame);
      check('W-09', 'with none left the ring is red and says 0', red.color === 'red' && red.num === '0', JSON.stringify(red));
      await setBudget(0, 5);
      await sleep(2800);
      const full = await ringState(frame);
      check('W-10', 'a fresh budget (5 of 5) puts the ring back to blue, full', full.color === 'blue' && full.num === '5');
      await setBudget(3, null);
      await waitRobot(page, (s) => s.wear === null);
      await sleep(2800);
      const unlimited = await ringState(frame);
      const robot = await robotState(page);
      check('W-11', 'without a limit (no max): no ring and a healthy robot', unlimited.hidden && robot.wear === null && robot.moving === 0);
    }

    // ---- no budget at all: today's robot ----
    await setBudget(0, undefined);
    const bare = await waitRobot(page, (s) => s.wear === null);
    check('W-12', 'without any budget the robot is the one of today (no attribute, no animation)', bare?.wear === null && bare.moving === 0);

    // ---- cost: the same page healthy and almost dead ----
    await setBudget(0, 5);
    await waitRobot(page, (s) => s.wear === null);
    await sleep(2000);
    const healthy = await measure(page, PERF_SECONDS);
    await setBudget(17, 20);
    await waitRobot(page, (s) => s.wear === 'critical');
    await sleep(2000);
    const worn = await measure(page, PERF_SECONDS);
    console.log('\nCOST (headless Edge, software compositing; same page, robot docked):');
    console.log('                       frames  p50ms  p95ms  maxms  task ms/s  layout ms/s  style ms/s');
    for (const [label, m] of [['healthy robot', healthy], ['almost dead (all effects)', worn]]) {
      console.log(`${label.padEnd(24)} ${String(m.frames).padStart(5)} ${fixed(m.p50).padStart(6)} ${fixed(m.p95).padStart(6)} ${fixed(m.max).padStart(6)} ${fixed(m.taskMsPerSec).padStart(10)} ${fixed(m.layoutMsPerSec).padStart(12)} ${fixed(m.styleMsPerSec).padStart(11)}`);
    }
    check('W-13', 'the effects add no frames over 50 ms p95 and no layout work', worn.p95 < 50 && worn.layoutMsPerSec < healthy.layoutMsPerSec + 8,
      `p95 ${fixed(worn.p95)} ms vs ${fixed(healthy.p95)} ms; layout ${fixed(worn.layoutMsPerSec)} vs ${fixed(healthy.layoutMsPerSec)} ms/s`);
    await context.close();

    // ---- reduced motion: the worn pose stays, nothing moves ----
    const reduced = await open(browser, ide, { reducedMotion: true });
    await setBudget(17, 20);
    const still = await waitRobot(reduced.page, (s) => s.wear === 'critical', 90_000);
    check('W-14', 'with prefers-reduced-motion the almost-dead robot keeps its pose but nothing moves', still?.wear === 'critical' && still.moving === 0, `moving ${still?.moving}`);
    await sleep(900);
    await shotStage(reduced.page, 'reduced-3-of-20');
    await reduced.context.close();
  } finally {
    if (ide && !KEEP) {
      docker(['rm', '-f', NAME], { allowFail: true });
      rmSync(ide.workspace, { recursive: true, force: true });
    }
    await browser.close();
  }
  const failed = results.filter((r) => !r.ok);
  console.log(`\n${results.length - failed.length}/${results.length} checks passed`);
  process.exit(failed.length === 0 ? 0 : 1);
}

function setBudgetPlaceholder() {
  // The container does not exist yet: nothing to do. Kept so a missing image fails with a clear message first.
  const found = docker(['image', 'inspect', IMAGE], { allowFail: true });
  if (found.status !== 0) throw new Error(`The image ${IMAGE} does not exist: build it first (docker build --tag ${IMAGE} images/ide)`);
}

main().catch((error) => {
  console.error(error);
  process.exit(1);
});
