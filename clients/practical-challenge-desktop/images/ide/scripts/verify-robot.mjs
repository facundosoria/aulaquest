#!/usr/bin/env node
// End-to-end check of the assistant robot against the REAL IDE image: the real `tpi.assistant` extension, the
// real overlay and a real code-server, driven by Playwright (Edge). The app side is `robot-fake-runner.mjs`
// (a scripted model on /run/tpi/runner.sock plus a telemetry.sock that records every frame), so no test code
// lives in the product. Containers are named `tpi-robot-verify*` and removed at the end.
//
// Usage: node images/ide/scripts/verify-robot.mjs [--image tpi-ide:robot] [--shots <dir>] [--keep]
//        [--only turn,drag,click,overlayless,motion,resources]
// Needs Docker, Microsoft Edge and Playwright (PLAYWRIGHT_PATH, or ../2026-PIV-TPI-FE-e2e/node_modules/playwright).
// Exit code 0 when every assertion passes.
//
// Groups: V4 (the robot follows the agent and the review is decided in the editor), V6 (resources).
// Token cost (V7) is a unit test: agent/assistant-extension/loop.test.mjs.
import { createHash } from 'node:crypto';
import { spawnSync } from 'node:child_process';
import { cpSync, existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import net from 'node:net';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { PATCH, REASONS } from './robot-fake-runner.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const repositoryRoot = path.resolve(here, '..', '..', '..');
const args = process.argv.slice(2);
const flag = (name, fallback) => {
  const at = args.indexOf(name);
  return at >= 0 && args[at + 1] && !args[at + 1].startsWith('--') ? args[at + 1] : fallback;
};
const IMAGE = flag('--image', 'tpi-ide:robot');
const SHOTS = path.resolve(flag('--shots', path.join(repositoryRoot, 'docs', 'assets', 'assistant-robot')));
const ONLY = new Set(flag('--only', 'turn,drag,click,overlayless,motion,resources').split(','));
const KEEP = args.includes('--keep');
const NAME = 'tpi-robot-verify';
const STEP_MS = 1500;
const WORKBENCH_HTML = '/opt/code-server/lib/vscode/out/vs/code/browser/workbench/workbench.html';
const OVERLAY_DIR = '/opt/code-server/lib/vscode/out/vs/code/browser/tpi';
const SERVICE = 'src/main/java/demo/StudentService.java';
const LONG_FILE =
  'src/main/java/ar/edu/utn/frc/tup/p4/assessment/evidence/application/AgentEditAnalyzerConfigurationProperties.java';
const MAX_SHOT_BYTES = 300 * 1024;

const sha256 = (text) => createHash('sha256').update(text).digest('hex');
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const mean = (values) => values.reduce((a, b) => a + b, 0) / Math.max(values.length, 1);

// ---- Playwright -------------------------------------------------------------------------------------------
function loadPlaywright() {
  const candidates = [
    process.env.PLAYWRIGHT_PATH,
    path.resolve(repositoryRoot, '..', '2026-PIV-TPI-FE-e2e', 'node_modules', 'playwright'),
    'playwright',
  ].filter(Boolean);
  const require = createRequire(import.meta.url);
  for (const candidate of candidates) {
    try {
      return require(candidate);
    } catch {
      /* next */
    }
  }
  throw new Error('Playwright not found: set PLAYWRIGHT_PATH to its folder');
}

// ---- Docker -----------------------------------------------------------------------------------------------
function docker(argv, { allowFail = false, input } = {}) {
  const res = spawnSync('docker', argv, { encoding: 'utf8', input, maxBuffer: 64 * 1024 * 1024 });
  if (res.error) throw res.error;
  if (res.status !== 0 && !allowFail)
    throw new Error(`docker ${argv.join(' ')} failed: ${(res.stderr || res.stdout).trim()}`);
  return { status: res.status, stdout: res.stdout.trim(), stderr: res.stderr.trim() };
}

function freePort() {
  return new Promise((resolve, reject) => {
    const server = net.createServer();
    server.once('error', reject);
    server.listen({ host: '127.0.0.1', port: 0 }, () => {
      const { port } = server.address();
      server.close(() => resolve(port));
    });
  });
}

const START_SCRIPT = `
mkdir -p /tmp/robot
/opt/code-server/lib/node /opt/robot/robot-fake-runner.mjs >/tmp/robot/runner.log 2>&1 &
D=$HOME/.local/share/code-server
mkdir -p $D/User $D/Machine
cp /opt/tpi/settings.json $D/User/settings.json
cp /opt/tpi/machine-settings.json $D/Machine/settings.json
exec code-server --auth none --bind-addr 0.0.0.0:8443 --disable-telemetry --disable-update-check --user-data-dir $D --extensions-dir $D/extensions /workspace`;

const FIXTURE_FILES = [
  'src/main/java/demo/Main.java',
  'src/main/java/demo/Student.java',
  SERVICE,
  LONG_FILE,
];

/** Copies the fixture to a fresh folder the container mounts as /workspace. */
function freshWorkspace() {
  const dir = mkdtempSync(path.join(os.tmpdir(), 'tpi-robot-ws-'));
  cpSync(path.join(here, 'robot-fixture'), dir, { recursive: true });
  return dir;
}
const resetFixture = (dir) => {
  for (const file of FIXTURE_FILES) cpSync(path.join(here, 'robot-fixture', file), path.join(dir, file));
};

/** Starts one IDE container; `overlay: false` serves a workbench.html without the overlay script. */
async function startIde({ name, overlay, policy = 'AGENT' }) {
  const workspace = freshWorkspace();
  const port = await freePort();
  docker(['rm', '-f', name], { allowFail: true });
  const mounts = ['-v', `${workspace}:/workspace`, '-v', `${here}:/opt/robot:ro`];
  // Debug aid: TPI_ROBOT_EXTRA_MOUNTS="host:container[:ro],..." mounts more files (for example an instrumented extension.js).
  for (const spec of (process.env.TPI_ROBOT_EXTRA_MOUNTS ?? '').split(',').filter(Boolean)) mounts.push('-v', spec);
  let strippedHtml;
  if (!overlay) {
    const html = docker(['run', '--rm', '--entrypoint', 'cat', IMAGE, WORKBENCH_HTML]).stdout;
    const kept = html.split('\n').filter((line) => !line.includes('tpi-overlay')).join('\n');
    strippedHtml = path.join(mkdtempSync(path.join(os.tmpdir(), 'tpi-robot-html-')), 'workbench.html');
    writeFileSync(strippedHtml, kept);
    mounts.push('-v', `${strippedHtml}:${WORKBENCH_HTML}:ro`);
  }
  docker([
    'run', '-d', '--name', name, '-p', `127.0.0.1:${port}:8443`, '--tmpfs', '/run/tpi:rw,mode=1777',
    ...mounts, '-e', `TPI_ROBOT_POLICY=${policy}`, '-e', `TPI_ROBOT_STEP_MS=${STEP_MS}`,
    '--entrypoint', '/bin/bash', IMAGE, '-c', START_SCRIPT,
  ]);
  for (let tries = 0; tries < 60; tries += 1) {
    try {
      const res = await fetch(`http://127.0.0.1:${port}/healthz`);
      if (res.ok) break;
    } catch {
      /* not up yet */
    }
    await sleep(1000);
  }
  return { name, port, workspace, url: `http://127.0.0.1:${port}/?folder=/workspace`, overlay };
}

const stopIde = (ide) => {
  docker(['rm', '-f', ide.name], { allowFail: true });
  rmSync(ide.workspace, { recursive: true, force: true });
};
const readTelemetry = (ide) => {
  const res = docker(['exec', ide.name, 'cat', '/tmp/robot/telemetry.ndjson'], { allowFail: true });
  return res.stdout
    .split('\n')
    .filter(Boolean)
    .map((line) => JSON.parse(line).frame)
    .filter((frame) => String(frame.t).startsWith('agent-edit'));
};
const clearTelemetry = (ide) =>
  docker(['exec', ide.name, 'rm', '-f', '/tmp/robot/telemetry.ndjson'], { allowFail: true });
const readText = (ide, file) => readFileSync(path.join(ide.workspace, file), 'utf8');

// ---- Reporting --------------------------------------------------------------------------------------------
const results = [];
function record(id, name, status, detail = '') {
  results.push({ id, name, status, detail });
  console.log(`${id.padEnd(9)} ${name.padEnd(78)} ${status.padEnd(5)} ${detail}`);
}
const check = (id, name, ok, detail = '') => record(id, name, ok ? 'PASS' : 'FAIL', detail);

// ---- In-page helpers --------------------------------------------------------------------------------------
// The shadow root of the overlay is closed: the page is told (by an init script, test only) to attach it open.
function initScript() {
  const original = Element.prototype.attachShadow;
  Element.prototype.attachShadow = function attach(init) {
    const root = original.call(this, { ...init, mode: 'open' });
    if (this.id === 'tpi-robot-host') window.__tpiShadow = root;
    return root;
  };
  try {
    localStorage.setItem('tpiRobotDebug', '1');
  } catch {
    /* storage is optional */
  }
}

/** One observation of the robot, the bubble, the anchor rule and the editor, all in viewport pixels. */
function sampleInPage() {
  const box = (e) => {
    const b = e.getBoundingClientRect();
    return { x: b.left, y: b.top, w: b.width, h: b.height, r: b.right, b: b.bottom };
  };
  let rule = null;
  for (const sheet of document.styleSheets) {
    if (!sheet.ownerNode || sheet.ownerNode.tagName !== 'STYLE') continue;
    let rules;
    try {
      rules = sheet.cssRules;
    } catch {
      continue;
    }
    for (const r of rules) {
      if (!r.style || r.style.getPropertyValue('--tpi-anchor').trim() !== '1') continue;
      const seq = Number(r.style.getPropertyValue('--tpi-seq'));
      if (!rule || seq > rule.seq)
        rule = {
          seq,
          selector: r.selectorText.split(',')[0].replace(/::?(before|after)\b/g, '').trim(),
          raw: r.style.getPropertyValue('--tpi-msg').trim().replace(/^"|"$/g, ''),
        };
    }
  }
  let anchor = null;
  let editor = null;
  let lensBox = null;
  let lines = 1;
  if (rule) {
    let payload = null;
    try {
      payload = JSON.parse(atob(rule.raw));
    } catch {
      /* not base64 JSON */
    }
    lines = Math.max(1, Number(payload?.lines) || 1);
    const element = [...document.querySelectorAll(rule.selector)].find((e) => e.getClientRects().length);
    if (element) {
      anchor = box(element);
      const host = element.closest('.monaco-editor');
      if (host) {
        editor = box(host);
        const row = [...host.querySelectorAll('.codelens-decoration')]
          .map(box)
          .filter((b) => b.b <= anchor.y + 2 && b.b >= anchor.y - 2 * anchor.h);
        if (row.length) lensBox = { y: Math.min(...row.map((b) => b.y)), b: Math.max(...row.map((b) => b.b)) };
      }
    }
  }
  // The protected band: the CodeLens row and the changed lines, as far right as their text or lenses reach.
  let band = null;
  if (anchor && editor) {
    const host = [...document.querySelectorAll('.monaco-editor')].find((e) => {
      const b = e.getBoundingClientRect();
      return Math.abs(b.left - editor.x) < 1 && Math.abs(b.top - editor.y) < 1;
    });
    const top = lensBox ? lensBox.y : anchor.y;
    const bottom = anchor.y + lines * anchor.h;
    let right = anchor.r;
    for (const row of host?.querySelectorAll('.codelens-decoration, .view-line') ?? []) {
      const rect = row.getBoundingClientRect();
      if (rect.bottom <= top || rect.top >= bottom || rect.width === 0) continue;
      const range = document.createRange();
      range.selectNodeContents(row);
      const text = range.getBoundingClientRect();
      if (text.width > 0) right = Math.max(right, text.right);
    }
    band = { x: editor.x, r: right, y: top, b: bottom };
  }
  const shadow = window.__tpiShadow;
  const robot = shadow?.querySelector('.robot');
  const bubble = shadow?.querySelector('.bubble');
  const current = shadow?.querySelector('.bubble .current .line');
  const debug = shadow?.querySelector('.debug')?.textContent ?? '';
  return {
    t: Date.now(),
    seq: rule ? rule.seq : null,
    anchor,
    editor,
    lensBox,
    band,
    lines,
    hasShadow: Boolean(shadow),
    robot: robot ? box(robot) : null,
    docked: robot ? robot.classList.contains('docked') : null,
    flying: robot ? robot.classList.contains('flying') : null,
    kind: bubble?.dataset.kind ?? null,
    shown: bubble ? bubble.classList.contains('show') : null,
    bubble: bubble ? box(bubble) : null,
    bubbleText: bubble ? bubble.innerText.replace(/\s+/g, ' ').trim() : '',
    currentOverflow: current ? current.scrollWidth - current.clientWidth : null,
    currentWidth: current ? box(current).w : null,
    scans: Number((/(\d+)/.exec(debug) ?? [])[1] ?? NaN),
    lenses: [...document.querySelectorAll('.codelens-decoration a')].map((a) => a.textContent),
  };
}

const chatFrame = (page) => page.frameLocator('iframe.webview').frameLocator('iframe#active-frame');

async function openIde(browser, ide, { reducedMotion = false, follow = false, width = 1500, height = 900 } = {}) {
  const context = await browser.newContext({
    viewport: { width, height },
    locale: 'en-US',
    reducedMotion: reducedMotion ? 'reduce' : 'no-preference',
  });
  const page = await context.newPage();
  await page.addInitScript(initScript);
  await page.goto(ide.url);
  await page.waitForSelector('.monaco-workbench', { timeout: 90_000 });
  await openChat(page);
  const chat = chatFrame(page);
  await chat.locator('#message').waitFor({ state: 'attached', timeout: 60_000 });
  for (let tries = 0; tries < 60 && !(await chat.locator('#message').isEnabled()); tries += 1) await sleep(500);
  if (follow) {
    const sw = chat.locator('#follow');
    if ((await sw.getAttribute('aria-checked')) !== 'true') await sw.click();
    await sleep(600);
  }
  return { context, page, chat };
}

async function openChat(page) {
  const tab = page.locator('.part.auxiliarybar a.action-label[aria-label="TPI Assistant"]');
  await tab.waitFor({ timeout: 60_000 });
  await tab.click();
}

const sampleNow = (page) => page.evaluate(sampleInPage);
const lensLocator = (page, mark) => page.locator('.codelens-decoration a', { hasText: mark });

/** Waits (polling) until `fn(sample)` is truthy; returns the sample or null on timeout. */
async function waitSample(page, fn, ms, timeline) {
  const end = Date.now() + ms;
  while (Date.now() < end) {
    const sample = await sampleNow(page);
    timeline?.push(sample);
    if (fn(sample)) return sample;
    await sleep(250);
  }
  return null;
}

/**
 * Sends the prompt and walks the scripted turn. `decisions` are the clicks of the review, in order, over the
 * lenses of the current hunk: 'apply' | 'skip' | 'edit' | 'why'. Returns the samples taken on the way.
 */
async function runTurn(page, chat, decisions, { onSample, onDecision } = {}) {
  const timeline = [];
  await chat.locator('#message').fill('Fix the bugs in StudentService');
  await chat.locator('#send').click();
  const marks = { apply: '✓', skip: '✗', edit: '✎', why: '?' };
  const queue = [...decisions];
  const decided = [];
  const end = Date.now() + 120_000;
  let finished = false;
  while (Date.now() < end && !finished) {
    const sample = await sampleNow(page);
    timeline.push(sample);
    await onSample?.(sample);
    if (queue.length && sample.lenses.some((text) => text.startsWith('✓') || text.startsWith('✗'))) {
      await sleep(1300); // let the robot settle at the hunk before the student acts
      const settled = await sampleNow(page);
      timeline.push(settled);
      const next = queue.shift();
      const infoBefore = settled.lenses[0];
      await onDecision?.('before', next, settled);
      await lensLocator(page, marks[next]).first().click();
      decided.push({ decision: next, infoBefore });
      await sleep(900);
      await onDecision?.('after', next, await sampleNow(page));
      continue;
    }
    if (!queue.length && sample.kind === 'done') finished = true;
    if (!queue.length && sample.lenses.length === 0 && (await chat.locator('#send').isEnabled()) && timeline.length > 12) {
      const text = await chat.locator('#messages').innerText();
      if (/three fixes|review them/.test(text)) finished = true;
    }
    await sleep(250);
  }
  await sleep(1200);
  timeline.push(await sampleNow(page));
  return { timeline, decided, finished };
}

const intersects = (a, b) => a.x < b.r && a.r > b.x && a.y < b.b && a.b > b.y;

// ---- Expected file texts ----------------------------------------------------------------------------------
const ORIGINAL = readFileSync(path.join(here, 'robot-fixture', SERVICE), 'utf8');
const SWAPS = [
  ['getLegajo() == legajo', 'getLegajo().equals(legajo)'],
  [
    '        if (students.size() > 0) {\n            return true;\n        }\n        return false;\n',
    '        return !students.isEmpty();\n',
  ],
  ['return total / students.size();', 'return students.isEmpty() ? 0 : total / students.size();'],
];
const expectedText = (accepted) =>
  SWAPS.reduce((text, [from, to], index) => (accepted[index] ? text.replace(from, to) : text), ORIGINAL);

// ---- Shots ------------------------------------------------------------------------------------------------
function shotTaker(page, label) {
  mkdirSync(SHOTS, { recursive: true });
  return {
    taken: new Set(),
    async take(name, sample) {
      const file = path.join(SHOTS, `${label}-${name}.png`);
      const clip = sample?.editor
        ? {
            x: Math.max(0, sample.editor.x - 10),
            y: Math.max(0, sample.editor.y - 10),
            width: Math.min(1500 - Math.max(0, sample.editor.x - 10), sample.editor.w + 20),
            height: Math.min(900 - Math.max(0, sample.editor.y - 10), sample.editor.h + 20),
          }
        : undefined;
      await page.screenshot({ path: file, clip });
      return file;
    },
  };
}
const shotSize = (file) => (existsSync(file) ? statSync(file).size : 0);

// ---- Assertions of one full turn --------------------------------------------------------------------------
function assertAnchors(prefix, timeline) {
  // One entry per distinct anchor (seq): its last sample taken at least 900 ms after it appeared.
  const bySeq = new Map();
  for (const s of timeline) {
    if (s.seq === null || !s.anchor || !s.robot) continue;
    const entry = bySeq.get(s.seq) ?? { first: s.t, last: s };
    entry.last = s;
    bySeq.set(s.seq, entry);
  }
  const steps = [...bySeq.entries()].filter(([, e]) => e.last.t - e.first >= 900);
  const misaligned = steps.filter(([, e]) => {
    const { robot, anchor, editor } = e.last;
    const rowCenter = anchor.y + anchor.h / 2;
    const vertical = Math.abs(robot.y + robot.h / 2 - rowCenter) <= 6;
    const inside = !editor || (robot.x >= editor.x - 1 && robot.r <= editor.r + 1);
    return !(vertical && inside && e.last.docked === false);
  });
  check(`${prefix}-02`, 'the robot sits next to the anchor line in every anchored step', steps.length >= 4 && misaligned.length === 0,
    `${steps.length} anchored steps; misaligned seq=[${misaligned.map(([seq]) => seq)}]`);
  const bubbles = steps.map(([, e]) => e.last).filter((s) => s.shown && s.bubble && s.editor);
  const outside = bubbles.filter((s) => {
    const b = s.bubble;
    const e = s.editor;
    return b.x < e.x - 1 || b.r > e.r + 1 || b.y < e.y - 1 || b.b > e.b + 1;
  });
  check(`${prefix}-03a`, 'the bubble stays inside the editor', bubbles.length >= 4 && outside.length === 0,
    `${bubbles.length} bubbles checked; outside=${outside.length}`);
  // Last sample of every change/why anchor: the robot and the bubble must not cover the text of the band.
  const lastOf = new Map();
  for (const sample of timeline) {
    if (sample.shown && sample.bubble && sample.robot && sample.band && (sample.kind === 'change' || sample.kind === 'why'))
      lastOf.set(`${sample.seq}-${sample.kind}`, sample);
  }
  const stable = [...lastOf.values()];
  const crossing = stable.filter((sample) => intersects(sample.bubble, sample.band) || intersects(sample.robot, sample.band));
  check(`${prefix}-03b`, 'the robot and the bubble never cover the CodeLens row or the text of the changed lines', stable.length >= 3 && crossing.length === 0,
    `${stable.length} change/why anchors checked; crossing=${crossing.length}${crossing.length ? ' ' + JSON.stringify(crossing.map((x) => ({ seq: x.seq, kind: x.kind, bubble: [x.bubble.x, x.bubble.y, x.bubble.r, x.bubble.b].map(Math.round), robot: [x.robot.x, x.robot.y, x.robot.r, x.robot.b].map(Math.round), band: [x.band.x, x.band.y, x.band.r, x.band.b].map(Math.round) }))) : ''}`);
  const long = timeline.filter((s) => s.shown && /AgentEdit/i.test(s.bubbleText) && s.currentOverflow !== null);
  const overflow = long.filter((s) => s.currentOverflow > 1 || s.currentWidth > (s.bubble?.w ?? 0));
  check(`${prefix}-04`, 'a long file name does not overflow the bubble', long.length > 0 && overflow.length === 0,
    `${long.length} samples; overflow px=${long.length ? Math.max(...long.map((s) => s.currentOverflow)) : 'n/a'}; text="${long.at(-1)?.bubbleText.slice(0, 70) ?? ''}"`);
  const texts = new Set(timeline.map((s) => s.bubbleText));
  const has = (re) => [...texts].some((text) => re.test(text));
  check(`${prefix}-05`, 'the bubble narrates read, list, search, read and the three changes', has(/reading.*StudentService/i) && has(/listing/i) && has(/searching/i) && has(/reading.*AgentEdit/i) && has(/change 1 of 3/i) && has(/change 3 of 3/i),
    `distinct bubbles=${texts.size}${process.env.TPI_ROBOT_DUMP ? '' : ''}`);
}

async function assertFoldedTools(prefix, chat) {
  const folded = await chat.locator('details.turn-tools').count();
  const topLevelRows = await chat.locator('#messages > .msg.assistant > .row').count();
  const inner = await chat.locator('details.turn-tools .row').count();
  check(`${prefix}-06`, 'the tool rows are one folded line per turn, not rows of the chat', folded === 1 && topLevelRows === 0 && inner >= 4,
    `folded=${folded} topLevelRows=${topLevelRows} rowsInside=${inner}`);
}

function assertFrames(id, name, frames, { accepted, resolution }) {
  const types = frames.map((f) => f.t);
  const proposed = frames.find((f) => f.t === 'agent-edit-proposed');
  const resolved = frames.find((f) => f.t === 'agent-edit-resolved');
  const finalText = expectedText(accepted);
  const golden = {
    types: ['agent-edit-proposed', ...(accepted.some(Boolean) ? ['agent-edit-applying'] : []), 'agent-edit-resolved'],
    toolName: 'apply_patch',
    toolCallId: 'call_5',
    path: SERVICE,
    patchSha256: sha256(PATCH),
    resolution,
    finalSha256: sha256(finalText),
    hunksAccepted: accepted.filter(Boolean).length,
    hunksRejected: accepted.filter((a) => !a).length,
  };
  const actual = {
    types,
    toolName: proposed?.toolName,
    toolCallId: proposed?.toolCallId,
    path: proposed?.path,
    patchSha256: proposed?.patchSha256,
    resolution: resolved?.resolution,
    finalSha256: resolved?.finalSha256,
    hunksAccepted: resolved?.hunksAccepted,
    hunksRejected: resolved?.hunksRejected,
  };
  const diffs = Object.keys(golden).filter((key) => JSON.stringify(golden[key]) !== JSON.stringify(actual[key]));
  const extra = [];
  if (proposed && (proposed.linesAdded !== 3 || proposed.linesRemoved !== 6)) extra.push(`lines +${proposed.linesAdded}/-${proposed.linesRemoved} (golden +3/-6)`);
  if (proposed && !(Array.isArray(proposed.fingerprints) && proposed.fingerprints.length === 3)) extra.push(`fingerprints=${proposed.fingerprints?.length}`);
  check(id, name, diffs.length === 0 && extra.length === 0,
    diffs.length || extra.length ? `differs: ${diffs.map((k) => `${k}: expected ${JSON.stringify(golden[k])} got ${JSON.stringify(actual[k])}`).concat(extra).join('; ')}` : `${types.join(' > ')}; resolution=${resolution}`);
}

// ---- Scenarios --------------------------------------------------------------------------------------------
async function scenarioTurn(browser, ide) {
  console.log('\n# Scenario A: follow the agent, read the why, apply 1, skip 2, apply 3');
  resetFixture(ide.workspace);
  clearTelemetry(ide);
  const { context, page, chat } = await openIde(browser, ide, { follow: true });
  const shot = shotTaker(page, 'turn');
  let readSince = 0;
  let readShot = false;
  const { timeline, decided, finished } = await runTurn(page, chat, ['why', 'apply', 'skip', 'apply'], {
    // The read step of the long file name: photographed once the robot has settled next to it.
    async onSample(sample) {
      const here = sample.shown && /reading.*AgentEdit/i.test(sample.bubbleText) && sample.robot && !sample.docked;
      readSince = here ? readSince || Date.now() : 0;
      if (here && !readShot && Date.now() - readSince > 500) {
        readShot = true;
        await shot.take('read', sample);
      }
    },
    async onDecision(when, decision, sample) {
      if (when === 'before' && decision === 'why') await shot.take('change', sample);
      if (when === 'after' && decision === 'why') await shot.take('why', sample);
    },
  });
  check('V4-01', 'the overlay host is in the page and drew the robot', timeline.some((s) => s.hasShadow && s.robot && s.robot.w > 0), `hasShadow=${timeline.at(-1)?.hasShadow}`);
  check('V4-00', 'the scripted turn ran to its end and the review was decided in the editor', finished && decided.length === 4, `decisions=${decided.map((d) => d.decision)} finished=${finished}`);
  assertAnchors('V4', timeline);
  const why = timeline.find((s) => s.kind === 'why' && s.shown);
  check('V4-07', 'the "why" lens shows the reason of the hunk in the bubble', Boolean(why) && why.bubbleText.includes(REASONS[0]) && /why/i.test(why.bubbleText), `bubble="${why?.bubbleText.slice(0, 90) ?? 'none'}"`);
  const done = timeline.find((s) => s.kind === 'done' && s.shown);
  check('V4-08', 'the turn ends with the "Done" bubble (2 of 3 kept)', Boolean(done) && /applied 2 of 3/i.test(done.bubbleText), `bubble="${done?.bubbleText.slice(0, 90) ?? 'none'}"`);
  await sleep(500);
  const finalText = readText(ide, SERVICE);
  check('V4-09', 'apply, skip, apply leaves exactly hunks 1 and 3 in the file', finalText === expectedText([true, false, true]), `final file ${finalText === expectedText([true, false, true]) ? 'matches' : 'differs'}`);
  assertFrames('V4-10', 'telemetry frames equal the golden (MODIFIED, 2 accepted, 1 rejected)', readTelemetry(ide), { accepted: [true, false, true], resolution: 'MODIFIED' });
  await assertFoldedTools('V4', chat);
  await shot.take('done', done ?? timeline.at(-1));
  const missing = ['read', 'change', 'why', 'done'].filter((kind) => !existsSync(path.join(SHOTS, `turn-${kind}.png`)));
  check('V4-shots', 'the read, change, why and done screenshots were taken', missing.length === 0, missing.length ? `missing: ${missing}` : 'turn-read/change/why/done.png');
  if (process.env.TPI_ROBOT_DUMP) writeFileSync(process.env.TPI_ROBOT_DUMP, JSON.stringify(timeline));
  await context.close();
}

async function scenarioDecision(browser, ide, id, label, decisions, accepted, resolution, extraChecks) {
  console.log(`\n# Scenario ${id}: ${label}`);
  resetFixture(ide.workspace);
  clearTelemetry(ide);
  const { context, page, chat } = await openIde(browser, ide, { follow: false });
  const { timeline, decided, finished } = await runTurn(page, chat, decisions);
  await sleep(800);
  const finalText = readText(ide, SERVICE);
  check(`${id}-file`, `${label}: the file ends as expected`, finished && finalText === expectedText(accepted), `decisions=${decided.map((d) => d.decision)} finished=${finished} fileMatches=${finalText === expectedText(accepted)}`);
  assertFrames(`${id}-frames`, `${label}: telemetry frames equal the golden`, readTelemetry(ide), { accepted, resolution });
  if (process.env.TPI_ROBOT_DEBUG) {
    // What the chat and the toasts say, and every edit frame: for diagnosing a failed golden.
    console.log('  chat:', (await chat.locator('#messages').innerText()).replace(/\s+/g, ' ').slice(-400));
    console.log('  toasts:', (await page.locator('.notifications-toasts').innerText().catch(() => '')).replace(/\s+/g, ' '));
    console.log('  frames:', JSON.stringify(readTelemetry(ide)).slice(0, 1500));
  }
  await extraChecks?.({ page, chat, timeline });
  await context.close();
}

async function scenarioEdit(browser, ide) {
  console.log('\n# Scenario D: "Edit" turns the diff into a draft the student finishes in the chat card');
  resetFixture(ide.workspace);
  clearTelemetry(ide);
  const { context, page, chat } = await openIde(browser, ide);
  const timeline = [];
  await chat.locator('#message').fill('Fix the bugs in StudentService');
  await chat.locator('#send').click();
  const lens = await waitSample(page, (s) => s.lenses.some((t) => t.startsWith('✎')), 90_000, timeline);
  await sleep(1300);
  await lensLocator(page, '✎').first().click();
  await sleep(2500);
  const afterEdit = await sampleNow(page);
  const tabs = await page.locator('.tab .label-name').allInnerTexts();
  const applyEdited = await chat.locator('button[data-decision="apply-edited"]').count();
  check('V4-D1', 'Edit closes the diff lenses and opens a draft with "apply edited" in the card', Boolean(lens) && afterEdit.lenses.length === 0 && applyEdited === 1, `lensesAfter=${afterEdit.lenses.length} applyEditedButtons=${applyEdited} tabs=[${tabs.join(' | ')}]`);
  if (applyEdited === 1) await chat.locator('button[data-decision="apply-edited"]').click();
  await sleep(4000);
  const finalText = readText(ide, SERVICE);
  check('V4-D2', 'accepting the unchanged draft writes the whole proposal', finalText === expectedText([true, true, true]), `fileMatches=${finalText === expectedText([true, true, true])}`);
  const resolved = readTelemetry(ide).find((f) => f.t === 'agent-edit-resolved');
  check('V4-D3', 'the resolution is reported (ACCEPTED, 3 hunks)', resolved?.resolution === 'ACCEPTED' && resolved?.hunksAccepted === 3, `resolution=${resolved?.resolution} hunksAccepted=${resolved?.hunksAccepted}`);
  await context.close();
}

async function scenarioDrag(browser, ide) {
  console.log('\n# Scenario: drag persists, click opens and closes the chat');
  const fresh = await browser.newContext({ viewport: { width: 1500, height: 900 }, locale: 'en-US' });
  const p = await fresh.newPage();
  await p.addInitScript(initScript);
  await p.goto(ide.url);
  await p.waitForSelector('.monaco-workbench', { timeout: 90_000 });
  await p.evaluate(() => localStorage.removeItem('tpiRobotHome'));
  await p.reload();
  await p.waitForSelector('.monaco-workbench', { timeout: 90_000 });
  const ready = await waitSample(p, (s) => s.robot && s.robot.w > 0 && s.docked === true, 60_000);
  await sleep(1500);
  const before = await sampleNow(p);
  const probe = await p.evaluate(() => { const r = window.__tpiShadow.querySelector('.robot').getBoundingClientRect(); const hit = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2); return { hit: hit && (hit.id || hit.className), cls: window.__tpiShadow.querySelector('.robot').className }; });
  console.log('  drag probe:', JSON.stringify(probe), JSON.stringify(before.robot));
  const cx = before.robot.x + before.robot.w / 2;
  const cy = before.robot.y + before.robot.h / 2;
  await p.mouse.move(cx, cy);
  await p.mouse.down();
  await p.mouse.move(900, 400, { steps: 12 });
  await p.mouse.move(700, 160, { steps: 12 });
  await p.mouse.up();
  await sleep(900);
  const moved = await sampleNow(p);
  const saved = await p.evaluate(() => localStorage.getItem('tpiRobotHome'));
  await p.reload();
  await p.waitForSelector('.monaco-workbench', { timeout: 90_000 });
  await waitSample(p, (s) => s.robot && s.robot.w > 0 && s.docked === true, 60_000);
  await sleep(1500);
  const after = await sampleNow(p);
  const shift = Math.hypot(after.robot.x - moved.robot.x, after.robot.y - moved.robot.y);
  check('V4-11', 'a dragged robot keeps its place after reloading the editor', Boolean(ready) && saved !== null && Math.hypot(moved.robot.x - before.robot.x, moved.robot.y - before.robot.y) > 200 && shift <= 2,
    `home=${saved} moved=(${Math.round(moved.robot.x)},${Math.round(moved.robot.y)}) afterReload=(${Math.round(after.robot.x)},${Math.round(after.robot.y)}) shift=${shift.toFixed(1)}px`);

  // Click: the shortcut opens the chat of the policy, a second click closes it.
  await p.evaluate(() => localStorage.removeItem('tpiRobotHome'));
  await p.reload();
  await p.waitForSelector('.monaco-workbench', { timeout: 90_000 });
  await waitSample(p, (s) => s.robot && s.robot.w > 0 && s.docked === true, 60_000);
  await sleep(1500);
  // The assistant container is open when the secondary side bar shows and its tab is the selected one.
  const chatVisible = () => p.evaluate(() => {
    const part = document.querySelector('.part.auxiliarybar');
    const tab = part?.querySelector('a.action-label[aria-label="TPI Assistant"]');
    return Boolean(part && part.offsetWidth > 50 && tab && tab.parentElement.getAttribute('aria-selected') === 'true');
  });
  const clickRobot = async () => {
    const s = await sampleNow(p);
    await p.mouse.click(s.robot.x + s.robot.w / 2, s.robot.y + s.robot.h / 2);
    await sleep(1800);
  };
  const initially = await chatVisible();
  await clickRobot();
  const opened = await chatVisible();
  await clickRobot();
  const closed = await chatVisible();
  check('V4-12', 'clicking the robot opens the assistant container and a second click closes it', !initially && opened && !closed, `initially=${initially} afterClick=${opened} afterSecondClick=${closed}`);
  await fresh.close();
}

