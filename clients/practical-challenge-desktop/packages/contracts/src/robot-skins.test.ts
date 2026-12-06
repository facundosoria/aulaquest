import { describe, expect, it } from 'vitest';
import {
  DEFAULT_ROBOT_SKIN,
  ROBOT_SKIN_IDS,
  isRobotSkinId,
  parseEquippedRobotSkin,
  parseRobotSkins,
  robotSkinPath,
  robotSkinRequestToWire,
  robotSkinsPath,
} from './robot-skins';

describe('robot skins contract', () => {
  it('routes both calls under the session, through Practical', () => {
    expect(robotSkinsPath('a b')).toBe(
      '/api/practical-challenge/assessment/sessions/a%20b/robot-skins',
    );
    expect(robotSkinPath('s1')).toBe('/api/practical-challenge/assessment/sessions/s1/robot-skin');
  });

  it('knows the four skins and nothing else', () => {
    expect(ROBOT_SKIN_IDS).toEqual([
      'ROBOT_SKIN_BLUE',
      'ROBOT_SKIN_RED',
      'ROBOT_SKIN_SILVER',
      'ROBOT_SKIN_GOLD',
    ]);
    expect(isRobotSkinId('ROBOT_SKIN_GOLD')).toBe(true);
    for (const bad of ['robot_skin_gold', 'ROBOT_SKIN_PINK', '', 3, null, undefined])
      expect(isRobotSkinId(bad)).toBe(false);
  });

  it('parses the read, dropping unknown, repeated and blue ids from owned', () => {
    expect(
      parseRobotSkins({
        equipped: 'ROBOT_SKIN_SILVER',
        owned: ['ROBOT_SKIN_SILVER', 'ROBOT_SKIN_SILVER', 'ROBOT_SKIN_BLUE', 'x', 4],
        default: 'ROBOT_SKIN_BLUE',
        extra: true,
      }),
    ).toEqual({
      equipped: 'ROBOT_SKIN_SILVER',
      owned: ['ROBOT_SKIN_SILVER'],
      default: DEFAULT_ROBOT_SKIN,
    });
  });

  it('is tolerant: missing or unknown fields give blue and nothing owned', () => {
    const blank = { equipped: DEFAULT_ROBOT_SKIN, owned: [], default: DEFAULT_ROBOT_SKIN };
    expect(parseRobotSkins({})).toEqual(blank);
    expect(parseRobotSkins({ equipped: 'nope', owned: 'nope' })).toEqual(blank);
    expect(parseRobotSkins(null)).toBeUndefined();
    expect(parseRobotSkins('x')).toBeUndefined();
  });

  it('parses the confirmation of an equip and writes its body', () => {
    expect(parseEquippedRobotSkin({ equipped: 'ROBOT_SKIN_RED' })).toBe('ROBOT_SKIN_RED');
    expect(parseEquippedRobotSkin({ equipped: 'nope' })).toBeUndefined();
    expect(parseEquippedRobotSkin({})).toBeUndefined();
    expect(robotSkinRequestToWire('ROBOT_SKIN_GOLD')).toEqual({ skin_id: 'ROBOT_SKIN_GOLD' });
  });
});
