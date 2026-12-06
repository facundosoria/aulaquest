import manifest from '../../../../../../assets/theoretical-challenges/arcade/lava/curtain/manifest.json';

export const LAVA_CURTAIN_ART = 'assets/theoretical-challenges/arcade/lava/curtain';
export const LAVA_CURTAIN_FILES = manifest.files;
const REVEAL_START_MS = manifest.reveal_starts_at_ms;
const EXIT_SPEED = 2;
export const LAVA_CURTAIN_DURATION_MS =
  REVEAL_START_MS + (manifest.uncover_complete_at_ms - REVEAL_START_MS) / EXIT_SPEED;

/** Preserve the entrance; speed up the downward exit and omit the transparent tail. */
export const lavaCurtainSourceTime = (elapsed: number): number =>
  elapsed <= REVEAL_START_MS ? elapsed : REVEAL_START_MS + (elapsed - REVEAL_START_MS) * EXIT_SPEED;
export const LAVA_CURTAIN_COVERED_MS = manifest.result_panel_ready_at_ms;
export const LAVA_CURTAIN_SOURCES = LAVA_CURTAIN_FILES.map(
  file => `${LAVA_CURTAIN_ART}/${file.path}`,
);

/** Use elapsed wall time so a slow device never accumulates a backlog of frames. */
export const lavaCurtainFrameAt = (elapsed: number): number =>
  Math.max(
    0,
    Math.min(manifest.total_frames - 1, Math.floor((elapsed * manifest.frame_rate_fps) / 1000)),
  );
