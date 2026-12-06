import { afterEach, describe, expect, it } from 'vitest';
import { mockRobotSkins } from '../src/robot-skins';
import { PRIVATE_SESSIONS, http, pairRaw, slugOf, startMock, stopAllMocks } from './support';

afterEach(async () => {
  delete process.env['MOCK_ROBOT_SKINS'];
  await stopAllMocks();
});

describe('MOCK_ROBOT_SKINS', () => {
  it('reads owned and equipped by name', () => {
    expect(mockRobotSkins('owned:red,gold|equipped:red')).toEqual({
      owned: ['ROBOT_SKIN_RED', 'ROBOT_SKIN_GOLD'],
      equipped: 'ROBOT_SKIN_RED',
    });
    expect(mockRobotSkins('equipped:silver')).toEqual({ owned: [], equipped: 'ROBOT_SKIN_SILVER' });
  });

  it('wears blue and owns nothing when unset or unreadable', () => {
    const blank = { owned: [], equipped: 'ROBOT_SKIN_BLUE' };
    expect(mockRobotSkins(undefined)).toEqual(blank);
    expect(mockRobotSkins('owned:pink|equipped:')).toEqual(blank);
    expect(mockRobotSkins('owned:blue,red')).toEqual({
      owned: ['ROBOT_SKIN_RED'],
      equipped: 'ROBOT_SKIN_BLUE',
    });
  });
});

describe('robot skin routes of the mock', () => {
  async function paired() {
    process.env['MOCK_ROBOT_SKINS'] = 'owned:red,gold|equipped:red';
    const mock = await startMock();
    const session = await pairRaw(mock);
    const headers = { Authorization: `Bearer ${session.token}` };
    return { mock, session, headers, path: `${PRIVATE_SESSIONS}/${session.sessionId}` };
  }

  it('answers the skins of the student behind the session token', async () => {
    const { mock, headers, path } = await paired();
    const read = await http(mock, 'GET', `${path}/robot-skins`, { headers });
    expect(read.status).toBe(200);
    expect(read.json).toEqual({
      equipped: 'ROBOT_SKIN_RED',
      owned: ['ROBOT_SKIN_RED', 'ROBOT_SKIN_GOLD'],
      default: 'ROBOT_SKIN_BLUE',
    });
    const anonymous = await http(mock, 'GET', `${path}/robot-skins`);
    expect(anonymous.status).toBe(401);
  });

  it('equips an owned skin and the blue one, and refuses the rest', async () => {
    const { mock, headers, path } = await paired();
    const put = (skin: unknown) =>
      http(mock, 'PUT', `${path}/robot-skin`, { headers, body: { skin_id: skin } });
    expect((await put('ROBOT_SKIN_GOLD')).json).toEqual({ equipped: 'ROBOT_SKIN_GOLD' });
    expect((await http(mock, 'GET', `${path}/robot-skins`, { headers })).json?.['equipped']).toBe(
      'ROBOT_SKIN_GOLD',
    );
    expect((await put('ROBOT_SKIN_BLUE')).status).toBe(200);
    const notOwned = await put('ROBOT_SKIN_SILVER');
    expect(notOwned.status).toBe(403);
    expect(notOwned.json?.['code']).toBe('robot-skin-not-owned');
    expect(slugOf(notOwned)).toBe('robot-skin-not-owned');
    expect((await put('ROBOT_SKIN_PINK')).status).toBe(400);
    expect((await put(undefined)).status).toBe(400);
  });
});
