import { signal, type WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { of, throwError } from 'rxjs';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../core/models/problem-details.model';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { UserCapabilitiesService } from '../../../../core/services/user-capabilities.service';
import type { PermissionPack } from '../../data-access/access-admin.models';
import { AccessAdminService } from '../../data-access/access-admin.service';
import { PermissionsAdminPageComponent } from './permissions-admin-page.component';

const catalogue = [
  {
    code: 'users.courses.read',
    label: 'Ver cursos',
    description: 'Consultar cursos',
    scope: 'organization',
    service: 'course',
  },
  {
    code: 'users.courses.write',
    label: 'Editar cursos',
    description: '',
    scope: 'organization',
    service: 'course',
  },
  {
    code: 'platform.account.read',
    label: 'Ver cuentas de plataforma',
    description: '',
    scope: 'platform',
    service: 'platform',
  },
];
const customPack: PermissionPack = {
  id: 'org-pack',
  key: 'course-observer',
  name: 'Observador de cursos',
  description: 'Solo lectura',
  kind: 'CUSTOM',
  holderKind: 'USER',
  organizationId: 'org-1',
  copiedFromPackId: null,
  permissions: ['users.courses.read'],
  defaultForRole: false,
};
const studentPack: PermissionPack = {
  ...customPack,
  id: 'student',
  key: 'STUDENT',
  name: 'STUDENT',
  kind: 'SYSTEM',
  holderKind: 'ORGANIZATION',
  organizationId: null,
};
const adminPack: PermissionPack = { ...studentPack, id: 'admin', key: 'ADMIN', name: 'ADMIN' };
const platformBasePack: PermissionPack = {
  ...studentPack,
  id: 'super-admin',
  key: 'PLATFORM_SUPER_ADMIN',
  name: 'PLATFORM_SUPER_ADMIN',
  holderKind: 'PLATFORM',
};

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

const toast = { success: vi.fn(), error: vi.fn(), info: vi.fn() };
const nameTakenMessage = 'Ya existe un pack con ese nombre.';
const createPack = vi.fn();
const setPackDefault = vi.fn();
const updatePackPermissions = vi.fn();
const resetPackPermissions = vi.fn();

function setup(
  scope: 'organization' | 'platform',
  packs: readonly PermissionPack[] = [customPack],
  held: readonly string[] = ['users.courses.read', 'users.courses.write'],
  view: 'packs' | 'editor' = 'packs',
): ComponentFixture<PermissionsAdminPageComponent> {
  const paramMap = convertToParamMap({ slug: 'uba' });
  const queryParamMap = convertToParamMap(view === 'editor' ? { view } : {});
  TestBed.configureTestingModule({
    imports: [PermissionsAdminPageComponent],
    providers: [
      provideRouter([]),
      provideSpanishI18n(),
      {
        provide: ActivatedRoute,
        useValue: {
          snapshot: { data: { scope }, paramMap, queryParamMap },
          paramMap: of(paramMap),
          queryParamMap: of(queryParamMap),
          pathFromRoot: [],
        },
      },
      { provide: PermissionsService, useValue: { can: (_capability: string): boolean => true } },
      { provide: ToastService, useValue: toast },
      {
        provide: UserCapabilitiesService,
        useValue: {
          state: (): 'ready' => 'ready',
          has: (code: string): boolean => held.includes(code),
        },
      },
      {
        provide: AccessAdminService,
        useValue: {
          catalogue: vi.fn(() => resource(catalogue)),
          packs: vi.fn(() => resource<readonly PermissionPack[]>(packs)),
          createPack,
          setPackDefault,
          updatePackPermissions,
          resetPackPermissions,
        },
      },
    ],
  });
  vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  const fixture = TestBed.createComponent(PermissionsAdminPageComponent);
  fixture.detectChanges();
  return fixture;
}

function tableText(fixture: ComponentFixture<PermissionsAdminPageComponent>): string {
  const table = (fixture.nativeElement as HTMLElement).querySelector('generic-table');
  return table?.textContent ?? '';
}

interface Editor {
  selectedCodes: { (): ReadonlySet<string>; set: (value: ReadonlySet<string>) => void };
  packNameInput: { set: (value: string) => void };
  nameError: () => string;
  defaultRole: { set: (value: string) => void };
  editingPackId: () => string | null;
  startEdit: (pack: PermissionPack) => void;
  togglePermission: (change: { code: string; checked: boolean }) => void;
  toggleMany: (change: { codes: readonly string[]; checked: boolean }) => void;
  savePack: () => void;
  editorItems: () => readonly { code: string }[];
  requestResetFactoryPack: () => void;
  resetFactoryPack: () => void;
  resetConfirmationOpen: () => boolean;
}

function editor(fixture: ComponentFixture<PermissionsAdminPageComponent>): Editor {
  return fixture.componentInstance as unknown as Editor;
}

describe('PermissionsAdminPageComponent', () => {
  beforeEach(() => {
    toast.success.mockClear();
    toast.error.mockClear();
    createPack.mockReset().mockReturnValue(of({ ...customPack, id: 'new-pack' }));
    setPackDefault.mockReset().mockReturnValue(of(null));
    updatePackPermissions.mockReset().mockReturnValue(of(undefined));
    resetPackPermissions.mockReset().mockReturnValue(of(undefined));
  });

  it('opens on the table of packs of the organization', () => {
    const fixture = setup('organization');

    expect(tableText(fixture)).toContain('Observador de cursos');
  });

  it('does not show the code of a pack in the table', () => {
    const fixture = setup('organization');

    expect(tableText(fixture)).not.toContain('course-observer');
  });

  it('opens on the table of packs on the platform', () => {
    const fixture = setup('platform', [{ ...customPack, holderKind: 'PLATFORM' }]);

    expect(tableText(fixture)).toContain('Observador de cursos');
  });

  it('shows the total of packs beside the filters', () => {
    const fixture = setup('organization');
    const toolbar = (fixture.nativeElement as HTMLElement).querySelector('.toolbar');

    expect(toolbar?.textContent).toContain('1 en total');
  });

  it('offers the organization base packs only on the platform', () => {
    const organization = setup('organization');
    expect((organization.nativeElement as HTMLElement).textContent).not.toContain(
      'Packs base de organizaciones',
    );
    TestBed.resetTestingModule();

    const platform = setup('platform');
    expect((platform.nativeElement as HTMLElement).textContent).toContain(
      'Packs base de organizaciones',
    );
  });

  it('shows the role of every base pack of an organization as its default', () => {
    const fixture = setup('organization', [adminPack]);

    expect(tableText(fixture)).not.toContain('—');
  });

  it('keeps the base pack role when a custom pack is the default of the same role', () => {
    const takingOver: PermissionPack = { ...customPack, defaultForRole: 'ADMIN' };
    const fixture = setup('organization', [adminPack, takingOver]);

    expect(tableText(fixture)).not.toContain('—');
  });

  it('shows no default role for a base pack of the platform', () => {
    const fixture = setup('platform', [platformBasePack]);

    expect(tableText(fixture)).toContain('—');
  });

  it('shows the pack configured as the default of the platform', () => {
    const configured: PermissionPack = {
      ...customPack,
      holderKind: 'PLATFORM',
      defaultForRole: 'PLATFORM_SUPER_ADMIN',
    };
    const fixture = setup('platform', [configured]);

    expect(tableText(fixture)).not.toContain('—');
  });

  it('lists first the packs that are the default of a role', () => {
    const fixture = setup('organization', [customPack, studentPack]);
    const text = tableText(fixture);

    expect(text.indexOf('Estudiante')).toBeGreaterThan(-1);
    expect(text.indexOf('Estudiante')).toBeLessThan(text.indexOf('Observador de cursos'));
  });

  it('does not clear the permissions the account does not hold', () => {
    const fixture = setup('organization', [customPack], ['users.courses.read']);
    editor(fixture).selectedCodes.set(new Set(['users.courses.read', 'users.courses.write']));

    editor(fixture).toggleMany({
      codes: ['users.courses.read', 'users.courses.write'],
      checked: false,
    });

    expect([...editor(fixture).selectedCodes()]).toEqual(['users.courses.write']);
  });

  it('does not change a permission the account does not hold one by one either', () => {
    const fixture = setup('organization', [customPack], ['users.courses.read']);
    editor(fixture).selectedCodes.set(new Set(['users.courses.write']));

    editor(fixture).togglePermission({ code: 'users.courses.write', checked: false });

    expect([...editor(fixture).selectedCodes()]).toEqual(['users.courses.write']);

    editor(fixture).selectedCodes.set(new Set());
    editor(fixture).togglePermission({ code: 'users.courses.write', checked: true });

    expect([...editor(fixture).selectedCodes()]).toEqual([]);
  });

  it('offers in the editor only the permissions the account holds', () => {
    const fixture = setup('organization', [customPack], ['users.courses.read'], 'editor');
    const form = editor(fixture);

    form.startEdit(customPack);
    fixture.detectChanges();

    expect(form.editorItems().map(item => item.code)).toEqual(['users.courses.read']);
    const browser = (fixture.nativeElement as HTMLElement).querySelector('app-permission-browser');
    expect(browser?.textContent).toContain('Ver cursos');
    expect(browser?.textContent).not.toContain('Editar cursos');
  });

  it('says nothing about the permissions it hides: no disabled rows and no notice', () => {
    const fixture = setup('organization', [customPack], ['users.courses.read'], 'editor');

    editor(fixture).startEdit(customPack);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('app-permission-browser')).not.toBeNull();
    expect(root.textContent).not.toContain('Los permisos bloqueados');
    expect(root.querySelectorAll('app-permission-browser generic-checkbox[disabled]')).toHaveLength(
      0,
    );
  });

  it('keeps the hidden permissions a pack already has when it is saved', () => {
    const pack = { ...customPack, permissions: ['users.courses.read', 'users.courses.write'] };
    const fixture = setup('organization', [pack], ['users.courses.read']);
    const form = editor(fixture);

    form.startEdit(pack);
    form.togglePermission({ code: 'users.courses.read', checked: false });
    form.togglePermission({ code: 'users.courses.read', checked: true });
    form.savePack();

    expect(updatePackPermissions).toHaveBeenCalledWith('organization', 'org-pack', [
      'users.courses.write',
      'users.courses.read',
    ]);
  });

  it('creates a pack only with permissions the account holds', () => {
    const fixture = setup('organization', [customPack], ['users.courses.read']);
    const form = editor(fixture);

    expect(form.editorItems().map(item => item.code)).toEqual(['users.courses.read']);
    form.packNameInput.set('Nuevo pack');
    form.toggleMany({ codes: ['users.courses.read', 'users.courses.write'], checked: true });
    form.savePack();

    expect(createPack).toHaveBeenCalledWith(
      'organization',
      expect.objectContaining({ permissions: ['users.courses.read'] }),
    );
  });

  describe('restoring the factory permissions of a pack', () => {
    const customized: PermissionPack = { ...studentPack, customized: true };

    it('asks first and sends nothing until it is confirmed', () => {
      const fixture = setup('organization', [customized]);
      const form = editor(fixture);
      form.startEdit(customized);

      form.requestResetFactoryPack();

      expect(form.resetConfirmationOpen()).toBe(true);
      expect(resetPackPermissions).not.toHaveBeenCalled();
    });

    it('restores the pack once confirmed and closes the question', () => {
      const fixture = setup('organization', [customized]);
      const form = editor(fixture);
      form.startEdit(customized);
      form.requestResetFactoryPack();

      form.resetFactoryPack();

      expect(resetPackPermissions).toHaveBeenCalledWith('student');
      expect(form.resetConfirmationOpen()).toBe(false);
      expect(toast.success).toHaveBeenCalledOnce();
    });

    it('closes the question and stays on the pack when the restore fails', () => {
      resetPackPermissions.mockReturnValueOnce(throwError(() => new Error('boom')));
      const fixture = setup('organization', [customized]);
      const form = editor(fixture);
      form.startEdit(customized);
      form.requestResetFactoryPack();

      form.resetFactoryPack();

      expect(form.resetConfirmationOpen()).toBe(false);
      expect(form.editingPackId()).toBe('student');
      expect(toast.error).toHaveBeenCalledOnce();
    });

    it('does not ask for a pack that is not a factory pack', () => {
      const fixture = setup('organization', [customPack]);
      const form = editor(fixture);
      form.startEdit(customPack);

      form.requestResetFactoryPack();

      expect(form.resetConfirmationOpen()).toBe(false);
    });
  });

  it('reads the packs through the service, which is quiet since every reader shows the failure', () => {
    setup('organization');
    const service = TestBed.inject(AccessAdminService);
    expect(service.packs).toHaveBeenCalledWith(expect.any(Function));
  });

  it('retries only the default of a pack that was created but could not be made the default', () => {
    setPackDefault.mockReturnValueOnce(throwError(() => new Error('boom')));
    const fixture = setup('organization');
    const form = editor(fixture);
    form.packNameInput.set('Nuevo pack');
    form.defaultRole.set('STUDENT');
    form.selectedCodes.set(new Set(['users.courses.read']));

    form.savePack();

    expect(createPack).toHaveBeenCalledTimes(1);
    expect(toast.error).toHaveBeenCalledOnce();
    expect(form.editingPackId()).toBe('new-pack');

    form.savePack();

    expect(createPack).toHaveBeenCalledTimes(1);
    expect(updatePackPermissions).toHaveBeenCalledWith('organization', 'new-pack', [
      'users.courses.read',
    ]);
    expect(setPackDefault).toHaveBeenCalledTimes(2);
    expect(toast.success).toHaveBeenCalledOnce();
  });

  it('creates a pack with no code, because the backend generates it', () => {
    const fixture = setup('organization');
    const form = editor(fixture);
    form.packNameInput.set('Nuevo pack');
    form.selectedCodes.set(new Set(['users.courses.read']));

    form.savePack();

    expect(createPack).toHaveBeenCalledWith('organization', {
      name: 'Nuevo pack',
      description: '',
      permissions: ['users.courses.read'],
    });
  });

  it('does not create a pack whose name only differs in case or accents', () => {
    const fixture = setup('organization');
    const form = editor(fixture);
    form.packNameInput.set('OBSERVADOR DE CÚRSOS');
    form.selectedCodes.set(new Set(['users.courses.read']));

    form.savePack();

    expect(createPack).not.toHaveBeenCalled();
    expect(form.nameError()).toBe(nameTakenMessage);
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('does not create a pack with the name a base pack shows', () => {
    const fixture = setup('organization', [{ ...studentPack, nameEs: 'Estudiante' }]);
    const form = editor(fixture);
    form.packNameInput.set('estudiante');
    form.selectedCodes.set(new Set(['users.courses.read']));

    form.savePack();

    expect(createPack).not.toHaveBeenCalled();
    expect(form.nameError()).toBe(nameTakenMessage);
  });

  it('shows on the field a repeated name that only the backend could detect', () => {
    createPack.mockReturnValueOnce(
      throwError(
        () =>
          new ApiError(
            {
              type: 'https://tpi.utn.frc/errors/permission-pack-name-taken',
              title: 'Pack name taken',
              status: 409,
              detail: 'Another pack already has that name.',
              instance: '/api/users/packs',
              requestId: 'request-1',
              code: 'USERS_PERMISSION_PACK_NAME_TAKEN',
            },
            'permission-pack-name-taken',
          ),
      ),
    );
    const fixture = setup('organization');
    const form = editor(fixture);
    form.packNameInput.set('Nuevo pack');
    form.selectedCodes.set(new Set(['users.courses.read']));

    form.savePack();

    expect(form.nameError()).toBe(nameTakenMessage);
    expect(toast.error).not.toHaveBeenCalled();

    form.packNameInput.set('Otro pack');

    expect(form.nameError()).toBe('');
  });

  it('saves the permissions of an organization pack, whose name cannot change here', () => {
    const fixture = setup('organization', [customPack, { ...customPack, id: 'twin' }]);
    const form = editor(fixture);
    form.startEdit(customPack);

    expect(form.nameError()).toBe('');

    form.savePack();

    expect(toast.error).not.toHaveBeenCalled();
    expect(updatePackPermissions).toHaveBeenCalledWith('organization', 'org-pack', [
      'users.courses.read',
    ]);
  });
});
