export const SPHINX_ART = 'assets/theoretical-challenges/arcade/pyramids/sphinx-event';
export const SPHINX_DURATION_MS = 3500;

/** Shared finale geometry keeps the real player outside the sphinx before entering it. */
export function sphinxLayout(
  sceneWidth: number,
  sceneHeight: number,
  petSize: number,
): { width: number; entryX: number; standX: number } {
  const width = Math.min(sceneHeight * 0.8, sceneWidth * 0.72);
  const entryX = Math.min(sceneWidth * 0.2, petSize * 0.85);
  return { width, entryX, standX: entryX - width * 0.4 - petSize / 2 - 12 };
}

const progress = (time: number, from: number, to: number): number =>
  Math.max(0, Math.min(1, (time - from) / (to - from)));

/** Visual states only; successful submission is a prerequisite supplied by the walkway. */
export const sphinxFrame = (
  ms: number,
): {
  phase:
    | 'MUMMIES_APPROACH'
    | 'SPHINX_OPENING'
    | 'PLAYER_ESCAPE'
    | 'SPHINX_CLOSING'
    | 'MUMMIES_BLOCKED'
    | 'DONE';
  open: boolean;
  escape: number;
  shake: number;
  dust: number;
  portalDust: boolean;
} => ({
  phase:
    ms < 800
      ? 'MUMMIES_APPROACH'
      : ms < 1300
        ? 'SPHINX_OPENING'
        : ms < 2100
          ? 'PLAYER_ESCAPE'
          : ms < 2800
            ? 'SPHINX_CLOSING'
            : ms < SPHINX_DURATION_MS
              ? 'MUMMIES_BLOCKED'
              : 'DONE',
  open: ms >= 1000 && ms < 2700,
  escape: progress(ms, 1300, 2100),
  shake: (ms >= 800 && ms < 1300) || (ms >= 2600 && ms < 2800) ? Math.sin(ms / 35) : 0,
  dust: Math.floor(ms / 110) % 6,
  portalDust: (ms >= 800 && ms < 1300) || (ms >= 2600 && ms < 2900),
});

export const mummyProgress = (ms: number, index: number): number => progress(ms, index * 120, 2600);
