import { expect, type Page } from '@playwright/test';

/**
 * Shared by the calibration copilot specs: the mock's session, the course and the seeding. Every
 * request is relative to the project's baseURL, so it goes through the dev server's proxy like the
 * page's own calls.
 */

export const COURSE = 'calibration-demo';
export const PAGE = `/courses/${COURSE}/ai-consumption/calibration/assistant`;

/** Teacher session: the mock's 2FA flow, on the page's own cookie jar. */
export async function loginAsTeacher(
  page: Page,
  account: { email: string; password: string } = {
    email: 'usuario3@example.com',
    password: 'profesor123',
  },
): Promise<void> {
  const login = await page.context().request.post(`/api/users/public/auth/login`, {
    data: account,
  });
  expect(login.ok()).toBe(true);
  const challenge = (await login.json()) as { challengeId: string };
  const verify = await page.context().request.post(`/api/users/public/auth/2fa/verify`, {
    data: { challengeId: challenge.challengeId, code: '000000' },
  });
  expect(verify.ok()).toBe(true);
}

export const API_BASE = `/api/llm/courses/${COURSE}/calibration-copilot`;

/**
 * A course of its own for a test that works on the course-wide session. The copilot keeps one open
 * session per teacher, course and challenge, and the mock keeps its state per course, so specs
 * running in parallel must not share the course-wide one: each gets a course named after it.
 */
export function ownCourse(slug: string): { course: string; page: string; api: string } {
  const course = `${COURSE}-${slug}`;
  return {
    course,
    page: `/courses/${course}/ai-consumption/calibration/assistant`,
    api: `/api/llm/courses/${course}/calibration-copilot`,
  };
}

/** Deletes the open copilot session of the course, if any, so every run starts from nothing. */
export async function closeOpenSession(page: Page, api: string = API_BASE): Promise<void> {
  const active = await page.context().request.get(`${api}/sessions/active`);
  if (active.ok()) {
    const session = (await active.json()) as { id: string };
    await page.context().request.delete(`${api}/sessions/${session.id}`);
  }
}

interface SeededSession {
  id: string;
  revision: number;
  pending_turn?: { id: string } | null;
}

/**
 * Brings a fresh session to the last task through the copilot's own API, the way the guide would:
 * scope, three dimensions with their grades, no skills, three conversations confirmed and
 * rehearsed. Each write carries the revision the previous answer gave.
 */
export async function seedSessionAtSummary(
  page: Page,
  challengeId: string | null = null,
  base: string = API_BASE,
): Promise<string> {
  const request = page.context().request;
  const created = await request.post(`${base}/sessions`, {
    data: { challenge_id: challengeId },
  });
  expect(created.ok()).toBe(true);
  let session = (await created.json()) as SeededSession;
  const settle = async (turn: { id: string }): Promise<void> => {
    for (let i = 0; i < 40; i += 1) {
      const read = await request.get(`${base}/sessions/${session.id}/turns/${turn.id}`);
      const answer = (await read.json()) as {
        turn?: { status: string };
        session?: SeededSession | null;
      };
      if (answer.turn?.status === 'SUCCEEDED' || answer.turn?.status === 'FAILED') {
        if (answer.session) {
          session = answer.session;
          return;
        }
        break;
      }
      await page.waitForTimeout(100);
    }
    const reread = await request.get(`${base}/sessions/${session.id}`);
    session = (await reread.json()) as SeededSession;
  };
  if (session.pending_turn) await settle(session.pending_turn);
  const write = async (
    path: string,
    data: Record<string, unknown>,
    key?: string,
  ): Promise<SeededSession & { id: string }> => {
    const response = await request.fetch(`${base}/sessions/${session.id}${path}`, {
      method: path.endsWith('/draft') ? 'PATCH' : 'POST',
      headers: key ? { 'Idempotency-Key': key } : {},
      data: { revision: session.revision, ...data },
    });
    expect(response.ok(), `${path}: ${response.status()}`).toBe(true);
    const next = (await response.json()) as SeededSession & { id: string };
    session = next;
    if (next.pending_turn) await settle(next.pending_turn);
    return session;
  };
  const dimensions = [
    ['autonomia', 'Autonomía', 30],
    ['claridad', 'Claridad', 40],
    ['correccion', 'Corrección', 30],
  ] as const;
  const patch: Record<string, unknown>[] = [
    challengeId === null
      ? { op: 'set_scope', kind: 'COURSE', own_rubric: false }
      : { op: 'set_scope', kind: 'CHALLENGE', challenge_id: challengeId, own_rubric: true },
  ];
  for (const [key, name, weight] of dimensions) {
    patch.push({
      op: 'upsert_dimension',
      key,
      name,
      weight,
      description: `${name}: se observa en cómo la persona resuelve y explica cada paso.`,
    });
    patch.push({
      op: 'set_levels',
      key,
      low: { behavior: 'Casi no lo logra.', example: 'Pide que se lo resuelvan.' },
      medium: { behavior: 'Lo logra con ayuda.', example: 'Avanza si le dan una pista.' },
      high: { behavior: 'Lo logra solo.', example: 'Explica su razonamiento.' },
    });
  }
  patch.push({ op: 'set_skills_decision', use_skills: false });
  session = await write('/draft', { patch }, 'e2e-seed-draft');
  for (const stage of ['FOCUS', 'CRITERIA', 'SKILLS', 'CASES']) {
    session = await write('/stage', { stage });
  }
  const generated = await request.fetch(`${base}/sessions/${session.id}/cases:generate`, {
    method: 'POST',
    headers: { 'Idempotency-Key': 'e2e-seed-generate' },
    data: {
      revision: session.revision,
      cases: [25, 60, 90, 25, 60, 90].map(score => ({ targets: { claridad: score } })),
    },
  });
  expect(generated.status()).toBe(202);
  await settle((await generated.json()) as { id: string });
  session = await write(
    '/draft',
    { patch: [0, 1, 2, 3, 4, 5].map(index => ({ op: 'confirm_case_notes', case: index })) },
    'e2e-seed-confirm',
  );
  session = await write('/stage', { stage: 'REHEARSAL' });
  const rehearsed = await request.fetch(`${base}/sessions/${session.id}/cases:rehearse`, {
    method: 'POST',
    headers: { 'Idempotency-Key': 'e2e-seed-rehearse' },
    data: { revision: session.revision },
  });
  expect(rehearsed.status()).toBe(202);
  await settle((await rehearsed.json()) as { id: string });
  session = await write('/stage', { stage: 'SUMMARY' });
  return session.id;
}