async function scenarioMotion(browser, ide) {
  console.log('\n# Scenario: prefers-reduced-motion');
  const animationsOf = async (reducedMotion) => {
    const { context, page, chat } = await openIde(browser, ide, { reducedMotion, follow: true });
    await chat.locator('#message').fill('Fix the bugs in StudentService');
    await chat.locator('#send').click();
    const hit = await waitSample(page, (s) => s.shown && s.robot && !s.docked, 40_000);
    await sleep(800);
    const info = await page.evaluate(() => {
      const root = window.__tpiShadow;
      const running = root.getAnimations().filter((a) => a.playState === 'running');
      const robot = root.querySelector('.robot');
      const body = root.querySelector('.stage');
      return {
        running: running.length,
        names: [...new Set(running.map((a) => a.animationName ?? a.transitionProperty ?? 'anim'))],
        robotTransition: getComputedStyle(robot).transitionDuration,
        bodyAnimation: getComputedStyle(body).animationName,
        pageCss: getComputedStyle(document.querySelector('.part.auxiliarybar > .content') ?? document.body).animationName,
      };
    });
    await context.close();
    return { hit: Boolean(hit), ...info };
  };
  const reduced = await animationsOf(true);
  const normal = await animationsOf(false);
  check('V6-reduced', 'with prefers-reduced-motion nothing animates in the overlay', reduced.hit && reduced.running === 0 && reduced.bodyAnimation === 'none', `reduced: running=${reduced.running} body.animation=${reduced.bodyAnimation} robot.transition=${reduced.robotTransition}; control (no reduction): running=${normal.running} [${normal.names}]`);
  check('V6-control', 'control: without the preference the overlay does animate', normal.running > 0, `running=${normal.running}`);
}

