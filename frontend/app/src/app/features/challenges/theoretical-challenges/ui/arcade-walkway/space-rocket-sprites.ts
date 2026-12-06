import metadata from '../../../../../../assets/theoretical-challenges/arcade/space/rocket-finale/pixel-v2/manifest.json';

export const SPACE_PIXEL_ART = 'assets/theoretical-challenges/arcade/space/rocket-finale/pixel-v2';
export const SPACE_PIXEL_SOURCES = Object.values(metadata.sprites).map(
  sprite => `${SPACE_PIXEL_ART}/${sprite.file}`,
);
export type SpacePixelSprite = keyof typeof metadata.sprites;
export const ROCKET_BODY_HEIGHT = 288;
export const ASTRONAUT_BODY_HEIGHT = 97;

/** Normalize source canvases to measured soles rather than scaling transparent margins. */
export function spaceSpriteStyle(
  key: SpacePixelSprite,
  logicalHeight: number,
  scale: number,
  originY = 0,
): Record<string, string> {
  const sprite = metadata.sprites[key];
  const ratio = (logicalHeight * scale) / sprite.opaqueHeight;
  return {
    'transform-origin': `${(sprite.pivotX / sprite.width) * 100}% ${(sprite.groundY / sprite.height) * 100}%`,
    width: `${sprite.width * ratio}px`,
    left: `${-sprite.pivotX * ratio}px`,
    bottom: `${-originY - (sprite.height - sprite.groundY) * ratio}px`,
  };
}
