import assert from 'node:assert/strict';
import { mkdir, writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';
import { chromium } from '@playwright/test';
import { createJapanPreviewServer } from './preview-japan.mjs';

// Real engine and repository assets, independent of accounts and backend mutations.
const output = resolve(process.env.WORLD_QA_OUTPUT ?? 'test-results/world-environment');
const biomes = (
  process.env.WORLD_QA_BIOMES ??
  'japan,pirate,meadow,snow,desert,lava,cemetery,zombie,cyberpunk,space'
).split(',');
const server = process.env.WORLD_QA_BASE_URL
  ? null
  : await createJapanPreviewServer(0, 'node_modules/.cache/world-environment-browser');
const baseURL = process.env.WORLD_QA_BASE_URL ?? server.resolvedUrls.local[0];
let browser;
const reports = [];
try {
  browser = await chromium.launch({ channel: 'chrome', headless: true });
  await mkdir(output, { recursive: true });
  for (const biome of biomes) {
    const counts = (process.env.WORLD_QA_COUNTS ?? '1,10,100').split(',').map(Number);
    for (const count of counts) {
      const page = await browser.newPage({ viewport: { width: 1600, height: 900 } });
      const errors = [];
      page.on('pageerror', error => errors.push(error.message));
      page.on('console', message => {
        if (message.type() === 'error') errors.push(message.text());
      });
      page.on('response', response => {
        if (response.status() >= 400) errors.push(`${response.status()} ${response.url()}`);
      });
      await page.goto(
        `${baseURL}japan?biome=${biome}&nodes=${count}&layout=${process.env.WORLD_QA_LAYOUT ?? 'organic'}`,
        { waitUntil: 'commit', timeout: 120000 },
      );
      await page.waitForFunction(() => window.japanPreview?.ready, {}, { timeout: 240_000 });
      const navigation = await page.evaluate(() => {
        const { world, layout } = window.japanPreview;
        const ctl = world.charController;
        const [sx, sz] = world.ax(layout.spawn.q, layout.spawn.r);
        world.placeCharacter(sx, sz, 0);
        const elevated = layout.modules.filter(
          m => !m.moduleId.startsWith('__') && world.groundY(...world.ax(m.q, m.r)) > 0,
        );
        const goals = [
          layout.modules.find(m => !m.moduleId.startsWith('__')),
          elevated.at(-1),
        ].filter(Boolean);
        return goals.map(m => {
          const door = layout.terrain
            ? layout.roads
                .filter(
                  p =>
                    Math.max(
                      Math.abs(p.q - m.q),
                      Math.abs(p.r - m.r),
                      Math.abs(p.q + p.r - m.q - m.r),
                    ) === 1,
                )
                .sort((a, b) => a.q - b.q || a.r - b.r)[0]
            : { q: m.q, r: m.r - 1 };
          const [dx, dz] = world.ax(door.q, door.r);
          const { x, z } = layout.terrain
            ? (world.nodeSpot(m.moduleId) ?? { x: dx, z: dz })
            : { x: dx, z: dz };
          world.walkTo(x, z);
          for (let frame = 0; frame < 6000; frame++)
            ctl.update(0.05, frame * 0.05, 0, false, world.colliders, world.walk, 10000, null);
          return {
            distance: Math.hypot(ctl.char.position.x - x, ctl.char.position.z - z),
            heightError: Math.abs(ctl.char.position.y - world.groundY(x, z)),
          };
        });
      });
      for (const goal of navigation) {
        assert.ok(goal.distance < 0.3, `${biome} (${count}): walk to building (${goal.distance})`);
        assert.ok(goal.heightError < 0.1, `${biome}: terrain height`);
      }
      const collisions = await page.evaluate(() => {
        const { world } = window.japanPreview;
        const ctl = world.charController;
        const boxes = world.colliders.filter(c => c.bounds);
        return [boxes[0], ...boxes.slice(-3)].filter(Boolean).map(c => {
          const b = c.bounds,
            yaw = b.yaw ?? 0,
            cos = Math.cos(yaw),
            sin = Math.sin(yaw);
          const localZ = (b.minZ + b.maxZ) / 2;
          const at = x => ({ x: c.x + x * cos + localZ * sin, z: c.z - x * sin + localZ * cos });
          const start = at(b.minX - world.sx * 0.25 - 0.2),
            target = at(b.maxX + 1);
          ctl.stopMovement();
          ctl.char.position.set(start.x, world.groundY(start.x, start.z), start.z);
          ctl.setTarget(target.x, target.z);
          for (let frame = 0; frame < 90; frame++)
            ctl.update(0.05, frame * 0.05, 0, false, [c], world.walk, 10000, null);
          const localX = (ctl.char.position.x - c.x) * cos - (ctl.char.position.z - c.z) * sin;
          ctl.stopMovement();
          return { localX, wall: b.minX, blocked: localX <= b.minX - world.sx * 0.25 + 0.01 };
        });
      });
      assert.ok(collisions.length > 0, `${biome}: measured building colliders`);
      for (const collision of collisions)
        assert.ok(collision.blocked, `${biome}: walked through building`);
      const castle = await page.evaluate(() => {
        const { world, layout } = window.japanPreview;
        if (!layout.terrain) return null;
        const model = world.interactionBuildings.get('castle');
        const fitted = model?.getObjectByName('final-castle-fit');
        if (!fitted) throw new Error('Shared final-castle sizing is missing');
        const [x, z] = world.ax(layout.castle.q, layout.castle.r);
        const obstacle = world.colliders.find(c => c.bounds && Math.hypot(c.x - x, c.z - z) < 0.01);
        if (!obstacle) throw new Error('Measured castle collider is missing');
        const width = Math.max(
          obstacle.bounds.maxX - obstacle.bounds.minX,
          obstacle.bounds.maxZ - obstacle.bounds.minZ,
        );
        let minY = Infinity,
          maxY = -Infinity;
        model.updateWorldMatrix(true, true);
        model.traverse(part => {
          if (!part.isMesh) return;
          part.geometry.computeBoundingBox();
          const bounds = part.geometry.boundingBox;
          for (const px of [bounds.min.x, bounds.max.x])
            for (const py of [bounds.min.y, bounds.max.y])
              for (const pz of [bounds.min.z, bounds.max.z]) {
                const corner = part.position.clone().set(px, py, pz).applyMatrix4(part.matrixWorld);
                minY = Math.min(minY, corner.y);
                maxY = Math.max(maxY, corner.y);
              }
        });
        // Collision probes deliberately leave the avatar against an isolated wall.
        // Start the independent arrival check from the world's normal spawn instead.
        const [sx, sz] = world.ax(layout.spawn.q, layout.spawn.r);
        world.placeCharacter(sx, sz, 0);
        const goal = world.standBy(x, z, world.outsideCollider());
        world.walkTo(goal.x, goal.z);
        for (let frame = 0; frame < 6000; frame++)
          world.charController.update(
            0.05,
            frame * 0.05,
            0,
            false,
            world.colliders,
            world.walk,
            10000,
            null,
          );
        return {
          height: maxY - minY,
          width,
          seated: Math.abs(minY - world.groundY(x, z) - world.tileTop - 0.02) < 0.001,
          uniform:
            Math.abs(fitted.scale.x - fitted.scale.y) < 1e-8 &&
            Math.abs(fitted.scale.y - fitted.scale.z) < 1e-8,
          arrivalError: Math.hypot(
            world.charController.char.position.x - goal.x,
            world.charController.char.position.z - goal.z,
          ),
        };
      });
      if (castle) {
        assert.ok(castle.height <= 7.001 && castle.width <= 6.001, `${biome}: castle size budget`);
        assert.ok(
          Math.abs(castle.height - 7) < 0.001 || Math.abs(castle.width - 6) < 0.001,
          `${biome}: castle reaches its height target or width cap`,
        );
        assert.ok(
          castle.seated && castle.uniform,
          `${biome}: castle proportions and ground placement`,
        );
        assert.ok(castle.arrivalError < 0.31, `${biome}: castle approach (${castle.arrivalError})`);
      }
      const samples = [];
      for (const [name, fraction] of [
        ['start', 0],
        ['middle', 0.5],
        ['end', 1],
      ]) {
        for (const yaw of [-1.3, 1.8]) {
          const sample = await page.evaluate(
            ({ fraction, yaw }) => {
              const { world, layout } = window.japanPreview;
              const module = layout.modules.filter(m => !m.moduleId.startsWith('__'));
              const target = module[Math.floor(fraction * (module.length - 1))] ?? layout.spawn;
              const [x, z] = world.ax(target.q, target.r);
              const nearby = (layout.roads.length ? layout.roads : layout.tiles).reduce(
                (best, p) => {
                  const [px, pz] = world.ax(p.q, p.r);
                  const [bx, bz] = world.ax(best.q, best.r);
                  return Math.hypot(px - x, pz - z) < Math.hypot(bx - x, bz - z) ? p : best;
                },
                layout.spawn,
              );
              const [px, pz] = world.ax(nearby.q, nearby.r);
              world.placeCharacter(px, pz, 0);
              world.camController.dist = 16;
              world.camController.height = 8;
              world.camController.yaw = yaw;
              world.camController.snapTo(world.charController.char);
              world.reducedMotion = true;
              const ocean = world.ocean?.mesh;
              // Geometry is a centered square; compare both axes without depending on a preview-only renderer.
              const half = ocean ? ocean.geometry.parameters.width / 2 : null;
              const minimumWaterMargin = ocean
                ? Math.min(
                    half - Math.abs(px - ocean.position.x),
                    half - Math.abs(pz - ocean.position.z),
                  )
                : null;
              return {
                x: px,
                z: pz,
                minimumWaterMargin,
                cameraFar: world.camController.camera.far,
              };
            },
            { fraction, yaw },
          );
          if (sample.minimumWaterMargin !== null)
            assert.ok(sample.minimumWaterMargin > 300, `${biome} water coverage`);
          await page.waitForTimeout(150);
          samples.push({ name, yaw, ...sample });
          await page.screenshot({
            path: resolve(output, `${biome}-${count}-${name}-${yaw < 0 ? 'east' : 'west'}.png`),
          });
        }
      }
      await page.evaluate(() => {
        const { world } = window.japanPreview;
        const { cx, cz, radius } = world.islandBounds();
        if (world.scene.fog) {
          world.scene.fog.near = Math.max(80, radius * 2.5);
          world.scene.fog.far = Math.max(160, radius * 5);
        }
        world.charController.char.position.set(cx, world.groundY(cx, cz), cz);
        world.camController.dist = Math.max(25, radius * 1.2);
        world.camController.height = Math.max(20, radius * 1.3);
        world.camController.snapTo(world.charController.char);
      });
      await page.waitForTimeout(150);
      await page.screenshot({ path: resolve(output, `${biome}-${count}-overview.png`) });
      await page.evaluate(() => {
        const { world, layout } = window.japanPreview;
        const p = layout.roads[Math.floor(layout.roads.length * 0.2)];
        const [x, z] = world.ax(p.q, p.r);
        world.placeCharacter(x, z, 0);
        world.camController.dist = 16;
        world.camController.height = 8;
        world.camController.snapTo(world.charController.char);
      });
      await page.setViewportSize({ width: 390, height: 844 });
      await page.waitForTimeout(200);
      await page.screenshot({ path: resolve(output, `${biome}-${count}-mobile.png`) });
      const renderer = await page.evaluate(() => {
        const { world } = window.japanPreview;
        const before = world.scene.children.length;
        world.setEffectsEnabled(false);
        world.setEffectsEnabled(true);
        return {
          calls: world.renderer.info.render.calls,
          triangles: world.renderer.info.render.triangles,
          before,
          after: world.scene.children.length,
          mobileAspect: world.camController.camera.aspect,
        };
      });
      assert.ok(Math.abs(renderer.mobileAspect - 390 / 844) < 0.001);
      assert.deepEqual(errors, [], `${biome} browser errors`);
      reports.push({
        biome,
        nodes: count,
        navigation,
        collisions,
        castle,
        samples,
        renderer,
        errors,
      });
      await writeFile(
        resolve(output, 'verification.json'),
        JSON.stringify(reports, null, 2) + '\n',
      );
      process.stdout.write(`${biome} (${count} nodes): passed, ${renderer.calls} draw calls\n`);
      await page.evaluate(() => window.japanPreview.world.destroy());
      await page.close();
    }
  }
} finally {
  await browser?.close();
  await server?.close();
}