// ---- Resources --------------------------------------------------------------------------------------------
function statsOnce(name) {
  const res = docker(['stats', '--no-stream', '--format', '{{.CPUPerc}}|{{.MemUsage}}', name]);
  const [cpu, mem] = res.stdout.split('|');
  const used = /([\d.]+)\s*(KiB|MiB|GiB)/.exec(mem ?? '');
  const factor = { KiB: 1 / 1024, MiB: 1, GiB: 1024 }[used?.[2]] ?? 1;
  return { cpu: Number.parseFloat(cpu), mem: Number(used?.[1] ?? 0) * factor };
}
const statsMany = (name, n) => Array.from({ length: n }, () => statsOnce(name));
async function pageMetrics(page) {
  const client = await page.context().newCDPSession(page);
  await client.send('Performance.enable');
  const read = async () => Object.fromEntries((await client.send('Performance.getMetrics')).metrics.map((m) => [m.name, m.value]));
  return { read, close: () => client.detach() };
}

/** Idle, in-turn and after-turn numbers of one container (docker stats + the page's own CPU time). */
async function measure(browser, ide) {
  resetFixture(ide.workspace);
  const { context, page, chat } = await openIde(browser, ide, { follow: true });
  await sleep(12_000);
  const metrics = await pageMetrics(page);
  const idle = { docker: statsMany(ide.name, 3) };
  const m0 = await metrics.read();
  const scans = [];
  for (let i = 0; i < 6; i += 1) {
    scans.push((await sampleNow(page)).scans);
    await sleep(1000);
  }
  const m1 = await metrics.read();
  idle.pageCpuPct = ((m1.TaskDuration - m0.TaskDuration) / ((m1.Timestamp - m0.Timestamp) || 1)) * 100;
  idle.scans = scans;
  const turn = { docker: [], scans: [] };
  await chat.locator('#message').fill('Fix the bugs in StudentService');
  await chat.locator('#send').click();
  const t0 = await metrics.read();
  const runner = runTurn.bind(null, page, chat);
  void runner;
  const end = Date.now() + 60_000;
  let lensSeen = false;
  while (Date.now() < end) {
    turn.docker.push(statsOnce(ide.name));
    const s = await sampleNow(page);
    turn.scans.push(s.scans);
    if (s.lenses.some((t) => t.startsWith('✓'))) {
      lensSeen = true;
      break;
    }
  }
  const t1 = await metrics.read();
  turn.pageCpuPct = ((t1.TaskDuration - t0.TaskDuration) / ((t1.Timestamp - t0.Timestamp) || 1)) * 100;
  // Decide the review (apply all) so the turn can end, then measure the quiet period after it.
  for (let i = 0; i < 3 && lensSeen; i += 1) {
    await sleep(900);
    await lensLocator(page, '✓').first().click({ timeout: 8000 }).catch(() => {});
  }
  await sleep(10_000);
  const after = { docker: statsMany(ide.name, 3) };
  const a0 = await metrics.read();
  const afterScans = [];
  for (let i = 0; i < 4; i += 1) {
    afterScans.push((await sampleNow(page)).scans);
    await sleep(1000);
  }
  const a1 = await metrics.read();
  after.pageCpuPct = ((a1.TaskDuration - a0.TaskDuration) / ((a1.Timestamp - a0.Timestamp) || 1)) * 100;
  after.scans = afterScans;
  const heap = (await metrics.read()).JSHeapUsedSize / (1024 * 1024);
  await context.close();
  return { idle, turn, after, heap };
}

