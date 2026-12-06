import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { sceneArt } from './arcade-scenes';
import { preloadImages, sceneArtUrls } from './scene-preload';
import { MEADOW_SCENE } from './scenes/cliffs';
import { LAVA_SCENE } from './scenes/lava';

/** An `Image` that the test finishes by hand: `load()` or `fail()`. */
class FakeImage {
  static instances: FakeImage[] = [];
  src = '';
  onload: (() => void) | null = null;
  onerror: (() => void) | null = null;

  constructor() {
    FakeImage.instances.push(this);
  }

  load(): void {
    this.onload?.();
  }

  fail(): void {
    this.onerror?.();
  }
}

describe('sceneArtUrls', () => {
  it('lists the layers, the signs and the frame of the default scene, without duplicates', () => {
    const urls = sceneArtUrls(MEADOW_SCENE);

    for (const layer of MEADOW_SCENE.layers) expect(urls).toContain(layer.image);
    expect(urls).toContain(MEADOW_SCENE.sign.art!.board);
    expect(urls).toContain(MEADOW_SCENE.sign.art!.ribbon);
    expect(urls).toContain(
      'assets/theoretical-challenges/arcade/cliffs/panels-v5/meadow-frame.png',
    );
    expect(new Set(urls).size).toBe(urls.length);
  });

  it('includes the characters and the player sprites', () => {
    const urls = sceneArtUrls(MEADOW_SCENE);

    expect(urls).toContain(MEADOW_SCENE.player.idle.image);
    expect(urls).toContain(MEADOW_SCENE.player.walk.image);
    expect(urls).toContain(MEADOW_SCENE.characters[0].idle.image);
  });

  it('does not list the frame of the meadow in another scene', () => {
    const urls = sceneArtUrls(LAVA_SCENE);

    expect(urls.some(url => url.includes('meadow-frame'))).toBe(false);
    expect(urls.length).toBeGreaterThan(0);
  });

  it('lists only image files', () => {
    const urls = sceneArtUrls(sceneArt('MEADOW'));

    expect(urls.every(url => /\.(png|jpe?g|svg|webp)$/i.test(url))).toBe(true);
  });
});

describe('preloadImages', () => {
  beforeEach(() => {
    FakeImage.instances = [];
    vi.stubGlobal('Image', FakeImage);
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('resolves once every image has loaded', async () => {
    const done = preloadImages(['a.png', 'b.png'], 4000);
    FakeImage.instances.forEach(image => image.load());

    await done;
    expect(FakeImage.instances.map(image => image.src)).toEqual(['a.png', 'b.png']);
  });

  it('resolves at the timeout when an image never loads', async () => {
    let settled = false;
    const done = preloadImages(['a.png', 'b.png'], 4000).then(() => {
      settled = true;
    });
    FakeImage.instances[0].load();

    vi.advanceTimersByTime(3999);
    await Promise.resolve();
    expect(settled).toBe(false);

    vi.advanceTimersByTime(1);
    await done;
    expect(settled).toBe(true);
  });

  it('does not reject when an image fails', async () => {
    const done = preloadImages(['a.png', 'b.png'], 4000);
    FakeImage.instances[0].fail();
    FakeImage.instances[1].load();

    await done;
  });

  it('resolves at once when there are no images', async () => {
    await preloadImages([], 4000);
    expect(FakeImage.instances.length).toBe(0);
  });

  it('resolves at once without an Image global (SSR)', async () => {
    vi.stubGlobal('Image', undefined);

    await preloadImages(['a.png'], 4000);
    expect(FakeImage.instances.length).toBe(0);
  });
});
