import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { API } from '../../../core/config/api.config';
import { SKIP_ERROR_TOAST } from '../../../core/http/http-context-tokens';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { AccessAdminService } from './access-admin.service';

describe('AccessAdminService', () => {
  let http: HttpTestingController;
  let service: AccessAdminService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(AccessAdminService);
  });

  afterEach(() => http.verify({ ignoreCancelled: true }));

  it('loads packs from the selected scope and maps the pack contract', async () => {
    const scope = signal<'organization' | 'platform'>('organization');
    const resource = TestBed.runInInjectionContext(() => service.packs(scope));
    TestBed.tick();

    const packsRequest = http.expectOne(API.organizationPacks);
    // Its three readers show a failed read themselves: no global toast.
    expect(packsRequest.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    packsRequest.flush([
      {
        id: 'pack-1',
        key: 'custom-teacher',
        name: 'Docente extendido',
        description: 'Permisos adicionales',
        kind: 'CUSTOM',
        holder_kind: 'USER',
        organization_id: 'org-1',
        copied_from_pack_id: null,
        permissions: ['users.courses.read'],
        name_es: 'Observador',
        name_en: 'Observer',
        description_es: 'Consulta',
        description_en: 'Read only',
        default_for_role: true,
      },
    ]);
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()?.[0]?.organizationId).toBe('org-1');
    expect(resource.value()?.[0]?.holderKind).toBe('USER');
    expect(resource.value()?.[0]?.nameEn).toBe('Observer');
    expect(resource.value()?.[0]?.defaultForRole).toBe(true);
  });

  it('waits to load packs until a scope is available', async () => {
    const scope = signal<'organization' | 'platform' | undefined>(undefined);
    const resource = TestBed.runInInjectionContext(() => service.packs(scope));
    TestBed.tick();
    http.expectNone(API.organizationPacks);
    http.expectNone(API.platformPacks);

    scope.set('platform');
    TestBed.tick();
    http.expectOne(API.platformPacks).flush([]);
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()).toEqual([]);
  });

  it('loads role baselines and account permissions through scope-specific routes', async () => {
    const role = signal<'STUDENT' | 'PLATFORM_SUPER_ADMIN'>('STUDENT');
    const roleResource = TestBed.runInInjectionContext(() =>
      service.rolePack(() => 'organization', role),
    );
    TestBed.tick();
    http.expectOne(API.organizationPermissionRole('STUDENT')).flush({
      role: 'STUDENT',
      pack: {
        id: 'pack-student',
        key: 'STUDENT',
        name: 'Estudiante',
        description: '',
        kind: 'SYSTEM',
        holder_kind: 'USER',
        organization_id: null,
        copied_from_pack_id: null,
        permissions: ['users.courses.read'],
      },
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(roleResource.value()?.pack.permissions).toEqual(['users.courses.read']);

    const accountId = signal<string | undefined>('account-1');
    const accessResource = TestBed.runInInjectionContext(() =>
      service.accountAccess(() => 'platform', accountId),
    );
    TestBed.tick();
    const accessRequest = http.expectOne(API.platformAccountAccess('account-1'));
    // The account access page shows a failed read with a retry.
    expect(accessRequest.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    accessRequest.flush({
      user_id: 'account-1',
      account: {
        display_name: 'Ana Pérez',
        email: 'ana@example.edu',
        role: 'PLATFORM_SUPER_ADMIN',
      },
      packs: [],
      extras: ['platform.access.read'],
      denials: ['platform.access.write'],
      sources: {
        'platform.access.read': [
          { type: 'ROLE_PACK', pack_id: 'role-1', pack_name: 'PLATFORM_SUPER_ADMIN' },
        ],
      },
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(accessResource.value()?.userId).toBe('account-1');
    expect(accessResource.value()?.denials).toEqual(['platform.access.write']);
    expect(accessResource.value()?.account?.displayName).toBe('Ana Pérez');
    expect(accessResource.value()?.sources?.['platform.access.read']?.[0]?.type).toBe('ROLE_PACK');
  });

  it('uses the platform role supported by the platform role-pack endpoint', async () => {
    const role = signal<'ADMIN' | 'PLATFORM_SUPER_ADMIN'>('ADMIN');
    const resource = TestBed.runInInjectionContext(() => service.rolePack(() => 'platform', role));
    TestBed.tick();

    const request = http.expectOne(API.platformPermissionRole('PLATFORM_SUPER_ADMIN'));
    http.expectNone(API.platformPermissionRole('ADMIN'));
    request.flush({
      role: 'PLATFORM_SUPER_ADMIN',
      pack: {
        id: 'platform-super-admin-pack',
        key: 'PLATFORM_SUPER_ADMIN',
        name: 'Platform super admin',
        description: '',
        kind: 'FACTORY',
        holder_kind: 'PLATFORM',
        organization_id: null,
        copied_from_pack_id: null,
        permissions: ['platform.access.read'],
      },
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()?.role).toBe('PLATFORM_SUPER_ADMIN');
  });

  it('reads quietly, since every reader shows or absorbs the failure itself', () => {
    TestBed.runInInjectionContext(() => {
      service.catalogue(() => 'organization');
      service.effectivePermissions(
        () => 'organization',
        () => 'user-1',
      );
      service.packs(() => 'platform');
      service.rolePack(
        () => 'organization',
        () => 'GESTOR',
      );
      service.rolePack(
        () => 'platform',
        () => undefined,
      );
    });
    TestBed.tick();

    const quiet = (url: string): boolean => {
      const request = http.expectOne(url);
      const value = request.request.context.get(SKIP_ERROR_TOAST);
      request.flush(null);
      return value;
    };
    expect(quiet(API.organizationPermissionCatalogue)).toBe(true);
    expect(quiet(API.organizationAccountEffectivePermissions('user-1'))).toBe(true);
    expect(quiet(API.platformPacks)).toBe(true);
    expect(quiet(API.organizationPermissionRole('GESTOR'))).toBe(true);
    expect(quiet(API.platformPermissionRole('PLATFORM_SUPER_ADMIN'))).toBe(true);
  });

  it('creates organization packs with the API contract field names', () => {
    service
      .createPack('organization', {
        name: 'Observador',
        description: 'Solo lectura',
        permissions: ['users.users.read'],
      })
      .subscribe();

    const request = http.expectOne(API.organizationPacks);
    expect(request.request.method).toBe('POST');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.body).toEqual({
      name: 'Observador',
      description: 'Solo lectura',
      permissions: ['users.users.read'],
    });
    request.flush({ id: 'pack-2' });
  });

  it('creates, edits, and deletes platform packs through the platform scope', () => {
    const definition = {
      name: 'Platform observer',
      description: 'Read-only platform access',
      permissions: ['platform.account.read'],
    };
    service.createPack('platform', definition).subscribe();
    const create = http.expectOne(API.platformPacks);
    expect(create.request.method).toBe('POST');
    expect(create.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(create.request.body).toEqual(definition);
    create.flush({ id: 'platform-pack' });

    service.updatePlatformPack('platform-pack', definition).subscribe();
    const update = http.expectOne(API.platformPack('platform-pack'));
    expect(update.request.method).toBe('PUT');
    expect(update.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(update.request.body).toEqual(definition);
    update.flush({ id: 'platform-pack' });

    service.deletePack('platform', 'platform-pack').subscribe();
    const remove = http.expectOne(API.platformPack('platform-pack'));
    expect(remove.request.method).toBe('DELETE');
    expect(remove.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    remove.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('edits a factory pack and restores its factory permissions through the pack permissions route', () => {
    service
      .updatePackPermissions('organization', 'student-pack', ['users.courses.read'])
      .subscribe();
    const update = http.expectOne(API.organizationPackPermissions('student-pack'));
    expect(update.request.method).toBe('PUT');
    expect(update.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(update.request.body).toEqual({ permissions: ['users.courses.read'] });
    update.flush(null, { status: 204, statusText: 'No Content' });

    service.resetPackPermissions('student-pack').subscribe();
    const reset = http.expectOne(API.organizationPackPermissions('student-pack'));
    expect(reset.request.method).toBe('DELETE');
    expect(reset.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    reset.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('sets a role default through the matching organization or platform route', () => {
    service.setPackDefault('organization', 'org-pack', 'GESTOR').subscribe();
    const organizationRequest = http.expectOne(API.organizationPackDefault('org-pack'));
    expect(organizationRequest.request.method).toBe('PUT');
    expect(organizationRequest.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(organizationRequest.request.body).toEqual({ default_for_role: 'GESTOR' });
    organizationRequest.flush(null, { status: 204, statusText: 'No Content' });

    service.setPackDefault('platform', 'platform-pack', 'PLATFORM_SUPER_ADMIN').subscribe();
    const platformRequest = http.expectOne(API.platformPackDefault('platform-pack'));
    expect(platformRequest.request.method).toBe('PUT');
    expect(platformRequest.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(platformRequest.request.body).toEqual({ default_for_role: 'PLATFORM_SUPER_ADMIN' });
    platformRequest.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('writes scoped account grants and direct effects to the contract routes', () => {
    service.assignPack('platform', 'account-1', 'pack-1').subscribe();
    const assignment = http.expectOne(API.platformAccountPack('account-1', 'pack-1'));
    expect(assignment.request.method).toBe('PUT');
    expect(assignment.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    assignment.flush(null, { status: 204, statusText: 'No Content' });

    service.removePack('platform', 'account-1', 'pack-1').subscribe();
    const removal = http.expectOne(API.platformAccountPack('account-1', 'pack-1'));
    expect(removal.request.method).toBe('DELETE');
    expect(removal.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    removal.flush(null, { status: 204, statusText: 'No Content' });

    service.setPermission('organization', 'user-1', 'users.users.read', 'DENY').subscribe();
    const direct = http.expectOne(API.organizationAccountPermission('user-1', 'users.users.read'));
    expect(direct.request.method).toBe('PUT');
    expect(direct.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(direct.request.body).toEqual({ effect: 'DENY' });
    direct.flush(null, { status: 204, statusText: 'No Content' });

    service.clearPermission('organization', 'user-1', 'users.users.read').subscribe();
    const clear = http.expectOne(API.organizationAccountPermission('user-1', 'users.users.read'));
    expect(clear.request.method).toBe('DELETE');
    expect(clear.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    clear.flush(null, { status: 204, statusText: 'No Content' });
  });
});
