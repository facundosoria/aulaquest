/**
 * Browser fixtures of the profile's Git credentials screen.
 *
 * The auth mock owns `/api/users/**` (login, 2FA, me, capabilities); this fake answers the new
 * `practical-challenge.git-local` v1 routes with exact snake_case wire payloads and records every
 * mutation. Any other `/api/**` request is answered 404 and listed, so a new backend call shows up
 * here first. These are contract fixtures, not an integrated gateway: see the report.
 */
import { expect, test as base, type Page, type Route } from '@playwright/test';

export const ORG_SLUG = process.env['E2E_ORG_SLUG'] ?? 'tup';
export const CHALLENGE_ID = '1dcfc0d2-aa38-4962-a1a3-dcafb626e219';
export const GROUP_ID = '22222222-2222-4222-8222-222222222222';
export const DISABLED_GROUP_ID = '44444444-4444-4444-8444-444444444444';

export const gitProfileUrl = `/o/${ORG_SLUG}/profile/git-credentials`;
export const cloneEditUrl = `/o/${ORG_SLUG}/challenges/practical/edit/${CHALLENGE_ID}`;

const BASE = '/api/practical-challenge/git-local';

interface WireCredential {
  authorization_id: string;
  device_label: string;
  token_prefix: string | null;
  challenge_id: string;
  challenge_title: string | null;
  challenge_accessible: boolean;
  group: { group_id: string; name: string; deleted: boolean } | null;
  access_mode: 'READ_ONLY' | 'READ_WRITE';
  status: 'ACTIVE' | 'EXPIRED' | 'REVOKED';
  created_at: string;
  last_used_at: string | null;
  expires_at: string | null;
  revoked_at: string | null;
  history_complete: boolean;
}

interface WireGroup {
  group_id: string;
  name: string;
  created_at: string;
  updated_at: string;
  credential_count: number;
  active_count: number;
  expired_count: number;
  revoked_count: number;
  pending_bootstrap_count: number;
}

interface WireActivity {
  event_id: string;
  occurred_at: string;
  authorization_id: string | null;
  device_label: string | null;
  challenge_id: string | null;
  group_id: string | null;
  group_name: string | null;
  action: string;
  outcome: string;
  reason_code: string | null;
  changes: { field: string; old_value: string | null; new_value: string | null }[];
}

const envelope = <T>(data: T): { data: T; success: true; timestamp: string } => ({
  data,
  success: true,
  timestamp: '2026-11-01T15:00:00Z',
});

const pageOf = <T>(all: readonly T[], page: number, pageSize: number) => ({
  data: all.slice(page * pageSize, (page + 1) * pageSize),
  pagination: {
    page,
    page_size: pageSize,
    total_items: all.length,
    total_pages: Math.max(1, Math.ceil(all.length / pageSize)),
  },
  success: true,
  timestamp: '2026-11-01T15:00:00Z',
});

function seedCredentials(): WireCredential[] {
  return [
    {
      authorization_id: '11111111-1111-4111-8111-111111111111',
      device_label: 'Notebook personal',
      token_prefix: 'abcdef',
      challenge_id: CHALLENGE_ID,
      challenge_title: 'Desafío práctico',
      challenge_accessible: true,
      group: { group_id: GROUP_ID, name: 'Notebook', deleted: false },
      access_mode: 'READ_WRITE',
      status: 'ACTIVE',
      created_at: '2026-11-01T14:00:00Z',
      last_used_at: '2026-11-01T15:00:00Z',
      expires_at: '2027-04-30T14:00:00Z',
      revoked_at: null,
      history_complete: true,
    },
    {
      authorization_id: '11111111-1111-4111-8111-111111111112',
      device_label: 'PC escritorio',
      token_prefix: 'ghijkl',
      challenge_id: CHALLENGE_ID,
      challenge_title: 'Desafío práctico',
      challenge_accessible: true,
      group: null,
      access_mode: 'READ_ONLY',
      status: 'EXPIRED',
      created_at: '2026-09-01T14:00:00Z',
      last_used_at: null,
      expires_at: '2026-10-01T14:00:00Z',
      revoked_at: null,
      history_complete: false,
    },
    {
      authorization_id: '11111111-1111-4111-8111-111111111113',
      device_label: 'Notebook vieja',
      token_prefix: null,
      challenge_id: CHALLENGE_ID,
      challenge_title: 'Desafío práctico',
      challenge_accessible: true,
      group: { group_id: DISABLED_GROUP_ID, name: 'Archivado', deleted: true },
      access_mode: 'READ_WRITE',
      status: 'REVOKED',
      created_at: '2026-11-02T14:00:00Z',
      last_used_at: null,
      expires_at: null,
      revoked_at: '2026-11-02T14:30:00Z',
      history_complete: true,
    },
    ...Array.from({ length: 6 }, (_, index) => ({
      authorization_id: `11111111-1111-4111-8111-1111111112${String(index).padStart(2, '0')}`,
      device_label: `Equipo ${index + 4}`,
      token_prefix: `pre${index}`,
      challenge_id: CHALLENGE_ID,
      challenge_title: 'Desafío práctico',
      challenge_accessible: true,
      group: null,
      access_mode: 'READ_WRITE' as const,
      status: 'ACTIVE' as const,
      created_at: `2026-10-0${index + 1}T14:00:00Z`,
      last_used_at: null,
      expires_at: null,
      revoked_at: null,
      history_complete: true,
    })),
  ];
}

