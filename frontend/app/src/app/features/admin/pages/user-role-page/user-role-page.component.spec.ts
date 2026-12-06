import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { NEVER, Observable, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { Role } from '../../../../core/models/auth.model';
import {
  ApiError,
  ErrorTypeSlug,
  ProblemDetails,
} from '../../../../core/models/problem-details.model';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { AdminUser, ChangeRoleRequest } from '../../data-access/admin-users.model';
import { AdminUsersService } from '../../data-access/admin-users.service';
import { UserRolePageComponent } from './user-role-page.component';

/** Labels the role chips render (Spanish `navbar.roles.*`). */
const ROLE_LABELS: Record<Role, string> = {
  STUDENT: 'Alumno',
  PROFESSOR: 'Profesor',
  GESTOR: 'Gestor',
  ADMIN: 'Administrador',
};

const USER: AdminUser = {
  id: 'u-1',
  firstNames: 'Ana',
  lastNames: 'Paz',
  email: 'ana@example.com',
  role: 'PROFESSOR',
  accountStatus: 'ACTIVE',
};

const LAST_ADMIN_PROBLEM: ProblemDetails = {
  type: 'https://tpi.utn.frc/errors/last-admin',
  title: 'Conflict',
  status: 409,
  detail: 'The platform cannot be left without an active ADMIN.',
  instance: '/api/users/u-1/role',
  requestId: 'test-request',
};

describe('UserRolePageComponent', () => {
  let fixture: ComponentFixture<UserRolePageComponent>;
  let compiled: HTMLElement;
  let changeRoleCalls: { id: string; body: ChangeRoleRequest }[];
  let changeRoleResult: Observable<AdminUser>;
  let successes: string[];
  let navigateByUrl: ReturnType<typeof vi.fn>;

  beforeEach(async () => {
    changeRoleCalls = [];
    changeRoleResult = of(USER);
    successes = [];
    await TestBed.configureTestingModule({
      imports: [UserRolePageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        {
          provide: AdminUsersService,
          useValue: {
            changeRole: (id: string, body: ChangeRoleRequest): Observable<AdminUser> => {
              changeRoleCalls.push({ id, body });
              return changeRoleResult;
            },
          },
        },
        {
          provide: PermissionsService,
          useValue: {
            assignableRoles: (): Role[] => ['STUDENT', 'PROFESSOR', 'GESTOR', 'ADMIN'],
          },
        },
        {
          provide: ToastService,
          useValue: {
            success: (message: string): void => {
              successes.push(message);
            },
          },
        },
      ],
    }).compileComponents();

    navigateByUrl = vi.fn().mockResolvedValue(true);
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockImplementation(
      navigateByUrl as unknown as Router['navigateByUrl'],
    );

    fixture = TestBed.createComponent(UserRolePageComponent);
    fixture.componentRef.setInput('id', 'u-1');
    fixture.detectChanges();
    compiled = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => {
    fixture.destroy();
    vi.restoreAllMocks();
  });

  function buttonByLabel(label: string): HTMLButtonElement {
    const button = Array.from(compiled.querySelectorAll<HTMLButtonElement>('button')).find(
      item => item.textContent?.trim() === label,
    );
    expect(button).toBeDefined();
    return button!;
  }

  function roleRadio(role: Role): HTMLInputElement {
    const radio = Array.from(
      compiled.querySelectorAll<HTMLInputElement>('input[type="radio"]'),
    ).find(item => item.closest('label')?.textContent?.trim() === ROLE_LABELS[role]);
    expect(radio).toBeDefined();
    return radio!;
  }

  function select(role: Role): void {
    roleRadio(role).click();
    fixture.detectChanges();
  }

  function submit(): void {
    buttonByLabel('Guardar rol').click();
    fixture.detectChanges();
  }

  it('disables submit until exactly one role is chosen', () => {
    expect(buttonByLabel('Guardar rol').disabled).toBe(true);

    buttonByLabel('Guardar rol').click();
    fixture.detectChanges();
    expect(changeRoleCalls).toEqual([]);

    select('PROFESSOR');
    expect(buttonByLabel('Guardar rol').disabled).toBe(false);
  });

  it('names the save button from the dictionary, also while it saves', () => {
    changeRoleResult = NEVER;
    select('PROFESSOR');

    submit();

    expect(buttonByLabel('Guardando…').disabled).toBe(true);
  });

  it('submits exactly the selected role and returns to the users list', () => {
    select('PROFESSOR');

    submit();

    expect(changeRoleCalls).toEqual([{ id: 'u-1', body: { role: 'PROFESSOR' } }]);
    expect(successes).toEqual(['Rol actualizado']);
    expect(navigateByUrl).toHaveBeenCalledWith('/admin/users');
  });

  it('keeps a single selection when the admin picks another role', () => {
    select('GESTOR');
    select('PROFESSOR');

    expect(roleRadio('PROFESSOR').checked).toBe(true);
    expect(roleRadio('GESTOR').checked).toBe(false);

    submit();

    expect(changeRoleCalls).toEqual([{ id: 'u-1', body: { role: 'PROFESSOR' } }]);
  });

  it('exposes the exclusive role selection as a named group of native radios', () => {
    const group = compiled.querySelector('generic-radio-group fieldset');
    const radios = Array.from(compiled.querySelectorAll<HTMLInputElement>('input[type="radio"]'));

    expect(group?.querySelector('legend')?.textContent).toContain(
      'Elegí el nuevo rol para este usuario.',
    );
    expect(radios).toHaveLength(4);
    // One shared name: the browser moves the selection with the arrow keys.
    expect(new Set(radios.map(radio => radio.name))).toEqual(new Set(['user-role-u-1']));
    expect(radios.map(radio => radio.checked)).toEqual([false, false, false, false]);

    select('GESTOR');
    select('PROFESSOR');

    expect(roleRadio('PROFESSOR').checked).toBe(true);
    expect(roleRadio('GESTOR').checked).toBe(false);
  });

  it('explains that the role is a label and the capabilities follow the permission packs', () => {
    expect(compiled.textContent).toContain('El rol es una etiqueta');
    expect(compiled.textContent).toContain('paquetes de permisos');
  });

  it('shows the last-admin message and does not leave the page', () => {
    changeRoleResult = throwError(() => new ApiError(LAST_ADMIN_PROBLEM, 'last-admin'));
    select('STUDENT');

    submit();

    expect(compiled.textContent).toContain(
      'No se puede quitar el rol ADMIN al último administrador.',
    );
    expect(successes).toEqual([]);
    expect(navigateByUrl).not.toHaveBeenCalled();
  });

  it('never renders the raw backend message of an unexpected error', () => {
    const detail = 'User 3fa85f64-5717-4562-b3fc-2c963f66afa6 not found';
    changeRoleResult = throwError(
      () => new ApiError({ ...LAST_ADMIN_PROBLEM, status: 404, title: 'Not Found', detail }, null),
    );
    select('STUDENT');

    submit();

    expect(compiled.textContent).not.toContain('3fa85f64-5717-4562-b3fc-2c963f66afa6');
    expect(compiled.textContent).toContain('No pudimos cambiar el rol. Probá de nuevo.');
  });

  it('tells the admin when the user no longer exists instead of inviting a retry', () => {
    changeRoleResult = throwError(
      () =>
        new ApiError(
          {
            ...LAST_ADMIN_PROBLEM,
            type: 'https://tpi.utn.frc/errors/user-not-found',
            status: 404,
            detail: 'User 3fa85f64-5717-4562-b3fc-2c963f66afa6 not found',
          },
          'user-not-found' as ErrorTypeSlug,
        ),
    );
    select('STUDENT');

    submit();

    expect(compiled.textContent).toContain('Ese usuario ya no existe. Actualizá la lista.');
    expect(compiled.textContent).not.toContain('Probá de nuevo');
    expect(compiled.textContent).not.toContain('3fa85f64-5717-4562-b3fc-2c963f66afa6');
  });
});
