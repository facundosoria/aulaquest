import assert from 'node:assert/strict';
import { mkdir, writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';
import { chromium } from '@playwright/test';
import { createJapanPreviewServer } from './preview-japan.mjs';

// Runs the real world service with repository assets. It neither logs in nor writes backend data.
const output = resolve(process.env.JAPAN_QA_OUTPUT ?? 'test-results/japan');
const server = await createJapanPreviewServer(0, 'node_modules/.cache/japan-browser-check');
let browser;
try {
  browser = await chromium.launch({
    channel: process.env.JAPAN_BROWSER_CHANNEL ?? 'chrome',
    headless: true,
  });
  await mkdir(output, { recursive: true });
  const page = await browser.newPage({ viewport: { width: 1600, height: 900 } });
  const url = `${server.resolvedUrls.local[0]}japan`;
  await page.goto(url);
  await page.waitForFunction(() => window.japanPreview?.ready, {}, { timeout: 120_000 });
  // Warm dependency optimization before collecting errors from the actual verification pass.
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  page.on('console', message => {
    if (message.type() === 'error') errors.push(message.text());
  });
  page.on('response', response => {
    if (response.status() >= 400) errors.push(`${response.status()} ${response.url()}`);
  });
  await page.reload();
  await page.waitForFunction(() => window.japanPreview?.ready, {}, { timeout: 120_000 });

  const snapshot = () =>
    page.evaluate(() => {
      const world = window.japanPreview.world;
      const boat = world.japanCityGroup.getObjectByName('sailing-boat-0');
      const foam = world.japanCityGroup.getObjectByName('shoreline-foam');
      return {
        boat: boat.position.toArray(),
        foam: Array.from(foam.instanceMatrix.array),
        visible: world.japanCityGroup.visible,
        inStore: world.inStore,
        nearMarket: world.lastNearMarketId,
      };
    });
  const before = await snapshot();
  await page.waitForTimeout(900);
  const after = await snapshot();
  assert.ok(
    Math.hypot(after.boat[0] - before.boat[0], after.boat[2] - before.boat[2]) > 0.2,
    'Ships must sail',
  );
  assert.notDeepEqual(after.foam, before.foam, 'Shoreline foam must expand');

  await page.evaluate(() => {
    window.japanPreview.world.reducedMotion = true;
  });
  const still = await snapshot();
  await page.waitForTimeout(250);
  const reduced = await snapshot();
  assert.deepEqual(reduced.boat, still.boat, 'Reduced motion must freeze boats');
  assert.deepEqual(reduced.foam, still.foam, 'Reduced motion must freeze water effects');
  await page.evaluate(() => {
    window.japanPreview.world.reducedMotion = false;
  });

  const market = await page.evaluate(() => {
    const { world, layout } = window.japanPreview;
    const market = layout.modules.find(module => module.moduleId.startsWith('__market'));
    const [x, z] = world.ax(market.q, market.r, market.ox, market.oz);
    return { x, z };
  });
  const proximity = [];
  for (const offset of [-5, -1.5, -0.8, -1.5, -5]) {
    await page.evaluate(
      ({ x, z }) => {
        window.japanPreview.world.charController.char.position.set(x, 0, z);
      },
      { x: market.x + offset, z: market.z },
    );
    await page.waitForTimeout(150);
    const state = await snapshot();
    assert.equal(state.visible, true, 'Walking near a market must keep the landscape visible');
    assert.equal(state.inStore, false, 'Market proximity must not enter the store');
    proximity.push({ nearMarket: state.nearMarket, visible: state.visible });
  }
  assert.ok(
    proximity.some(state => state.nearMarket),
    'The proximity test must actually reach the market',
  );
  assert.equal(proximity.at(-1).nearMarket, null, 'The proximity test must leave the market');

  // Simulated time advances production animation so full circuits can be checked quickly.
  const interior = await page.evaluate(async () => {
    const world = window.japanPreview.world;
    await world.setInStore(true);
    const entered = !!world.japanApartmentGroup?.visible && !world.japanCityGroup.visible;
    await world.setInStore(false);
    return { entered, exited: !world.japanApartmentGroup?.visible && world.japanCityGroup.visible };
  });
  assert.equal(interior.entered, true, 'Explicit entry must show the real apartment asset');
  assert.equal(interior.exited, true, 'Closing the shop must restore the coast');

  const navigation = await page.evaluate(() => {
    const { world, layout } = window.japanPreview;
    const land = [...layout.tiles, ...layout.roads, ...layout.islets].map(tile => {
      const [x, z] = world.ax(tile.q, tile.r);
      return { x, z };
    });
    let minimumDistance = Infinity;
    let samples = 0;
    for (let frame = 0; frame < 2400; frame++) {
      world.japanScenery.update(0.5);
      for (let index = 0; index < 2; index++) {
        const boat = world.japanCityGroup.getObjectByName(`sailing-boat-${index}`);
        for (const tile of land) {
          minimumDistance = Math.min(
            minimumDistance,
            Math.hypot(
              boat.position.x + world.islandCenterX - tile.x,
              boat.position.z + world.islandCenterZ - tile.z,
            ),
          );
        }
        samples++;
      }
    }
    const meshes = [];
    world.japanCityGroup.traverse(object => {
      if (object.isMesh) meshes.push(object);
    });
    return {
      simulatedSeconds: 1200,
      samples,
      minimumDistance,
      requiredDistance: world.sx * 0.8 + 1.5,
      drawCalls: meshes.length,
      triangles: meshes.reduce(
        (sum, mesh) =>
          sum +
          ((mesh.geometry.index?.count ?? mesh.geometry.attributes.position.count) / 3) *
            (mesh.isInstancedMesh ? mesh.count : 1),
        0,
      ),
    };
  });
  assert.ok(
    navigation.minimumDistance > navigation.requiredDistance,
    'The entire hull must stay off every land hex',
  );
  assert.ok(navigation.drawCalls <= 11, 'Scenery must retain its draw-call budget');

  await page.evaluate(() => {
    // Restore the valid board pose after probing the market radius; evidence must not show
    // a test teleport outside walkable land as though it were a playable camera position.
    const world = window.japanPreview.world;
    world.charController.char.position.set(world.islandCenterX - 3, 0, world.islandCenterZ);
    world.camController.snapTo(world.charController.char);
    window.japanPreview.world.setEffectsEnabled(false);
  });
  const fxOff = await snapshot();
  assert.equal(fxOff.visible, false, 'FX OFF must hide immersive scenery');
  await page.waitForTimeout(250);
  assert.deepEqual((await snapshot()).boat, fxOff.boat, 'FX OFF must pause hidden boats');
  await page.screenshot({ path: resolve(output, 'desktop-fx-off.png') });
  await page.evaluate(() => {
    window.japanPreview.world.setEffectsEnabled(true);
  });
  assert.equal((await snapshot()).visible, true, 'FX ON must restore immersive scenery');
  await page.screenshot({ path: resolve(output, 'desktop-fx-on.png') });
  await page.setViewportSize({ width: 390, height: 844 });
  await page.waitForTimeout(250);
  const mobile = await page.evaluate(() => ({
    canvasWidth: window.japanPreview.world.renderer.domElement.clientWidth,
    cameraAspect: window.japanPreview.world.camController.camera.aspect,
  }));
  assert.equal(mobile.canvasWidth, 390, 'The mobile canvas must fit its viewport');
  assert.ok(
    Math.abs(mobile.cameraAspect - 390 / 844) < 0.001,
    'The mobile camera must use the viewport aspect',
  );
  await page.screenshot({ path: resolve(output, 'mobile-fx-on.png') });
  assert.deepEqual(errors, [], 'The browser must have no request, page or shader errors');
  const report = {
    navigation,
    proximity,
    interior,
    reducedMotion: true,
    fxToggle: true,
    mobile,
    errors,
  };
  await writeFile(resolve(output, 'verification.json'), `${JSON.stringify(report, null, 2)}\n`);
  process.stdout.write(
    `Japan browser checks passed. Evidence: ${output}\n${JSON.stringify(navigation)}\n`,
  );
} finally {
  await browser?.close();
  await server.close();
}