function seedGroups(): WireGroup[] {
  return [
    {
      group_id: GROUP_ID,
      name: 'Notebook',
      created_at: '2026-11-01T13:00:00Z',
      updated_at: '2026-11-01T13:00:00Z',
      credential_count: 1,
      active_count: 1,
      expired_count: 0,
      revoked_count: 0,
      pending_bootstrap_count: 1,
    },
    {
      group_id: '33333333-3333-4333-8333-333333333333',
      name: 'Escritorio',
      created_at: '2026-10-01T13:00:00Z',
      updated_at: '2026-10-01T13:00:00Z',
      credential_count: 1,
      active_count: 0,
      expired_count: 1,
      revoked_count: 0,
      pending_bootstrap_count: 0,
    },
    ...Array.from({ length: 7 }, (_, index) => ({
      group_id: `33333333-3333-4333-8333-3333333333${String(index + 10).padStart(2, '0')}`,
      name: `Grupo ${index + 3}`,
      created_at: '2026-09-01T13:00:00Z',
      updated_at: '2026-09-01T13:00:00Z',
      credential_count: 0,
      active_count: 0,
      expired_count: 0,
      revoked_count: 0,
      pending_bootstrap_count: 0,
    })),
  ];
}

function seedActivities(): WireActivity[] {
  return [
    {
      event_id: '33333333-3333-4333-8333-333333333330',
      occurred_at: '2026-11-01T15:00:00Z',
      authorization_id: '11111111-1111-4111-8111-111111111111',
      device_label: 'Notebook personal',
      challenge_id: CHALLENGE_ID,
      group_id: GROUP_ID,
      group_name: 'Notebook',
      action: 'GIT_WRITE',
      outcome: 'REJECTED',
      reason_code: 'READ_ONLY',
      changes: [],
    },
    {
      event_id: '33333333-3333-4333-8333-333333333331',
      occurred_at: '2026-11-01T14:30:00Z',
      authorization_id: '11111111-1111-4111-8111-111111111112',
      device_label: 'PC escritorio',
      challenge_id: CHALLENGE_ID,
      group_id: null,
      group_name: null,
      action: 'GIT_READ',
      outcome: 'FAILED',
      reason_code: 'UPSTREAM',
      changes: [],
    },
    {
      event_id: '33333333-3333-4333-8333-333333333332',
      occurred_at: '2026-11-01T14:00:00Z',
      authorization_id: null,
      device_label: null,
      challenge_id: null,
      group_id: GROUP_ID,
      group_name: 'Notebook',
      action: 'GROUP_RENAMED',
      outcome: 'SUCCEEDED',
      reason_code: null,
      changes: [{ field: 'name', old_value: 'Portátil', new_value: 'Notebook' }],
    },
    {
      event_id: '33333333-3333-4333-8333-333333333339',
      occurred_at: '2026-11-01T16:00:00Z',
      authorization_id: null,
      device_label: null,
      challenge_id: null,
      group_id: null,
      group_name: null,
      action: 'FUTURE_ACTION',
      outcome: 'UNKNOWN',
      reason_code: 'FUTURE_REASON',
      changes: [],
    },
  ];
}

