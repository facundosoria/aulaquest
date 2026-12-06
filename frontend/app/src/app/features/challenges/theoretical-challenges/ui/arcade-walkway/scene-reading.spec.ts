import { ARCADE_SCENES } from './arcade-scenes';
import { contrastRatio, READING_CONTRAST, readingSurface } from './scene-reading';
import { MEDIEVAL_SCENE } from './scenes/castle';
import { WILD_WEST_SCENE } from './scenes/wild-west';

/** Every scene with a sign, the wired ones and the two whose art stays on disk. */
const SCENES = [...Object.values(ARCADE_SCENES), MEDIEVAL_SCENE, WILD_WEST_SCENE];

describe('readingSurface', () => {
  it('reaches the reading contrast in every scene, on the paper and its ink', () => {
    expect(SCENES.length).toBeGreaterThanOrEqual(12);
    const below = SCENES.filter(scene => {
      const { paper, ink } = readingSurface(scene.sign);
      return contrastRatio(paper, ink) < READING_CONTRAST;
    }).map(scene => `${scene.sign.board} / ${scene.sign.ink}`);

    expect(below).toEqual([]);
  });

  it('keeps the scene color when it already reads well, and darkens a mid tone with light ink', () => {
    const dark = readingSurface({ board: '#0e1430', ink: '#e9eeff' });
    const mid = readingSurface({ board: '#ae7764', ink: '#fff1d6' });

    expect(dark).toEqual({ paper: '#0e1430', ink: '#e9eeff' });
    expect(mid.paper).not.toBe('#ae7764');
    expect(mid.ink).toBe('#fff1d6');
  });

  it('falls back to the extreme opposite of the ink when no mix reaches the contrast', () => {
    const { paper, ink } = readingSurface({ board: '#808080', ink: '#888888' });

    expect(contrastRatio(paper, ink)).toBeGreaterThanOrEqual(READING_CONTRAST);
  });
});

describe('contrastRatio', () => {
  it('is 21 for black on white and 1 for the same color', () => {
    expect(contrastRatio('#000000', '#ffffff')).toBeCloseTo(21, 5);
    expect(contrastRatio('#336699', '#336699')).toBeCloseTo(1, 5);
  });
});
