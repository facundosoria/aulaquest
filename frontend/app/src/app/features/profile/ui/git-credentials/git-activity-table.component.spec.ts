import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { GitCredentialActivity } from '../../data-access/git-credentials.models';
import { GitActivityTableComponent } from './git-activity-table.component';

describe('GitActivityTableComponent', () => {
  let fixture: ComponentFixture<GitActivityTableComponent>;
  let component: GitActivityTableComponent;

  const extraI18n: Record<string, string> = {
    'profile.gitCredentials.history.tableCaption': 'Historial de credenciales de Git',
    'profile.gitCredentials.history.columns.occurredAt': 'Fecha y hora',
    'profile.gitCredentials.history.columns.action': 'Acción',
    'profile.gitCredentials.history.columns.outcome': 'Resultado',
    'profile.gitCredentials.history.columns.credential': 'Credencial',
  };

  function createActivity(overrides: Partial<GitCredentialActivity> = {}): GitCredentialActivity {
    return {
      eventId: 'evt-1',
      occurredAt: '2026-11-14T18:42:00.000Z',
      authorizationId: 'auth-1',
      deviceLabel: 'Notebook de Ana',
      challengeId: 'sql-3',
      groupId: null,
      groupName: null,
      action: 'GIT_WRITE',
      outcome: 'SUCCEEDED',
      reasonCode: null,
      changes: [],
      ...overrides,
    };
  }

  function setup(
    inputs: Partial<{
      activities: GitCredentialActivity[];
      total: number;
      page: number;
      pageSize: number;
      pageSizeOptions: number[];
      loading: boolean;
      error: string | null;
    }> = {},
  ): void {
    TestBed.configureTestingModule({
      imports: [GitActivityTableComponent],
      providers: [provideSpanishI18n(extraI18n)],
    });

    fixture = TestBed.createComponent(GitActivityTableComponent);
    component = fixture.componentInstance;

    if (inputs.activities !== undefined)
      fixture.componentRef.setInput('activities', inputs.activities);
    if (inputs.total !== undefined) fixture.componentRef.setInput('total', inputs.total);
    if (inputs.page !== undefined) fixture.componentRef.setInput('page', inputs.page);
    if (inputs.pageSize !== undefined) fixture.componentRef.setInput('pageSize', inputs.pageSize);
    if (inputs.pageSizeOptions !== undefined)
      fixture.componentRef.setInput('pageSizeOptions', inputs.pageSizeOptions);
    if (inputs.loading !== undefined) fixture.componentRef.setInput('loading', inputs.loading);
    if (inputs.error !== undefined) fixture.componentRef.setInput('error', inputs.error);

    fixture.detectChanges();
  }

  it('renders skeleton placeholders while loading with no activities', () => {
    setup({ loading: true, activities: [] });
    const skeletons = fixture.debugElement.query(By.css('.skeletons'));
    expect(skeletons).not.toBeNull();
  });

  it('renders error callout and emits retry on action click', () => {
    setup({ error: 'Connection failed', activities: [] });
    let retried = false;
    component.retry.subscribe(() => {
      retried = true;
    });

    const callout = fixture.debugElement.query(By.css('generic-callout'));
    expect(callout).not.toBeNull();
    const calloutEl = callout.nativeElement as HTMLElement;
    expect(calloutEl.textContent).toContain('Connection failed');

    const retryBtn = fixture.debugElement.query(By.css('generic-button'));
    const retryEl = retryBtn.nativeElement as HTMLElement;
    retryEl.click();
    expect(retried).toBe(true);
  });

  it('renders empty state when there are no activities', () => {
    setup({ activities: [], loading: false, error: null });
    const empty = fixture.debugElement.query(By.css('generic-empty-state'));
    expect(empty).not.toBeNull();
  });

  it('renders table rows and resolves status dot colors', () => {
    const act1 = createActivity({
      eventId: 'evt-1',
      action: 'GIT_WRITE',
      outcome: 'SUCCEEDED',
      deviceLabel: 'Notebook de Ana',
    });
    const act2 = createActivity({
      eventId: 'evt-2',
      action: 'GIT_AUTHENTICATION',
      outcome: 'REJECTED',
      reasonCode: 'EXPIRED',
    });
    const act3 = createActivity({
      eventId: 'evt-3',
      action: 'GIT_WRITE',
      outcome: 'FAILED',
      reasonCode: 'UPSTREAM',
    });

    setup({ activities: [act1, act2, act3], total: 3 });

    const table = fixture.debugElement.query(By.css('generic-table'));
    expect(table).not.toBeNull();

    const rows = component.rows();
    expect(rows.length).toBe(3);

    expect(component.outcomeDotColor(rows[0])).toBe('var(--tpi-success)');
    expect(component.outcomeDotColor(rows[1])).toBe('var(--tpi-danger)');
    expect(component.outcomeDotColor(rows[2])).toBe('var(--tpi-warning)');
  });

  it('has no detail or device column', () => {
    setup({ activities: [createActivity({ reasonCode: 'EXPIRED' })], total: 1 });

    expect(component.columns().map(column => column.key)).toEqual([
      'occurredAt',
      'action',
      'outcome',
      'credential',
    ]);
    expect(component.rows()[0]['detail']).toBeUndefined();
  });

  it('formats groupName when deviceLabel is absent', () => {
    const groupActivity = createActivity({
      eventId: 'evt-group',
      authorizationId: null,
      deviceLabel: null,
      groupId: 'grp-1',
      groupName: 'Mi notebook',
      action: 'GROUP_CREATED',
    });

    setup({ activities: [groupActivity], total: 1 });
    const rows = component.rows();
    expect(rows[0]['credential']).toBe('Mi notebook');
    expect(rows[0]['device']).toBeUndefined();
  });

  it('emits pageChange and pageSizeChange from pagination', () => {
    setup({
      activities: [createActivity()],
      total: 50,
      page: 0,
      pageSize: 10,
      pageSizeOptions: [10, 20, 50],
    });

    let newPage = -1;
    let newSize = -1;
    component.pageChange.subscribe(p => (newPage = p));
    component.pageSizeChange.subscribe(s => (newSize = s));

    const pagination = fixture.debugElement.query(By.css('generic-pagination'));
    expect(pagination).not.toBeNull();

    pagination.triggerEventHandler('pageChange', 1);
    expect(newPage).toBe(1);

    pagination.triggerEventHandler('pageSizeChange', 20);
    expect(newSize).toBe(20);
  });
});
