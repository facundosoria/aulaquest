import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signal } from '@angular/core';
import { afterEach, describe, expect, it } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { GitCredentialsPageComponent } from './git-credentials-page.component';

const AUTHORIZATIONS = '/api/practical-challenge/git-local/authorizations';
const GROUPS = '/api/practical-challenge/git-local/credential-groups';

function credential(id: string, label: string) {
  return {
    authorization_id: id,
    device_label: label,
    token_prefix: 'abcdef',
    challenge_id: 'challenge-1',
    challenge_title: 'Desafío',
    challenge_accessible: true,
    group: null,
    access_mode: 'READ_WRITE',
    status: 'ACTIVE',
    created_at: '2026-11-01T14:00:00Z',
    last_used_at: null,
    expires_at: null,
    revoked_at: null,
    history_complete: true,
  };
}

function credentialsPage(label: string) {
  return {
    data: [credential(`auth-${label}`, label)],
    pagination: { page: 0, page_size: 8, total_items: 1, total_pages: 1 },
    success: true,
    timestamp: '2026-11-01T15:00:00Z',
  };
}

function summaryPage(_label: string) {
  return {
    data: {
      total_count: 1,
      active_count: 1,
      expired_count: 0,
      revoked_count: 0,
      group_count: 0,
      pending_bootstrap_count: 0,
    },
    success: true,
    timestamp: '2026-11-01T15:00:00Z',
  };
}

const emptyGroups = {
  data: [],
  pagination: { page: 0, page_size: 8, total_items: 0, total_pages: 0 },
  success: true,
  timestamp: '2026-11-01T15:00:00Z',
};

