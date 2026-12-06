import { Alert } from '../../14-alerts/data-access/alerts.models';
import {
  IngestionSourceOverview,
  IngestionSourceStatus,
} from '../../06-ingestion-monitor/data-access/ingestion-monitor.model';
import { sourceOverview } from '../../06-ingestion-monitor/testing/ingestion-monitor.testing';

import { AttentionInput, MAX_ATTENTION_ITEMS, agoOf, buildAttentionItems } from './attention';

/** Echoes the key and its params, so a spec asserts on what was asked for, not on the copy. */
const t = (key: string, params?: Record<string, string | number>): string =>
  params ? `${key} ${JSON.stringify(params)}` : key;

const NOW = Date.parse('2026-10-09T12:00:00Z');

const alert = (id: string, minutesAgo: number, courseId: string | null = 'C-1'): Alert => ({
  id,
  thresholdId: 't',
  indicator: 'FAILURE_RATE',
  courseId,
  currentValue: 31,
  status: 'ACTIVE',
  triggeredAt: new Date(NOW - minutesAgo * 60_000).toISOString(),
  resolvedAt: null,
  details: null,
});

/** A source of the ingestion overview in a state, whose last event was `minutes` ago (or never). */
const source = (
  name: string,
  status: IngestionSourceStatus,
  minutes: number | null,
): IngestionSourceOverview =>
  sourceOverview({
    sourceTeam: name,
    status,
    lastEventAt: minutes === null ? null : new Date(NOW - minutes * 60_000).toISOString(),
    openFailures: status === 'FAILING' ? 2 : 0,
  });

const input = (overrides: Partial<AttentionInput> = {}): AttentionInput => ({
  alerts: [],
  sources: [],
  highRiskStudents: 0,
  riskCourseId: null,
  ...overrides,
});

describe('buildAttentionItems links', () => {
  it('buildAttentionItems_alert_opensTheAlertsTabInsideTheOrganization', () => {
    // GIVEN: the overview of an organization, under /o/acme
    const scope = (path: string): string => `/o/acme${path}`;

    // WHEN
    const queue = buildAttentionItems(input({ alerts: [alert('a1', 5)], scope }), t, NOW);

    // THEN: the alert lands on the list of alerts of that organization, not on the thresholds
    expect(queue.items[0].route).toBe('/o/acme/admin/alerts');
    expect(queue.items[0].queryParams).toEqual({ tab: 'alerts' });
  });

  it('buildAttentionItems_riskAndDisconnectedSource_stayInsideTheOrganization', () => {
    // GIVEN
    const scope = (path: string): string => `/o/acme${path}`;

    // WHEN
    const queue = buildAttentionItems(
      input({
        highRiskStudents: 2,
        riskCourseId: 'C-1',
        sources: [source('T02', 'DISCONNECTED', 90)],
        scope,
      }),
      t,
      NOW,
    );

    // THEN
    const routes = queue.items.map(item => item.route);
    expect(routes).toContain('/o/acme/admin/reports/teacher/C-1');
    expect(routes).toContain('/o/acme/admin/ingestion');
    expect(queue.items.find(item => item.kind === 'risk')?.queryParams).toBeUndefined();
    expect(queue.items.find(item => item.kind === 'source')?.queryParams).toEqual({
      source: 'T02',
    });
  });

  it('buildAttentionItems_failingSource_linksToTheErrorsViewOfThatSource', () => {
    // GIVEN
    const failingSource = source('T03', 'FAILING', 45);

    // WHEN
    const queue = buildAttentionItems(input({ sources: [failingSource] }), t, NOW);

    // THEN
    expect(queue.items[0].route).toBe('/admin/ingestion');
    expect(queue.items[0].queryParams).toEqual({ view: 'errors', source: 'T03' });
  });

  it('buildAttentionItems_withoutScope_keepsThePlainRoutes', () => {
    // GIVEN / WHEN
    const queue = buildAttentionItems(input({ alerts: [alert('a1', 5)] }), t, NOW);

    // THEN
    expect(queue.items[0].route).toBe('/admin/alerts');
  });
});