async function scenarioResources(browser, containers) {
  const withOverlay = await startIde({ name: NAME + "-res-on", overlay: true });
  containers.push(withOverlay);
  const withoutOverlay = await startIde({ name: NAME + "-res-off", overlay: false });
  containers.push(withoutOverlay);
  console.log('\n# Scenario: resources with and without the overlay');
  const on = await measure(browser, withOverlay);
  const off = await measure(browser, withoutOverlay);
  const summary = (x) => ({
    cpu: [mean(x.idle.docker.map((d) => d.cpu)), mean(x.turn.docker.map((d) => d.cpu)), mean(x.after.docker.map((d) => d.cpu))],
    mem: [mean(x.idle.docker.map((d) => d.mem)), mean(x.turn.docker.map((d) => d.mem)), mean(x.after.docker.map((d) => d.mem))],
    pageCpu: [x.idle.pageCpuPct, x.turn.pageCpuPct, x.after.pageCpuPct],
  });
  const a = summary(on);
  const b = summary(off);
  const fmt = (list) => list.map((v) => v.toFixed(1)).join(' / ');
  console.log(`  docker CPU %  idle/turn/after   with overlay: ${fmt(a.cpu)}   without: ${fmt(b.cpu)}`);
  console.log(`  docker RAM MiB idle/turn/after  with overlay: ${fmt(a.mem)}   without: ${fmt(b.mem)}`);
  console.log(`  page CPU %    idle/turn/after   with overlay: ${fmt(a.pageCpu)}   without: ${fmt(b.pageCpu)}`);
  console.log(`  JS heap MiB at the end: with ${on.heap.toFixed(1)}  without ${off.heap.toFixed(1)}`);
  // The container CPU of a turn is dominated by the Java language server starting (about 200%, different on every run), so the comparison uses the quiet periods; the turn numbers are printed above.
  const cpuDiff = a.cpu[0] - b.cpu[0];
  const memDiff = mean(a.mem) - mean(b.mem);
  check('V6-01', 'idle container CPU with the overlay is within 2 points of the same run without it', Math.abs(cpuDiff) < 2, `idle CPU with=${a.cpu[0].toFixed(2)}% without=${b.cpu[0].toFixed(2)}% diff=${cpuDiff.toFixed(2)} points; in the turn ${a.cpu[1].toFixed(0)}% vs ${b.cpu[1].toFixed(0)}% (Java server noise)`);
  check('V6-02', 'the overlay adds less than 20 MB of container RAM over the run without it', memDiff < 20, `mean RAM with=${mean(a.mem).toFixed(1)}MiB without=${mean(b.mem).toFixed(1)}MiB diff=${memDiff.toFixed(1)}MiB`);
  const pageDiff = (a.pageCpu[0] + a.pageCpu[2]) / 2 - (b.pageCpu[0] + b.pageCpu[2]) / 2;
  check('V6-03', 'quiet page CPU (browser side, where the overlay runs) differs by less than 2 points', Math.abs(pageDiff) < 2, `idle/after with=${a.pageCpu[0].toFixed(1)}/${a.pageCpu[2].toFixed(1)} without=${b.pageCpu[0].toFixed(1)}/${b.pageCpu[2].toFixed(1)} diff=${pageDiff.toFixed(2)} points; during the turn with=${a.pageCpu[1].toFixed(1)} without=${b.pageCpu[1].toFixed(1)} (animations and scans: ${(a.pageCpu[1]-b.pageCpu[1]).toFixed(1)} points of one core)`);
  const idleScans = on.idle.scans.filter((n) => !Number.isNaN(n));
  check('V6-04', 'the overlay does not rescan while the editor is idle (0 scans/s)', idleScans.length > 0 && Math.max(...idleScans) === 0, `idle samples=[${idleScans}]; 10 s after the turn=[${on.after.scans}] (the status bar of the Java server keeps changing)`);
  const turnScans = on.turn.scans.filter((n) => !Number.isNaN(n));
  check('V6-05', 'during the turn the overlay rescans at most 20 times per second', turnScans.length > 0 && Math.max(...turnScans) <= 20, `max=${Math.max(...turnScans)} samples=[${turnScans}]`);
  return { on, off };
}