export interface GitWrite {
  method: string;
  path: string;
  body: unknown;
}

/** Stateful v1 fake: mutations change what the next read answers, and every write is recorded. */
export class FakeGitProfileBackend {
  credentials = seedCredentials();
  groups = seedGroups();
  activities = seedActivities();
  readonly writes: GitWrite[] = [];
  readonly unexpected: string[] = [];
  /** Test switches: force a failed group create or a failed group page read. */
  groupCreateFailure = false;
  groupListFailure = false;
  private editorMode = false;

  /** Adds the minimum practical-authoring answers so the edit page can open its Clonar drawer. */
  async installEditor(page: Page): Promise<void> {
    this.editorMode = true;
    await this.install(page);
  }

  async install(page: Page): Promise<void> {
    await page.routeWebSocket(/\/api\/notifications\/chat\/ws/, () => undefined);
    await page.route('**/api/**', async route => {
      const request = route.request();
      const url = new URL(request.url());
      const path = url.pathname;
      const method = request.method();

      if (path === '/api/users/me/capabilities') {
        const response = await route.fetch();
        const body = (await response.json()) as { permissions?: string[] };
        await route.fulfill({
          response,
          json: {
            ...body,
            permissions: [
              ...(body.permissions ?? []),
              'practical-challenge.git-authorization.read',
              'practical-challenge.git-authorization.write',
            ],
          },
        });
        return;
      }
      if (path.startsWith('/api/users')) {
        await route.fallback();
        return;
      }
      if (path.startsWith(BASE)) {
        await this.gitRoute(route, method, path, url.searchParams);
        return;
      }
      if (this.editorMode && path.startsWith('/api/practical-challenge')) {
        await this.editorRoute(route, method, path);
        return;
      }
      const shell = shellAnswer(method, path);
      if (shell) {
        await route.fulfill(shell);
        return;
      }
      this.unexpected.push(`${method} ${path}${url.search}`);
      await route.fulfill({
        status: 404,
        json: { type: 'about:blank', title: 'Not found', status: 404, code: 'E2E_NOT_MOCKED' },
      });
    });
  }

  private async editorRoute(route: Route, method: string, path: string): Promise<void> {
    const challenge = `/api/practical-challenge/challenges/${CHALLENGE_ID}`;
    if (method === 'GET' && path === challenge) {
      await route.fulfill({
        json: {
          id: CHALLENGE_ID,
          title: 'Desafío práctico',
          statement: '',
          difficulty: 'BASIC',
          type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
          language: 'JAVA',
          repository_url: '',
          version_commit_sha: '',
          course_cohort_id: null,
          provisioning_status: 'READY',
        },
      });
      return;
    }
    if (method === 'GET' && path === `${challenge}/provisioning-status`) {
      await route.fulfill({
        json: {
          challenge_id: CHALLENGE_ID,
          status: 'READY',
          retryable: false,
          error_code: null,
          baseline_matches: true,
          updated_at: '2026-11-01T15:00:00Z',
        },
      });
      return;
    }
    if (method === 'GET' && path === `${challenge}/template/files`) {
      await route.fulfill({
        json: [{ path: 'Main.java', content: 'class Main {}' }],
        headers: { 'X-Template-Source': 'REPOSITORY' },
      });
      return;
    }
    if (method === 'GET' && path === `${challenge}/content/status`) {
      await route.fulfill({ json: { complete: true, missing: [] } });
      return;
    }
    if (method === 'GET' && path === `${challenge}/variants`) {
      await route.fulfill({ json: [] });
      return;
    }
    if (method === 'GET' && path.includes('/retest')) {
      await route.fulfill({ json: { candidates: [] } });
      return;
    }
    if (method === 'POST' && path === `${challenge}/git-local/authorizations`) {
      this.writes.push({ method, path, body: route.request().postDataJSON() });
      await route.fulfill({
        json: {
          bootstrap_code: 'boot-e2e',
          clone_url: 'https://git.example.test/repo.git',
          exchange_url: 'https://api.example.test/git/exchange',
          expires_at: '2099-01-01T00:00:00Z',
          command: 'full windows',
          bash_command: 'full bash',
          short_command: 'short windows',
          short_bash_command: 'short bash',
          folder_slug: 'challenge-slug',
          folder_name: 'Desafío práctico',
        },
      });
      return;
    }
    if (method === 'GET' && path === '/api/practical-challenge/languages') {
      await route.fulfill({ json: [] });
      return;
    }
    if (method === 'GET' && path.includes('/bug-fix-baseline')) {
      await route.fulfill({ status: 404, json: { status: 404, code: 'NOT_FOUND' } });
      return;
    }
    if (method === 'GET' && path.includes('/refactoring-baseline')) {
      await route.fulfill({ status: 404, json: { status: 404, code: 'NOT_FOUND' } });
      return;
    }
    // The authoring shell asks other secondary reads that are irrelevant to the drawer.
    if (method === 'GET') {
      await route.fulfill({ json: [] });
      return;
    }
    this.unexpected.push(`${method} ${path}`);
    await route.fulfill({ status: 404, json: { status: 404, code: 'E2E_NOT_MOCKED' } });
  }

