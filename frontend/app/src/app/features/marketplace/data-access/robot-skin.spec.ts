import { describe, expect, it } from 'vitest';

import {
  ROBOT_SKIN_PALETTES,
  bodyGradientStops,
  mixHex,
  robotSkinIdOf,
  withoutRobotSkins,
} from './robot-skin';

describe('robot-skin', () => {
  it('knows the canonical ids and rejects anything else', () => {
    expect(robotSkinIdOf('ROBOT_SKIN_RED')).toBe('ROBOT_SKIN_RED');
    expect(robotSkinIdOf('ROBOT_SKIN_PURPLE')).toBeNull();
    expect(robotSkinIdOf(null)).toBeNull();
  });

  it('keeps the contract palettes, silver and gold metallic', () => {
    expect(ROBOT_SKIN_PALETTES.ROBOT_SKIN_RED.body).toBe('#E24B4A');
    expect(ROBOT_SKIN_PALETTES.ROBOT_SKIN_SILVER.body).toBe('#B8C0CC');
    expect(ROBOT_SKIN_PALETTES.ROBOT_SKIN_GOLD.body).toBe('#E8B73B');
    expect(ROBOT_SKIN_PALETTES.ROBOT_SKIN_GOLD.highlight).toBe('#FFF3C4');
    expect(ROBOT_SKIN_PALETTES.ROBOT_SKIN_RED.finish).toBe('flat');
    expect(ROBOT_SKIN_PALETTES.ROBOT_SKIN_SILVER.finish).toBe('metallic');
    expect(ROBOT_SKIN_PALETTES.ROBOT_SKIN_GOLD.finish).toBe('metallic');
  });

  it('mixes two colours', () => {
    expect(mixHex('#000000', '#FFFFFF', 0.5)).toBe('#808080');
    expect(mixHex('#102030', '#FFFFFF', 0)).toBe('#102030');
  });

  it('gives the metallic finish more stops than the flat one', () => {
    expect(bodyGradientStops(ROBOT_SKIN_PALETTES.ROBOT_SKIN_GOLD).length).toBe(5);
    expect(bodyGradientStops(ROBOT_SKIN_PALETTES.ROBOT_SKIN_RED).length).toBe(3);
  });

  it('leaves skins out of the publishable templates', () => {
    const templates = [{ itemType: 'SHIELD' }, { itemType: 'ROBOT_SKIN' }];
    expect(withoutRobotSkins(templates)).toEqual([{ itemType: 'SHIELD' }]);
  });
});
