import { spawn } from 'node:child_process';
import { mkdir, readFile, rm, writeFile } from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

import { scope } from './optimize-glb-corpus.mjs';
import {
  loadRunReport,
  verifyCorpus,
  appliedHashes,
  verifyServedCorpus,
  hashJson,
  assertRunArtifact,
  readJson,
  requireCorpus,
} from './corpus-contract.mjs';

const scriptDirectory = path.dirname(fileURLToPath(import.meta.url));
const repositoryRoot = path.resolve(scriptDirectory, '..', '..');
const targetUrl =
  process.env.T08_5_FRONTEND_URL ?? 'http://127.0.0.1:4200/assets/roadmap/world-3d/index.html';
const chromePath =
  process.env.CHROME_PATH ?? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe';
const outputPath = path.join(scope.runRoot, 'measurement', 'browser-remeasurement.json');
const baselinePath = path.join(
  repositoryRoot,
  'docs',
  'performance',
  'evidence',
  'browser-baseline.json',
);
// Read-only: the T-08.3 analysis is the path/hash record of the corpus the historical
// baseline was measured on (T-08.1 reports no additions or removals before it).
const historicalCorpusSource = 'docs/performance/evidence/t-08-3/corpus-analysis.json';
const viewport = { width: 1440, height: 900, deviceScaleFactor: 1, mobile: false };
const biomes = ['Desert', 'Forest', 'Sandstone', 'Snow', 'Nether', 'Space'];
const sampleCount = 5;

function wait(milliseconds) {
  return new Promise(resolve => setTimeout(resolve, milliseconds));
}

async function waitForJsonEndpoint(port) {
  for (let attempt = 0; attempt < 160; attempt += 1) {
    try {
      const response = await fetch(`http://127.0.0.1:${port}/json/list`);
      if (response.ok) return response.json();
    } catch {
      // Chrome has not exposed its debugging endpoint yet.
    }
    await wait(250);
  }
  throw new Error(`Chrome DevTools endpoint did not open on port ${port}`);
}

function connectCdp(webSocketDebuggerUrl) {
  const socket = new WebSocket(webSocketDebuggerUrl);
  const pending = new Map();
  const listeners = new Set();
  let nextId = 1;
  const opened = new Promise((resolve, reject) => {
    socket.addEventListener('open', resolve, { once: true });
    socket.addEventListener('error', reject, { once: true });
  });
  socket.addEventListener('message', event => {
    const message = JSON.parse(event.data);
    if (message.id && pending.has(message.id)) {
      const handler = pending.get(message.id);
      pending.delete(message.id);
      if (message.error) handler.reject(new Error(message.error.message));
      else handler.resolve(message.result);
      return;
    }
    if (message.method) listeners.forEach(listener => listener(message.method, message.params));
  });
  return {
    opened,
    close: () => socket.close(),
    onEvent(listener) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    send(method, params = {}) {
      const id = nextId;
      nextId += 1;
      return new Promise((resolve, reject) => {
        pending.set(id, { resolve, reject });
        socket.send(JSON.stringify({ id, method, params }));
      });
    },
  };
}

async function evaluate(cdp, expression, awaitPromise = false) {
  const response = await cdp.send('Runtime.evaluate', {
    expression,
    returnByValue: true,
    awaitPromise,
  });
  if (response.exceptionDetails) {
    throw new Error(
      response.exceptionDetails.exception?.description ?? response.exceptionDetails.text,
    );
  }
  return response.result.value;
}

async function waitFor(cdp, expression, description, attempts = 720) {
  for (let attempt = 0; attempt < attempts; attempt += 1) {
    const value = await evaluate(cdp, expression);
    if (value) return value;
    await wait(250);
  }
  throw new Error(`Timed out waiting for ${description}`);
}

function remoteArgumentText(argument) {
  if ('value' in argument) {
    return typeof argument.value === 'string' ? argument.value : JSON.stringify(argument.value);
  }
  return argument.description ?? argument.type ?? '';
}

function createNetworkObservation(label, cacheDisabled) {
  return {
    label,
    cacheDisabled,
    requests: new Map(),
    requestCount: 0,
    modelRequestCount: 0,
    cdpTransferredBytes: 0,
    cacheRequestCount: 0,
    httpErrors: [],
    networkFailures: [],
    consoleWarningsAndErrors: [],
    exceptions: [],
  };
}

