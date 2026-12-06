import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { API } from '../../../core/config/api.config';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import {
  AdminUser,
  WhitelistEntry,
  WhitelistPageResponse,
  WhitelistRequestPageResponse,
  WhitelistRequest,
} from './admin-users.model';
import { AdminUsersService } from './admin-users.service';

describe('AdminUsersService (wire contract)', () => {
  let service: AdminUsersService;
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(AdminUsersService);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it('resends an expired staff invitation using the private invitation id route', () => {
    service.resendStaffInvitation('invitation-1').subscribe();

    const request = controller.expectOne(
      r => r.method === 'POST' && r.url === '/api/users/staff-invitations/invitation-1/resend',
    );
    request.flush({ accepted: true });
  });

  it('counts the accounts in a state from the paged directory, without downloading it', () => {
    let count: number | undefined;
    service.countUsersByStatus('PENDING_EMAIL').subscribe(value => (count = value));

    const req = controller.expectOne(r => r.method === 'GET' && r.url === API.usersPaged);
    expect(req.request.params.get('status')).toBe('PENDING_EMAIL');
    expect(req.request.params.get('size')).toBe('1');
    req.flush({ content: [], page: 0, size: 1, total_elements: 7, total_pages: 7 });

    expect(count).toBe(7);
  });

  it('keeps the error toast of a count unless the caller says it explains the failure', () => {
    service.countUsersByStatus('PENDING_EMAIL').subscribe();
    const loud = controller.expectOne(r => r.method === 'GET' && r.url === API.usersPaged);
    expect(loud.request.context.get(SKIP_ERROR_TOAST)).toBe(false);
    loud.flush({ content: [], page: 0, size: 1, total_elements: 0, total_pages: 0 });

    service.countUsersByStatus('PENDING_EMAIL', { quiet: true }).subscribe();
    const quiet = controller.expectOne(r => r.method === 'GET' && r.url === API.usersPaged);
    expect(quiet.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    quiet.flush({ content: [], page: 0, size: 1, total_elements: 0, total_pages: 0 });
  });

  it('fails the count when the server fails, so the caller can show its own error', () => {
    let failed: unknown;
    service.countUsersByStatus('PENDING_COURSE', { quiet: true }).subscribe({
      error: (error: unknown) => (failed = error),
    });

    controller
      .expectOne(r => r.method === 'GET' && r.url === API.usersPaged)
      .flush(null, { status: 500, statusText: 'Server Error' });

    expect(failed).toBeDefined();
  });

  it('reads the admin directory from snake_case, across every page', () => {
    let users: AdminUser[] | undefined;
    service.listUsers().subscribe(value => (users = value));

    const req = controller.expectOne(r => r.method === 'GET' && r.url === API.users);
    expect(req.request.params.get('page')).toBe('0');
    expect(req.request.params.get('size')).toBe('100');
    req.flush({
      items: [
        {
          id: 'u-1',
          first_names: 'Ana',
          last_names: 'Paz',
          email: 'usuario14@example.com',
          role: 'ADMIN',
          account_status: 'ACTIVE',
          created_at: '2026-01-01T00:00:00Z',
        },
      ],
      page: 0,
      size: 100,
      total_elements: 2,
      total_pages: 2,
    });
    const second = controller.expectOne(r => r.method === 'GET' && r.url === API.users);
    expect(second.request.params.get('page')).toBe('1');
    second.flush({
      items: [{ id: 'u-2', first_names: 'Beto', last_names: 'Gil', role: 'ADMIN' }],
      page: 1,
      size: 100,
      total_elements: 2,
      total_pages: 2,
    });

    expect(users?.map(u => u.id)).toEqual(['u-1', 'u-2']);
    expect(users?.[0].firstNames).toBe('Ana');
    expect(users?.[0].accountStatus).toBe('ACTIVE');
    expect(users?.[0].createdAt).toBe('2026-01-01T00:00:00Z');
  });

  it('sends the delete confirmation body in snake_case', () => {
    service
      .deleteUser('u-1', { password: 'p', twoFactorCode: '123456', usernameConfirmation: 'ana' })
      .subscribe();

    const req = controller.expectOne(r => r.method === 'DELETE');
    expect(req.request.body).toEqual({
      password: 'p',
      two_factor_code: '123456',
      username_confirmation: 'ana',
    });
    // The delete modal explains every failure itself.
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(null);
  });

  it('sends the single role change in snake_case and reads the user back as camelCase', () => {
    let accountStatus: string | undefined;
    service
      .changeRole('u-1', { role: 'PROFESSOR' })
      .subscribe(user => (accountStatus = user.accountStatus));

    const req = controller.expectOne(r => r.method === 'PATCH');
    expect(req.request.url).toBe(API.userRole('u-1'));
    expect(req.request.body).toEqual({ role: 'PROFESSOR' });
    // The role drawer explains every failure itself.
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({ id: 'u-1', first_names: 'Ana', last_names: 'Paz', account_status: 'ACTIVE' });

    expect(accountStatus).toBe('ACTIVE');
  });

  it('sends the self-service whitelist request in snake_case', () => {
    service.createWhitelistRequest({ email: 'usuario19@example.com', reason: 'new professor' }).subscribe();

    const req = controller.expectOne(r => r.method === 'POST' && r.url === API.whitelistRequests);
    expect(req.request.body).toEqual({ email: 'usuario19@example.com', reason: 'new professor' });
    req.flush({ id: 'w-1', email: 'usuario19@example.com', status: 'PENDING' });
  });

  it('sends the direct whitelist add in snake_case', () => {
    service.addEmailToWhitelist({ email: 'usuario19@example.com', role: 'PROFESSOR' }).subscribe();

    const req = controller.expectOne(r => r.method === 'POST' && r.url === API.whitelist);
    expect(req.request.body).toEqual({ email: 'usuario19@example.com', role: 'PROFESSOR' });
    // The new user drawer and the whitelist page explain every failure themselves.
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({ id: 'w-1' });
  });

  it('reads a paginated whitelist response from snake_case', () => {
    let page: WhitelistPageResponse | undefined;
    service.listWhitelist(1, 5).subscribe(value => (page = value));

    const req = controller.expectOne(r => r.method === 'GET' && r.url === API.whitelist);
    expect(req.request.params.get('page')).toBe('1');
    expect(req.request.params.get('size')).toBe('5');
    req.flush({
      content: [
        { id: 'w-1', email: 'usuario19@example.com', role: 'PROFESSOR', created_at: '2026-09-30T12:00:00Z' },
      ],
      page: 1,
      size: 5,
      total_elements: 6,
      total_pages: 2,
    });

    expect(page?.totalElements).toBe(6);
    expect(page?.totalPages).toBe(2);
    expect(page?.content[0].createdAt).toBe('2026-09-30T12:00:00Z');
  });

  it('pages the review queue by status and reads its snake_case total', () => {
    let page: WhitelistRequestPageResponse | undefined;
    service
      .listWhitelistRequestsPage({ status: 'PENDING', size: 3 })
      .subscribe(value => (page = value));

    const req = controller.expectOne(
      r => r.method === 'GET' && r.url === API.whitelistRequestsPaged,
    );
    expect(req.request.params.get('status')).toBe('PENDING');
    expect(req.request.params.get('page')).toBe('0');
    expect(req.request.params.get('size')).toBe('3');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(false);
    req.flush({
      content: [{ id: 'r-1', email: 'usuario19@example.com', status: 'PENDING' }],
      page: 0,
      size: 3,
      total_elements: 12,
      total_pages: 4,
    });

    expect(page?.totalElements).toBe(12);
    expect(page?.content[0].email).toBe('usuario19@example.com');
  });

  it('leaves the status out of the review page when none is asked', () => {
    service.listWhitelistRequestsPage().subscribe();

    const req = controller.expectOne(
      r => r.method === 'GET' && r.url === API.whitelistRequestsPaged,
    );
    expect(req.request.params.keys().sort()).toEqual(['page', 'size']);
    req.flush({ content: [], page: 0, size: 10, total_elements: 0, total_pages: 0 });
  });

  it('skips the error toast of the whitelist page only when asked to be quiet', () => {
    service.listWhitelistRequestsPage({ status: 'PENDING', quiet: true }).subscribe();

    const req = controller.expectOne(
      r => r.method === 'GET' && r.url === API.whitelistRequestsPaged,
    );
    expect(req.request.params.keys().sort()).toEqual(['page', 'size', 'status']);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({ content: [], page: 0, size: 10, total_elements: 0, total_pages: 0 });
  });

  it('sends the whitelist review in snake_case', () => {
    service
      .reviewWhitelistRequest('w-1', { approve: false, rejectionReason: 'duplicate' })
      .subscribe();

    const req = controller.expectOne(r => r.method === 'PATCH');
    expect(req.request.url).toBe(API.whitelistRequestById('w-1'));
    expect(req.request.body).toEqual({ approve: false, rejection_reason: 'duplicate' });
    // The whitelist page words the failure in its own toast.
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(null);
  });

  it('removes a whitelist entry without a global toast, the page words the failure', () => {
    service.removeWhitelistEntry('w-1').subscribe();

    const req = controller.expectOne(r => r.method === 'DELETE');
    expect(req.request.url).toBe(`${API.whitelist}/w-1`);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(null);
  });
});

describe('AdminUsersService whitelist pagination', () => {
  let service: AdminUsersService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(AdminUsersService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('requests page zero with size ten by default and returns the typed page unchanged', () => {
    const response: WhitelistPageResponse = {
      content: Array.from({ length: 10 }, (_, index): WhitelistEntry => ({
        id: `entry-${index}`,
        email: `professor-${index}@example.com`,
        role: 'PROFESSOR',
        createdAt: '2026-09-30T12:00:00Z',
      })),
      page: 0,
      size: 10,
      totalElements: 23,
      totalPages: 3,
    };
    let result: WhitelistPageResponse | undefined;
    service.listWhitelist().subscribe(value => (result = value));
    const request = http.expectOne(`${API.whitelist}?page=0&size=10`);
    expect(request.request.method).toBe('GET');
    request.flush(response);
    expect(result).toEqual(response);
  });

  it('sends a trimmed email search so the backend filters the whole whitelist', () => {
    service.listWhitelist(1, 10, { email: '  usuario20@example.com ' }).subscribe();
    const request = http.expectOne(item => item.url === API.whitelist);
    expect(request.request.params.get('email')).toBe('usuario20@example.com');
    expect(request.request.params.get('page')).toBe('1');
    expect(request.request.params.get('size')).toBe('10');
    request.flush({ content: [], page: 1, size: 10, totalElements: 11, totalPages: 2 });
  });

  it('leaves a blank email search out of the request', () => {
    service.listWhitelist(0, 10, { email: '   ' }).subscribe();
    const request = http.expectOne(`${API.whitelist}?page=0&size=10`);
    expect(request.request.params.has('email')).toBe(false);
    request.flush({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });
  });

  it('sends the roles as one comma-separated parameter and leaves an empty selection out', () => {
    service.listWhitelist(0, 10, { roles: ['PROFESSOR', 'GESTOR'] }).subscribe();
    const request = http.expectOne(item => item.url === API.whitelist);
    expect(request.request.params.get('role')).toBe('PROFESSOR,GESTOR');
    request.flush({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });

    service.listWhitelist(0, 10, { roles: [] }).subscribe();
    const plain = http.expectOne(`${API.whitelist}?page=0&size=10`);
    expect(plain.request.params.has('role')).toBe(false);
    plain.flush({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });
  });

  it('sends the order as sort and direction, defaulting the direction to ascending', () => {
    service.listWhitelist(0, 10, { sort: 'email', direction: 'desc' }).subscribe();
    const first = http.expectOne(item => item.url === API.whitelist);
    expect(first.request.params.get('sort')).toBe('email');
    expect(first.request.params.get('direction')).toBe('desc');
    first.flush({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });

    service.listWhitelist(0, 10, { sort: 'createdAt' }).subscribe();
    const second = http.expectOne(item => item.url === API.whitelist);
    expect(second.request.params.get('direction')).toBe('asc');
    second.flush({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });
  });

  it('lists the whitelist without the global error toast, because the page explains the failure', () => {
    service.listWhitelist().subscribe();
    const request = http.expectOne(`${API.whitelist}?page=0&size=10`);
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });
  });

  it('sends the requested page and size as query parameters', () => {
    service.listWhitelist(2, 10).subscribe();
    const request = http.expectOne(`${API.whitelist}?page=2&size=10`);
    expect(request.request.params.get('page')).toBe('2');
    expect(request.request.params.get('size')).toBe('10');
    request.flush({
      content: Array.from({ length: 3 }, (_, index): WhitelistEntry => ({
        id: `entry-${20 + index}`,
        email: `professor-${20 + index}@example.com`,
        role: 'PROFESSOR',
        createdAt: '2026-09-30T12:00:00Z',
      })),
      page: 2,
      size: 10,
      totalElements: 23,
      totalPages: 3,
    });
  });
});

