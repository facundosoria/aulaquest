import { describe, expect, it, vi } from 'vitest';
import {
  RobotSkinsError,
  createRobotSkinsController,
  parseRobotSkinsRequest,
  type RobotSkinsApi,
} from './robot-skins-controller';

const view = {
  equipped: 'ROBOT_SKIN_BLUE',
  owned: ['ROBOT_SKIN_GOLD'],
  default: 'ROBOT_SKIN_BLUE',
} as const;

function api() {
  const get = vi.fn<RobotSkinsApi['get']>(() => Promise.resolve(view));
  const equip = vi.fn<RobotSkinsApi['equip']>((_session, skin) => Promise.resolve(skin));
  return { get, equip };
}

describe('robot skins request validation', () => {
  it('accepts get and equip with a known skin', () => {
    expect(parseRobotSkinsRequest({ action: 'get' })).toEqual({ action: 'get' });
    expect(parseRobotSkinsRequest({ action: 'equip', skinId: 'ROBOT_SKIN_RED' })).toEqual({
      action: 'equip',
      skinId: 'ROBOT_SKIN_RED',
    });
  });

  it.each([
    null,
    'get',
    [],
    {},
    { action: 'delete' },
    { action: 'get', skinId: 'ROBOT_SKIN_RED' },
    { action: 'get', studentId: 'x' },
    { action: 'equip' },
    { action: 'equip', skinId: 'ROBOT_SKIN_PINK' },
    { action: 'equip', skinId: 'ROBOT_SKIN_RED', sessionId: 'other' },
  ])('refuses %j', (request) => {
    expect(() => parseRobotSkinsRequest(request)).toThrow(RobotSkinsError);
  });
});

describe('robot skins controller', () => {
  it('reads the skins of the session the bridge belongs to', async () => {
    const port = api();
    await expect(
      createRobotSkinsController({ api: port }).handle('s1', { action: 'get' }),
    ).resolves.toEqual(view);
    expect(port.get).toHaveBeenCalledWith('s1');
  });

  it('equips and answers with the skin that platform confirmed', async () => {
    const port = api();
    const answer = await createRobotSkinsController({ api: port }).handle('s1', {
      action: 'equip',
      skinId: 'ROBOT_SKIN_GOLD',
    });
    expect(answer).toEqual({ equipped: 'ROBOT_SKIN_GOLD' });
    expect(port.equip).toHaveBeenCalledWith('s1', 'ROBOT_SKIN_GOLD');
  });

  it('does not reach the platform with an invalid request', async () => {
    const port = api();
    await expect(
      createRobotSkinsController({ api: port }).handle('s1', { action: 'equip', skinId: 'x' }),
    ).rejects.toMatchObject({ code: 'invalid' });
    expect(port.equip).not.toHaveBeenCalled();
  });
});
