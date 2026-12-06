import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { of, throwError } from 'rxjs';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { UserCapabilitiesService } from '../../../../core/services/user-capabilities.service';
import type {
  AccountAccess,
  EffectivePermissions,
  PermissionPack,
} from '../../data-access/access-admin.models';
import { AccessAdminService } from '../../data-access/access-admin.service';
import { PlatformAccountsService } from '../../data-access/platform-accounts.service';
import { AccountAccessPageComponent } from './account-access-page.component';

const assignedPack: PermissionPack = {
  id: 'assigned-pack',
  key: 'platform-reader',
  name: 'Lector de plataforma',
  description: 'Acceso de lectura',
  kind: 'CUSTOM',
  holderKind: 'PLATFORM',
  organizationId: null,
  copiedFromPackId: null,
  permissions: ['platform.account.read'],
};
const availablePack: PermissionPack = {
  ...assignedPack,
  id: 'available-pack',
  key: 'platform-operator',
  name: 'Operador de plataforma',
  permissions: ['platform.account.write'],
};

const baseAccess: AccountAccess = {
  userId: 'account-1',
  account: {
    displayName: 'Ana Pérez',
    email: 'ana@example.edu',
    role: 'PLATFORM_SUPER_ADMIN',
  },
  sources: {
    'platform.account.read': [{ type: 'PACK', packId: 'assigned-pack', packName: 'Lector' }],
    'platform.account.write': [{ type: 'DIRECT', effect: 'DENY' }],
  },
  packs: [assignedPack],
  extras: [],
  denials: ['platform.account.write'],
};
const baseEffective: EffectivePermissions = {
  userId: 'account-1',
  organizationId: null,
  version: 4,
  permissions: ['platform.account.read'],
};
const catalogue = [
  {
    code: 'platform.account.read',
    label: 'Leer cuentas',
    description: 'Consultar cuentas',
    scope: 'platform',
    service: 'users',
  },
  {
    code: 'platform.account.write',
    label: 'Gestionar cuentas',
    description: '',
    scope: 'platform',
    service: 'users',
  },
  {
    code: 'users.users.read',
    label: 'Leer usuarios de organización',
    description: '',
    scope: 'organization',
    service: 'users',
  },
];
const rolePack = {
  role: 'PLATFORM_SUPER_ADMIN' as const,
  pack: {
    ...assignedPack,
    id: 'role-pack',
    key: 'PLATFORM_SUPER_ADMIN',
    name: 'PLATFORM_SUPER_ADMIN',
    kind: 'SYSTEM',
    permissions: ['platform.account.read'],
  },
};

interface Internals {
  togglePermission: (change: { code: string; checked: boolean }) => void;
  clearException: (code: string) => void;
  discardChanges: () => void;
  saveChanges: () => void;
  choosePack: (packId: string) => void;
  askRemovePack: (pack: PermissionPack) => void;
  confirmRemovePack: () => void;
  pendingCount: () => number;
}

function resource<T>(value: T): {
  readonly value: ReturnType<typeof signal<T>>;
  readonly error: ReturnType<typeof signal<unknown>>;
  readonly hasValue: ReturnType<typeof signal<boolean>>;
  readonly reload: ReturnType<typeof vi.fn>;
} {
  return {
    value: signal(value),
    error: signal<unknown>(null),
    hasValue: signal(true),
    reload: vi.fn(),
  };
}

