/** What the scene gives up, in order, when frames take too long. */
export type QualityLevel = 'high' | 'medium' | 'low';

/** Shadow map side per level; 0 turns the shadows off. */
export const SHADOW_MAP_SIZE: Record<QualityLevel, number> = { high: 2048, medium: 1024, low: 0 };

export const MAX_PIXEL_RATIO = 2;
export const MIN_PIXEL_RATIO = 0.6;

const PIXEL_RATIO_STEP = 0.15;
const SLOW_FRAME_MS = 30;
const SAMPLE_FRAMES = 30;
/** A longer frame is a hidden tab or a pause, not a slow scene: it says nothing about speed. */
const IGNORED_FRAME_MS = 250;

/** Pixel ratio the scene starts with: the screen's, capped, since the fill rate is the cost. */
export function startingPixelRatio(devicePixelRatio: number): number {
  return Math.min(Math.max(devicePixelRatio, MIN_PIXEL_RATIO), MAX_PIXEL_RATIO);
}

/**
 * Watches the frame times and lowers the quality a notch when 30 frames average over 30 ms:
 * first the resolution, down to 0.6x, then the shadows. It never raises it back, so a machine
 * that struggled once does not flicker between levels.
 */
export class AdaptiveQuality {
  pixelRatio: number;
  level: QualityLevel = 'high';

  private totalMs = 0;
  private frames = 0;

  constructor(devicePixelRatio: number) {
    this.pixelRatio = startingPixelRatio(devicePixelRatio);
  }

  /** Feeds the time of one frame; true when the quality dropped and must be applied. */
  sample(frameMs: number): boolean {
    if (frameMs >= IGNORED_FRAME_MS) return false;
    this.totalMs += frameMs;
    this.frames += 1;
    if (this.frames < SAMPLE_FRAMES) return false;
    const slow = this.totalMs / this.frames > SLOW_FRAME_MS;
    this.reset();
    if (!slow) return false;
    if (this.pixelRatio > MIN_PIXEL_RATIO) {
      this.pixelRatio = Math.max(MIN_PIXEL_RATIO, this.pixelRatio - PIXEL_RATIO_STEP);
      return true;
    }
    if (this.level === 'high') {
      this.level = 'medium';
      return true;
    }
    if (this.level === 'medium') {
      this.level = 'low';
      return true;
    }
    return false;
  }

  /** Forgets the frames measured so far, e.g. after the scene was paused. */
  reset(): void {
    this.totalMs = 0;
    this.frames = 0;
  }
}