describe('AdminUsersService · whitelist request contract', () => {
  let service: AdminUsersService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(AdminUsersService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('reads EXPIRED status and expires_at from the request list as camelCase', () => {
    let response: WhitelistRequest[] | undefined;
    service.listWhitelistRequests().subscribe(value => (response = value));
    const request = http.expectOne(r => r.url === '/api/users/whitelist/requests/paged');
    expect(request.request.method).toBe('GET');
    // No size: the server applies the page size it is configured to support.
    expect(request.request.params.has('size')).toBe(false);
    // The page shows its own callout, so the interceptor must not toast the same failure.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({
      content: [
        {
          id: 'request-1',
          email: 'usuario21@example.com',
          status: 'EXPIRED',
          created_at: '2030-01-01T00:00:00Z',
          expires_at: '2030-01-08T00:00:00Z',
        },
      ],
      page: 0,
      size: 20,
      total_elements: 21,
      total_pages: 2,
    });
    const second = http.expectOne(
      r => r.url === '/api/users/whitelist/requests/paged' && r.params.get('page') === '1',
    );
    expect(second.request.params.has('size')).toBe(false);
    second.flush({
      content: [
        {
          id: 'request-2',
          email: 'usuario22@example.com',
          status: 'PENDING',
          created_at: '2030-01-02T00:00:00Z',
        },
      ],
      page: 1,
      size: 20,
      total_elements: 21,
      total_pages: 2,
    });
    expect(response?.map(r => r.id)).toEqual(['request-1', 'request-2']);
    expect(response?.[0].expiresAt).toBe('2030-01-08T00:00:00Z');
  });

  for (const body of [{ approve: true }, { approve: false, rejectionReason: 'No corresponde' }]) {
    it(`sends the whitelist review in snake_case for approve=${body.approve}`, () => {
      service.reviewWhitelistRequest('request-1', body).subscribe();
      const request = http.expectOne('/api/users/whitelist/requests/request-1');
      expect(request.request.method).toBe('PATCH');
      expect(request.request.body).toEqual(
        'rejectionReason' in body
          ? { approve: body.approve, rejection_reason: body.rejectionReason }
          : { approve: body.approve },
      );
      request.flush(null);
    });
  }
});
