/**
 * Flujo de autoría del profesor (PROVISIONAL, AUTH MOCK): el adapter HTTP y el caso de uso REALES
 * contra el mock por localhost. El canje entrega el contexto de Motor (el desafío ya está creado) y
 * lo único que hace la app es sincronizar el template. Sin Electron ni Docker.
 */
import { afterEach, describe, expect, it } from 'vitest';
import {
  DEV_AUTHORING_CODE,
  authoringLaunchResponseFromWire,
  authoringLaunchResponseSchema,
} from '@tpi/contracts';
import { createChallengeAuthoring, type PublishProgress } from '@tpi/core';
import { createHttpChallengeApi } from '../../apps/desktop/src/main/adapters/challenge-api-http';
import { fixtures } from '../fixtures';
import { MOCK_AUTHORING_TOKEN } from '../src/server';
import { http, startMock, stopAllMocks } from './support';

afterEach(stopAllMocks);

async function setup() {
  const mock = await startMock();
  const api = createHttpChallengeApi({ baseUrl: mock.baseUrl() });
  const authoring = createChallengeAuthoring({ api, nowMs: () => Date.now() });
  return { mock, api, authoring };
}

const TOKEN = { 'X-Authoring-Token': MOCK_AUTHORING_TOKEN };
const BASE = '/api/practical-challenge';
const CREATE = `${BASE}/challenges`;
const LAUNCH = `${BASE}/public/authoring/sessions`;
const syncOf = (id: string) => `${CREATE}/${id}/template/sync`;

const syncBody = fixtures.templateSyncRequest.valid;
const content = {
  statement: 'Read two integers and print their sum.',
  starterFiles: [{ path: 'Main.java', content: 'public class Main {}\n' }],
  publicCases: [{ name: 'small numbers', input: '1 2', expectedOutput: '3' }],
  privateCases: [{ name: 'negatives', input: '-5 2', expectedOutput: '-3' }],
};

describe('authoring launch (AUTH MOCK): the exchange carries the Motor context', () => {
  it('the dev code is always valid and opens a PROFESSOR session with the challenge of Motor', async () => {
    const t = await setup();
    expect((await t.authoring.launch(DEV_AUTHORING_CODE)).ok).toBe(true);
    expect(t.authoring.session()).toMatchObject({
      role: 'PROFESSOR',
      challenge: {
        challengeId: 'motor-1',
        courseId: 'course-1',
        title: 'Sum of two numbers',
        difficulty: 'BASIC',
        type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
        language: 'JAVA',
        statement: 'Read two integers and print their sum.',
      },
    });
    // Cada canje siembra un desafío nuevo.
    expect((await t.authoring.launch(DEV_AUTHORING_CODE)).ok).toBe(true);
    expect(t.authoring.session()?.challenge.challengeId).toBe('motor-2');
  });

  it('answers the shape of the contract and seeds the challenge as already created', async () => {
    const t = await setup();
    const response = await http(t.mock, 'POST', LAUNCH, {
      body: fixtures.authoringLaunchRequest.valid,
    });
    expect(response.status).toBe(201);
    expect(
      authoringLaunchResponseSchema.safeParse(authoringLaunchResponseFromWire(response.json))
        .success,
    ).toBe(true);
    expect(Object.keys(response.json ?? {}).sort()).toEqual(
      Object.keys(fixtures.authoringLaunchResponse.valid as object).sort(),
    );
    expect(response.json?.['authoring_session_token']).toBe(MOCK_AUTHORING_TOKEN);
    expect(t.mock.challenges().map((c) => c.id)).toEqual(['motor-1']);
  });

  it('a code from the mock works once; the second use is refused', async () => {
    const t = await setup();
    const { code, launchUri } = t.mock.issueAuthoringCode();
    expect(launchUri).toBe(`tpi-assessment://author?code=${code}`);

    expect((await t.authoring.launch(code)).ok).toBe(true);
    expect(await t.authoring.launch(code)).toEqual({
      ok: false,
      error: { reason: 'problem', status: 409, slug: 'authoring-code-used' },
    });
  });

  it('an unknown code is refused and seeds nothing', async () => {
    const t = await setup();
    expect(await t.authoring.launch('ZZZZ-ZZZZ')).toEqual({
      ok: false,
      error: { reason: 'problem', status: 404, slug: 'authoring-code-invalid' },
    });
    expect(t.mock.challenges()).toHaveLength(0);
  });

  it('the control endpoint issues a new code; there is no Motor id endpoint anymore', async () => {
    const t = await setup();
    const response = await http(t.mock, 'POST', '/__mock/authoring-code');
    expect(response.status).toBe(201);
    expect(String(response.json?.['launchUri'])).toMatch(/^tpi-assessment:\/\/author\?code=/);
    expect((await http(t.mock, 'GET', '/__mock/motor-challenge')).status).toBe(404);
  });

  it('refuses a body without a code and a bad contract header', async () => {
    const t = await setup();
    expect((await http(t.mock, 'POST', LAUNCH, { body: {} })).status).toBe(400);
    expect(
      (
        await http(t.mock, 'POST', LAUNCH, {
          body: fixtures.authoringLaunchRequest.valid,
          headers: { 'X-Assessment-Contract': '9.9' },
        })
      ).status,
    ).toBe(400);
  });
});

