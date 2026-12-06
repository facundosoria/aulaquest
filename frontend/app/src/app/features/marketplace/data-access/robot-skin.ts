/**
 * IDE robot skins: the canonical ids shared between services and the palette of each one.
 *
 * The palette values are the same ones the Desktop uses to draw the IDE robot
 * (`agent/workbench-overlay/robot-art.mjs` and its skins table in the Desktop repo,
 * tpi-practical-challenge-desktop). If a colour is tuned there, tune it here too.
 */

/** Skin ids that travel between services. Blue is the free one: it is not a shop item. */
export const ROBOT_SKIN_IDS = [
  'ROBOT_SKIN_BLUE',
  'ROBOT_SKIN_RED',
  'ROBOT_SKIN_SILVER',
  'ROBOT_SKIN_GOLD',
] as const;

export type RobotSkinId = (typeof ROBOT_SKIN_IDS)[number];

/** Free default skin: never sold and never listed in the ownership of a student. */
export const DEFAULT_ROBOT_SKIN_ID: RobotSkinId = 'ROBOT_SKIN_BLUE';

/** Colours of the robot shell; the amber antenna and the visor do not change with the skin. */
export interface RobotSkinPalette {
  /** Body and head. */
  readonly body: string;
  /** Arms, base and outlines. */
  readonly dark: string;
  /** Chest panel. */
  readonly panel: string;
  /** Light supporting tone (soft reflections). */
  readonly light: string;
  /** Finish: `metallic` adds a gradient with a shine band and a light sweep on hover. */
  readonly finish: 'flat' | 'metallic';
  /** Shine colour of the metallic finish. */
  readonly highlight: string;
}

export const ROBOT_SKIN_PALETTES: Readonly<Record<RobotSkinId, RobotSkinPalette>> = {
  ROBOT_SKIN_BLUE: {
    body: '#378ADD',
    dark: '#185FA5',
    panel: '#B5D4F4',
    light: '#85B7EB',
    finish: 'flat',
    highlight: '#FFFFFF',
  },
  ROBOT_SKIN_RED: {
    body: '#E24B4A',
    dark: '#A32D2D',
    panel: '#F7C1C1',
    light: '#F09595',
    finish: 'flat',
    highlight: '#FFFFFF',
  },
  ROBOT_SKIN_SILVER: {
    body: '#B8C0CC',
    dark: '#6B7480',
    panel: '#E8ECF1',
    light: '#D5DBE3',
    finish: 'metallic',
    highlight: '#FFFFFF',
  },
  ROBOT_SKIN_GOLD: {
    body: '#E8B73B',
    dark: '#A87A12',
    panel: '#FAE3A0',
    light: '#F2D06B',
    finish: 'metallic',
    highlight: '#FFF3C4',
  },
};

/**
 * Known skin from a backend value.
 * @param value `robot_skin_id` of an offer or an ownership entry
 * @returns the id when it is a canonical one, else `null`
 */
export function robotSkinIdOf(value: unknown): RobotSkinId | null {
  return ROBOT_SKIN_IDS.find(id => id === value) ?? null;
}

/**
 * Mixes two `#rrggbb` colours.
 * @param from starting colour
 * @param to colour it moves towards
 * @param amount 0 keeps `from`, 1 keeps `to`
 * @returns the mixed colour, upper-case `#rrggbb`
 */
export function mixHex(from: string, to: string, amount: number): string {
  const channel = (hex: string, index: number): number =>
    Number.parseInt(hex.slice(1 + index * 2, 3 + index * 2), 16);
  const part = (index: number): string =>
    Math.round(channel(from, index) + (channel(to, index) - channel(from, index)) * amount)
      .toString(16)
      .padStart(2, '0');
  return `#${part(0)}${part(1)}${part(2)}`.toUpperCase();
}

/** One stop of a vertical gradient. */
export interface SkinGradientStop {
  readonly offset: number;
  readonly color: string;
}

/**
 * Body gradient stops: soft for the flat finish; the metallic one adds a bright band on top
 * and a dark one below, like polished sheet metal.
 * @param palette palette of the skin
 * @returns the stops, top to bottom
 */
export function bodyGradientStops(palette: RobotSkinPalette): readonly SkinGradientStop[] {
  const { body, highlight, finish } = palette;
  if (finish === 'metallic') {
    return [
      { offset: 0, color: mixHex(body, highlight, 0.6) },
      { offset: 0.3, color: mixHex(body, highlight, 0.25) },
      { offset: 0.5, color: body },
      { offset: 0.78, color: mixHex(body, '#000000', 0.22) },
      { offset: 1, color: mixHex(body, '#000000', 0.34) },
    ];
  }
  return [
    { offset: 0, color: mixHex(body, '#FFFFFF', 0.28) },
    { offset: 0.42, color: body },
    { offset: 1, color: mixHex(body, '#000000', 0.2) },
  ];
}

/**
 * Templates a professor can publish: skins are set by the platform, so the `ROBOT_SKIN` type is
 * never offered in the publish form.
 * @param templates base templates of the shop
 * @returns the same templates without the skin ones
 */
export function withoutRobotSkins<T extends { readonly itemType: string }>(
  templates: readonly T[],
): T[] {
  return templates.filter(template => template.itemType !== 'ROBOT_SKIN');
}
