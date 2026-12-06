import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { ApiError, ErrorTypeSlug } from '../../../../core/models/problem-details.model';
import { provideEnglishI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { AdminUsersService } from '../../data-access/admin-users.service';
import { UserDeleteDialogComponent } from './user-delete-dialog.component';

/** Form fields in order: the account's email first, then the admin's password. */
const EMAIL = 0;
const PASSWORD = 1;

describe('UserDeleteDialogComponent', () => {
  let fixture: ComponentFixture<UserDeleteDialogComponent>;
  const deleteUser = vi.fn((): Observable<unknown> => of(undefined));
  const login = vi.fn((): Observable<unknown> => of({ challengeId: 'c-1', message: 'sent' }));

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const footerButton = (label: string): HTMLButtonElement =>
    Array.from(host().querySelectorAll<HTMLButtonElement>('.actions button')).find(button =>
      button.textContent?.includes(label),
    )!;
  const type = (index: number, value: string): void => {
    const field = host().querySelectorAll<HTMLInputElement>('form input')[index];
    field.value = value;
    field.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };

  beforeEach(() => {
    deleteUser.mockClear();
    login.mockClear();
    TestBed.configureTestingModule({
      imports: [UserDeleteDialogComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: AuthService,
          useValue: { me: (): Observable<unknown> => of({ email: 'usuario2@example.com' }), login },
        },
        { provide: AdminUsersService, useValue: { deleteUser } },
        { provide: ToastService, useValue: { success: vi.fn() } },
      ],
    });
    fixture = TestBed.createComponent(UserDeleteDialogComponent);
    fixture.componentRef.setInput('user', {
      id: 'u-1',
      email: 'usuario27@example.com',
      name: 'Román Pérez',
    });
    fixture.detectChanges();
  });

  it('never lets a trusted device skip the code of this step-up', () => {
    type(PASSWORD, 'secret');
    type(EMAIL, 'usuario27@example.com');
    footerButton('Enviar código').click();

    expect(login).toHaveBeenCalledWith({
      email: 'usuario2@example.com',
      password: 'secret',
      forceChallenge: true,
    });
  });

  it('does not move to the code step when login answers with a session', () => {
    login.mockReturnValueOnce(of({ expiresIn: 900, trustedDevice: true }));
    type(PASSWORD, 'secret');
    type(EMAIL, 'usuario27@example.com');

    footerButton('Enviar código').click();
    fixture.detectChanges();

    expect(host().textContent).not.toContain('Confirmá con tu código');
    expect(host().textContent).toContain('No pudimos enviar el código');
  });

  it('asks for the code only once the typed email matches the account', () => {
    type(PASSWORD, 'secret');
    type(EMAIL, 'usuario28@example.com');
    expect(footerButton('Enviar código').disabled).toBe(true);

    type(EMAIL, 'usuario27@example.com ');
    expect(footerButton('Enviar código').disabled).toBe(false);

    footerButton('Enviar código').click();
    fixture.detectChanges();
    expect(host().textContent).toContain('Confirmá con tu código');
    expect(footerButton('Eliminar definitivamente').disabled).toBe(true);
  });

  it('deletes the account with the code and tells the list', () => {
    const deleted = vi.fn();
    fixture.componentInstance.deleted.subscribe(deleted);
    type(PASSWORD, 'secret');
    type(EMAIL, 'usuario27@example.com');
    footerButton('Enviar código').click();
    fixture.detectChanges();

    (fixture.componentInstance as unknown as { code: { set(v: string): void } }).code.set('123456');
    fixture.detectChanges();
    footerButton('Eliminar definitivamente').click();

    expect(deleteUser).toHaveBeenCalledWith('u-1', {
      password: 'secret',
      twoFactorCode: '123456',
      usernameConfirmation: 'usuario27@example.com',
    });
    expect(deleted).toHaveBeenCalled();
  });

  it('never renders the raw backend message of an unexpected delete error', () => {
    deleteUser.mockReturnValueOnce(
      throwError(
        () =>
          new ApiError(
            {
              type: 'about:blank',
              title: 'Not Found',
              status: 404,
              detail: 'User 3fa85f64-5717-4562-b3fc-2c963f66afa6 not found',
              instance: '/api/users/u-1',
              requestId: 'test-request',
            },
            null,
          ),
      ),
    );
    type(PASSWORD, 'secret');
    type(EMAIL, 'usuario27@example.com');
    footerButton('Enviar código').click();
    fixture.detectChanges();
    (fixture.componentInstance as unknown as { code: { set(v: string): void } }).code.set('123456');
    fixture.detectChanges();

    footerButton('Eliminar definitivamente').click();
    fixture.detectChanges();

    expect(host().textContent).not.toContain('3fa85f64-5717-4562-b3fc-2c963f66afa6');
    expect(host().textContent).toContain('No pudimos eliminar el usuario. Probá de nuevo.');
  });

  it('tells the admin when the user was already removed instead of inviting a retry', () => {
    deleteUser.mockReturnValueOnce(
      throwError(
        () =>
          new ApiError(
            {
              type: 'https://tpi.utn.frc/errors/user-not-found',
              title: 'Not Found',
              status: 404,
              detail: 'User 3fa85f64-5717-4562-b3fc-2c963f66afa6 not found',
              instance: '/api/users/u-1',
              requestId: 'test-request',
            },
            'user-not-found' as ErrorTypeSlug,
          ),
      ),
    );
    type(PASSWORD, 'secret');
    type(EMAIL, 'usuario27@example.com');
    footerButton('Enviar código').click();
    fixture.detectChanges();
    (fixture.componentInstance as unknown as { code: { set(v: string): void } }).code.set('123456');
    fixture.detectChanges();

    footerButton('Eliminar definitivamente').click();
    fixture.detectChanges();

    expect(host().textContent).toContain('Ese usuario ya no existe. Actualizá la lista.');
    expect(host().textContent).not.toContain('Probá de nuevo');
  });
});