describe('publish: the app only syncs the template (real client)', () => {
  it('uploads the content to the challenge of the session and returns the commit', async () => {
    const t = await setup();
    await t.authoring.launch(DEV_AUTHORING_CODE);
    const progress: PublishProgress[] = [];

    const result = await t.authoring.publish({ content }, (p) => progress.push(p));

    expect(result.ok).toBe(true);
    const value = result.ok ? result.value : undefined;
    expect(value?.challengeId).toBe('motor-1');
    expect(value?.sync.commitSha).toMatch(/^[0-9a-f]{40}$/);
    expect(value?.sync.branch).toBe('challenge/motor-1');
    expect(value?.summary).toEqual({ files: 4, starterFiles: 1, publicCases: 1, privateCases: 1 });
    expect(progress).toEqual([{ step: 'publishing', challengeId: 'motor-1' }]);

    // El único POST de la app fue el sync: el desafío no se creó desde acá.
    const posts = t.mock
      .requests()
      .filter((r) => r.method === 'POST')
      .map((r) => r.path);
    expect(posts).toEqual([LAUNCH, syncOf('motor-1')]);

    const [stored] = t.mock.challenges();
    expect(stored?.files.map((f) => f.path).sort()).toEqual([
      'consigna.md',
      'starter/Main.java',
      'tests/private/negatives.json',
      'tests/public/small-numbers.json',
    ]);
    expect(stored?.commits).toHaveLength(1);
    expect(stored?.commits[0]?.commitSha).toBe(value?.sync.commitSha);
  });

  it('keeps the tree of a multi-file starter under starter/', async () => {
    const t = await setup();
    await t.authoring.launch(DEV_AUTHORING_CODE);
    await t.authoring.publish({
      content: {
        ...content,
        starterFiles: [
          { path: 'pom.xml', content: '<project/>' },
          { path: 'src/main/java/app/Main.java', content: 'class Main {}' },
        ],
      },
    });
    expect(t.mock.challenges()[0]?.files.map((f) => f.path)).toEqual(
      expect.arrayContaining(['starter/pom.xml', 'starter/src/main/java/app/Main.java']),
    );
  });

  it('publishing again to the same challenge makes a new commit when the content changes', async () => {
    const t = await setup();
    await t.authoring.launch(DEV_AUTHORING_CODE);
    const first = await t.authoring.publish({ content });
    const second = await t.authoring.publish({ content: { ...content, statement: 'Another.' } });
    expect(
      first.ok && second.ok && first.value.sync.commitSha !== second.value.sync.commitSha,
    ).toBe(true);
    expect(t.mock.challenges()[0]?.commits).toHaveLength(2);
  });

  it('a challenge the backend does not know is a "challenge-not-found" error (the app does not create it)', async () => {
    const t = await setup();
    await t.authoring.launch(DEV_AUTHORING_CODE);
    await http(t.mock, 'POST', '/__mock/reset');

    expect(await t.authoring.publish({ content })).toEqual({
      ok: false,
      error: {
        failure: { reason: 'problem', status: 404, slug: 'challenge-not-found' },
        step: 'publish',
      },
    });
    expect(t.mock.challenges()).toHaveLength(0);
    // Ni siquiera lo intenta crear: no hubo ningún POST /challenges.
    expect(t.mock.requests().some((r) => r.path === CREATE)).toBe(false);
  });

  it('content without a public case never leaves the app', async () => {
    const t = await setup();
    await t.authoring.launch(DEV_AUTHORING_CODE);
    const before = t.mock.requests().length;
    const result = await t.authoring.publish({ content: { ...content, publicCases: [] } });
    expect(result).toMatchObject({ ok: false, error: { step: 'validate' } });
    expect(t.mock.requests()).toHaveLength(before);
  });
});

