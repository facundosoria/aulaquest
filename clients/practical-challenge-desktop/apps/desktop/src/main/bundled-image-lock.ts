import { parseImageLock } from './image-lock';
import lock from '../../packaging/images.lock.json';

/**
 * The image lockfile compiled into the main bundle, parsed once. Importing the JSON makes it part of
 * the bundle (and so of `app.asar`, which asar integrity covers): there is no file to swap next to the
 * app. A packaged build reads its platform images from here (see `adapters/image-sources.ts`).
 */
export const bundledImageLock = parseImageLock(lock);
