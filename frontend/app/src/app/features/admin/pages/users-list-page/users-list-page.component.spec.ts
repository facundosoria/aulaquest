import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { OverlayContainer } from '@angular/cdk/overlay';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';
import { GenericPagination } from '@2026-p4-fe/ui';
import { afterEach, beforeEach, describe, expect, it, vi, type MockInstance } from 'vitest';

import { API } from '../../../../core/config/api.config';
import { SKIP_ERROR_TOAST } from '../../../../core/http';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { AdminUser } from '../../data-access/admin-users.model';
import { SEARCH_DEBOUNCE_MS, UsersListPageComponent } from './users-list-page.component';

function buildUsers(count: number, startIndex = 0): AdminUser[] {
  return Array.from({ length: count }, (_, offset): AdminUser => {
    const i = startIndex + offset;
    return {
      id: `u-${i}`,
      publicRef: `ref-${i}`,
      firstNames: `Nombre${i}`,
      lastNames: 'Apellido',
      email: `user${i}@example.com`,
      role: i % 5 === 0 ? 'ADMIN' : 'STUDENT',
      accountStatus: i === 1 ? 'PENDING_EMAIL' : 'ACTIVE',
      createdAt: `2026-01-${String((i % 28) + 1).padStart(2, '0')}T12:00:00Z`,
    };
  });
}

