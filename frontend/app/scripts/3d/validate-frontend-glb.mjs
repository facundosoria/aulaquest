import { createHash } from 'node:crypto';
import { spawn } from 'node:child_process';
import { mkdir, readFile, rm, writeFile as writeArtifactFile } from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { deflateSync, inflateSync } from 'node:zlib';

import { scope } from './optimize-glb-corpus.mjs';
import {
  loadRunReport,
  verifyCorpus,
  appliedHashes,
  verifyServedCorpus,
  verifyServedFiles,
  assertContext,
  readJson,
  hashJson,
  assertRunArtifact,
} from './corpus-contract.mjs';

const scriptDirectory = path.dirname(fileURLToPath(import.meta.url));
const repositoryRoot = path.resolve(scriptDirectory, '..', '..');
const evidenceDirectory = path.join(scope.runRoot, 'frontend');
const capturesDirectory = path.join(evidenceDirectory, 'captures');
const frontendUrl =
  process.env.T08_4_FRONTEND_URL ?? 'http://127.0.0.1:4200/assets/roadmap/world-3d/index.html';
const chromePath =
  process.env.CHROME_PATH ?? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe';
const biomes = ['Desert', 'Forest', 'Sandstone', 'Snow', 'Nether', 'Space'];
const viewport = { width: 1440, height: 900, deviceScaleFactor: 1, mobile: false };

async function writeFile(file, contents, options) {
  await assertRunArtifact(scope, file, contents);
  await writeArtifactFile(file, contents, options);
}

function wait(milliseconds) {
  return new Promise(resolve => setTimeout(resolve, milliseconds));
}

function sha256(buffer) {
  return createHash('sha256').update(buffer).digest('hex');
}

