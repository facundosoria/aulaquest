import { describe, expect, it } from 'vitest';
import { loginToCodeServer, type FetchLike } from './code-server-login';

const reply =
  (status: number, cookies: string[]): FetchLike =>
  () =>
    Promise.resolve({ status, headers: { getSetCookie: () => cookies } });

describe('loginToCodeServer', () => {
  it('posts the secret as a form to the loopback login and returns the session cookie', async () => {
    let seen: { url: string; init: Parameters<FetchLike>[1] } | undefined;
    const fetchImpl: FetchLike = (url, init) => {
      seen = { url, init };
      return reply(302, [
        'other=1; Path=/',
        'code-server-session=%24argon2i%24abc%3D; Path=/; HttpOnly; SameSite=Lax',
      ])(url, init);
    };
    const cookie = await loginToCodeServer('http://127.0.0.1:8443/', 'p@ss word&x', fetchImpl);

    expect(cookie).toEqual({ name: 'code-server-session', value: '%24argon2i%24abc%3D' });
    expect(seen?.url).toBe('http://127.0.0.1:8443/login');
    expect(seen?.init).toMatchObject({ method: 'POST', redirect: 'manual' });
    expect(seen?.init.body).toBe('password=p%40ss+word%26x');
  });

  it('rejects a wrong secret (no cookie) without echoing it', async () => {
    const error = await loginToCodeServer(
      'http://127.0.0.1:8443/',
      'top-secret',
      reply(200, []),
    ).then(
      () => undefined,
      (e: unknown) => e,
    );
    expect(error).toMatchObject({ code: 'denied' });
    expect((error as Error).message).not.toContain('top-secret');
  });

  it('refuses any host that is not loopback', async () => {
    await expect(
      loginToCodeServer('http://example.com:8443/', 's', reply(302, [])),
    ).rejects.toMatchObject({ code: 'denied' });
  });

  it('reports an editor that does not answer', async () => {
    const down: FetchLike = () => Promise.reject(new Error('ECONNREFUSED'));
    await expect(loginToCodeServer('http://localhost:8443/', 's', down)).rejects.toMatchObject({
      code: 'unavailable',
    });
  });
});
