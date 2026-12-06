import { signal, type WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { of } from 'rxjs';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { UserCapabilitiesService } from '../../../../core/services/user-capabilities.service';
import type { PermissionPack } from '../../data-access/access-admin.models';
import { AccessAdminService } from '../../data-access/access-admin.service';
import { PermissionsAdminPageComponent } from './permissions-admin-page.component';

const catalogue = [
  {
    code: 'platform.account.read',
    label: 'Ver cuentas de plataforma',
    description: '',
    scope: 'platform',
    service: 'users',
  },
];

const platformPack: PermissionPack = {
  id: 'platform-pack',
  key: 'platform-observer',
  name: 'Observador de plataforma',
  description: 'Solo lectura',
  kind: 'CUSTOM',
  holderKind: 'PLATFORM',
  organizationId: null,
  copiedFromPackId: null,
  permissions: ['platform.account.read'],
  defaultForRole: false,
};

interface Internals {
  packNameInput: { set: (value: string) => void };
  nameError: () => string;
  packDescriptionInput: { set: (value: string) => void };
  selectedCodes: { set: (value: ReadonlySet<string>) => void };
  startEdit: (pack: PermissionPack) => void;
  savePack: () => void;
  requestDelete: (pack: PermissionPack) => void;
  confirmDelete: () => void;
  deleteConfirmationOpen: () => boolean;
}

function resource<T>(value: T): {
  readonly value: WritableSignal<T>;
  readonly error: WritableSignal<unknown>;
  readonly hasValue: WritableSignal<boolean>;
  readonly reload: () => void;
} {
  return {
    value: signal(value),
    error: signal<unknown>(null),
    hasValue: signal(true),
    reload: vi.fn(),
  };
}

describe('PermissionsAdminPageComponent platform pack management', () => {
  let fixture: ComponentFixture<PermissionsAdminPageComponent>;
  let createPack: ReturnType<typeof vi.fn>;
  let updatePlatformPack: ReturnType<typeof vi.fn>;
  let updatePackPermissions: ReturnType<typeof vi.fn>;
  let deletePack: ReturnType<typeof vi.fn>;
  const toast = { success: vi.fn(), error: vi.fn(), info: vi.fn() };

  beforeEach(() => {
    toast.success.mockClear();
    toast.error.mockClear();
    createPack = vi.fn(() => of(platformPack));
    updatePlatformPack = vi.fn(() => of(platformPack));
    updatePackPermissions = vi.fn(() => of(undefined));
    deletePack = vi.fn(() => of(undefined));
    const paramMap = convertToParamMap({});
    TestBed.configureTestingModule({
      imports: [PermissionsAdminPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: ToastService, useValue: toast },
        {
          provide: UserCapabilitiesService,
          useValue: { state: (): 'ready' => 'ready', has: (): boolean => true },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              data: { scope: 'platform' },
              paramMap,
              queryParamMap: convertToParamMap({}),
            },
            paramMap: of(paramMap),
            queryParamMap: of(convertToParamMap({})),
            pathFromRoot: [],
          },
        },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean =>
              capability === 'readPlatformAccess' || capability === 'managePlatformPacks',
          },
        },
        {
          provide: AccessAdminService,
          useValue: {
            catalogue: vi.fn(() => resource(catalogue)),
            packs: vi.fn(() => resource<readonly PermissionPack[]>([platformPack])),
            createPack,
            updatePlatformPack,
            updatePackPermissions,
            deletePack,
          },
        },
      ],
    });
    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(PermissionsAdminPageComponent);
    fixture.detectChanges();
  });

  function internals(): Internals {
    return fixture.componentInstance as unknown as Internals;
  }

  it('offers the creation of packs to platform administrators', () => {
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Crear pack');
  });

  it('creates a platform pack', () => {
    internals().packNameInput.set('Nuevo observador');
    internals().packDescriptionInput.set('Solo consulta');
    internals().selectedCodes.set(new Set(['platform.account.read']));
    internals().savePack();

    expect(createPack).toHaveBeenCalledWith('platform', {
      name: 'Nuevo observador',
      description: 'Solo consulta',
      permissions: ['platform.account.read'],
    });
    expect(toast.success).toHaveBeenCalledOnce();
  });

  it('edits the name and the permissions of a platform pack', () => {
    internals().startEdit(platformPack);
    internals().packNameInput.set('Observador actualizado');
    internals().savePack();

    expect(updatePlatformPack).toHaveBeenCalledWith('platform-pack', {
      name: 'Observador actualizado',
      description: 'Solo lectura',
      permissions: ['platform.account.read'],
    });
    expect(updatePackPermissions).toHaveBeenCalledWith('platform', 'platform-pack', [
      'platform.account.read',
    ]);
  });

  it('lets a platform pack keep its own name', () => {
    internals().startEdit(platformPack);
    internals().savePack();

    expect(toast.error).not.toHaveBeenCalled();
    expect(updatePlatformPack).toHaveBeenCalledOnce();
  });

  it('does not create a platform pack with the name of another one', () => {
    internals().packNameInput.set('observador de plataforma');
    internals().selectedCodes.set(new Set(['platform.account.read']));
    internals().savePack();

    expect(createPack).not.toHaveBeenCalled();
    expect(internals().nameError()).toBe('Ya existe un pack con ese nombre.');
  });

  it('does not create a pack without permissions', () => {
    internals().packNameInput.set('Vacío');
    internals().savePack();

    expect(createPack).not.toHaveBeenCalled();
  });

  it('asks before deleting a pack', () => {
    internals().requestDelete(platformPack);
    expect(internals().deleteConfirmationOpen()).toBe(true);
    expect(deletePack).not.toHaveBeenCalled();

    internals().confirmDelete();

    expect(deletePack).toHaveBeenCalledWith('platform', 'platform-pack');
    expect(internals().deleteConfirmationOpen()).toBe(false);
  });
});