describe('GitCredentialsPageComponent tenant isolation (real HttpTestingController)', () => {
  let fixture: ComponentFixture<GitCredentialsPageComponent>;
  let http: HttpTestingController;
  let org: ReturnType<typeof signal<string | null>>;
  let user: ReturnType<typeof signal<{ id: string }>>;

  function render(): HTMLElement {
    org = signal<string | null>('org-a');
    user = signal({ id: 'user-1' });
    TestBed.configureTestingModule({
      imports: [GitCredentialsPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: PermissionsService, useValue: { can: () => true } },
        {
          provide: TokenStoreService,
          useValue: {
            organizationId: org,
            organizationSlug: (): string => 'tup',
            roles: (): string[] => [],
          },
        },
        { provide: AuthService, useValue: { currentUser: user } },
      ],
    });
    fixture = TestBed.createComponent(GitCredentialsPageComponent);
    http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function pending(url: string) {
    return http.match(request => request.url === url).filter(request => !request.cancelled);
  }

  async function flushPage(label: string): Promise<void> {
    pending(AUTHORIZATIONS).forEach(request => request.flush(credentialsPage(label)));
    pending(`${AUTHORIZATIONS}/summary`).forEach(request => request.flush(summaryPage(label)));
    pending(GROUPS).forEach(request => request.flush(emptyGroups));
    await new Promise(resolve => setTimeout(resolve, 0));
    fixture.detectChanges();
  }

  afterEach(() => {
    fixture?.destroy();
    try {
      http?.verify();
    } finally {
      TestBed.resetTestingModule();
    }
  });

  it('destroys the previous GETs on an organization change and never shows its rows', async () => {
    const host = render();
    const firstCredentials = pending(AUTHORIZATIONS)[0];
    expect(firstCredentials).toBeDefined();

    org.set('org-b');
    fixture.detectChanges();

    expect(firstCredentials.cancelled).toBe(true);
    expect(host.textContent).not.toContain('org-a row');

    await flushPage('org-b row');

    expect(host.textContent).toContain('org-b row');
    expect(host.textContent).not.toContain('org-a row');
  });

  it('shows the new error state instead of the previous tenant rows', async () => {
    const host = render();
    await flushPage('org-a row');
    expect(host.textContent).toContain('org-a row');

    org.set('org-b');
    fixture.detectChanges();

    pending(AUTHORIZATIONS).forEach(request =>
      request.flush(
        { status: 500, code: 'SERVICE_UNAVAILABLE' },
        { status: 500, statusText: 'Server Error' },
      ),
    );
    pending(`${AUTHORIZATIONS}/summary`).forEach(request => request.flush(summaryPage('org-b')));
    pending(GROUPS).forEach(request => request.flush(emptyGroups));
    await new Promise(resolve => setTimeout(resolve, 0));
    fixture.detectChanges();

    expect(host.textContent).not.toContain('org-a row');
    expect(host.querySelector('[role="alert"]')).not.toBeNull();
  });

  it('ignores a pending mutation callback after an account change in the same organization', async () => {
    const host = render();
    await flushPage('org-a row');
    const component = fixture.componentInstance;
    component.toggleSelection('auth-org-a row', true);
    component.askRevokeSelected();
    component.runConfirmed();

    const mutation = http.expectOne(
      request => request.url === `${AUTHORIZATIONS}/revocations` && request.method === 'POST',
    );
    expect(component.mutationBusy()).toBe(true);

    user.set({ id: 'user-2' });
    fixture.detectChanges();

    expect(component.mutationBusy()).toBe(false);
    expect(component.selectedCount()).toBe(0);
    expect(component.mutationNotice()).toBeNull();
    expect(component.mutationError()).toBeNull();

    mutation.flush({
      data: { revoked_count: 1, cancelled_bootstrap_count: 0 },
      success: true,
      timestamp: '2026-11-01T15:00:00Z',
    });
    await new Promise(resolve => setTimeout(resolve, 0));
    fixture.detectChanges();

    expect(component.mutationNotice()).toBeNull();
    expect(component.mutationError()).toBeNull();
    expect(host.textContent).not.toContain('org-a row');
    await flushPage('user-2 row');
  });

  it('ignores a pending mutation callback across an A -> B -> A round trip with the same string key', async () => {
    render();
    await flushPage('org-a row');
    const component = fixture.componentInstance;
    component.toggleSelection('auth-org-a row', true);
    component.askRevokeSelected();
    component.runConfirmed();
    const mutation = http.expectOne(
      request => request.url === `${AUTHORIZATIONS}/revocations` && request.method === 'POST',
    );

    org.set('org-b');
    fixture.detectChanges();
    org.set('org-a');
    fixture.detectChanges();
    await flushPage('org-a current');

    mutation.flush({
      data: { revoked_count: 1, cancelled_bootstrap_count: 0 },
      success: true,
      timestamp: '2026-11-01T15:00:00Z',
    });
    await new Promise(resolve => setTimeout(resolve, 0));
    fixture.detectChanges();

    expect(component.mutationNotice()).toBeNull();
    expect(component.mutationError()).toBeNull();
    expect(component.selectedCount()).toBe(0);
  });

  it('a round trip A -> B -> A accepts only the current generation and ignores the late first response', async () => {
    const host = render();
    const first = pending(AUTHORIZATIONS)[0];

    org.set('org-b');
    fixture.detectChanges();
    expect(first.cancelled).toBe(true);
    await flushPage('org-b row');

    org.set('org-a');
    fixture.detectChanges();
    const third = pending(AUTHORIZATIONS)[0];
    expect(third).toBeDefined();
    expect(third.cancelled).toBe(false);

    third.flush(credentialsPage('org-a again'));
    pending(`${AUTHORIZATIONS}/summary`).forEach(request =>
      request.flush(summaryPage('org-a again')),
    );
    pending(GROUPS).forEach(request => request.flush(emptyGroups));
    await new Promise(resolve => setTimeout(resolve, 0));
    fixture.detectChanges();

    expect(host.textContent).toContain('org-a again');
    expect(host.textContent).not.toContain('org-b row');
  });
});
