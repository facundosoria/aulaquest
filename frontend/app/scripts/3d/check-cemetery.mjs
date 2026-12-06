import assert from 'node:assert/strict';
import { chromium } from '@playwright/test';
import { mkdir, writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';
import { createCemeteryPreviewServer } from './preview-cemetery.mjs';

const output = resolve('test-results/cemetery');
// Capture one source snapshot; hot reload during a check would destroy its browser execution context.
const server = await createCemeteryPreviewServer(
  0,
  'node_modules/.cache/cemetery-browser-check',
  false,
);
let browser;
try {
  // CI uses Playwright's bundled Chromium; developers can explicitly select an installed channel.
  const channel = process.env.CEMETERY_BROWSER_CHANNEL;
  browser = await chromium.launch({ headless: true, ...(channel ? { channel } : {}) });
  const page = await browser.newPage({ viewport: { width: 1600, height: 900 } });
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  page.on('console', message => {
    if (message.type() === 'error') errors.push(message.text());
  });
  page.on('response', response => {
    if (response.status() >= 400) errors.push(`${response.status()} ${response.url()}`);
  });
  await page.goto(server.resolvedUrls.local[0] + 'cemetery', {
    waitUntil: 'domcontentloaded',
    timeout: 120000,
  });
  await page.waitForFunction(() => window.cemeteryPreview?.ready, {}, { timeout: 120000 });
  await mkdir(output, { recursive: true });
  const snapshot = () =>
    page.evaluate(() => {
      const world = window.cemeteryPreview.world;
      return {
        environment: world.environmentGroup.visible,
        scenery: world.cemeteryScenery.group.visible,
        ridge: world.cemeteryTabletopRidge.some(object => object.visible),
        sky: world.scene.background.isColor && world.scene.background.getHex(),
        particles: Array.from(
          world.cemeteryScenery.group.getObjectByName('cemetery-fireflies').geometry.attributes
            .position.array,
        ),
        spirits: Array.from(
          world.cemeteryScenery.group.getObjectByName('cemetery-spirits').instanceMatrix.array,
        ),
        fogTime:
          world.cemeteryScenery.group.getObjectByName('cemetery-ground-fog').material.uniforms.uTime
            .value,
      };
    });
  await page.waitForTimeout(500);
  const on = await snapshot();
  assert.equal(on.environment, false);
  assert.equal(on.ridge, false);
  assert.equal(on.scenery, true);
  assert.equal(on.sky, 0x192d3c);
  await page.evaluate(() => {
    window.cemeteryPreview.world.reducedMotion = true;
  });
  const still = await snapshot();
  await page.waitForTimeout(200);
  assert.deepEqual((await snapshot()).particles, still.particles);
  assert.deepEqual((await snapshot()).spirits, still.spirits);
  assert.equal((await snapshot()).fogTime, still.fogTime);
  await page.screenshot({ path: resolve(output, 'desktop-fx-on.png') });
  await page.evaluate(() => {
    const world = window.cemeteryPreview.world;
    world.camController.dist = 22;
    world.camController.height = 9;
    world.camController.snapTo(world.charController.char);
  });
  await page.waitForTimeout(200);
  await page.screenshot({ path: resolve(output, 'desktop-player-view.png') });
  await page.evaluate(() => window.cemeteryPreview.world.setEffectsEnabled(false));
  const off = await snapshot();
  assert.equal(off.environment, true);
  assert.equal(off.scenery, false);
  assert.equal(off.ridge, true);
  await page.screenshot({ path: resolve(output, 'desktop-fx-off.png') });
  await page.evaluate(() => {
    window.cemeteryPreview.world.setEffectsEnabled(true);
    window.cemeteryPreview.world.applyTheme('arcade');
  });
  assert.equal(
    (await snapshot()).environment,
    false,
    'Changing room theme must not uncover the table',
  );
  assert.equal((await snapshot()).sky, on.sky);
  await page.evaluate(() => window.cemeteryPreview.world.applyTheme('tabletop'));
  await page.waitForTimeout(250);
  assert.equal(
    (await snapshot()).sky,
    on.sky,
    'Delayed room texture must not replace the cemetery sky',
  );
  await page.setViewportSize({ width: 390, height: 844 });
  await page.waitForTimeout(250);
  await page.screenshot({ path: resolve(output, 'mobile-fx-on.png') });
  const metrics = await page.evaluate(() => {
    const { world, layout } = window.cemeteryPreview;
    const scenery = world.cemeteryScenery;
    const meshes = [];
    scenery.group.traverse(object => {
      if (object.isMesh) meshes.push(object);
    });
    const tileCenters = [...layout.tiles, ...layout.roads, ...layout.islets].map(tile =>
      world.ax(tile.q, tile.r),
    );
    const clearance = Math.min(
      ...scenery.placements.flatMap(p =>
        tileCenters.map(([x, z]) => Math.hypot(x - p.x, z - p.z) - p.radius),
      ),
    );
    const kinds = Object.fromEntries(
      ['district', 'graveyard', 'cypress', 'lantern', 'haunted-tree', 'ruin'].map(kind => [
        kind,
        scenery.placements.filter(p => p.kind === kind).length,
      ]),
    );
    return {
      kinds,
      clearance,
      meshes: meshes.length,
      triangles: meshes.reduce(
        (n, m) =>
          n +
          ((m.geometry.index?.count ?? m.geometry.attributes.position.count) / 3) *
            (m.isInstancedMesh ? m.count : 1),
        0,
      ),
      canvas: world.renderer.domElement.clientWidth,
      aspect: world.camController.camera.aspect,
    };
  });
  // Record batch counts, but gate actual geometry cost rather than a particular mesh decomposition.
  const triangleBudget = Number(process.env.CEMETERY_TRIANGLE_BUDGET ?? 150000);
  assert.ok(
    Number.isFinite(triangleBudget) && triangleBudget > 0,
    'Triangle budget must be positive',
  );
  assert.ok(
    metrics.triangles < triangleBudget,
    `Scenery exceeds its ${triangleBudget} triangle budget`,
  );
  assert.ok(metrics.clearance > 2.5);
  assert.equal(metrics.canvas, 390);
  assert.ok(Math.abs(metrics.aspect - 390 / 844) < 0.001);
  assert.deepEqual(errors, []);
  await page.evaluate(() => window.cemeteryPreview.world.destroy());
  const report = { metrics, fxToggle: true, roomThemeSwitch: true, reducedMotion: true, errors };
  await writeFile(resolve(output, 'verification.json'), JSON.stringify(report, null, 2) + '\n');
  process.stdout.write(JSON.stringify(report, null, 2) + '\n');
} finally {
  await browser?.close();
  await server.close();
}