function recordEvent(observation, method, params) {
  if (!observation) return;
  if (method === 'Network.requestWillBeSent') {
    observation.requestCount += 1;
    observation.requests.set(params.requestId, params.request.url);
    if (/\.(?:glb|gltf|fbx|obj)(?:[?#]|$)/iu.test(params.request.url)) {
      observation.modelRequestCount += 1;
    }
  }
  if (method === 'Network.requestServedFromCache') observation.cacheRequestCount += 1;
  if (method === 'Network.responseReceived') {
    if (params.response.fromDiskCache || params.response.fromPrefetchCache) {
      observation.cacheRequestCount += 1;
    }
    if (params.response.status >= 400) {
      observation.httpErrors.push({ url: params.response.url, status: params.response.status });
    }
  }
  if (method === 'Network.loadingFinished') {
    observation.cdpTransferredBytes += params.encodedDataLength ?? 0;
  }
  if (method === 'Network.loadingFailed' && !params.canceled) {
    observation.networkFailures.push({
      url: observation.requests.get(params.requestId) ?? '',
      errorText: params.errorText,
    });
  }
  if (method === 'Runtime.consoleAPICalled' && ['warning', 'error'].includes(params.type)) {
    observation.consoleWarningsAndErrors.push({
      type: params.type,
      text: params.args.map(remoteArgumentText).join(' '),
    });
  }
  if (method === 'Runtime.exceptionThrown') {
    observation.exceptions.push(
      params.exceptionDetails.exception?.description ?? params.exceptionDetails.text,
    );
  }
}

async function launchBrowser(port, profile) {
  const browser = spawn(
    chromePath,
    [
      '--headless=new',
      '--no-first-run',
      '--no-default-browser-check',
      '--enable-webgl',
      '--ignore-gpu-blocklist',
      '--hide-scrollbars',
      '--window-size=1440,900',
      `--user-data-dir=${profile}`,
      `--remote-debugging-port=${port}`,
      'about:blank',
    ],
    { stdio: 'ignore', windowsHide: true },
  );
  const targets = await waitForJsonEndpoint(port);
  const target = targets.find(candidate => candidate.type === 'page');
  if (!target) throw new Error('Chrome did not expose a page target.');
  const cdp = connectCdp(target.webSocketDebuggerUrl);
  await cdp.opened;
  await cdp.send('Page.enable');
  await cdp.send('Runtime.enable');
  await cdp.send('Network.enable');
  await cdp.send('Log.enable');
  await cdp.send('Emulation.setDeviceMetricsOverride', viewport);
  await cdp.send('Page.addScriptToEvaluateOnNewDocument', {
    source: `
      window.__T085_TUTORIAL__ = [];
      window.__T085_VISIBLE_AT__ = null;
      window.addEventListener('message', event => {
        if (event.data?.type === 'tutorialScene') {
          window.__T085_TUTORIAL__.push({
            at: performance.now(),
            ready: event.data.ready === true,
            busy: event.data.busy === true,
            zone: event.data.zone ?? null
          });
        }
      });
      const visibilityTimer = setInterval(() => {
        const canvas = document.querySelector('#canvas-container canvas');
        if (canvas && canvas.clientWidth > 0 && canvas.clientHeight > 0) {
          window.__T085_VISIBLE_AT__ ??= performance.now();
          clearInterval(visibilityTimer);
        }
      }, 10);
    `,
  });
  return { browser, cdp };
}

async function stopBrowser(browser, cdp, profile) {
  cdp?.close();
  if (browser && !browser.killed) browser.kill();
  await wait(500);
  await rm(profile, { recursive: true, force: true, maxRetries: 5, retryDelay: 250 });
}

function workloadPayload() {
  return {
    type: 'setSections',
    sections: biomes.map((biome, index) => ({
      id: `t08-5-${biome.toLowerCase()}`,
      name: `T-08.5 ${biome}`,
      order: index + 1,
      biome,
      solved: false,
      activities: [],
    })),
    xpTotal: 0,
    currentLives: 5,
    streakDays: 0,
  };
}

async function measureNavigation(cdp, label, cacheDisabled, setObservation) {
  await cdp.send('Network.setCacheDisabled', { cacheDisabled });
  await cdp.send('Storage.clearDataForOrigin', {
    origin: new URL(targetUrl).origin,
    storageTypes: 'local_storage,session_storage',
  });
  const observation = createNetworkObservation(label, cacheDisabled);
  setObservation(observation);
  const wallStarted = performance.now();
  await cdp.send('Page.navigate', { url: `${targetUrl}?t085=${label}` });
  await waitFor(cdp, 'document.readyState === "complete"', `${label} document load`);
  await evaluate(
    cdp,
    `window.postMessage(${JSON.stringify(workloadPayload())}, window.location.origin); true`,
  );
  await waitFor(
    cdp,
    `window.__T085_TUTORIAL__.some(message => message.ready === true && message.busy === false)`,
    `${label} ready and usable`,
  );
  await wait(500);
  setObservation(null);
  const browserResult = await evaluate(
    cdp,
    `(() => {
      const navigation = performance.getEntriesByType('navigation')[0];
      const resources = performance.getEntriesByType('resource');
      const tutorialMessages = window.__T085_TUTORIAL__;
      const canvas = document.querySelector('#canvas-container canvas');
      const gl = canvas?.getContext('webgl2') ?? canvas?.getContext('webgl');
      const debug = gl?.getExtension('WEBGL_debug_renderer_info');
      return {
        domContentLoadedMs: navigation.domContentLoadedEventEnd,
        loadMs: navigation.loadEventEnd,
        responseEndMs: navigation.responseEnd,
        navigationTransferSize: navigation.transferSize,
        navigationDecodedBodySize: navigation.decodedBodySize,
        resourceCount: resources.length,
        resourceTransferSize: resources.reduce((sum, entry) => sum + entry.transferSize, 0),
        resourceEncodedBodySize: resources.reduce((sum, entry) => sum + entry.encodedBodySize, 0),
        resourceDecodedBodySize: resources.reduce((sum, entry) => sum + entry.decodedBodySize, 0),
        canvasVisibleMs: window.__T085_VISIBLE_AT__,
        tutorialMessages,
        firstReadyMs: tutorialMessages.find(message => message.ready)?.at ?? null,
        firstUsableMs: tutorialMessages.find(message => message.ready && !message.busy)?.at ?? null,
        canvas: canvas ? {
          width: canvas.width,
          height: canvas.height,
          clientWidth: canvas.clientWidth,
          clientHeight: canvas.clientHeight
        } : null,
        webgl: gl ? {
          version: gl.getParameter(gl.VERSION),
          vendor: gl.getParameter(gl.VENDOR),
          renderer: gl.getParameter(gl.RENDERER),
          unmaskedVendor: debug ? gl.getParameter(debug.UNMASKED_VENDOR_WEBGL) : null,
          unmaskedRenderer: debug ? gl.getParameter(debug.UNMASKED_RENDERER_WEBGL) : null
        } : null
      };
    })()`,
  );
  return {
    label,
    cacheDisabled,
    biomes,
    wallDurationMs: performance.now() - wallStarted,
    ...browserResult,
    tutorial: {
      tutorialMessages: browserResult.tutorialMessages,
      firstReadyMs: browserResult.firstReadyMs,
      firstUsableMs: browserResult.firstUsableMs,
    },
    requestCount: observation.requestCount,
    modelRequestCount: observation.modelRequestCount,
    cdpTransferredBytes: observation.cdpTransferredBytes,
    cacheRequestCount: observation.cacheRequestCount,
    httpErrors: observation.httpErrors,
    networkFailures: observation.networkFailures,
    consoleWarningsAndErrors: observation.consoleWarningsAndErrors,
    exceptions: observation.exceptions,
  };
}

async function measureCold() {
  const results = [];
  for (let index = 1; index <= sampleCount; index += 1) {
    const profile = path.join(os.tmpdir(), `t08-5-cold-${process.pid}-${index}-${Date.now()}`);
    let browser;
    let cdp;
    try {
      ({ browser, cdp } = await launchBrowser(9350 + index, profile));
      let observation = null;
      cdp.onEvent((method, params) => recordEvent(observation, method, params));
      results.push(
        await measureNavigation(cdp, `cold-${index}`, true, value => {
          observation = value;
        }),
      );
      console.log(`Cold ${index}/${sampleCount}: ${results.at(-1).tutorial.firstUsableMs} ms`);
    } finally {
      await stopBrowser(browser, cdp, profile);
    }
  }
  return results;
}

async function measureWarm() {
  const profile = path.join(os.tmpdir(), `t08-5-warm-${process.pid}-${Date.now()}`);
  let browser;
  let cdp;
  try {
    ({ browser, cdp } = await launchBrowser(9360, profile));
    let observation = null;
    cdp.onEvent((method, params) => recordEvent(observation, method, params));
    const setObservation = value => {
      observation = value;
    };
    const prime = await measureNavigation(cdp, 'warm-prime', false, setObservation);
    console.log(`Warm prime: ${prime.tutorial.firstUsableMs} ms (excluded)`);
    const results = [];
    for (let index = 1; index <= sampleCount; index += 1) {
      results.push(await measureNavigation(cdp, `warm-${index}`, false, setObservation));
      console.log(`Warm ${index}/${sampleCount}: ${results.at(-1).tutorial.firstUsableMs} ms`);
    }
    return { prime, results };
  } finally {
    await stopBrowser(browser, cdp, profile);
  }
}

function distribution(values) {
  const sorted = [...values].sort((left, right) => left - right);
  return {
    count: sorted.length,
    min: sorted[0],
    max: sorted.at(-1),
    average: sorted.reduce((sum, value) => sum + value, 0) / sorted.length,
    median:
      sorted.length % 2 === 1
        ? sorted[Math.floor(sorted.length / 2)]
        : (sorted[sorted.length / 2 - 1] + sorted[sorted.length / 2]) / 2,
  };
}

function summarize(runs) {
  const fields = [
    'domContentLoadedMs',
    'loadMs',
    'canvasVisibleMs',
    'requestCount',
    'modelRequestCount',
    'cdpTransferredBytes',
    'resourceTransferSize',
    'resourceEncodedBodySize',
    'resourceDecodedBodySize',
  ];
  const summary = Object.fromEntries(
    fields.map(field => [field, distribution(runs.map(run => run[field]))]),
  );
  summary.worldReadyMs = distribution(runs.map(run => run.tutorial.firstReadyMs));
  summary.worldUsableMs = distribution(runs.map(run => run.tutorial.firstUsableMs));
  return summary;
}

// Timings are only attributable to the optimization when both measurements used the
// same models. The corpus changes with the frontend, so this is reported, never assumed.
export async function compareWithHistoricalCorpus(currentScope = scope) {
  requireCorpus(currentScope);
  const historical = await readJson(path.join(currentScope.root, historicalCorpusSource));
  const before = new Map(historical.models.map(model => [model.model, model.sha256]));
  const current = new Map(currentScope.snapshot.models);
  const added = [...current.keys()].filter(model => !before.has(model));
  const removed = [...before.keys()].filter(model => !current.has(model));
  const modified = [...current.keys()].filter(
    model => before.has(model) && before.get(model) !== current.get(model),
  );
  const sameCorpus = !added.length && !removed.length && !modified.length;
  return {
    source: historicalCorpusSource,
    historicalModels: before.size,
    currentModels: current.size,
    added,
    removed,
    modified,
    sameCorpus,
    caveat: sameCorpus
      ? null
      : `The measured corpus differs from the historical baseline corpus (${added.length} added, ${removed.length} removed, ${modified.length} modified models); timing differences are not attributable solely to the optimization.`,
  };
}

export async function measurementPreflight(currentScope = scope) {
  const report = await loadRunReport(currentScope);
  const originalGlbs = await verifyCorpus(currentScope);
  const optimizedGlbs = await verifyCorpus(currentScope, {
    assetRoot: path.join(currentScope.root, 'dist/app/browser/assets'),
    hashes: appliedHashes(report),
  });
  return { report, originalGlbs, optimizedGlbs };
}

async function main() {
  if (process.argv[2] !== '--confirm-run') {
    throw new Error('Usage: node scripts/3d/measure-world-performance.mjs --confirm-run');
  }
  const { report: optimizationReport, originalGlbs, optimizedGlbs } = await measurementPreflight();
  const baseline = JSON.parse(await readFile(baselinePath, 'utf8'));
  const baselineCorpus = await compareWithHistoricalCorpus();
  await verifyServedCorpus(scope, appliedHashes(optimizationReport), targetUrl);
  const health = await fetch(new URL('/healthz', targetUrl));
  if (!health.ok) throw new Error(`Nginx health check failed with HTTP ${health.status}`);
  const cold = await measureCold();
  const warmMeasurement = await measureWarm();
  const coldSummary = summarize(cold);
  const warmSummary = summarize(warmMeasurement.results);
  const report = {
    context: scope.context,
    optimizationReportSha256: hashJson(optimizationReport),
    corpus: {
      commit: scope.snapshot.commit,
      sha256: scope.context.corpusSha256,
      models: scope.snapshot.count,
      bytes: scope.snapshot.bytes,
    },
    baselineCorpus,
    baselineCaveat: baselineCorpus.caveat,
    measuredAt: new Date().toISOString(),
    target: targetUrl,
    methodology: {
      cold: 'Five independent Chrome profiles/processes with Network.setCacheDisabled=true.',
      warm: 'One persistent Chrome profile, one unmeasured priming navigation, then five navigations with cache enabled. Local/session storage cleared before each navigation.',
      workload:
        'Existing setSections postMessage contract with six empty sections: Desert, Forest, Sandstone, Snow, Nether, Space.',
      primaryMetric: 'Median first tutorialScene message with ready=true and busy=false.',
      viewport,
      throttling: 'No network or CPU throttling.',
    },
    glbInventory: {
      baseline: originalGlbs,
      optimizedMix: optimizedGlbs,
      reductionBytes: originalGlbs.bytes - optimizedGlbs.bytes,
      reductionPercent: ((originalGlbs.bytes - optimizedGlbs.bytes) / originalGlbs.bytes) * 100,
    },
    baseline: {
      source: 'docs/performance/evidence/browser-baseline.json',
      coldWorldUsableMedianMs: baseline.coldSummary.worldUsableMs.median,
      warmWorldUsableMedianMs: baseline.warmSummary.worldUsableMs.median,
    },
    cold,
    warmPrime: warmMeasurement.prime,
    warm: warmMeasurement.results,
    coldSummary,
    warmSummary,
    comparison: {
      sameCorpusAsBaseline: baselineCorpus.sameCorpus,
      caveat: baselineCorpus.caveat,
      cold: {
        beforeMs: baseline.coldSummary.worldUsableMs.median,
        afterMs: coldSummary.worldUsableMs.median,
        improvementMs: baseline.coldSummary.worldUsableMs.median - coldSummary.worldUsableMs.median,
        improvementPercent:
          ((baseline.coldSummary.worldUsableMs.median - coldSummary.worldUsableMs.median) /
            baseline.coldSummary.worldUsableMs.median) *
          100,
      },
      warm: {
        beforeMs: baseline.warmSummary.worldUsableMs.median,
        afterMs: warmSummary.worldUsableMs.median,
        improvementMs: baseline.warmSummary.worldUsableMs.median - warmSummary.worldUsableMs.median,
        improvementPercent:
          ((baseline.warmSummary.worldUsableMs.median - warmSummary.worldUsableMs.median) /
            baseline.warmSummary.worldUsableMs.median) *
          100,
      },
    },
  };
  const contents = `${JSON.stringify(report, null, 2)}\n`;
  await assertRunArtifact(scope, outputPath, contents);
  await mkdir(path.dirname(outputPath), { recursive: true });
  await writeFile(outputPath, contents, 'utf8');
  console.log(
    JSON.stringify(
      {
        glbInventory: report.glbInventory,
        coldWorldUsableMs: coldSummary.worldUsableMs,
        warmWorldUsableMs: warmSummary.worldUsableMs,
        comparison: report.comparison,
      },
      null,
      2,
    ),
  );
  if (baselineCorpus.caveat) console.warn(`WARNING: ${baselineCorpus.caveat}`);
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url))
  await main();
