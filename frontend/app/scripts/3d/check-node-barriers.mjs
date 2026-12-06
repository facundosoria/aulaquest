import assert from 'node:assert/strict';
import { mkdir } from 'node:fs/promises';
import { chromium } from '@playwright/test';

// Start preview-node-barriers.mjs first. This checks production geometry in a real WebGL renderer.
const browser = await chromium.launch({
  headless: true,
  ...(process.platform === 'win32'
    ? { executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe' }
    : {}),
});
try {
  const page = await browser.newPage({ viewport: { width: 1600, height: 900 } });
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  page.on('console', message => {
    if (message.type() === 'error' && /WebGL|shader|VALIDATE_STATUS/i.test(message.text()))
      errors.push(message.text());
  });
  await page.goto('http://127.0.0.1:5186/node-barriers');
  await page.waitForFunction(() => window.barrierPreviewReady === true);
  await mkdir('evidence/node-barriers', { recursive: true });
  await page.screenshot({ path: 'evidence/node-barriers/desktop.png', fullPage: true });
  const covers = await page.evaluate(() =>
    window.barrierPreview.map(view => {
      const cover = view.scene.getObjectByName('node-barrier:preview');
      return { theme: cover.userData['theme'], draws: cover.children[0].children.length };
    }),
  );
  assert.equal(new Set(covers.map(cover => cover.theme)).size, 10);
  assert.ok(covers.every(cover => cover.draws <= 6));
  // Exercise each production material/shader, not just the first theme in the contact sheet.
  for (let index = 0; index < covers.length; index++) {
    await page.locator('section').nth(index).click();
    await page.waitForFunction(
      index => !window.barrierPreview[index].scene.getObjectByName('node-barrier:preview'),
      index,
    );
    assert.equal(
      await page.evaluate(index => window.barrierPreview[index].model.visible, index),
      true,
    );
    await page.locator('section').nth(index).click();
    assert.equal(
      await page.evaluate(index => window.barrierPreview[index].model.visible, index),
      false,
    );
  }
  await page.emulateMedia({ reducedMotion: 'reduce' });
  await page.setViewportSize({ width: 390, height: 844 });
  await page.screenshot({ path: 'evidence/node-barriers/mobile.png', fullPage: true });
  await page.locator('section').first().focus();
  await page.keyboard.press('Enter');
  await page.waitForFunction(
    () => !window.barrierPreview[0].scene.getObjectByName('node-barrier:preview'),
  );
  await page.setViewportSize({ width: 900, height: 1000 });
  await page.goto('http://127.0.0.1:5186/node-barriers?biome=snow');
  await page.waitForFunction(() => window.barrierPreviewReady === true);
  await page.screenshot({ path: 'evidence/node-barriers/snow.png', fullPage: true });
  assert.deepEqual(errors, []);
  process.stdout.write(`${JSON.stringify({ covers, errors }, null, 2)}\n`);
} finally {
  await browser.close();
}