describe('POST /challenges/{id}/template/sync (raw)', () => {
  async function seeded() {
    const t = await setup();
    await t.authoring.launch(DEV_AUTHORING_CODE);
    return {
      ...t,
      sync: (body: unknown, id = 'motor-1', headers: Record<string, string> = TOKEN) =>
        http(t.mock, 'POST', syncOf(id), { body, headers }),
    };
  }

  it('answers 200 with commitSha, branch and committedAt', async () => {
    const t = await seeded();
    const response = await t.sync(syncBody);
    expect(response.status).toBe(200);
    expect(Object.keys(response.json ?? {}).sort()).toEqual(
      Object.keys(fixtures.templateSyncResponse.valid as object).sort(),
    );
    expect(response.json?.['branch']).toBe('challenge/motor-1');
  });

  it('refuses incomplete content with 422 template-incomplete and stores nothing', async () => {
    const t = await seeded();
    const response = await t.sync(fixtures.templateSyncRequest.incomplete);
    expect(response.status).toBe(422);
    expect(response.json?.['type']).toBe('https://tpi.utn.frc/errors/template-incomplete');
    expect(t.mock.challenges()[0]?.files).toHaveLength(0);
    expect(t.mock.challenges()[0]?.commits).toHaveLength(0);
  });

  it('only a PRIVATE test is not enough: a public one is required', async () => {
    const t = await seeded();
    const files = (syncBody as { files: { path: string }[] }).files.filter(
      (file) => file.path !== 'tests/public/small-numbers.json',
    );
    expect((await t.sync({ files })).status).toBe(422);
  });

  it('completes a template in two syncs, and deletedPaths can break it again', async () => {
    const t = await seeded();
    const all = (syncBody as { files: { path: string }[] }).files;
    const [statement] = all;
    expect((await t.sync({ files: [statement] })).status).toBe(422);
    expect((await t.sync({ files: all })).status).toBe(200);
    expect(
      (await t.sync({ files: [statement], deleted_paths: ['starter/Main.java'] })).json?.['type'],
    ).toBe('https://tpi.utn.frc/errors/template-incomplete');
  });

  it.each([
    ['unsafe paths', { files: [{ path: '../x', content: 'x' }] }],
    ['absolute paths', { files: [{ path: '/etc/x', content: 'x' }] }],
    ['no files', { files: [] }],
    ['files that are not objects', { files: ['consigna.md'] }],
    [
      'unsafe deletedPaths',
      { files: [{ path: 'consigna.md', content: 'x' }], deleted_paths: ['../x'] },
    ],
    [
      'a test that is not a case',
      { files: [{ path: 'tests/public/a.json', content: '{"name": 1}' }] },
    ],
    ['a test that is not JSON', { files: [{ path: 'tests/public/a.json', content: 'nope' }] }],
  ])('refuses %s with 422 template-invalid', async (_name, body) => {
    const t = await seeded();
    const response = await t.sync(body);
    expect(response.status).toBe(422);
    expect(response.json?.['type']).toBe('https://tpi.utn.frc/errors/template-invalid');
  });

  it('refuses an unknown challenge with 404, a bad token with 401 and an unreadable body with 400', async () => {
    const t = await seeded();
    const missing = await t.sync(syncBody, 'nope');
    expect(missing.status).toBe(404);
    expect(missing.json?.['type']).toBe('https://tpi.utn.frc/errors/challenge-not-found');
    expect((await t.sync(syncBody, 'motor-1', {})).status).toBe(401);
    expect(
      (await http(t.mock, 'POST', syncOf('motor-1'), { rawBody: '{nope', headers: TOKEN })).status,
    ).toBe(400);
  });

  it('reports the template in /__mock/state and forgets everything on reset', async () => {
    const t = await seeded();
    await t.sync(syncBody);
    const state = await http(t.mock, 'GET', '/__mock/state');
    expect(state.json?.['challenges']).toEqual([
      expect.objectContaining({
        id: 'motor-1',
        courseId: 'course-1',
        files: 4,
        commits: [expect.any(String)],
      }),
    ]);

    await http(t.mock, 'POST', '/__mock/reset');
    expect(t.mock.challenges()).toHaveLength(0);
    expect((await t.sync(syncBody)).status).toBe(404);
  });
});

