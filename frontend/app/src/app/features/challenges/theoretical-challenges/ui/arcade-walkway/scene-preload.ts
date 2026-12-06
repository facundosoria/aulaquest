import { ART, SceneArt } from './scene-types';

const IMAGE_FILE = /\.(png|jpe?g|svg|webp)$/i;

/**
 * Frames and panels that the walkway draws with CSS (`border-image` or `background`), so the scene
 * definition does not list them. Keyed by the scene's `key`; the paths match the stylesheets.
 */
const SCENE_FRAME_ART: Readonly<Partial<Record<string, readonly string[]>>> = {
  // arcade-meadow-frame and the meadow's dialog title and avatar (arcade-question-ribbon and
  // arcade-question-portrait; the signs' titles in arcade-sign-title).
  MEADOW: [
    `${ART}/cliffs/panels-v5/meadow-frame.png`,
    `${ART}/cliffs/panels-v4/ui/frame/title_left.png`,
    `${ART}/cliffs/panels-v4/ui/frame/title_center.png`,
    `${ART}/cliffs/panels-v4/ui/frame/title_right.png`,
    `${ART}/cliffs/panels-v4/ui/frame/avatar_frame.png`,
  ],
  // arcade-space-frame.
  SPACE: [`${ART}/space/panels-v2/orbital-frame.png`],
  // arcade-pirate-frame: the corners, edges, panel and decorations of the frame.
  PIRATE_ISLAND: [
    `${ART}/pirate-island/panels-v8/ui/frame/inner_panel_bg.png`,
    `${ART}/pirate-island/panels-v8/ui/frame/corner_top_left.png`,
    `${ART}/pirate-island/panels-v8/ui/frame/corner_top_right.png`,
    `${ART}/pirate-island/panels-v8/ui/frame/corner_bottom_left.png`,
    `${ART}/pirate-island/panels-v8/ui/frame/corner_bottom_right.png`,
    `${ART}/pirate-island/panels-v8/ui/frame/edge_top.png`,
    `${ART}/pirate-island/panels-v8/ui/frame/edge_bottom.png`,
    `${ART}/pirate-island/panels-v8/ui/frame/edge_left.png`,
    `${ART}/pirate-island/panels-v8/ui/frame/edge_right.png`,
    `${ART}/pirate-island/panels-v8/ui/decorations/wheel_top.png`,
    `${ART}/pirate-island/panels-v8/ui/decorations/foliage_left.png`,
    `${ART}/pirate-island/panels-v8/ui/decorations/foliage_right.png`,
    `${ART}/pirate-island/panels-v8/ui/decorations/rope_top_left.png`,
    `${ART}/pirate-island/panels-v8/ui/decorations/flag_right.png`,
    `${ART}/pirate-island/panels-v8/ui/decorations/lantern_left.png`,
    `${ART}/pirate-island/panels-v8/ui/decorations/lantern_right.png`,
    `${ART}/pirate-island/panels-v8/ui/decorations/map_bottom.png`,
  ],
  // The question panel's footer over the shrine, in walkway.
  JAPAN: [`${ART}/japan/shrine/ui/question_panel_no_skip.png`],
  // The portrait frames of the dialogs.
  CYBERPUNK: [`${ART}/cyberpunk/panels/portrait-frame.png`],
  SNOW: [`${ART}/snow/panels/portrait-frame.png`],
};

/** Adds every image path found in `value`, at any depth, to `urls`. */
const collectImages = (value: unknown, urls: Set<string>): void => {
  if (typeof value === 'string') {
    if (IMAGE_FILE.test(value)) urls.add(value);
  } else if (Array.isArray(value)) {
    value.forEach(item => collectImages(item, urls));
  } else if (value !== null && typeof value === 'object') {
    Object.values(value).forEach(item => collectImages(item, urls));
  }
};

/**
 * The images a scene draws on its first frame: its layers, signs, props, terrain, finale and
 * characters (the scene's definition), plus the frames the stylesheets draw for it. Without
 * duplicates.
 * @param scene the art of the scene (see `sceneArt`)
 * @returns the image paths, as the stylesheets and the definition write them
 */
export const sceneArtUrls = (scene: SceneArt): string[] => {
  const urls = new Set<string>();
  collectImages(scene, urls);
  SCENE_FRAME_ART[scene.key]?.forEach(url => urls.add(url));
  return [...urls];
};

/** Resolves when the image is decoded, or failed; it never rejects. */
const loadImage = (url: string): Promise<void> => {
  try {
    const image = new Image();
    image.src = url;
    if (typeof image.decode === 'function') {
      return image.decode().then(
        () => undefined,
        () => undefined,
      );
    }
    return new Promise<void>(resolve => {
      image.onload = (): void => resolve();
      image.onerror = (): void => resolve();
    });
  } catch {
    return Promise.resolve();
  }
};

/**
 * Downloads and decodes the images before the walkway draws them, so they do not show up one by one
 * after the scene. It resolves when all of them are ready or when `timeoutMs` passes, and never
 * rejects: one image that fails does not hold the scene. Without `Image` (SSR, tests) it resolves at once.
 * @param urls the image paths to load
 * @param timeoutMs the longest wait, in ms
 */
export const preloadImages = (urls: readonly string[], timeoutMs: number): Promise<void> => {
  if (typeof Image === 'undefined' || urls.length === 0) return Promise.resolve();
  const loads = Promise.all(urls.map(loadImage));
  return new Promise<void>(resolve => {
    const timer = setTimeout(resolve, timeoutMs);
    void loads.then(() => {
      clearTimeout(timer);
      resolve();
    });
  });
};