// ---- Overlay-less IDE -------------------------------------------------------------------------------------
async function scenarioOverlayless(browser, ide) {
  console.log('\n# Scenario E: the same flow with the overlay script removed from workbench.html');
  resetFixture(ide.workspace);
  clearTelemetry(ide);
  const { context, page, chat } = await openIde(browser, ide);
  const shot = shotTaker(page, 'no-overlay');
  const timeline = [];
  await chat.locator('#message').fill('Fix the bugs in StudentService');
  await chat.locator('#send').click();
  const lens = await waitSample(page, (s) => s.lenses.some((t) => t.startsWith('✓')), 90_000, timeline);
  await sleep(1300);
  const host = await page.evaluate(() => Boolean(document.getElementById('tpi-robot-host')));
  const card = await chat.locator('.review').count();
  const inline = await page.locator('.monaco-diff-editor').count();
  check('V4-13a', 'without the overlay there is no robot host, and the diff and CodeLens are there', !host && Boolean(lens) && inline > 0, `host=${host} lenses=[${lens?.lenses.join(' | ')}] diffEditors=${inline}`);
  check('V4-13b', 'without the overlay the review card of the chat is there too', card >= 1, `cards=${card}`);
  await shot.take('review', lens ?? undefined);
  await chat.locator('.review button[data-decision="apply"]').first().click({ timeout: 8000 }).catch(() => {});
  await sleep(4000);
  const finalText = readText(ide, SERVICE);
  check('V4-13c', 'without the overlay the card applies the proposal (all hunks)', finalText === expectedText([true, true, true]), `fileMatches=${finalText === expectedText([true, true, true])}`);
  await context.close();
}

