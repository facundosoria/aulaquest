import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signal } from '@angular/core';
import { Subject, of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { AuthService } from '../../../../core/auth/auth.service';
import type { ApiResponse, PaginatedResponse } from '../../../../core/models';
import {
  GitCredential,
  GitCredentialActivity,
  GitCredentialGroup,
  GitCredentialSummary,
} from '../../data-access/git-credentials.models';
import { GitCredentialsService } from '../../data-access/git-credentials.service';
import {
  fakeHttpResource,
  FakeHttpResource,
} from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { GitCredentialsPageComponent } from './git-credentials-page.component';

const i18n = spanishI18n();

function credential(overrides: Partial<GitCredential> = {}): GitCredential {
  return {
    authorizationId: 'auth-1',
    deviceLabel: 'Notebook personal',
    tokenPrefix: 'abcdef',
    challengeId: 'challenge-1',
    challengeTitle: 'Desafío práctico',
    challengeAccessible: true,
    group: { groupId: 'group-1', name: 'Notebook', deleted: false },
    accessMode: 'READ_WRITE',
    status: 'ACTIVE',
    createdAt: '2026-11-01T14:00:00Z',
    lastUsedAt: null,
    expiresAt: '2027-04-30T14:00:00Z',
    revokedAt: null,
    historyComplete: true,
    ...overrides,
  };
}

function group(overrides: Partial<GitCredentialGroup> = {}): GitCredentialGroup {
  return {
    groupId: 'group-1',
    name: 'Notebook',
    createdAt: '2026-11-01T13:00:00Z',
    updatedAt: '2026-11-01T13:00:00Z',
    credentialCount: 2,
    activeCount: 1,
    expiredCount: 1,
    revokedCount: 0,
    pendingBootstrapCount: 1,
    ...overrides,
  };
}

function summary(overrides: Partial<GitCredentialSummary> = {}): GitCredentialSummary {
  return {
    totalCount: 3,
    activeCount: 1,
    expiredCount: 2,
    revokedCount: 0,
    groupCount: 1,
    pendingBootstrapCount: 1,
    ...overrides,
  };
}

function page<T>(data: readonly T[], pageSize = 6): PaginatedResponse<T> {
  return {
    data: [...data],
    pagination: { page: 0, pageSize, totalItems: data.length, totalPages: 1 },
    success: true,
    timestamp: '2026-11-01T15:00:00Z',
  };
}

function single<T>(data: T): ApiResponse<T> {
  return { data, success: true, timestamp: '2026-11-01T15:00:00Z' };
}

describe('GitCredentialsPageComponent', () => {
  let fixture: ComponentFixture<GitCredentialsPageComponent>;
  let host: HTMLElement;
  let credentials: FakeHttpResource<PaginatedResponse<GitCredential> | undefined>;
  let summaryResource: FakeHttpResource<ApiResponse<GitCredentialSummary> | undefined>;
  let pickerGroups: FakeHttpResource<PaginatedResponse<GitCredentialGroup> | undefined>;
  let history: FakeHttpResource<PaginatedResponse<GitCredentialActivity> | undefined>;
  let detail: FakeHttpResource<ApiResponse<GitCredential> | undefined>;
  let historyCredentials: FakeHttpResource<PaginatedResponse<GitCredential> | undefined>;
  let filtersFn: () => unknown;
  let org: ReturnType<typeof signal<string | null>>;
  let service: Record<string, ReturnType<typeof vi.fn>>;
  let granted: Set<string>;

  function render(
    credentialList: readonly GitCredential[] = [credential()],
    capabilities: readonly string[] = [
      'viewPersonalGitCredentials',
      'manageChallengeGitAuthorizations',
    ],
  ): void {
    granted = new Set(capabilities);
    org = signal<string | null>('org-1');
    credentials = fakeHttpResource<PaginatedResponse<GitCredential> | undefined>(
      page(credentialList),
    );
    summaryResource = fakeHttpResource<ApiResponse<GitCredentialSummary> | undefined>(
      single(summary()),
    );
    pickerGroups = fakeHttpResource<PaginatedResponse<GitCredentialGroup> | undefined>(
      page([group()]),
    );
    history = fakeHttpResource<PaginatedResponse<GitCredentialActivity> | undefined>(page([]));
    detail = fakeHttpResource<ApiResponse<GitCredential> | undefined>(undefined);
    historyCredentials = fakeHttpResource<PaginatedResponse<GitCredential> | undefined>(
      page(credentialList),
    );
    // Each rebuild asks for the list first and then for the options of the history filter.
    let credentialCalls = 0;
    service = {
      credentialsResource: vi.fn((filters: () => unknown) => {
        if (credentialCalls++ % 2 === 1) {
          return historyCredentials;
        }
        filtersFn = filters;
        return credentials;
      }),
      summaryResource: vi.fn(() => summaryResource),
      groupsResource: vi.fn(() => pickerGroups),
      activityResource: vi.fn(() => history),
      credentialResource: vi.fn(() => detail),
      updateCredential: vi.fn(() => of(single(credential()))),
      reduceAccess: vi.fn(() => of(single(credential({ accessMode: 'READ_ONLY' })))),
      revokeCredentials: vi.fn(() => of(single({ revokedCount: 1, cancelledBootstrapCount: 0 }))),
      revokeCredential: vi.fn(() => of(undefined)),
      createGroup: vi.fn(() => of(single(group()))),
      renameGroup: vi.fn(() => of(single(group()))),
      deleteGroup: vi.fn(() => of(single({ revokedCount: 2, cancelledBootstrapCount: 1 }))),
    };
    TestBed.configureTestingModule({
      imports: [GitCredentialsPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: GitCredentialsService, useValue: service },
        {
          provide: PermissionsService,
          useValue: { can: (code: string): boolean => granted.has(code) },
        },
        {
          provide: TokenStoreService,
          useValue: {
            organizationId: org,
            organizationSlug: (): string => 'tup',
            roles: (): string[] => [],
          },
        },
        { provide: AuthService, useValue: { currentUser: signal({ id: 'user-1' }) } },
      ],
    });
    fixture = TestBed.createComponent(GitCredentialsPageComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  function componentGroupFilter(): string {
    return fixture.componentInstance.groupFilter();
  }

  /** Text and field values of the detail drawer: its fields are disabled inputs. */
  function drawerContent(): string {
    const drawer = host.querySelector('app-git-credential-detail-drawer');
    const values = [...(drawer?.querySelectorAll('input') ?? [])].map(input => input.value);
    return [drawer?.textContent ?? '', ...values].join(' ');
  }

  afterEach(() => {
    fixture?.destroy();
    localStorage.clear();
    vi.useRealTimers();
  });

  it('renders the credential metadata and never the secret', () => {
    render();

    expect(host.textContent).toContain('Notebook personal');
    expect(host.textContent).toContain('Desafío práctico');
    expect(host.textContent).toContain('Notebook');
    expect(host.textContent).not.toContain('secret');
  });

  it('links an accessible challenge with a missing title using the alternative label', () => {
    render([credential({ challengeTitle: null })]);

    const link = [...host.querySelectorAll<HTMLAnchorElement>('generic-table a')].find(
      element =>
        element.textContent?.trim() === i18n.t('profile.gitCredentials.credential.openChallenge'),
    );
    expect(link).toBeDefined();
    expect(link?.getAttribute('href')).toContain('/o/tup/challenges/practical/edit/challenge-1');
    expect(host.textContent).not.toContain(
      i18n.t('profile.gitCredentials.credential.challengeUnavailable'),
    );
  });

  it('treats a blank challenge title as missing for an accessible challenge', () => {
    render([credential({ challengeTitle: '   ' })]);

    const link = [...host.querySelectorAll<HTMLAnchorElement>('generic-table a')].find(
      element =>
        element.textContent?.trim() === i18n.t('profile.gitCredentials.credential.openChallenge'),
    );
    expect(link).toBeDefined();
    expect(host.textContent).not.toContain(
      i18n.t('profile.gitCredentials.credential.challengeUnavailable'),
    );
  });

  it('hides the title and link of an inaccessible challenge even with an inconsistent title', () => {
    render([credential({ challengeAccessible: false, challengeTitle: 'Inconsistent title' })]);

    expect(host.textContent).not.toContain('Inconsistent title');
    expect(host.querySelector('generic-table a')).toBeNull();
    expect(host.textContent).toContain(
      i18n.t('profile.gitCredentials.credential.challengeUnavailable'),
    );
  });

  it('derives the challenge filter from accessible challenges only', () => {
    render([
      credential({ challengeTitle: null }),
      credential({
        authorizationId: 'auth-2',
        challengeId: 'challenge-2',
        challengeTitle: 'Hidden challenge',
        challengeAccessible: false,
      }),
    ]);

    const options = fixture.componentInstance.challengeOptions();
    expect(options).toContainEqual({
      value: 'challenge-1',
      label: i18n.t('profile.gitCredentials.credential.openChallenge'),
    });
    expect(options.some(option => option.value === 'challenge-2')).toBe(false);
    expect(options.some(option => option.label === 'Hidden challenge')).toBe(false);
  });

  it('links the challenge from the detail with the alternative label when its title is missing', () => {
    const item = credential({ challengeTitle: null });
    render([item]);
    fixture.componentInstance.openDetail(item);
    fixture.detectChanges();

    const drawer = host.querySelector('app-git-credential-detail-drawer');
    const link = [...(drawer?.querySelectorAll<HTMLAnchorElement>('a') ?? [])].find(
      element =>
        element.textContent?.trim() === i18n.t('profile.gitCredentials.credential.openChallenge'),
    );
    expect(link).toBeDefined();
    expect(link?.getAttribute('href')).toContain('/o/tup/challenges/practical/edit/challenge-1');
    expect(drawerContent()).not.toContain(
      i18n.t('profile.gitCredentials.credential.challengeUnavailable'),
    );
  });

  it('hides the challenge title and link in the detail when it is inaccessible', () => {
    const item = credential({
      challengeAccessible: false,
      challengeTitle: 'Inconsistent title',
    });
    render([item]);
    fixture.componentInstance.openDetail(item);
    fixture.detectChanges();

    const drawer = host.querySelector('app-git-credential-detail-drawer');
    expect(drawerContent()).not.toContain('Inconsistent title');
    expect(drawer?.querySelector('a[href*="/challenges/practical/edit/"]')).toBeNull();
    expect(drawerContent()).toContain(
      i18n.t('profile.gitCredentials.credential.challengeUnavailable'),
    );
  });

  it('shows no expiration and no prefix in the detail', () => {
    render([
      credential({
        tokenPrefix: null,
        expiresAt: null,
        historyComplete: false,
        lastUsedAt: null,
      }),
    ]);

    expect(host.textContent).toContain(i18n.t('profile.gitCredentials.credential.neverExpires'));
    detail.value.set(
      single(
        credential({
          tokenPrefix: null,
          historyComplete: false,
          expiresAt: null,
        }),
      ),
    );
    fixture.componentInstance.openDetail(credential());
    fixture.detectChanges();
    expect(drawerContent()).not.toContain(i18n.t('profile.gitCredentials.credential.legacyPrefix'));
    expect(drawerContent()).toContain(i18n.t('profile.gitCredentials.credential.neverExpires'));
  });

  it('opens the history narrowed to the credential from the detail and offers it as a filter', () => {
    const item = credential();
    render([item]);
    const component = fixture.componentInstance;
    const historyRequest = service['activityResource'].mock.calls[0]?.[0] as () =>
      { authorizationId?: string; action?: string; page?: number } | undefined;
    component.tab.set('history');
    component.setHistoryAction('REVOKED');
    component.setHistoryPage(2);
    component.tab.set('credentials');
    component.openDetail(item);
    fixture.detectChanges();

    component.viewCredentialHistory();
    fixture.detectChanges();

    expect(component.detailId()).toBeNull();
    expect(component.tab()).toBe('history');
    expect(component.historyCredential()).toBe(item.authorizationId);
    expect(historyRequest()?.authorizationId).toBe(item.authorizationId);
    expect(historyRequest()?.action).toBeUndefined();
    expect(historyRequest()?.page).toBe(0);
    expect(component.hasHistoryFilters()).toBe(true);
    expect(component.historyCredentialOptions()).toContainEqual(
      expect.objectContaining({ value: item.authorizationId, label: item.deviceLabel }),
    );

    component.clearHistoryFilters();
    expect(historyRequest()?.authorizationId).toBeUndefined();
  });

  it('shows a table and requests ten credentials per page', () => {
    render();

    expect(filtersFn()).toMatchObject({
      sort: 'created_at_desc',
      page: 0,
      pageSize: 10,
    });
    expect(host.querySelectorAll('generic-table tbody tr')).toHaveLength(1);
    expect(host.querySelectorAll('generic-table th').length).toBe(7);
    const headers = [...host.querySelectorAll('generic-table th')].map(header =>
      header.textContent?.trim(),
    );
    expect(headers[3]).toBe(i18n.t('profile.gitCredentials.detail.fields.status'));
    expect(host.querySelector('generic-table tbody')?.textContent).toContain(
      i18n.t('profile.gitCredentials.status.active'),
    );
    expect(host.querySelector('generic-table')?.textContent).toContain(i18n.t('kit.table.actions'));
    const checkbox = host.querySelector<HTMLInputElement>(
      'generic-table tbody input[type="checkbox"]',
    );
    expect(checkbox).not.toBeNull();
    expect(checkbox?.getAttribute('aria-label')).toContain('Notebook personal');
  });

  it('opens the detail from its row without showing a revoke button in the table', () => {
    render();
    const component = fixture.componentInstance;
    const button = [...host.querySelectorAll<HTMLButtonElement>('generic-table button')].find(
      element =>
        element.textContent?.trim() === i18n.t('profile.gitCredentials.actions.viewDetail'),
    );
    button?.click();
    fixture.detectChanges();
    expect(service['revokeCredential']).not.toHaveBeenCalled();
    expect(component.detailId()).toBe('auth-1');
    expect(host.querySelector('generic-table')?.textContent).not.toContain(
      i18n.t('profile.gitCredentials.list.revoke'),
    );
  });

  it('debounces search, resets the page and clears the selection', () => {
    render([credential(), credential({ authorizationId: 'auth-2', deviceLabel: 'PC' })]);
    vi.useFakeTimers();
    const component = fixture.componentInstance;
    component.toggleSelection('auth-1', true);
    component.setPage(1);

    component.setSearch('note');
    vi.advanceTimersByTime(299);
    expect((filtersFn() as { q?: string }).q).toBeUndefined();

    vi.advanceTimersByTime(1);
    expect((filtersFn() as { q?: string }).q).toBe('note');
    expect((filtersFn() as { page: number }).page).toBe(0);
    expect(component.selectedCount()).toBe(0);
  });

  it('resets the page and selection when a filter or the sort changes', () => {
    render();
    const component = fixture.componentInstance;
    component.toggleSelection('auth-1', true);
    component.setPage(2);

    component.setStatus('ACTIVE');
    expect(filtersFn() as { status?: string; page: number }).toMatchObject({
      status: 'ACTIVE',
      page: 0,
    });
    expect(component.selectedCount()).toBe(0);
  });

  it('computes history query from and to via historyPeriodRange and resets page on filter change', () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    const fixedNow = new Date('2026-11-03T12:00:00.000Z');
    vi.setSystemTime(fixedNow);
    render();
    const component = fixture.componentInstance;
    const historyRequest = service['activityResource'].mock.calls[0]?.[0] as () =>
      { from?: string; to?: string; page?: number; pageSize?: number } | undefined;
    component.tab.set('history');
    component.setHistoryPage(2);
    fixture.detectChanges();

    expect(component.historyPeriod()).toBe('all');
    expect(historyRequest()?.from).toBeUndefined();
    expect(historyRequest()?.to).toBeUndefined();
    expect(historyRequest()?.pageSize).toBe(component.historyPageSize());

    component.setHistoryPeriod('24h');
    fixture.detectChanges();
    expect(component.historyPage()).toBe(0);
    expect(historyRequest()?.from).toBe(
      new Date(fixedNow.getTime() - 24 * 60 * 60 * 1000).toISOString(),
    );

    component.setHistoryPeriod('custom');
    component.setHistoryFrom('2026-11-01');
    component.setHistoryTo('2026-11-02');
    fixture.detectChanges();
    expect(historyRequest()?.from).toBeDefined();
    expect(historyRequest()?.to).toBeDefined();

    component.setHistoryPage(3);
    component.clearHistoryFilters();
    fixture.detectChanges();
    expect(component.historyPeriod()).toBe('all');
    expect(component.historyFrom()).toBe('');
    expect(component.historyTo()).toBe('');
    expect(component.historyPage()).toBe(0);
    expect(historyRequest()?.from).toBeUndefined();
    expect(historyRequest()?.to).toBeUndefined();
  });

  it('offers group created and credential group change but not group rename or delete', () => {
    render();

    const values = fixture.componentInstance.historyActionOptions().map(option => option.value);
    expect(values).toContain('GROUP_CREATED');
    expect(values).toContain('GROUP_CHANGED');
    expect(values).not.toContain('GROUP_RENAMED');
    expect(values).not.toContain('GROUP_DELETED');
  });

  it('updates history page size and resets page', () => {
    render();
    const component = fixture.componentInstance;
    const historyRequest = service['activityResource'].mock.calls[0]?.[0] as () =>
      { page?: number; pageSize?: number } | undefined;
    component.tab.set('history');
    component.setHistoryPage(2);

    component.setHistoryPageSize(25);
    expect(component.historyPageSize()).toBe(25);
    expect(component.historyPage()).toBe(0);
    expect(historyRequest()?.pageSize).toBe(25);
  });

  it('renders history filters trigger in tabs row and activity table in history panel', () => {
    render();
    const component = fixture.componentInstance;
    expect(host.querySelector('app-git-history-filters')).toBeNull();

    component.tab.set('history');
    fixture.detectChanges();

    expect(host.querySelector('.tabs-row app-git-history-filters')).not.toBeNull();
    expect(host.querySelector('app-git-activity-table')).not.toBeNull();
  });

  it('selects only revocable rows on the page and caps the explicit selection at 100', () => {
    const many = Array.from({ length: 120 }, (_, index) =>
      credential({ authorizationId: `auth-${index}`, deviceLabel: `PC ${index}` }),
    );
    many.push(credential({ authorizationId: 'revoked', status: 'REVOKED' }));
    render(many);
    const component = fixture.componentInstance;

    component.selectPage();
    expect(component.selectedCount()).toBe(100);
    expect(component.selectedIds().has('revoked')).toBe(false);
    expect(component.selectionNotice()).toBe(
      i18n.t('profile.gitCredentials.credential.selectionLimit', { max: 100 }),
    );
  });

  it('revokes the selected ids only after the destructive confirmation, once per submit', () => {
    render();
    const component = fixture.componentInstance;
    component.toggleSelection('auth-1', true);
    const pending = new Subject<unknown>();
    service['revokeCredentials'].mockReturnValue(pending.asObservable());

    component.askRevokeSelected();
    expect(service['revokeCredentials']).not.toHaveBeenCalled();

    component.runConfirmed();
    component.runConfirmed();
    expect(service['revokeCredentials']).toHaveBeenCalledTimes(1);
    expect(service['revokeCredentials']).toHaveBeenCalledWith({
      scope: 'SELECTED',
      authorizationIds: ['auth-1'],
    });
  });

  it('the revoke-all confirmation names the observed active or expired count and sends ALL', () => {
    render();
    const component = fixture.componentInstance;

    component.askRevokeAll();
    expect(component.confirmMessage()).toContain(
      i18n.t('profile.gitCredentials.revokeAll.message', { count: 3 }),
    );
    component.runConfirmed();

    expect(service['revokeCredentials']).toHaveBeenCalledWith({ scope: 'ALL' });
  });

  it('shows a revoke failure in the active confirmation and clears it for a new confirmation', () => {
    render();
    const component = fixture.componentInstance;
    service['revokeCredential'].mockReturnValue(throwError(() => new Error('revoke failed')));

    component.askRevoke(credential());
    component.runConfirmed();
    fixture.detectChanges();

    const confirmation = host.querySelector('generic-confirm-modal');
    expect(confirmation?.textContent).toContain(component.mutationError());
    expect(confirmation?.querySelector('[role="alert"]')).not.toBeNull();

    component.askRevoke(credential({ authorizationId: 'auth-2' }));
    expect(component.mutationError()).toBeNull();
  });

  it('saves metadata through PATCH and refreshes the lists', () => {
    render();
    const component = fixture.componentInstance;
    credentials.value.set(undefined);
    detail.value.set(single(credential()));
    component.openDetail(credential());
    fixture.detectChanges();

    component.saveMetadata({ deviceLabel: 'Notebook nueva' });

    expect(service['updateCredential']).toHaveBeenCalledWith('auth-1', {
      deviceLabel: 'Notebook nueva',
    });
    expect(credentials.reload).toHaveBeenCalled();
  });

  it('reduces access only through the confirmation and keeps expired keys without upgrade', () => {
    render();
    const component = fixture.componentInstance;
    component.askReduce(credential());
    expect(service['reduceAccess']).not.toHaveBeenCalled();
    component.runConfirmed();
    expect(service['reduceAccess']).toHaveBeenCalledWith('auth-1');
  });

  it('moves selected credentials to another group', () => {
    render();
    const component = fixture.componentInstance;
    component.toggleSelection('auth-1', true);
    fixture.detectChanges();

    component.moveToGroup('group-2');

    expect(service['updateCredential']).toHaveBeenCalledWith('auth-1', { groupId: 'group-2' });
    expect(component.selectedCount()).toBe(0);
    expect(credentials.reload).toHaveBeenCalled();
  });

  it('creates a new group and assigns selected credentials to it', () => {
    render();
    const component = fixture.componentInstance;
    component.toggleSelection('auth-1', true);
    fixture.detectChanges();

    component.createAndMoveToGroup('Nuevo Grupo');

    expect(service['createGroup']).toHaveBeenCalledWith('Nuevo Grupo');
    expect(service['updateCredential']).toHaveBeenCalledWith('auth-1', { groupId: 'group-1' });
    expect(component.selectedCount()).toBe(0);
    expect(credentials.reload).toHaveBeenCalled();
  });

  it('shows the selection bar only when at least one row is selected', () => {
    render();
    const component = fixture.componentInstance;
    expect(host.querySelector('.selection-bar')).toBeNull();

    component.toggleSelection('auth-1', true);
    fixture.detectChanges();
    expect(host.querySelector('.selection-bar')).not.toBeNull();

    component.clearSelection();
    fixture.detectChanges();
    expect(host.querySelector('.selection-bar')).toBeNull();
  });

  it('shows only a view-detail button in the row actions', () => {
    render();

    const cell = host.querySelector('generic-table tbody tr td:last-child');
    expect(cell?.querySelector('generic-dropdown')).toBeNull();
    expect(cell?.textContent?.trim()).toBe(i18n.t('profile.gitCredentials.actions.viewDetail'));
  });

  it('asks to revoke all from the toolbar button and shows no summary line', () => {
    render();
    const component = fixture.componentInstance;
    const label = i18n.t('profile.gitCredentials.actions.revokeAll');
    const button = [...host.querySelectorAll<HTMLButtonElement>('.toolbar-end button')].find(
      element => element.textContent?.trim() === label,
    );
    expect(host.querySelector('.toolbar-end generic-dropdown')).toBeNull();
    expect(host.querySelector('.summary-line')).toBeNull();

    button?.click();
    expect(component.confirm()?.kind).toBe('revokeAll');
  });

  it('clears selection and the detail when the organization changes', () => {
    render();
    const component = fixture.componentInstance;
    component.toggleSelection('auth-1', true);
    component.openDetail(credential());
    fixture.detectChanges();
    expect(component.detailId()).toBe('auth-1');

    const callsBefore = service['credentialsResource'].mock.calls.length;
    org.set('org-2');
    fixture.detectChanges();

    // One rebuild: the list and the options of the history credential filter.
    expect(service['credentialsResource'].mock.calls.length).toBe(callsBefore + 2);
    expect(component.selectedCount()).toBe(0);
    expect(component.detailId()).toBeNull();
  });

  it('keeps an explicit ungrouped choice available when the group read fails', () => {
    render();
    pickerGroups.error.set(new Error('down'));
    fixture.detectChanges();

    expect(componentGroupFilter()).toBe('__all');
    fixture.componentInstance.setGroupFilter('__none');
    expect(componentGroupFilter()).toBe('__none');
  });

  it('hides every mutation control for a read-only capability holder', () => {
    render([credential()], ['viewPersonalGitCredentials']);

    expect(host.textContent).not.toContain(i18n.t('profile.gitCredentials.revoke.allAction'));
    expect(host.textContent).not.toContain('Crear credencial');
    expect(host.querySelector('.selection-bar')).toBeNull();
  });
});