  private async gitRoute(
    route: Route,
    method: string,
    path: string,
    query: URLSearchParams,
  ): Promise<void> {
    const body = (): Record<string, unknown> =>
      (route.request().postDataJSON() ?? {}) as Record<string, unknown>;
    const page = Number(query.get('page') ?? 0);
    const pageSize = Number(query.get('page_size') ?? 8);

    if (method === 'GET' && path === `${BASE}/authorizations/summary`) {
      await route.fulfill({
        json: envelope({
          total_count: this.credentials.length,
          active_count: this.credentials.filter(item => item.status === 'ACTIVE').length,
          expired_count: this.credentials.filter(item => item.status === 'EXPIRED').length,
          revoked_count: this.credentials.filter(item => item.status === 'REVOKED').length,
          group_count: this.groups.length,
          pending_bootstrap_count: this.groups.reduce(
            (total, group) => total + group.pending_bootstrap_count,
            0,
          ),
        }),
      });
      return;
    }
    if (method === 'GET' && path === `${BASE}/authorizations`) {
      const q = (query.get('q') ?? '').toLowerCase();
      const status = query.get('status');
      const accessMode = query.get('access_mode');
      const groupId = query.get('group_id');
      const ungrouped = query.get('ungrouped') === 'true';
      let filtered = this.credentials.filter(
        item =>
          (!q ||
            item.device_label.toLowerCase().includes(q) ||
            (item.group?.name.toLowerCase().includes(q) ?? false) ||
            (item.token_prefix?.includes(q) ?? false)) &&
          (!status || item.status === status) &&
          (!accessMode || item.access_mode === accessMode) &&
          (!groupId || item.group?.group_id === groupId) &&
          (!ungrouped || item.group === null),
      );
      const sort = query.get('sort') ?? 'created_at_desc';
      filtered = [...filtered].sort((a, b) => {
        if (sort === 'device_label_asc') return a.device_label.localeCompare(b.device_label);
        if (sort === 'created_at_asc') return a.created_at.localeCompare(b.created_at);
        if (sort === 'expires_at_asc')
          return (a.expires_at ?? '9999').localeCompare(b.expires_at ?? '9999');
        return b.created_at.localeCompare(a.created_at);
      });
      await route.fulfill({ json: pageOf(filtered, page, pageSize) });
      return;
    }
    if (method === 'GET' && /\/authorizations\/[^/]+$/.test(path)) {
      const id = path.split('/').pop();
      const credential = this.credentials.find(item => item.authorization_id === id);
      await route.fulfill(
        credential
          ? { json: envelope(credential) }
          : { status: 404, json: { status: 404, code: 'NOT_FOUND' } },
      );
      return;
    }
    if (method === 'PATCH' && /\/authorizations\/[^/]+\/access-mode$/.test(path)) {
      const id = path.split('/')[5];
      const credential = this.credentials.find(item => item.authorization_id === id);
      this.writes.push({ method, path, body: body() });
      if (credential) credential.access_mode = 'READ_ONLY';
      await route.fulfill({ json: envelope(credential) });
      return;
    }
    if (method === 'PATCH' && /\/authorizations\/[^/]+$/.test(path)) {
      const id = path.split('/').pop();
      const patch = body();
      this.writes.push({ method, path, body: patch });
      const credential = this.credentials.find(item => item.authorization_id === id);
      if (!credential) {
        await route.fulfill({ status: 404, json: { status: 404, code: 'NOT_FOUND' } });
        return;
      }
      if (typeof patch['device_label'] === 'string')
        credential.device_label = patch['device_label'];
      if ('group_id' in patch) {
        const groupId = patch['group_id'];
        const group = this.groups.find(item => item.group_id === groupId);
        credential.group = group
          ? { group_id: group.group_id, name: group.name, deleted: false }
          : null;
      }
      await route.fulfill({ json: envelope(credential) });
      return;
    }
    if (method === 'DELETE' && /\/authorizations\/[^/]+$/.test(path)) {
      const id = path.split('/').pop();
      this.writes.push({ method, path, body: null });
      const credential = this.credentials.find(item => item.authorization_id === id);
      if (credential && credential.status !== 'REVOKED') {
        credential.status = 'REVOKED';
        credential.revoked_at = '2026-11-01T16:00:00Z';
      }
      await route.fulfill({ status: 204, body: '' });
      return;
    }
    if (method === 'POST' && path === `${BASE}/authorizations/revocations`) {
      const selector = body();
      this.writes.push({ method, path, body: selector });
      const ids = new Set<string>();
      if (selector['scope'] === 'ALL') {
        for (const item of this.credentials)
          if (item.status !== 'REVOKED') ids.add(item.authorization_id);
      } else if (selector['scope'] === 'SELECTED') {
        for (const id of (selector['authorization_ids'] as string[]) ?? []) ids.add(id);
      } else if (selector['scope'] === 'GROUP') {
        for (const item of this.credentials) {
          if (item.group?.group_id === selector['group_id']) ids.add(item.authorization_id);
        }
      }
      let revoked = 0;
      for (const item of this.credentials) {
        if (ids.has(item.authorization_id) && item.status !== 'REVOKED') {
          item.status = 'REVOKED';
          item.revoked_at = '2026-11-01T16:00:00Z';
          revoked += 1;
        }
      }
      await route.fulfill({
        json: envelope({ revoked_count: revoked, cancelled_bootstrap_count: 0 }),
      });
      return;
    }
    if (method === 'GET' && path === `${BASE}/credential-groups`) {
      if (this.groupListFailure) {
        await route.fulfill({
          status: 500,
          json: { status: 500, code: 'SERVICE_UNAVAILABLE' },
        });
        return;
      }
      const q = (query.get('q') ?? '').toLowerCase();
      const filtered = this.groups.filter(group => !q || group.name.toLowerCase().includes(q));
      await route.fulfill({ json: pageOf(filtered, page, pageSize) });
      return;
    }
    if (method === 'POST' && path === `${BASE}/credential-groups`) {
      this.writes.push({ method, path, body: body() });
      if (this.groupCreateFailure) {
        await route.fulfill({
          status: 409,
          json: {
            type: 'https://tpi.utn.frc/errors/conflict',
            title: 'Conflict',
            status: 409,
            code: 'GIT_CREDENTIAL_GROUP_NAME_CONFLICT',
          },
        });
        return;
      }
      const name = String(body()['name'] ?? '').trim();
      const group: WireGroup = {
        group_id: `55555555-5555-4555-8555-${String(this.groups.length + 1).padStart(12, '0')}`,
        name,
        created_at: '2026-11-01T16:00:00Z',
        updated_at: '2026-11-01T16:00:00Z',
        credential_count: 0,
        active_count: 0,
        expired_count: 0,
        revoked_count: 0,
        pending_bootstrap_count: 0,
      };
      this.groups.push(group);
      await route.fulfill({ status: 201, json: envelope(group) });
      return;
    }
    if (method === 'PATCH' && /\/credential-groups\/[^/]+$/.test(path)) {
      const id = path.split('/').pop();
      const name = String(body()['name'] ?? '').trim();
      this.writes.push({ method, path, body: body() });
      const group = this.groups.find(item => item.group_id === id);
      if (group) {
        group.name = name;
        group.updated_at = '2026-11-01T16:00:00Z';
      }
      await route.fulfill({ json: envelope(group) });
      return;
    }
    if (method === 'DELETE' && /\/credential-groups\/[^/]+$/.test(path)) {
      const id = path.split('/').pop();
      this.writes.push({ method, path, body: null });
      const group = this.groups.find(item => item.group_id === id);
      let revoked = 0;
      for (const item of this.credentials) {
        if (item.group?.group_id === id && item.status !== 'REVOKED') {
          item.status = 'REVOKED';
          revoked += 1;
        }
      }
      this.groups = this.groups.filter(item => item.group_id !== id);
      await route.fulfill({
        json: envelope({
          revoked_count: revoked,
          cancelled_bootstrap_count: group?.pending_bootstrap_count ?? 0,
        }),
      });
      return;
    }
    if (method === 'GET' && path === `${BASE}/activity`) {
      const action = query.get('action');
      const outcome = query.get('outcome');
      const authorizationId = query.get('authorization_id');
      const groupId = query.get('group_id');
      const from = query.get('from');
      const to = query.get('to');
      let filtered = this.activities.filter(
        item =>
          (!action || item.action === action) &&
          (!outcome || item.outcome === outcome) &&
          (!authorizationId || item.authorization_id === authorizationId) &&
          (!groupId || item.group_id === groupId) &&
          (!from || item.occurred_at >= from) &&
          (!to || item.occurred_at < to),
      );
      filtered = filtered.sort((a, b) => b.occurred_at.localeCompare(a.occurred_at));
      await route.fulfill({ json: pageOf(filtered, page, pageSize) });
      return;
    }

    this.unexpected.push(`${method} ${path}`);
    await route.fulfill({ status: 404, json: { status: 404, code: 'E2E_NOT_MOCKED' } });
  }
}