describe('buildAttentionItems', () => {
  it('returns an empty queue when nothing needs attention', () => {
    expect(buildAttentionItems(input(), t, NOW)).toEqual({ items: [], total: 0, hidden: 0 });
  });

  it('ignores the sources the data monitor does not flag: working, without events or turned off', () => {
    const queue = buildAttentionItems(
      input({
        sources: [
          source('T02', 'ACTIVE', 5),
          source('T03', 'IDLE', 6_000),
          source('T05', 'IDLE', null),
          source('T07', 'DISABLED', null),
        ],
      }),
      t,
      NOW,
    );

    expect(queue.total).toBe(0);
  });

  it('lists an alert, a disconnected source and the students at risk, with the route of each', () => {
    const queue = buildAttentionItems(
      input({
        alerts: [alert('a1', 60)],
        sources: [source('T03', 'DISCONNECTED', 47)],
        highRiskStudents: 6,
        riskCourseId: 'C-1',
      }),
      t,
      NOW,
    );

    expect(queue.items.map(item => [item.kind, item.route])).toEqual([
      ['alert', '/admin/alerts'],
      ['risk', '/admin/reports/teacher/C-1'],
      ['source', '/admin/ingestion'],
    ]);
  });

  it('puts what is already wrong before what is about to be, whatever the age', () => {
    const queue = buildAttentionItems(
      input({ alerts: [alert('new', 1)], sources: [source('T03', 'DISCONNECTED', 600)] }),
      t,
      NOW,
    );

    expect(queue.items.map(item => item.severity)).toEqual(['danger', 'warning']);
  });

  it('puts the oldest alert first', () => {
    const queue = buildAttentionItems(
      input({ alerts: [alert('recent', 5), alert('old', 500), alert('mid', 90)] }),
      t,
      NOW,
    );

    expect(queue.items.map(item => item.id)).toEqual(['alert-old', 'alert-mid', 'alert-recent']);
  });

  it('puts the disconnected source that has been silent the longest first, and the one that never published before all', () => {
    const queue = buildAttentionItems(
      input({
        sources: [
          source('T02', 'DISCONNECTED', 45),
          source('T05', 'IDLE', null),
          source('T03', 'DISCONNECTED', 300),
          source('T08', 'DISCONNECTED', null),
        ],
      }),
      t,
      NOW,
    );

    expect(queue.items.map(item => item.id)).toEqual(['source-T08', 'source-T03', 'source-T02']);
  });

  it('puts a failing source before a disconnected one, with the weight the monitor gives each', () => {
    const queue = buildAttentionItems(
      input({ sources: [source('T03', 'DISCONNECTED', 300), source('T05', 'FAILING', 10)] }),
      t,
      NOW,
    );

    expect(queue.items.map(item => [item.id, item.severity])).toEqual([
      ['source-T05', 'danger'],
      ['source-T03', 'warning'],
    ]);
  });

  it('words a failing source by its unresolved errors and a disconnected one by its last event', () => {
    const queue = buildAttentionItems(
      input({ sources: [source('T05', 'FAILING', 10), source('T08', 'DISCONNECTED', null)] }),
      t,
      NOW,
    );

    expect(queue.items[0].title).toContain('admin.backoffice.home.attention.source.failingTitle');
    expect(queue.items[0].detail).toContain('admin.backoffice.home.attention.source.failingDetail');
    expect(queue.items[0].detail).toContain('"count":2');
    expect(queue.items[1].title).toContain(
      'admin.backoffice.home.attention.source.disconnectedTitle',
    );
    expect(queue.items[1].detail).toBe('admin.backoffice.home.attention.source.never');
  });

  it('uses the singular for a single student at risk, and no item for none', () => {
    const one = buildAttentionItems(input({ highRiskStudents: 1, riskCourseId: 'C-1' }), t, NOW);
    const none = buildAttentionItems(input({ highRiskStudents: 0, riskCourseId: 'C-1' }), t, NOW);

    expect(one.items[0].title).toContain('risk.titleOne');
    expect(none.items).toEqual([]);
  });

  it('sends to the teacher panel without a course when none is selected', () => {
    const queue = buildAttentionItems(input({ highRiskStudents: 2 }), t, NOW);

    expect(queue.items[0].route).toBe('/admin/reports/teacher');
  });

  it('sends an ADMIN to the academic summary, on the course of the figure when there is one', () => {
    const course = buildAttentionItems(
      input({ highRiskStudents: 2, riskCourseId: 'C-1', riskTarget: 'summary' }),
      t,
      NOW,
    );
    const platform = buildAttentionItems(
      input({ highRiskStudents: 2, riskTarget: 'summary' }),
      t,
      NOW,
    );

    expect(course.items[0].route).toBe('/admin/reports/academic-summary');
    expect(course.items[0].queryParams).toEqual({ courseId: 'C-1' });
    expect(course.items[0].action).toBe('admin.backoffice.home.attention.risk.actionSummary');
    expect(platform.items[0].route).toBe('/admin/reports/academic-summary');
    expect(platform.items[0].queryParams).toBeUndefined();
  });

  it('lists no risk item when the account has no screen to read it in', () => {
    const queue = buildAttentionItems(input({ highRiskStudents: 2, riskTarget: null }), t, NOW);

    expect(queue.items.some(item => item.id === 'risk')).toBe(false);
  });

  it('counts the enrollments of the whole platform when no course is selected', () => {
    const one = buildAttentionItems(input({ highRiskStudents: 1 }), t, NOW);
    const many = buildAttentionItems(input({ highRiskStudents: 4 }), t, NOW);

    expect(one.items[0].title).toContain('risk.titlePlatformOne');
    expect(many.items[0].title).toContain('risk.titlePlatformMany');
    expect(many.items[0].detail).toBe('admin.backoffice.home.attention.risk.detailPlatform');
  });

  it('words an alert of the whole platform apart from one of a course', () => {
    const queue = buildAttentionItems(
      input({ alerts: [alert('c', 5, 'C-9'), alert('p', 10, null)] }),
      t,
      NOW,
    );
    const details = Object.fromEntries(queue.items.map(item => [item.id, item.detail]));

    expect(details['alert-c']).toContain('detailCourse');
    expect(details['alert-p']).toContain('detailPlatform');
  });

  it('names the course of an alert and of the risk item with the lookup it is given', () => {
    const names: Record<string, string> = { 'C-9': 'Programación IV' };
    const queue = buildAttentionItems(
      input({
        alerts: [alert('c', 5, 'C-9')],
        highRiskStudents: 2,
        riskCourseId: 'C-9',
        courseName: id => names[id] ?? id,
      }),
      t,
      NOW,
    );
    const details = Object.fromEntries(queue.items.map(item => [item.id, item.detail]));

    expect(details['alert-c']).toContain('"course":"Programación IV"');
    expect(details['risk']).toContain('"course":"Programación IV"');
  });

  it('calls the course unnamed instead of showing its id when no lookup is given', () => {
    const courseId = '0776184b-80eb-4727-b626-ad50de2c057b';
    const queue = buildAttentionItems(
      input({ alerts: [alert('c', 5, courseId)], highRiskStudents: 2, riskCourseId: courseId }),
      t,
      NOW,
    );
    const details = queue.items.map(item => item.detail).join(' ');

    expect(details).toContain('admin.courseCatalog.unnamed');
    expect(details).not.toContain(courseId.slice(0, 8));
  });

  it('names the silent source by its team name, not by its code', () => {
    const named = (key: string, params?: Record<string, string | number>): string =>
      key === 'admin.teamNames.T02' ? 'Courses' : t(key, params);

    const queue = buildAttentionItems(
      input({ sources: [source('T02', 'DISCONNECTED', 45)] }),
      named,
      NOW,
    );

    expect(queue.items[0].title).toContain('"source":"Courses"');
  });

  it('keeps the Spanish team name, never the key, when the dictionary has no entry', () => {
    const queue = buildAttentionItems(
      input({ sources: [source('T02', 'DISCONNECTED', 45)] }),
      t,
      NOW,
    );

    expect(queue.items[0].title).toContain('"source":"Cursos"');
    expect(queue.items[0].title).not.toContain('admin.teamNames');
  });

  it('keeps the most urgent items and counts the rest', () => {
    const alerts = Array.from({ length: MAX_ATTENTION_ITEMS + 3 }, (_, i) => alert(`a${i}`, i + 1));

    const queue = buildAttentionItems(input({ alerts }), t, NOW);

    expect(queue.items.length).toBe(MAX_ATTENTION_ITEMS);
    expect(queue.total).toBe(MAX_ATTENTION_ITEMS + 3);
    expect(queue.hidden).toBe(3);
  });
});

describe('agoOf', () => {
  const CASES: readonly (readonly [number, 'minutes' | 'hours' | 'days', number])[] = [
    [0, 'minutes', 0],
    [47, 'minutes', 47],
    [59.4, 'minutes', 59],
    [60, 'hours', 1],
    [180, 'hours', 3],
    [1_440, 'days', 1],
    [4_320, 'days', 3],
    [-5, 'minutes', 0],
  ];

  for (const [minutes, unit, count] of CASES) {
    it(`agoOf_${minutes}_minutes_returns_${count}_${unit}`, () => {
      expect(agoOf(minutes)).toEqual({ unit, count });
    });
  }
});