// ---- Main -------------------------------------------------------------------------------------------------
async function main() {
  const { chromium } = loadPlaywright();
  if (docker(['image', 'inspect', IMAGE], { allowFail: true }).status !== 0) {
    console.error(`image ${IMAGE} not found: node agent/build.mjs && docker build --platform=linux/amd64 --tag ${IMAGE} images/ide`);
    process.exit(2);
  }
  console.log(`verify-robot: image ${IMAGE}, screenshots in ${path.relative(repositoryRoot, SHOTS)}`);
  const containers = [];
  const browser = await chromium.launch({ channel: 'msedge' });
  try {
    const withOverlay = await startIde({ name: NAME, overlay: true });
    containers.push(withOverlay);

    // The overlay folder must be traversable by the student, or the served page 404s the script.
    const mode = docker(['exec', NAME, 'stat', '-c', '%a', OVERLAY_DIR]).stdout;
    const served = await fetch(
      `http://127.0.0.1:${withOverlay.port}/${/src="([^"]*tpi-overlay[^"]*)"/.exec(await (await fetch(withOverlay.url)).text())?.[1] ?? 'missing'}`,
    ).then((r) => r.status).catch(() => 0);
    check('V4-image', 'the image serves the overlay script (folder readable by the student)', served === 200, `${OVERLAY_DIR} mode=${mode} -> HTTP ${served}`);

    const want = (id) => !process.env.TPI_ROBOT_SCENARIOS || process.env.TPI_ROBOT_SCENARIOS.split(',').includes(id);
    if (ONLY.has('turn')) {
      if (want('A')) await scenarioTurn(browser, withOverlay);
      if (want('B')) await scenarioDecision(browser, withOverlay, 'B', 'apply all three hunks', ['apply', 'apply', 'apply'], [true, true, true], 'ACCEPTED');
      if (want('C')) await scenarioDecision(browser, withOverlay, 'C', 'skip all three hunks', ['skip', 'skip', 'skip'], [false, false, false], 'REJECTED');
      if (want('D')) await scenarioEdit(browser, withOverlay);
    }
    if (ONLY.has('drag') || ONLY.has('click')) await scenarioDrag(browser, withOverlay);
    if (ONLY.has('motion')) await scenarioMotion(browser, withOverlay);

    let withoutOverlay;
    if (ONLY.has('overlayless')) {
      withoutOverlay = await startIde({ name: `${NAME}-plain`, overlay: false });
      containers.push(withoutOverlay);
    }
    if (ONLY.has('overlayless')) await scenarioOverlayless(browser, withoutOverlay);
    if (ONLY.has('resources')) await scenarioResources(browser, containers);

    // Screenshot sizes
    mkdirSync(SHOTS, { recursive: true });
    const { readdirSync } = await import('node:fs');
    for (const file of readdirSync(SHOTS).filter((f) => f.endsWith('.png'))) {
      const size = shotSize(path.join(SHOTS, file));
      if (size > MAX_SHOT_BYTES) record('V4-shots', `${file} is under 300 KB`, 'FAIL', `${(size / 1024).toFixed(0)} KB`);
    }
  } catch (error) {
    record('V4-run', 'the verification ran without an unexpected error', 'FAIL', String(error?.stack ?? error).split('\n').slice(0, 4).join(' | '));
  } finally {
    await browser.close().catch(() => {});
    if (!KEEP) for (const ide of containers) stopIde(ide);
  }
  const fail = results.filter((r) => r.status === 'FAIL').length;
  const pass = results.filter((r) => r.status === 'PASS').length;
  console.log('-'.repeat(120));
  console.log(`PASS ${pass}   FAIL ${fail}`);
  process.exit(fail === 0 ? 0 : 1);
}

await main();