const SHELL = new Map<string, { status?: number; json?: unknown; body?: string }>([
  ['GET /api/backoffice/system-settings', { json: [] }],
  ['GET /api/notifications/unread-count', { json: { count: 0 } }],
  ['GET /api/notifications/chat/channels', { json: [] }],
  ['GET /api/notifications/chat/conversations', { json: [] }],
  ['GET /api/notifications/chat/unread', { json: { total: 0, channels: [] } }],
  ['GET /api/notifications/stream', { status: 204, body: '' }],
  [
    'GET /api/notifications/chat/requests/sent',
    { json: { content: [], total_elements: 0, total_pages: 0, size: 0, number: 0 } },
  ],
  [
    'GET /api/course/course-cohorts/me',
    { json: { content: [], total_elements: 0, total_pages: 0, size: 10, number: 0 } },
  ],
]);

function shellAnswer(
  method: string,
  path: string,
): { status?: number; json?: unknown; body?: string } | undefined {
  return SHELL.get(`${method} ${path}`);
}

export async function loginAsTeacher(page: Page): Promise<void> {
  const login = await page.request.post('/api/users/public/auth/login', {
    data: {
      email: 'usuario3@example.com',
      password: 'profesor123',
      organization_slug: ORG_SLUG,
    },
  });
  expect(login.ok(), await login.text()).toBeTruthy();
  const challenge = (await login.json()) as { challengeId?: string };
  expect(challenge.challengeId, JSON.stringify(challenge)).toBeTruthy();
  const verified = await page.request.post('/api/users/public/auth/2fa/verify', {
    data: { challengeId: challenge.challengeId, code: '000000' },
  });
  expect(verified.ok(), await verified.text()).toBeTruthy();
  const me = await page.request.get('/api/users/me');
  expect(me.ok(), await me.text()).toBeTruthy();
  await page.goto(`/o/${ORG_SLUG}/dashboard`);
  await expect(page.getByRole('button', { name: /Menú de cuenta/ })).toBeVisible();
}

export const test = base.extend<{ backend: FakeGitProfileBackend }>({
  backend: async ({ page }, use) => {
    const backend = new FakeGitProfileBackend();
    await backend.install(page);
    await loginAsTeacher(page);
    await use(backend);
    expect(backend.unexpected, 'requests without a fake answer').toEqual([]);
  },
});

export { expect };
