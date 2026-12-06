import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';

import { TeacherGitAuthorizationService } from './teacher-git-authorization.service';

/**
 * The service keeps camelCase in code while the wire is snake_case. These specs
 * register the real case-converter interceptor, so they fail if the conversion
 * is removed: they prove the wire contract, not a camelCase mock.
 */
describe('TeacherGitAuthorizationService', () => {
  let service: TeacherGitAuthorizationService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        TeacherGitAuthorizationService,
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(TeacherGitAuthorizationService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => {
    http.verify();
    TestBed.resetTestingModule();
  });

  it('creates exactly one authorization and sends the device label in snake_case', async () => {
    const pending = firstValueFrom(service.create('challenge/1', { deviceLabel: 'Notebook' }));
    const request = http.expectOne(
      '/api/practical-challenge/challenges/challenge%2F1/git-local/authorizations',
    );
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ device_label: 'Notebook' });

    request.flush({
      bootstrap_code: 'boot',
      clone_url: 'https://git.example.test/r.git',
      exchange_url: 'https://api.example.test/exchange',
      expires_at: '2026-01-01T00:00:00Z',
      command: 'full powershell',
      bash_command: 'full bash',
      short_command: 'short powershell',
      short_bash_command: 'short bash',
      folder_slug: 'server-folder',
      folder_name: 'Server Folder',
    });

    expect(await pending).toEqual({
      bootstrapCode: 'boot',
      cloneUrl: 'https://git.example.test/r.git',
      exchangeUrl: 'https://api.example.test/exchange',
      expiresAt: '2026-01-01T00:00:00Z',
      command: 'full powershell',
      bashCommand: 'full bash',
      shortCommand: 'short powershell',
      shortBashCommand: 'short bash',
      folderSlug: 'server-folder',
      folderName: 'Server Folder',
    });
  });

  it('sends the optional group, mode and DAYS expiration in snake_case', async () => {
    const pending = firstValueFrom(
      service.create('c1', {
        deviceLabel: 'Notebook',
        groupId: 'g1',
        accessMode: 'READ_ONLY',
        expiration: { mode: 'DAYS', days: 180 },
      }),
    );
    const request = http.expectOne(
      '/api/practical-challenge/challenges/c1/git-local/authorizations',
    );
    expect(request.request.body).toEqual({
      device_label: 'Notebook',
      group_id: 'g1',
      access_mode: 'READ_ONLY',
      expiration: { mode: 'DAYS', days: 180 },
    });
    request.flush({});
    await pending;
  });

  it('sends DATE without shifting the date-only value and NEVER without siblings', async () => {
    const datePending = firstValueFrom(
      service.create('c1', {
        deviceLabel: 'Notebook',
        groupId: null,
        expiration: {
          mode: 'DATE',
          expiresOn: '2026-12-20',
          timeZone: 'America/Argentina/Buenos_Aires',
        },
      }),
    );
    const dateRequest = http.expectOne(
      '/api/practical-challenge/challenges/c1/git-local/authorizations',
    );
    expect(dateRequest.request.body).toEqual({
      device_label: 'Notebook',
      group_id: null,
      expiration: {
        mode: 'DATE',
        expires_on: '2026-12-20',
        time_zone: 'America/Argentina/Buenos_Aires',
      },
    });
    dateRequest.flush({});

    const neverPending = firstValueFrom(
      service.create('c1', { deviceLabel: 'Notebook', expiration: { mode: 'NEVER' } }),
    );
    const neverRequest = http.expectOne(
      '/api/practical-challenge/challenges/c1/git-local/authorizations',
    );
    expect(neverRequest.request.body).toEqual({
      device_label: 'Notebook',
      expiration: { mode: 'NEVER' },
    });
    neverRequest.flush({});
    await Promise.all([datePending, neverPending]);
  });

  it('keeps an omitted expiration for legacy clients and sends no extra fields', async () => {
    const pending = firstValueFrom(service.create('c1', { deviceLabel: 'Notebook' }));
    const request = http.expectOne(
      '/api/practical-challenge/challenges/c1/git-local/authorizations',
    );
    expect(request.request.body).toEqual({ device_label: 'Notebook' });
    request.flush({});
    await pending;
  });

  it('accepts an answer that already arrives in camelCase', async () => {
    const pending = firstValueFrom(service.create('c1', { deviceLabel: 'Notebook' }));
    http.expectOne('/api/practical-challenge/challenges/c1/git-local/authorizations').flush({
      bootstrapCode: 'boot',
      cloneUrl: 'https://git.example.test/r.git',
      exchangeUrl: 'https://api.example.test/exchange',
      expiresAt: '2026-01-01T00:00:00Z',
      command: 'full powershell',
      bashCommand: 'full bash',
      shortCommand: 'short powershell',
      shortBashCommand: 'short bash',
      folderSlug: 'server-folder',
      folderName: 'Server Folder',
    });

    const authorization = await pending;
    expect(authorization.shortCommand).toBe('short powershell');
    expect(authorization.shortBashCommand).toBe('short bash');
    expect(authorization.folderSlug).toBe('server-folder');
    expect(authorization.folderName).toBe('Server Folder');
  });

  it('reads the legacy six-field answer as camelCase, without inventing short commands', async () => {
    const pending = firstValueFrom(service.create('c1', { deviceLabel: 'Notebook' }));
    http.expectOne('/api/practical-challenge/challenges/c1/git-local/authorizations').flush({
      bootstrap_code: 'boot',
      clone_url: 'https://git.example.test/r.git',
      exchange_url: 'https://api.example.test/exchange',
      expires_at: '2026-01-01T00:00:00Z',
      command: 'full powershell',
      bash_command: 'full bash',
    });

    const authorization = await pending;
    expect(authorization.shortCommand).toBeUndefined();
    expect(authorization.shortBashCommand).toBeUndefined();
    expect(authorization.bashCommand).toBe('full bash');
  });

  it('lists and revokes without adding public GETs, reading the list as camelCase', async () => {
    const listPending = firstValueFrom(service.list('c1'));
    const list = http.expectOne('/api/practical-challenge/challenges/c1/git-local/authorizations');
    expect(list.request.method).toBe('GET');
    list.flush([
      {
        authorization_id: 'a1',
        device_label: 'Notebook',
        created_at: '2026-01-01T00:00:00Z',
        last_used_at: null,
        expires_at: '2026-01-02T00:00:00Z',
        revoked_at: null,
      },
    ]);
    expect(await listPending).toEqual([
      {
        authorizationId: 'a1',
        deviceLabel: 'Notebook',
        createdAt: '2026-01-01T00:00:00Z',
        lastUsedAt: null,
        expiresAt: '2026-01-02T00:00:00Z',
        revokedAt: null,
      },
    ]);

    const revokePending = firstValueFrom(service.revoke('c1', 'a/1'));
    const revoke = http.expectOne(
      '/api/practical-challenge/challenges/c1/git-local/authorizations/a%2F1',
    );
    expect(revoke.request.method).toBe('DELETE');
    revoke.flush(null);
    expect(await revokePending).toBeNull();
  });

  it('keeps a null credential expiry from the existing challenge list as null', async () => {
    const pending = firstValueFrom(service.list('c1'));
    http.expectOne('/api/practical-challenge/challenges/c1/git-local/authorizations').flush([
      {
        authorization_id: 'never',
        device_label: 'Notebook',
        created_at: '2026-11-01T14:00:00Z',
        last_used_at: null,
        expires_at: null,
        revoked_at: null,
      },
    ]);

    const [summary] = await pending;
    expect(summary.expiresAt).toBeNull();
  });
});