async function waitForJsonEndpoint(port) {
  for (let attempt = 0; attempt < 160; attempt += 1) {
    try {
      const response = await fetch(`http://127.0.0.1:${port}/json/list`);
      if (response.ok) return response.json();
    } catch {
      // Chrome has not exposed the debugging endpoint yet.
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
      const { resolve, reject } = pending.get(message.id);
      pending.delete(message.id);
      if (message.error) reject(new Error(message.error.message));
      else resolve(message.result);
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

function remoteArgumentText(argument) {
  if ('value' in argument) {
    return typeof argument.value === 'string' ? argument.value : JSON.stringify(argument.value);
  }
  return argument.description ?? argument.type ?? '';
}

async function evaluate(cdp, expression, options = {}) {
  const result = await cdp.send('Runtime.evaluate', {
    expression,
    returnByValue: true,
    awaitPromise: options.awaitPromise ?? false,
  });
  if (result.exceptionDetails) {
    throw new Error(result.exceptionDetails.exception?.description ?? result.exceptionDetails.text);
  }
  return result.result.value;
}

async function waitFor(cdp, expression, description, attempts = 480) {
  for (let attempt = 0; attempt < attempts; attempt += 1) {
    const value = await evaluate(cdp, expression);
    if (value) return value;
    await wait(250);
  }
  throw new Error(`Timed out waiting for ${description}`);
}

function newObservation(name) {
  return {
    name,
    requestedGlbs: new Set(),
    loadedGlbs: new Set(),
    failedGlbs: new Set(),
    httpErrors: [],
    networkFailures: [],
    consoleErrors: [],
    consoleWarnings: [],
    javascriptExceptions: [],
  };
}

function serializeObservation(observation) {
  return {
    name: observation.name,
    requestedGlbs: [...observation.requestedGlbs].sort(),
    requestedGlbCount: observation.requestedGlbs.size,
    loadedGlbs: [...observation.loadedGlbs].sort(),
    loadedGlbCount: observation.loadedGlbs.size,
    failedGlbs: [...observation.failedGlbs].sort(),
    failedGlbCount: observation.failedGlbs.size,
    httpErrors: [...observation.httpErrors],
    networkFailures: [...observation.networkFailures],
    consoleErrors: [...observation.consoleErrors],
    consoleWarnings: [...observation.consoleWarnings],
    javascriptExceptions: [...observation.javascriptExceptions],
  };
}

function recordObservationEvent(observation, requests, method, params) {
  if (!observation) return;
  if (method === 'Network.requestWillBeSent') {
    requests.set(params.requestId, params.request.url);
    if (/\.glb(?:[?#]|$)/iu.test(params.request.url)) {
      observation.requestedGlbs.add(new URL(params.request.url).pathname);
    }
  }
  if (method === 'Network.responseReceived') {
    const url = params.response.url;
    if (/\.glb(?:[?#]|$)/iu.test(url) && params.response.status < 400) {
      observation.loadedGlbs.add(new URL(url).pathname);
    }
    if (params.response.status >= 400) {
      const entry = { url, status: params.response.status };
      observation.httpErrors.push(entry);
      if (/\.glb(?:[?#]|$)/iu.test(url)) {
        observation.failedGlbs.add(new URL(url).pathname);
      }
    }
  }
  if (method === 'Network.loadingFailed') {
    const url = requests.get(params.requestId) ?? '';
    if (!params.canceled) {
      observation.networkFailures.push({ url, errorText: params.errorText });
      if (/\.glb(?:[?#]|$)/iu.test(url)) {
        observation.failedGlbs.add(new URL(url).pathname);
      }
    }
  }
  if (method === 'Runtime.consoleAPICalled') {
    const text = params.args.map(remoteArgumentText).join(' ');
    if (params.type === 'error') observation.consoleErrors.push(text);
    if (params.type === 'warning') observation.consoleWarnings.push(text);
  }
  if (method === 'Runtime.exceptionThrown') {
    observation.javascriptExceptions.push(
      params.exceptionDetails.exception?.description ?? params.exceptionDetails.text,
    );
  }
}

async function captureVariant(variant) {
  if (!['original', 'optimized'].includes(variant)) {
    throw new Error('Variant must be original or optimized.');
  }
  const analysis = await loadRunReport(scope);
  const hashes = variant === 'optimized' ? appliedHashes(analysis) : undefined;
  await verifyCorpus(scope, { hashes });
  await verifyServedCorpus(scope, hashes, frontendUrl);
  const modelUrls = analysis.models.map(model => `/${model.model.replace(/^src\//u, '')}`);
  const candidateUrls = analysis.models
    .filter(model => model.action === 'quantize')
    .map(model => `/${model.model.replace(/^src\//u, '')}`);

  const profile = path.join(os.tmpdir(), `t08-4-${variant}-${process.pid}-${Date.now()}`);
  const debugPort = variant === 'original' ? 9340 : 9341;
  const browser = spawn(
    chromePath,
    [
      '--headless=new',
      '--no-first-run',
      '--no-default-browser-check',
      '--enable-unsafe-swiftshader',
      '--hide-scrollbars',
      `--user-data-dir=${profile}`,
      `--remote-debugging-port=${debugPort}`,
      'about:blank',
    ],
    { stdio: 'ignore', windowsHide: true },
  );
  let cdp;
  try {
    const targets = await waitForJsonEndpoint(debugPort);
    const target = targets.find(candidate => candidate.type === 'page');
    if (!target) throw new Error('Chrome did not expose a page target.');
    cdp = connectCdp(target.webSocketDebuggerUrl);
    await cdp.opened;
    await cdp.send('Page.enable');
    await cdp.send('Runtime.enable');
    await cdp.send('Network.enable');
    await cdp.send('Log.enable');
    await cdp.send('Network.setCacheDisabled', { cacheDisabled: true });
    await cdp.send('Emulation.setDeviceMetricsOverride', viewport);
    await cdp.send('Page.addScriptToEvaluateOnNewDocument', {
      source: `
        Math.random = () => 0.3141592653589793;
        window.__T084_MESSAGES__ = [];
        window.addEventListener('message', event => {
          if (event.data?.type === 'tutorialScene') {
            window.__T084_MESSAGES__.push({ ...event.data, observedAt: performance.now() });
          }
        });
      `,
    });

    await cdp.send('Page.navigate', { url: `${frontendUrl}?t084=prepare-${variant}` });
    await waitFor(cdp, 'document.readyState === "complete"', 'preparation document load');
    await evaluate(cdp, 'localStorage.clear(); sessionStorage.clear(); true');

    const requests = new Map();
    let currentObservation = null;
    cdp.onEvent((method, params) => {
      recordObservationEvent(currentObservation, requests, method, params);
    });

    await mkdir(path.join(capturesDirectory, variant), { recursive: true });
    const biomeResults = [];
    for (const biome of biomes) {
      currentObservation = newObservation(biome);
      requests.clear();
      await evaluate(cdp, 'localStorage.clear(); sessionStorage.clear(); true');
      await cdp.send('Page.navigate', { url: `${frontendUrl}?t084=${variant}-${biome}` });
      await waitFor(cdp, 'document.readyState === "complete"', `${biome} document load`);
      await wait(4000);
      const payload = {
        type: 'setSections',
        sections: [
          {
            id: `t08-4-${biome.toLowerCase()}`,
            name: `T-08.4 ${biome}`,
            order: 1,
            biome,
            solved: false,
            activities: [],
          },
        ],
        xpTotal: 0,
        currentLives: 5,
        streakDays: 0,
      };
      await evaluate(
        cdp,
        `window.__T084_SENT_AT__ = performance.now(); window.postMessage(${JSON.stringify(payload)}, window.location.origin); true`,
      );
      const readyMessage = await waitFor(
        cdp,
        `window.__T084_MESSAGES__.find(message => message.observedAt >= window.__T084_SENT_AT__ && message.ready === true && message.busy === false) ?? null`,
        `${biome} ready and usable`,
      );
      await wait(3000);
      await evaluate(
        cdp,
        `document.getElementById('check-follow-player').checked = false;
         document.getElementById('btn-enter-city').click();
         true`,
      );
      const viewport = await evaluate(
        cdp,
        `({ x: Math.floor(innerWidth / 2), y: Math.floor(innerHeight / 2) })`,
      );
      for (let index = 0; index < 70; index += 1) {
        await cdp.send('Input.dispatchMouseEvent', {
          type: 'mouseWheel',
          x: viewport.x,
          y: viewport.y,
          deltaX: 0,
          deltaY: 100,
        });
        await wait(20);
      }
      for (let index = 0; index < 40; index += 1) {
        await cdp.send('Input.dispatchMouseEvent', {
          type: 'mouseWheel',
          x: viewport.x,
          y: viewport.y,
          deltaX: 0,
          deltaY: -100,
        });
        await wait(20);
      }
      await wait(1000);
      const canvas = await evaluate(
        cdp,
        `(() => {
        const element = document.querySelector('#canvas-container canvas');
        if (!element) return null;
        const rect = element.getBoundingClientRect();
        return { width: rect.width, height: rect.height, visible: rect.width > 0 && rect.height > 0 };
      })()`,
      );
      if (!canvas?.visible) throw new Error(`${biome} canvas is not visible.`);
      const screenshot = await cdp.send('Page.captureScreenshot', {
        format: 'png',
        fromSurface: true,
        captureBeyondViewport: false,
      });
      const screenshotBuffer = Buffer.from(screenshot.data, 'base64');
      const screenshotPath = path.join(capturesDirectory, variant, `${biome.toLowerCase()}.png`);
      await writeFile(screenshotPath, screenshotBuffer);
      biomeResults.push({
        biome,
        readyMessage,
        canvas,
        screenshot: path.relative(repositoryRoot, screenshotPath).replaceAll('\\', '/'),
        screenshotSha256: sha256(screenshotBuffer),
        observation: serializeObservation(currentObservation),
      });
      console.log(
        `${variant}/${biome}: ready, ${currentObservation.requestedGlbs.size} GLB requests, ${currentObservation.failedGlbs.size} failed.`,
      );
    }

    const galleryPages = [];
    const galleryObservation = newObservation('galleries');
    currentObservation = galleryObservation;
    requests.clear();
    const galleryPageSize = 10;
    for (let offset = 0; offset < candidateUrls.length; offset += galleryPageSize) {
      const pageNumber = offset / galleryPageSize + 1;
      const urls = candidateUrls.slice(offset, offset + galleryPageSize);
      const gallery = await evaluate(
        cdp,
        `(async () => {
          const THREE = await import('three');
          const { GLTFLoader } = await import('three/addons/loaders/GLTFLoader.js');
          const urls = ${JSON.stringify(urls)};
          document.body.innerHTML = '';
          Object.assign(document.body.style, { margin: '0', overflow: 'hidden', background: '#020617' });
          const renderer = new THREE.WebGLRenderer({ antialias: true, preserveDrawingBuffer: true });
          renderer.setPixelRatio(1);
          renderer.setSize(innerWidth, innerHeight);
          renderer.setScissorTest(true);
          renderer.outputColorSpace = THREE.SRGBColorSpace;
          document.body.appendChild(renderer.domElement);
          const columns = 5;
          const rows = 2;
          const cellWidth = Math.floor(innerWidth / columns);
          const cellHeight = Math.floor(innerHeight / rows);
          const entries = await Promise.all(urls.map(async (url, index) => {
            const scene = new THREE.Scene();
            scene.background = new THREE.Color(0x172033);
            scene.add(new THREE.HemisphereLight(0xffffff, 0x334155, 2.2));
            const key = new THREE.DirectionalLight(0xffffff, 3.0);
            key.position.set(3, 5, 4);
            scene.add(key);
            const camera = new THREE.PerspectiveCamera(34, cellWidth / cellHeight, 0.01, 100);
            camera.position.set(2.4, 1.8, 3.4);
            camera.lookAt(0, 0, 0);
            const gltf = await new GLTFLoader().loadAsync(url + '?t084-gallery=${variant}');
            const root = gltf.scene;
            const container = new THREE.Group();
            container.add(root);
            container.updateMatrixWorld(true);
            const box = new THREE.Box3().setFromObject(container);
            const center = box.getCenter(new THREE.Vector3());
            const size = box.getSize(new THREE.Vector3());
            const scale = 1.8 / Math.max(size.x, size.y, size.z, 0.0001);
            container.scale.setScalar(scale);
            container.position.copy(center).multiplyScalar(-scale);
            container.updateMatrixWorld(true);
            scene.add(container);
            const label = document.createElement('div');
            label.textContent = url.split('/').pop();
            Object.assign(label.style, {
              position: 'fixed',
              left: (index % columns) * cellWidth + 'px',
              top: Math.floor(index / columns) * cellHeight + 'px',
              width: cellWidth + 'px',
              color: '#e2e8f0',
              background: 'rgba(2, 6, 23, 0.78)',
              font: '12px monospace',
              padding: '7px',
              boxSizing: 'border-box',
              zIndex: '2',
              overflow: 'hidden',
              textOverflow: 'ellipsis',
              whiteSpace: 'nowrap',
            });
            document.body.appendChild(label);
            return { scene, camera, index, url };
          }));
          renderer.setAnimationLoop(() => {
            renderer.setScissorTest(false);
            renderer.setClearColor(0x020617, 1);
            renderer.clear();
            renderer.setScissorTest(true);
            for (const entry of entries) {
              const column = entry.index % columns;
              const row = Math.floor(entry.index / columns);
              const x = column * cellWidth;
              const y = innerHeight - (row + 1) * cellHeight;
              renderer.setViewport(x, y, cellWidth, cellHeight);
              renderer.setScissor(x, y, cellWidth, cellHeight);
              renderer.render(entry.scene, entry.camera);
            }
          });
          await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)));
          return { pageNumber: ${pageNumber}, models: urls };
        })()`,
        { awaitPromise: true },
      );
      await wait(500);
      const screenshot = await cdp.send('Page.captureScreenshot', {
        format: 'png',
        fromSurface: true,
        captureBeyondViewport: false,
      });
      const screenshotBuffer = Buffer.from(screenshot.data, 'base64');
      const screenshotPath = path.join(capturesDirectory, variant, `gallery-${pageNumber}.png`);
      await writeFile(screenshotPath, screenshotBuffer);
      galleryPages.push({
        ...gallery,
        screenshot: path.relative(repositoryRoot, screenshotPath).replaceAll('\\', '/'),
        screenshotSha256: sha256(screenshotBuffer),
      });
      console.log(`${variant}/gallery-${pageNumber}: ${urls.length} candidates rendered.`);
    }

    currentObservation = newObservation('corpus');
    requests.clear();
    const corpusResults = await evaluate(
      cdp,
      `(async () => {
        const { GLTFLoader } = await import('three/addons/loaders/GLTFLoader.js');
        const urls = ${JSON.stringify(modelUrls)};
        const queue = [...urls];
        const results = [];
        async function loadOne(url) {
          const loader = new GLTFLoader();
          const startedAt = performance.now();
          try {
            const gltf = await Promise.race([
              loader.loadAsync(url + '?t084-corpus=${variant}'),
              new Promise((_, reject) => setTimeout(() => reject(new Error('timeout')), 60000)),
            ]);
            let meshes = 0;
            gltf.scene.traverse(object => { if (object.isMesh || object.isSkinnedMesh) meshes += 1; });
            return { url, loaded: true, meshes, animations: gltf.animations.length, durationMs: performance.now() - startedAt };
          } catch (error) {
            return { url, loaded: false, error: error?.message ?? String(error), durationMs: performance.now() - startedAt };
          }
        }
        async function worker() {
          while (queue.length > 0) results.push(await loadOne(queue.shift()));
        }
        await Promise.all([worker(), worker(), worker(), worker()]);
        return results.sort((a, b) => a.url.localeCompare(b.url));
      })()`,
      { awaitPromise: true },
    );
    const corpusLoaded = corpusResults.filter(result => result.loaded);
    const corpusFailed = corpusResults.filter(result => !result.loaded);
    const result = {
      context: scope.context,
      reportSha256: hashJson(analysis),
      variant,
      capturedAt: new Date().toISOString(),
      frontendUrl,
      browser: 'Google Chrome headless',
      viewport,
      loader: 'GLTFLoader imported by the production world (Three.js r160 import map)',
      summary: {
        totalModels: corpusResults.length,
        loadedModels: corpusLoaded.length,
        failedModels: corpusFailed.length,
        biomeCount: biomeResults.length,
        usableBiomes: biomeResults.filter(
          result => result.readyMessage.ready && !result.readyMessage.busy,
        ).length,
        httpErrors: biomeResults.reduce(
          (total, result) => total + result.observation.httpErrors.length,
          0,
        ),
        javascriptExceptions: biomeResults.reduce(
          (total, result) => total + result.observation.javascriptExceptions.length,
          0,
        ),
      },
      biomes: biomeResults,
      galleryPages,
      galleryObservation: serializeObservation(galleryObservation),
      corpus: {
        models: corpusResults,
        failed: corpusFailed,
        observation: serializeObservation(currentObservation),
      },
    };
    const resultPath = path.join(evidenceDirectory, `${variant}-results.json`);
    await writeFile(resultPath, `${JSON.stringify(result, null, 2)}\n`, 'utf8');
    console.log(
      `${variant}: ${corpusLoaded.length}/${corpusResults.length} corpus models loaded; ${corpusFailed.length} failed.`,
    );
  } finally {
    cdp?.close();
    if (!browser.killed) browser.kill();
    if (browser.exitCode === null) {
      await Promise.race([new Promise(resolve => browser.once('exit', resolve)), wait(5000)]);
    }
    try {
      await rm(profile, { recursive: true, force: true, maxRetries: 10, retryDelay: 250 });
    } catch (error) {
      console.warn(`Could not remove temporary Chrome profile: ${error.message}`);
    }
  }
}

function simulateGalleryAttribution() {
  const requests = new Map();
  const spaceObservation = newObservation('Space');
  const frozenSpace = serializeObservation(spaceObservation);
  const galleryObservation = newObservation('galleries');
  const failedUrl = 'http://127.0.0.1:4200/assets/test/gallery-failure.glb';

  recordObservationEvent(galleryObservation, requests, 'Network.requestWillBeSent', {
    requestId: 'gallery-request',
    request: { url: failedUrl },
  });
  recordObservationEvent(galleryObservation, requests, 'Network.responseReceived', {
    response: { url: failedUrl, status: 500 },
  });
  recordObservationEvent(galleryObservation, requests, 'Runtime.consoleAPICalled', {
    type: 'error',
    args: [{ value: 'gallery console error' }],
  });
  recordObservationEvent(galleryObservation, requests, 'Runtime.exceptionThrown', {
    exceptionDetails: { text: 'gallery exception' },
  });

  const space = serializeObservation(spaceObservation);
  const galleries = serializeObservation(galleryObservation);
  if (
    JSON.stringify(space) !== JSON.stringify(frozenSpace) ||
    space.httpErrors.length !== 0 ||
    space.consoleErrors.length !== 0 ||
    space.javascriptExceptions.length !== 0
  ) {
    throw new Error('Gallery events contaminated the Space observation.');
  }
  if (
    galleries.httpErrors.length !== 1 ||
    galleries.consoleErrors.length !== 1 ||
    galleries.javascriptExceptions.length !== 1
  ) {
    throw new Error('Gallery events were not attributed to the gallery observation.');
  }
  console.log(
    JSON.stringify(
      {
        simulation: 'gallery-observation-attribution',
        space: {
          httpErrors: space.httpErrors.length,
          consoleErrors: space.consoleErrors.length,
          javascriptExceptions: space.javascriptExceptions.length,
        },
        galleries: {
          httpErrors: galleries.httpErrors.length,
          consoleErrors: galleries.consoleErrors.length,
          javascriptExceptions: galleries.javascriptExceptions.length,
        },
        result: 'gallery events remain separate from Space',
      },
      null,
      2,
    ),
  );
}

export function isolatedOutputRoutes(report) {
  return Object.fromEntries(
    report.models
      .filter(model => model.action === 'quantize')
      .map(model => [
        '/docs/performance/evidence/t-08-3/generated/' +
          model.model.slice('src/assets/'.length).replace(/\.glb$/, '.quantized.glb'),
        '/' + model.output,
      ]),
  );
}

async function captureIsolated(version) {
  const report = await loadRunReport(scope);
  await verifyCorpus(scope);
  const outputRoutes = isolatedOutputRoutes(report);
  if (!['r160', 'r186'].includes(version)) {
    throw new Error('Isolated version must be r160 or r186.');
  }
  const isolatedUrl =
    process.env.T08_4_ISOLATED_URL ??
    `http://127.0.0.1:43182/docs/performance/evidence/t-08-4/isolated-${version}.html`;
  await verifyServedFiles(
    report.models.flatMap(model => [
      ['/' + model.model, model.originalSha256],
      ...(model.action === 'quantize' ? [['/' + model.output, model.outputSha256]] : []),
    ]),
    isolatedUrl,
  );
  const profile = path.join(os.tmpdir(), `t08-4-isolated-${version}-${process.pid}-${Date.now()}`);
  const debugPort = version === 'r160' ? 9350 : 9351;
  const browser = spawn(
    chromePath,
    [
      '--headless=new',
      '--no-first-run',
      '--no-default-browser-check',
      '--enable-unsafe-swiftshader',
      '--hide-scrollbars',
      `--user-data-dir=${profile}`,
      `--remote-debugging-port=${debugPort}`,
      'about:blank',
    ],
    { stdio: 'ignore', windowsHide: true },
  );
  let cdp;
  try {
    const targets = await waitForJsonEndpoint(debugPort);
    const target = targets.find(candidate => candidate.type === 'page');
    if (!target) throw new Error('Chrome did not expose a page target.');
    cdp = connectCdp(target.webSocketDebuggerUrl);
    await cdp.opened;
    await cdp.send('Page.enable');
    await cdp.send('Runtime.enable');
    await cdp.send('Network.enable');
    await cdp.send('Network.setCacheDisabled', { cacheDisabled: true });
    await cdp.send('Emulation.setDeviceMetricsOverride', viewport);
    // Reuse the historical harness read-only, redirecting only its generated GLB fetches.
    await cdp.send('Page.addScriptToEvaluateOnNewDocument', {
      source: `const routes = ${JSON.stringify(outputRoutes)};
        const originalFetch = window.fetch.bind(window);
        window.fetch = (input, init) => {
          const url = new URL(typeof input === 'string' ? input : input.url, location.href);
          if (url.pathname.startsWith('/docs/performance/evidence/t-08-3/generated/')) {
            if (!routes[url.pathname]) throw new Error('Unapproved isolated output: ' + url.pathname);
            return originalFetch(new URL(routes[url.pathname], location.href).href, init);
          }
          return originalFetch(input, init);
        };`,
    });
    await cdp.send('Page.navigate', { url: isolatedUrl });
    await waitFor(cdp, 'document.readyState === "complete"', `${version} document load`);
    const result = await waitFor(
      cdp,
      'window.__T084_ISOLATED_RESULT__ ?? null',
      `${version} isolated comparison`,
      800,
    );
    const isolatedCaptureDirectory = path.join(capturesDirectory, 'isolated');
    await mkdir(isolatedCaptureDirectory, { recursive: true });
    const screenshot = await cdp.send('Page.captureScreenshot', {
      format: 'png',
      fromSurface: true,
      captureBeyondViewport: false,
    });
    const screenshotBuffer = Buffer.from(screenshot.data, 'base64');
    const screenshotPath = path.join(isolatedCaptureDirectory, `${version}.png`);
    await writeFile(screenshotPath, screenshotBuffer);
    const resultPath = path.join(evidenceDirectory, `isolated-${version}-results.json`);
    await writeFile(
      resultPath,
      `${JSON.stringify(
        {
          ...result,
          context: scope.context,
          reportSha256: hashJson(report),
          outputRoutes,
          capturedAt: new Date().toISOString(),
          url: isolatedUrl,
          screenshot: path.relative(repositoryRoot, screenshotPath).replaceAll('\\', '/'),
          screenshotSha256: sha256(screenshotBuffer),
        },
        null,
        2,
      )}\n`,
      'utf8',
    );
    console.log(`${version}: captured Three.js ${result.threeVersion} isolated comparison.`);
  } finally {
    cdp?.close();
    if (!browser.killed) browser.kill();
    if (browser.exitCode === null) {
      await Promise.race([new Promise(resolve => browser.once('exit', resolve)), wait(5000)]);
    }
    try {
      await rm(profile, { recursive: true, force: true, maxRetries: 10, retryDelay: 250 });
    } catch (error) {
      console.warn(`Could not remove temporary Chrome profile: ${error.message}`);
    }
  }
}

function paethPredictor(a, b, c) {
  const p = a + b - c;
  const pa = Math.abs(p - a);
  const pb = Math.abs(p - b);
  const pc = Math.abs(p - c);
  if (pa <= pb && pa <= pc) return a;
  return pb <= pc ? b : c;
}

function decodePng(buffer) {
  if (!buffer.subarray(0, 8).equals(Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]))) {
    throw new Error('Invalid PNG signature.');
  }
  let offset = 8;
  let width;
  let height;
  let colorType;
  const idat = [];
  while (offset < buffer.length) {
    const length = buffer.readUInt32BE(offset);
    const type = buffer.toString('ascii', offset + 4, offset + 8);
    const data = buffer.subarray(offset + 8, offset + 8 + length);
    if (type === 'IHDR') {
      width = data.readUInt32BE(0);
      height = data.readUInt32BE(4);
      if (data[8] !== 8 || data[12] !== 0) throw new Error('Unsupported PNG encoding.');
      colorType = data[9];
    }
    if (type === 'IDAT') idat.push(data);
    if (type === 'IEND') break;
    offset += length + 12;
  }
  const channels = colorType === 6 ? 4 : colorType === 2 ? 3 : null;
  if (!channels) throw new Error(`Unsupported PNG color type ${colorType}.`);
  const inflated = inflateSync(Buffer.concat(idat));
  const stride = width * channels;
  const raw = Buffer.alloc(height * stride);
  let inputOffset = 0;
  for (let y = 0; y < height; y += 1) {
    const filter = inflated[inputOffset];
    inputOffset += 1;
    for (let x = 0; x < stride; x += 1) {
      const value = inflated[inputOffset + x];
      const left = x >= channels ? raw[y * stride + x - channels] : 0;
      const up = y > 0 ? raw[(y - 1) * stride + x] : 0;
      const upperLeft = y > 0 && x >= channels ? raw[(y - 1) * stride + x - channels] : 0;
      let decoded;
      if (filter === 0) decoded = value;
      else if (filter === 1) decoded = value + left;
      else if (filter === 2) decoded = value + up;
      else if (filter === 3) decoded = value + Math.floor((left + up) / 2);
      else if (filter === 4) decoded = value + paethPredictor(left, up, upperLeft);
      else throw new Error(`Unsupported PNG filter ${filter}.`);
      raw[y * stride + x] = decoded & 0xff;
    }
    inputOffset += stride;
  }
  const rgba = Buffer.alloc(width * height * 4);
  for (let index = 0, target = 0; index < raw.length; index += channels, target += 4) {
    rgba[target] = raw[index];
    rgba[target + 1] = raw[index + 1];
    rgba[target + 2] = raw[index + 2];
    rgba[target + 3] = channels === 4 ? raw[index + 3] : 255;
  }
  return { width, height, rgba };
}

const crcTable = Array.from({ length: 256 }, (_, index) => {
  let value = index;
  for (let bit = 0; bit < 8; bit += 1) {
    value = value & 1 ? 0xedb88320 ^ (value >>> 1) : value >>> 1;
  }
  return value >>> 0;
});

function crc32(buffer) {
  let crc = 0xffffffff;
  for (const value of buffer) crc = crcTable[(crc ^ value) & 0xff] ^ (crc >>> 8);
  return (crc ^ 0xffffffff) >>> 0;
}

function pngChunk(type, data) {
  const typeBuffer = Buffer.from(type, 'ascii');
  const chunk = Buffer.alloc(data.length + 12);
  chunk.writeUInt32BE(data.length, 0);
  typeBuffer.copy(chunk, 4);
  data.copy(chunk, 8);
  chunk.writeUInt32BE(crc32(Buffer.concat([typeBuffer, data])), data.length + 8);
  return chunk;
}

function encodePng(width, height, rgba) {
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(width, 0);
  ihdr.writeUInt32BE(height, 4);
  ihdr[8] = 8;
  ihdr[9] = 6;
  const scanlines = Buffer.alloc(height * (1 + width * 4));
  for (let y = 0; y < height; y += 1) {
    const scanlineOffset = y * (1 + width * 4);
    scanlines[scanlineOffset] = 0;
    rgba.copy(scanlines, scanlineOffset + 1, y * width * 4, (y + 1) * width * 4);
  }
  return Buffer.concat([
    Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]),
    pngChunk('IHDR', ihdr),
    pngChunk('IDAT', deflateSync(scanlines, { level: 9 })),
    pngChunk('IEND', Buffer.alloc(0)),
  ]);
}

async function compareCaptures() {
  const report = await loadRunReport(scope);
  for (const variant of ['original', 'optimized']) {
    const result = await readJson(path.join(evidenceDirectory, variant + '-results.json'));
    assertContext(result.context, scope);
    if (result.reportSha256 !== hashJson(report)) throw new Error('Capture report mismatch');
  }
  const comparisonsDirectory = path.join(capturesDirectory, 'comparisons');
  await mkdir(comparisonsDirectory, { recursive: true });
  const comparisons = [];
  const captureSets = [
    ...biomes.map(biome => ({
      area: biome,
      kind: 'biome',
      filename: `${biome.toLowerCase()}.png`,
    })),
    ...Array.from(
      { length: Math.ceil(report.models.filter(model => model.action === 'quantize').length / 10) },
      (_, index) => ({
        area: `Gallery ${index + 1}`,
        kind: 'candidate-gallery',
        filename: `gallery-${index + 1}.png`,
      }),
    ),
  ];
  for (const capture of captureSets) {
    const { area, kind, filename } = capture;
    const original = decodePng(await readFile(path.join(capturesDirectory, 'original', filename)));
    const optimized = decodePng(
      await readFile(path.join(capturesDirectory, 'optimized', filename)),
    );
    if (original.width !== optimized.width || original.height !== optimized.height) {
      throw new Error(`${area} screenshot dimensions differ.`);
    }
    let differentPixels = 0;
    let absoluteDelta = 0;
    let maxChannelDelta = 0;
    const pixelCount = original.width * original.height;
    for (let offset = 0; offset < original.rgba.length; offset += 4) {
      let pixelDiffers = false;
      for (let channel = 0; channel < 3; channel += 1) {
        const delta = Math.abs(original.rgba[offset + channel] - optimized.rgba[offset + channel]);
        absoluteDelta += delta;
        maxChannelDelta = Math.max(maxChannelDelta, delta);
        if (delta > 2) pixelDiffers = true;
      }
      if (pixelDiffers) differentPixels += 1;
    }
    const divider = 4;
    const combinedWidth = original.width * 2 + divider;
    const combined = Buffer.alloc(combinedWidth * original.height * 4, 255);
    for (let y = 0; y < original.height; y += 1) {
      original.rgba.copy(
        combined,
        y * combinedWidth * 4,
        y * original.width * 4,
        (y + 1) * original.width * 4,
      );
      optimized.rgba.copy(
        combined,
        (y * combinedWidth + original.width + divider) * 4,
        y * original.width * 4,
        (y + 1) * original.width * 4,
      );
    }
    const comparisonPath = path.join(comparisonsDirectory, filename);
    await writeFile(comparisonPath, encodePng(combinedWidth, original.height, combined));
    comparisons.push({
      area,
      kind,
      original: path
        .relative(repositoryRoot, path.join(capturesDirectory, 'original', filename))
        .replaceAll('\\', '/'),
      optimized: path
        .relative(repositoryRoot, path.join(capturesDirectory, 'optimized', filename))
        .replaceAll('\\', '/'),
      comparison: path.relative(repositoryRoot, comparisonPath).replaceAll('\\', '/'),
      width: original.width,
      height: original.height,
      differentPixels,
      differentPixelsPercent: (differentPixels / pixelCount) * 100,
      meanAbsoluteChannelDelta: absoluteDelta / (pixelCount * 3),
      maxChannelDelta,
    });
  }
  await writeFile(
    path.join(evidenceDirectory, 'comparison-results.json'),
    `${JSON.stringify({ context: scope.context, reportSha256: hashJson(report), generatedAt: new Date().toISOString(), comparisons }, null, 2)}\n`,
    'utf8',
  );
  comparisons.forEach(comparison =>
    console.log(
      `${comparison.area}: ${comparison.differentPixelsPercent.toFixed(2)}% pixels differ; mean channel delta ${comparison.meanAbsoluteChannelDelta.toFixed(4)}.`,
    ),
  );
}

async function main() {
  const command = process.argv[2];
  if (command === 'capture') await captureVariant(process.argv[3]);
  else if (command === 'capture-isolated') await captureIsolated(process.argv[3]);
  else if (command === 'compare') await compareCaptures();
  else if (command === 'simulate-gallery-attribution') simulateGalleryAttribution();
  else {
    throw new Error(
      'Usage: node scripts/3d/validate-frontend-glb.mjs capture <original|optimized> | capture-isolated <r160|r186> | compare | simulate-gallery-attribution',
    );
  }
}
if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url))
  await main();