describe('AccountAccessPageComponent', () => {
  let fixture: ComponentFixture<AccountAccessPageComponent>;
  let access: ReturnType<typeof resource<AccountAccess>>;
  let effective: ReturnType<typeof resource<EffectivePermissions>>;
  let catalogueResource: ReturnType<typeof resource<typeof catalogue>>;
  let packsResource: ReturnType<typeof resource<PermissionPack[]>>;
  let rolePackResource: ReturnType<typeof resource<typeof rolePack>>;
  let accounts: ReturnType<typeof resource<{ items: { id: string; status: string }[] }>>;
  let assignPack: ReturnType<typeof vi.fn>;
  let removePack: ReturnType<typeof vi.fn>;
  let setPermission: ReturnType<typeof vi.fn>;
  let clearPermission: ReturnType<typeof vi.fn>;
  const toast = { success: vi.fn(), error: vi.fn(), info: vi.fn() };
  const granted = signal<Set<string> | null>(null);

  function create(): void {
    const paramMap = convertToParamMap({ accountId: 'account-1' });
    TestBed.configureTestingModule({
      imports: [AccountAccessPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: ToastService, useValue: toast },
        { provide: UserCapabilitiesService, useValue: { state: (): 'ready' => 'ready' } },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: { data: { scope: 'platform' }, paramMap },
            paramMap: of(paramMap),
          },
        },
        {
          provide: PermissionsService,
          useValue: { can: (capability: string): boolean => granted()?.has(capability) ?? true },
        },
        { provide: PlatformAccountsService, useValue: { all: vi.fn(() => accounts) } },
        {
          provide: AccessAdminService,
          useValue: {
            accountAccess: vi.fn(() => access),
            effectivePermissions: vi.fn(() => effective),
            catalogue: vi.fn(() => catalogueResource),
            packs: vi.fn(() => packsResource),
            rolePack: vi.fn(() => rolePackResource),
            assignPack,
            removePack,
            setPermission,
            clearPermission,
          },
        },
      ],
    });
    fixture = TestBed.createComponent(AccountAccessPageComponent);
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.resetTestingModule();
    toast.success.mockClear();
    toast.error.mockClear();
    granted.set(null);
    access = resource(baseAccess);
    effective = resource(baseEffective);
    catalogueResource = resource(catalogue);
    packsResource = resource([assignedPack, availablePack]);
    rolePackResource = resource(rolePack);
    accounts = resource({
      items: [
        { id: 'account-1', status: 'ACTIVE' },
        { id: 'account-2', status: 'ACTIVE' },
      ],
    });
    assignPack = vi.fn(() => of(undefined));
    removePack = vi.fn(() => of(undefined));
    setPermission = vi.fn(() => of(undefined));
    clearPermission = vi.fn(() => of(undefined));
    create();
  });

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function internals(): Internals {
    return fixture.componentInstance as unknown as Internals;
  }

  it('shows the account and the permissions of its scope only', () => {
    expect(root().textContent).toContain('Ana Pérez');
    expect(root().textContent).toContain('Leer cuentas');
    expect(root().textContent).not.toContain('Leer usuarios de organización');
  });

  it('keeps the toast only for the directory read it does not show', () => {
    // It reads the directory only to protect the last active account: the toast is its notice.
    expect(TestBed.inject(PlatformAccountsService).all).toHaveBeenCalledWith(expect.any(Function));
  });

  it('says the packs to add could not be read, with a retry, and keeps the editor', () => {
    packsResource.error.set(new Error('network'));
    fixture.detectChanges();

    const callout = root().querySelector('generic-callout[tone="danger"]');
    expect(callout?.textContent).toContain('No pudimos cargar los packs que se pueden agregar');
    expect(root().textContent).toContain('Leer cuentas');

    callout?.querySelector('generic-button')?.dispatchEvent(new Event('click', { bubbles: true }));
    expect(packsResource.reload).toHaveBeenCalled();
  });

  it('does not offer the packs retry to who cannot add a pack', () => {
    TestBed.resetTestingModule();
    granted.set(new Set(['readPlatformAccess', 'readPlatformAccounts']));
    packsResource.error.set(new Error('network'));
    create();

    expect(root().querySelector('generic-callout[tone="danger"]')).toBeNull();
  });

  it('waits for the effective permissions before showing the editor', () => {
    effective.hasValue.set(false);
    fixture.detectChanges();

    expect(root().querySelector('.loading')).not.toBeNull();
    expect(root().textContent).not.toContain('Leer cuentas');
  });

  it('waits for the base pack of the role before showing the editor', () => {
    rolePackResource.hasValue.set(false);
    fixture.detectChanges();

    expect(root().querySelector('.loading')).not.toBeNull();
    expect(root().textContent).not.toContain('Leer cuentas');
  });

  it.each([
    ['effective permissions', (): { error: { set: (value: unknown) => void } } => effective],
    ['base pack', (): { error: { set: (value: unknown) => void } } => rolePackResource],
  ])('shows an error instead of the editor when the %s fail to load', (_name, pick) => {
    pick().error.set(new Error('network'));
    fixture.detectChanges();

    expect(root().querySelector('generic-empty-state')).not.toBeNull();
    expect(root().textContent).not.toContain('Leer cuentas');

    root()
      .querySelector('generic-empty-state generic-button')
      ?.dispatchEvent(new Event('click', { bubbles: true }));
    expect(effective.reload).toHaveBeenCalled();
    expect(rolePackResource.reload).toHaveBeenCalled();
  });

  it('keeps changes as a draft until they are saved', () => {
    internals().togglePermission({ code: 'platform.account.read', checked: false });

    expect(internals().pendingCount()).toBe(1);
    expect(setPermission).not.toHaveBeenCalled();

    internals().discardChanges();
    expect(internals().pendingCount()).toBe(0);
  });

  it('denies a permission that comes from the packs when it is cleared', () => {
    internals().togglePermission({ code: 'platform.account.read', checked: false });
    internals().saveChanges();

    expect(setPermission).toHaveBeenCalledWith(
      'platform',
      'account-1',
      'platform.account.read',
      'DENY',
    );
    expect(effective.reload).toHaveBeenCalled();
    expect(toast.success).toHaveBeenCalledOnce();
  });

  it('allows a permission the packs do not give', () => {
    internals().togglePermission({ code: 'platform.account.write', checked: true });
    internals().saveChanges();

    expect(setPermission).toHaveBeenCalledWith(
      'platform',
      'account-1',
      'platform.account.write',
      'ALLOW',
    );
  });

  it('resets an exception with a delete', () => {
    internals().clearException('platform.account.write');
    internals().saveChanges();

    expect(clearPermission).toHaveBeenCalledWith('platform', 'account-1', 'platform.account.write');
  });

  it('keeps the draft and reads again when a save fails', () => {
    setPermission.mockReturnValueOnce(throwError(() => new Error('boom')));
    internals().togglePermission({ code: 'platform.account.read', checked: false });
    internals().saveChanges();

    expect(toast.error).toHaveBeenCalledOnce();
    expect(access.reload).toHaveBeenCalled();
    expect(effective.reload).toHaveBeenCalled();
    expect(internals().pendingCount()).toBe(1);
  });

  it('assigns a pack of the scope', () => {
    internals().choosePack('available-pack');

    expect(assignPack).toHaveBeenCalledWith('platform', 'account-1', 'available-pack');
    expect(toast.success).toHaveBeenCalledOnce();
  });

  it('asks before removing a pack', () => {
    internals().askRemovePack(assignedPack);
    expect(removePack).not.toHaveBeenCalled();

    internals().confirmRemovePack();
    expect(removePack).toHaveBeenCalledWith('platform', 'account-1', 'assigned-pack');
  });

  it('does not change anything without the permission to manage access', () => {
    TestBed.resetTestingModule();
    granted.set(new Set(['readPlatformAccess', 'readPlatformAccounts']));
    create();

    internals().togglePermission({ code: 'platform.account.read', checked: false });
    internals().choosePack('available-pack');

    expect(internals().pendingCount()).toBe(0);
    expect(assignPack).not.toHaveBeenCalled();
  });

  it('locks the only active platform account', () => {
    TestBed.resetTestingModule();
    accounts.value.set({
      items: [
        { id: 'account-1', status: 'ACTIVE' },
        { id: 'account-2', status: 'SUSPENDED' },
      ],
    });
    create();

    internals().togglePermission({ code: 'platform.account.read', checked: false });

    expect(internals().pendingCount()).toBe(0);
  });
});
