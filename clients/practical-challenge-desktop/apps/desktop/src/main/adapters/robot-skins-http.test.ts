import { describe, expect, it, vi } from 'vitest';
import { createHttpRobotSkins } from './robot-skins-http';

const SESSION = '4f2c1a9e-0000-4000-8000-000000000001';

const json = (status: number, body: unknown): Response =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });

function setup(answer: () => Response | Promise<Response>, token: string | null = 'tok') {
  const fetchFn = vi.fn<typeof fetch>(() => Promise.resolve(answer()));
  const api = createHttpRobotSkins({
    baseUrl: 'https://gw.test',
    token: () => Promise.resolve(token ?? undefined),
    fetch: fetchFn,
    newRequestId: () => 'req-1',
  });
  return { api, fetchFn };
}

describe('robot skins over HTTP', () => {
  it('reads the skins with the session token and normalizes them', async () => {
    const { api, fetchFn } = setup(() =>
      json(200, {
        equipped: 'ROBOT_SKIN_RED',
        owned: ['ROBOT_SKIN_RED', 'ROBOT_SKIN_X'],
        default: 'ROBOT_SKIN_BLUE',
      }),
    );
    await expect(api.get(SESSION)).resolves.toEqual({
      equipped: 'ROBOT_SKIN_RED',
      owned: ['ROBOT_SKIN_RED'],
      default: 'ROBOT_SKIN_BLUE',
    });
    const [url, init] = fetchFn.mock.calls[0] ?? [];
    expect(url).toBe(
      `https://gw.test/api/practical-challenge/assessment/sessions/${SESSION}/robot-skins`,
    );
    expect(init).toMatchObject({ method: 'GET', redirect: 'error' });
    expect((init?.headers as Record<string, string>)['Authorization']).toBe('Bearer tok');
  });

  it('falls back to blue and no owned skins on a partial answer', async () => {
    const { api } = setup(() => json(200, {}));
    await expect(api.get(SESSION)).resolves.toEqual({
      equipped: 'ROBOT_SKIN_BLUE',
      owned: [],
      default: 'ROBOT_SKIN_BLUE',
    });
  });

  it.each([503, 500, 401, 404])('is unavailable on a %s read', async (status) => {
    const { api } = setup(() => json(status, { title: 'secret upstream text' }));
    await expect(api.get(SESSION)).rejects.toMatchObject({ code: 'unavailable' });
  });

  it('is unavailable when the platform does not answer or answers nonsense', async () => {
    const down = createHttpRobotSkins({
      baseUrl: 'https://gw.test',
      token: () => Promise.resolve('tok'),
      fetch: vi.fn<typeof fetch>(() => Promise.reject(new Error('ECONNREFUSED'))),
    });
    await expect(down.get(SESSION)).rejects.toMatchObject({ code: 'unavailable' });
    const { api } = setup(() => new Response('<html>', { status: 200 }));
    await expect(api.get(SESSION)).rejects.toMatchObject({ code: 'unavailable' });
  });

  it('does not call the platform without a live session token', async () => {
    const { api, fetchFn } = setup(() => json(200, {}), null);
    await expect(api.get(SESSION)).rejects.toMatchObject({ code: 'session-ended' });
    expect(fetchFn).not.toHaveBeenCalled();
  });

  it('equips with the skin_id body and returns the confirmed skin', async () => {
    const { api, fetchFn } = setup(() => json(200, { equipped: 'ROBOT_SKIN_GOLD' }));
    await expect(api.equip(SESSION, 'ROBOT_SKIN_GOLD')).resolves.toBe('ROBOT_SKIN_GOLD');
    const [url, init] = fetchFn.mock.calls[0] ?? [];
    expect(url).toBe(
      `https://gw.test/api/practical-challenge/assessment/sessions/${SESSION}/robot-skin`,
    );
    expect(init).toMatchObject({ method: 'PUT', body: '{"skin_id":"ROBOT_SKIN_GOLD"}' });
  });

  it('words a 403 robot-skin-not-owned as not-owned and any other 403 as unavailable', async () => {
    const owned = setup(() => json(403, { code: 'robot-skin-not-owned' }));
    await expect(owned.api.equip(SESSION, 'ROBOT_SKIN_GOLD')).rejects.toMatchObject({
      code: 'not-owned',
    });
    const other = setup(() => json(403, { code: 'access-denied' }));
    await expect(other.api.equip(SESSION, 'ROBOT_SKIN_GOLD')).rejects.toMatchObject({
      code: 'unavailable',
    });
  });

  it('tells not-owned from the body Practical really sends (code, type and detail)', async () => {
    // The literal Problem Details of RobotSkinExceptionHandler: both members, plus the usual envelope.
    const real = {
      timestamp: '2026-11-22T19:00:00Z',
      status: 403,
      error: 'Forbidden',
      title: 'Forbidden',
      code: 'robot-skin-not-owned',
      type: 'https://tpi.utn.frc/errors/robot-skin-not-owned',
      detail: 'The student does not own that skin',
      message: 'The student does not own that skin',
    };
    await expect(
      setup(() => json(403, real)).api.equip(SESSION, 'ROBOT_SKIN_GOLD'),
    ).rejects.toMatchObject({ code: 'not-owned' });
  });

  it('still reads not-owned from the type of a Practical that does not send the code yet', async () => {
    const withoutCode = {
      status: 403,
      type: 'https://tpi.utn.frc/errors/robot-skin-not-owned',
      detail: 'The student does not own that skin',
    };
    await expect(
      setup(() => json(403, withoutCode)).api.equip(SESSION, 'ROBOT_SKIN_GOLD'),
    ).rejects.toMatchObject({ code: 'not-owned' });
    const other = { status: 403, type: 'https://tpi.utn.frc/errors/access-denied' };
    await expect(
      setup(() => json(403, other)).api.equip(SESSION, 'ROBOT_SKIN_GOLD'),
    ).rejects.toMatchObject({ code: 'unavailable' });
  });

  it('maps 400 to invalid and 503 or an unreadable answer to unavailable', async () => {
    await expect(
      setup(() => json(400, {})).api.equip(SESSION, 'ROBOT_SKIN_RED'),
    ).rejects.toMatchObject({
      code: 'invalid',
    });
    await expect(
      setup(() => json(503, {})).api.equip(SESSION, 'ROBOT_SKIN_RED'),
    ).rejects.toMatchObject({
      code: 'unavailable',
    });
    await expect(
      setup(() => json(200, { equipped: 'nope' })).api.equip(SESSION, 'ROBOT_SKIN_RED'),
    ).rejects.toMatchObject({ code: 'unavailable' });
  });
});