describe('UsersListPageComponent', () => {
  let fixture: ComponentFixture<UsersListPageComponent>;
  let http: HttpTestingController;
  let routerNavigateSpy: MockInstance<Router['navigate']>;
  let routerNavigateByUrlSpy: MockInstance<Router['navigateByUrl']>;
  let canEdit: boolean;
  let deniedCapability: string | null;

  const isAdmin = signal(true);
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const rows = (): HTMLElement[] => Array.from(host().querySelectorAll<HTMLElement>('tbody tr'));
  const menuItems = (): HTMLButtonElement[] =>
    Array.from(
      TestBed.inject(OverlayContainer)
        .getContainerElement()
        .querySelectorAll<HTMLButtonElement>('[role="menuitem"]'),
    );

  const directoryPage = (req: { url: string }): boolean => req.url === API.usersPaged;

  async function flushPage(
    users: AdminUser[],
    options: { page?: number; size?: number; totalElements?: number } = {},
  ): Promise<void> {
    const req = http.expectOne(directoryPage);
    const page = options.page ?? Number(req.request.params.get('page') ?? 0);
    const size = options.size ?? Number(req.request.params.get('size') ?? 10);
    const totalElements = options.totalElements ?? users.length;
    req.flush({
      content: users,
      number: page,
      size,
      totalElements,
      totalPages: Math.ceil(totalElements / Math.max(1, size)),
    });
    await fixture.whenStable();
  }

  beforeEach(() => {
    canEdit = true;
    deniedCapability = null;
    TestBed.configureTestingModule({
      imports: [UsersListPageComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean => capability !== deniedCapability,
            canEditUser: (): boolean => canEdit,
            canChangeUserRole: (): boolean => canEdit,
            canDeactivateUser: (): boolean => canEdit,
            assignableRoles: (): string[] => ['STUDENT', 'PROFESSOR', 'GESTOR', 'ADMIN'],
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    isAdmin.set(true);
    Object.assign(TestBed.inject(TokenStoreService), { isAdmin: () => isAdmin() });
    fixture = TestBed.createComponent(UsersListPageComponent);
    const router = TestBed.inject(Router);
    routerNavigateSpy = vi.spyOn(router, 'navigate');
    routerNavigateByUrlSpy = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    fixture.detectChanges();
  });

  afterEach(() => {
    vi.useRealTimers();
    http.verify();
  });

  it('requests GET /api/users/paged with default pagination and sort parameters', async () => {
    // GIVEN / WHEN
    const req = http.expectOne(directoryPage);

    // THEN
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('page')).toBe('0');
    expect(req.request.params.get('size')).toBe('10');
    expect(req.request.params.get('sort')).toBe('createdAt');
    expect(req.request.params.get('direction')).toBe('desc');
    expect(req.request.params.has('q')).toBe(false);
    expect(req.request.params.has('role')).toBe(false);
    expect(req.request.params.has('status')).toBe(false);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

    req.flush({
      content: buildUsers(10),
      number: 0,
      size: 10,
      totalElements: 25,
      totalPages: 3,
    });
    await fixture.whenStable();

    expect(rows().length).toBe(10);
    const pager = fixture.debugElement.query(By.directive(GenericPagination));
    expect(pager).not.toBeNull();
    expect((pager.componentInstance as GenericPagination).total()).toBe(25);
  });

  it('shows skeleton rows while loading and renders empty state when directory has no users', async () => {
    // GIVEN
    expect(host().querySelectorAll('generic-skeleton').length).toBe(10);

    // WHEN
    await flushPage([]);

    // THEN
    expect(host().querySelector('generic-empty-state')).not.toBeNull();
    expect(fixture.debugElement.query(By.directive(GenericPagination))).toBeNull();
  });

  it('offers a retry callout when loading fails', async () => {
    // GIVEN
    http.expectOne(directoryPage).flush('error', { status: 500, statusText: 'Server Error' });
    await fixture.whenStable();

    // WHEN
    const retryBtn = Array.from(host().querySelectorAll<HTMLButtonElement>('button')).find(
      b => b.textContent?.trim() === 'Reintentar',
    );
    expect(retryBtn).toBeDefined();
    retryBtn!.click();
    fixture.detectChanges();
    await flushPage(buildUsers(2));

    // THEN
    expect(host().querySelector('generic-callout')).toBeNull();
    expect(rows().length).toBe(2);
  });

  it('sends page and size parameters when URL inputs change', async () => {
    // GIVEN
    await flushPage(buildUsers(10), { totalElements: 25 });

    // WHEN
    fixture.componentRef.setInput('page', '2');
    fixture.componentRef.setInput('size', '20');
    fixture.detectChanges();

    const req = http.expectOne(directoryPage);
    expect(req.request.params.get('page')).toBe('1');
    expect(req.request.params.get('size')).toBe('20');
    req.flush({
      content: buildUsers(5, 20),
      number: 1,
      size: 20,
      totalElements: 25,
      totalPages: 2,
    });
    await fixture.whenStable();

    // THEN
    expect(rows().length).toBe(5);
    expect(rows()[0].textContent).toContain('Nombre20');
  });

  it('sends role and status filters to GET /api/users/paged including DEACTIVATED', async () => {
    // GIVEN
    await flushPage(buildUsers(3));

    // WHEN
    fixture.componentRef.setInput('role', 'PROFESSOR,GESTOR');
    fixture.componentRef.setInput('status', 'ACTIVE,DEACTIVATED');
    fixture.detectChanges();

    const req = http.expectOne(directoryPage);
    expect(req.request.params.get('role')).toBe('PROFESSOR,GESTOR');
    expect(req.request.params.get('status')).toBe('ACTIVE,DEACTIVATED');
    req.flush({
      content: [],
      number: 0,
      size: 10,
      totalElements: 0,
      totalPages: 0,
    });
    await fixture.whenStable();

    // THEN
    expect(host().querySelector('generic-empty-state')).not.toBeNull();
  });

  it('drops ADMIN from role filter for non-admin sessions', async () => {
    // GIVEN
    await flushPage(buildUsers(2));
    isAdmin.set(false);

    // WHEN
    fixture.componentRef.setInput('role', 'ADMIN,PROFESSOR');
    fixture.detectChanges();

    const req = http.expectOne(directoryPage);
    expect(req.request.params.get('role')).toBe('PROFESSOR');
    req.flush({ content: [], number: 0, size: 10, totalElements: 0, totalPages: 0 });
    await fixture.whenStable();

    // THEN
    expect(req.request.params.get('role')).toBe('PROFESSOR');
  });

  it('sends sort and direction parameters when sorting by name or email', async () => {
    // GIVEN
    await flushPage(buildUsers(3));

    // WHEN
    fixture.componentRef.setInput('sort', 'name');
    fixture.componentRef.setInput('dir', 'asc');
    fixture.detectChanges();

    const req = http.expectOne(directoryPage);
    expect(req.request.params.get('sort')).toBe('name');
    expect(req.request.params.get('direction')).toBe('asc');
    req.flush({ content: buildUsers(3), number: 0, size: 10, totalElements: 3, totalPages: 1 });
    await fixture.whenStable();

    // THEN
    expect(rows().length).toBe(3);
  });

  it('debounces search input before querying GET /api/users/paged and updating the URL', async () => {
    // GIVEN
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    await flushPage(buildUsers(10), { totalElements: 25 });
    const searchInput = host().querySelector<HTMLInputElement>('generic-search-field input')!;

    // WHEN: typing does not trigger an immediate request
    searchInput.value = '  ana  ';
    searchInput.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    http.expectNone(directoryPage);
    expect(routerNavigateSpy).not.toHaveBeenCalled();

    // WHEN: debounce elapses
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);
    fixture.detectChanges();

    // THEN: URL updated and server queried with trimmed q
    expect(routerNavigateSpy).toHaveBeenCalledWith(
      [],
      expect.objectContaining({
        queryParams: { q: 'ana', page: null },
      }),
    );
    const req = http.expectOne(directoryPage);
    expect(req.request.params.get('q')).toBe('ana');
    expect(req.request.params.get('page')).toBe('0');
    req.flush({ content: buildUsers(1), number: 0, size: 10, totalElements: 1, totalPages: 1 });
    await fixture.whenStable();
    expect(rows().length).toBe(1);
  });

  it('hides the new user button without the manageWhitelist capability', async () => {
    // GIVEN
    await flushPage(buildUsers(1));
    expect(host().querySelector('.toolbar-new')).not.toBeNull();

    // WHEN
    deniedCapability = 'manageWhitelist';
    fixture.destroy();
    fixture = TestBed.createComponent(UsersListPageComponent);
    fixture.detectChanges();
    await flushPage(buildUsers(1));

    // THEN
    expect(host().querySelector('.toolbar-new')).toBeNull();
  });

  it('opens organization access and role drawer from row menu actions', async () => {
    // GIVEN
    await flushPage(buildUsers(1));
    const trigger = host().querySelector<HTMLButtonElement>('generic-dropdown button')!;

    // WHEN: open menu and select access (second menu item after profile)
    trigger.click();
    fixture.detectChanges();
    const accessItem = menuItems()[1];
    expect(accessItem).toBeDefined();
    accessItem.click();
    fixture.detectChanges();

    // THEN
    expect(routerNavigateByUrlSpy).toHaveBeenCalledWith('/admin/users/u-0/access');

    // WHEN: open menu and select role (third menu item)
    trigger.click();
    fixture.detectChanges();
    const roleItem = menuItems()[2];
    expect(roleItem).toBeDefined();
    roleItem.click();
    fixture.detectChanges();

    // THEN
    expect(host().querySelector('app-user-role-page')).not.toBeNull();
  });

  it('renders the localized Filtros label on the toolbar filter button', async () => {
    // GIVEN / WHEN
    await flushPage(buildUsers(1));

    // THEN
    const filterButton = host().querySelector<HTMLButtonElement>('generic-filter button');
    expect(filterButton?.textContent?.trim()).toBe('Filtros');
  });
});