describe('UserDeleteDialogComponent in English', () => {
  it('shows the dialog and its failure in English', () => {
    TestBed.configureTestingModule({
      imports: [UserDeleteDialogComponent],
      providers: [
        provideEnglishI18n(),
        {
          provide: AuthService,
          useValue: {
            me: (): Observable<unknown> => of({ email: 'usuario2@example.com' }),
            login: (): Observable<unknown> => of({ challengeId: 'c-1' }),
          },
        },
        {
          provide: AdminUsersService,
          useValue: {
            deleteUser: (): Observable<unknown> =>
              throwError(
                () =>
                  new ApiError(
                    {
                      type: 'https://tpi.utn.frc/errors/last-admin',
                      title: 'Conflict',
                      status: 409,
                      detail: 'raw backend text',
                      instance: '/api/users/u-1',
                      requestId: 'test-request',
                    },
                    'last-admin',
                  ),
              ),
          },
        },
        { provide: ToastService, useValue: { success: vi.fn() } },
      ],
    });
    const fixture = TestBed.createComponent(UserDeleteDialogComponent);
    fixture.componentRef.setInput('user', {
      id: 'u-1',
      email: 'usuario27@example.com',
      name: 'Roman',
    });
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('Send code');
    expect(host.textContent).toContain('This action cannot be undone');

    const inputs = host.querySelectorAll<HTMLInputElement>('form input');
    for (const [index, value] of ['usuario27@example.com', 'secret'].entries()) {
      inputs[index].value = value;
      inputs[index].dispatchEvent(new Event('input'));
    }
    fixture.detectChanges();
    const button = (label: string): HTMLButtonElement =>
      Array.from(host.querySelectorAll<HTMLButtonElement>('.actions button')).find(b =>
        b.textContent?.includes(label),
      )!;
    button('Send code').click();
    fixture.detectChanges();
    (fixture.componentInstance as unknown as { code: { set(v: string): void } }).code.set('123456');
    fixture.detectChanges();
    button('Delete permanently').click();
    fixture.detectChanges();

    expect(host.textContent).toContain('The last administrator cannot be deleted.');
    expect(host.textContent).not.toContain('raw backend text');
  });
});