describe('POST /challenges (kept by the mock, NOT used by the app)', () => {
  async function server() {
    const t = await setup();
    return {
      ...t,
      post: (body: unknown, headers: Record<string, string> = TOKEN) =>
        http(t.mock, 'POST', CREATE, { body, headers }),
    };
  }
  const valid = fixtures.challengeCreateRequest.valid as Record<string, unknown>;

  it('answers 201 with a PracticalChallengeResponse that carries the id', async () => {
    const t = await server();
    const response = await t.post({ ...valid, challenge_id: 'external-1' });
    expect(response.status).toBe(201);
    expect(response.json).toMatchObject({
      id: 'external-1',
      title: 'Sum of two numbers',
      difficulty: 'BASIC',
      language: 'JAVA',
      repository_url: null,
      version_commit_sha: null,
    });
    expect(Object.keys(response.json ?? {}).sort()).toEqual(
      Object.keys(fixtures.challengeCreateResponse.valid as object).sort(),
    );
  });

  it('accepts the hand-off and the complete payload without a challengeId', async () => {
    const t = await server();
    expect((await t.post(fixtures.challengeCreateRequest.handoff)).status).toBe(201);
    const body = { ...valid };
    delete body['challenge_id'];
    const response = await t.post(body);
    expect(response.status).toBe(201);
    expect(response.json?.['id']).toBe('ch-2');
  });

  it.each([
    ['a partial payload without a challengeId', fixtures.challengeCreateRequest.invalid],
    ['a missing courseId', { challengeId: 'x' }],
    ['an unknown difficulty', { ...valid, difficulty: 'EASY' }],
    ['an unknown type', { ...valid, type: 'OTHER' }],
    ['an unknown language', { ...valid, language: 'PYTHON' }],
    ['a blank title', { ...valid, title: ' ' }],
    ['no object at all', []],
  ])('refuses %s with 422 challenge-invalid', async (_name, body) => {
    const t = await server();
    const response = await t.post(body);
    expect(response.status).toBe(422);
    expect(response.json?.['type']).toBe('https://tpi.utn.frc/errors/challenge-invalid');
  });

  it('refuses a duplicate (also a challenge that the exchange seeded) with 409, and needs the token', async () => {
    const t = await server();
    await t.authoring.launch(DEV_AUTHORING_CODE);
    const seeded = await t.post({ ...valid, challengeId: 'motor-1' });
    expect(seeded.status).toBe(409);
    expect(seeded.json?.['type']).toBe('https://tpi.utn.frc/errors/challenge-already-exists');
    expect((await t.post(valid, {})).status).toBe(401);
    expect((await http(t.mock, 'POST', CREATE, { rawBody: '{nope', headers: TOKEN })).status).toBe(
      400,
    );
  });
});
