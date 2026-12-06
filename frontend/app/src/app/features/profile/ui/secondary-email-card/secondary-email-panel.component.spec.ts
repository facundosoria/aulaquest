import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NEVER, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { MeResponse } from '../../../../core/models/auth.model';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { AccountLinksState } from '../../data-access/account-links.state';
import { ProfileService } from '../../data-access/profile.service';
import { SecondaryEmailApi } from '../../data-access/secondary-email.api';
import { SecondaryEmailPanelComponent } from './secondary-email-panel.component';

function me(partial: Partial<MeResponse>): MeResponse {
  return partial as MeResponse;
}

function problem(slug: string): ApiError {
  const body = {
    type: `https://tpi.utn.frc/errors/${slug}`,
    title: slug,
    status: 409,
    detail: '',
    instance: '',
    requestId: '',
  } as ProblemDetails;
  return new ApiError(body, slug as never);
}

describe('SecondaryEmailPanelComponent', () => {
  let fixture: ComponentFixture<SecondaryEmailPanelComponent>;
  let profile: { me: ReturnType<typeof vi.fn> };
  let api: {
    request: ReturnType<typeof vi.fn>;
    confirm: ReturnType<typeof vi.fn>;
    resend: ReturnType<typeof vi.fn>;
    remove: ReturnType<typeof vi.fn>;
  };
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    profile = { me: vi.fn(() => of(me({ secondaryEmail: null, secondaryEmailVerified: false }))) };
    api = {
      request: vi.fn(() => of({ result: 'code_required' })),
      confirm: vi.fn(() => of(undefined)),
      resend: vi.fn(() => of(undefined)),
      remove: vi.fn(() => of(undefined)),
    };
    toast = { success: vi.fn(), error: vi.fn() };
    TestBed.configureTestingModule({
      imports: [SecondaryEmailPanelComponent],
      providers: [
        provideSpanishI18n(),
        { provide: ProfileService, useValue: profile },
        { provide: SecondaryEmailApi, useValue: api },
        { provide: ToastService, useValue: toast },
      ],
    });
    // The profile page seeds the shared state with the `/me` it already read.
    TestBed.inject(AccountLinksState).seed(
      me({ secondaryEmail: null, secondaryEmailVerified: false }),
    );
    fixture = TestBed.createComponent(SecondaryEmailPanelComponent);
    fixture.detectChanges();
  });

  afterEach(() => fixture.destroy());

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  it('does not read the profile on its own when it opens', () => {
    expect(profile.me).not.toHaveBeenCalled();
    expect(text()).toContain('Agregar correo');
  });

  it('keeps an unchanged address without sending mail or reloading', () => {
    api.request.mockReturnValue(of({ result: 'unchanged' }));
    fixture.componentInstance.request('usuario17@example.com');
    fixture.detectChanges();
    const view = fixture.componentInstance as unknown as { outcome: () => string | null };
    expect(view.outcome()).toBe('unchanged');
    expect(profile.me).not.toHaveBeenCalled();
    expect(toast.success).not.toHaveBeenCalled();
  });

  it('does not reload the profile or show a success toast on code_required', () => {
    fixture.componentInstance.request('usuario17@example.com');
    fixture.detectChanges();
    expect(profile.me).not.toHaveBeenCalled();
    expect(toast.success).not.toHaveBeenCalled();
    expect(text()).not.toContain('ya está verificado');
  });

  it('leaves the card pending after confirm and the toast does not say it is already verified', () => {
    profile.me.mockReturnValue(
      of(me({ secondaryEmail: 'usuario17@example.com', secondaryEmailVerified: false })),
    );
    fixture.componentInstance.request('usuario17@example.com');
    fixture.componentInstance.confirm('123456');
    fixture.detectChanges();
    expect(profile.me).toHaveBeenCalledOnce();
    expect(text()).toContain('usuario17@example.com');
    expect(text()).toContain('Pendiente');
    // The notice is a toast, so the card keeps its size at every step.
    expect(text()).not.toContain('Enviamos un enlace de verificación');
    expect(toast.success).toHaveBeenCalledTimes(1);
    expect(toast.success).toHaveBeenCalledWith(
      'Revisá tu correo',
      'Enviamos un enlace de verificación a usuario17@example.com.',
    );
  });

  it('tells the card the code was confirmed, so it can close the drawer', () => {
    const view = fixture.componentInstance as unknown as { outcome: () => string | null };
    fixture.componentInstance.request('usuario17@example.com');
    expect(view.outcome()).toBe('code_required');

    fixture.componentInstance.confirm('123456');

    expect(view.outcome()).toBe('confirmed');
  });

  it('closes the drawer once the code is confirmed, instead of asking for the address again', () => {
    const host = fixture.nativeElement as HTMLElement;
    Array.from(host.querySelectorAll('button'))
      .find(item => item.textContent?.includes('Agregar correo'))
      ?.click();
    fixture.componentInstance.request('usuario17@example.com');
    fixture.detectChanges();
    expect(text()).toContain('Código');

    fixture.componentInstance.confirm('123456');
    fixture.detectChanges();

    expect(host.querySelector('generic-input')).toBeNull();
    expect(text()).not.toContain('Código');
  });

  function clickLabel(label: string): void {
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button'))
      .find(item => item.textContent?.includes(label))
      ?.click();
    fixture.detectChanges();
  }

  function typeInField(value: string): void {
    const input = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'generic-input input',
    );
    input!.value = value;
    input!.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  /** The drawer sits above toasts, so a failure of the address is said on its field. */
  it.each([
    ['secondary-email-taken', 'Ese correo ya está usado'],
    ['same-as-main-email', 'Tiene que ser distinto de tu correo principal'],
    ['institutional-email', 'Tiene que ser un correo personal'],
  ])('shows a %s failure on the address field, not in a toast', (slug, message) => {
    api.request.mockReturnValue(throwError(() => problem(slug)));
    clickLabel('Agregar correo');
    fixture.componentInstance.request('usuario17@example.com');
    fixture.detectChanges();

    expect(toast.error).not.toHaveBeenCalled();
    expect(text()).toContain(message);
    expect(text()).toContain('Correo de respaldo');
  });

  it('clears the failure on the field as soon as the person types again', () => {
    api.request.mockReturnValue(throwError(() => problem('secondary-email-taken')));
    clickLabel('Agregar correo');
    fixture.componentInstance.request('usuario17@example.com');
    fixture.detectChanges();
    expect(text()).toContain('Ese correo ya está usado');

    typeInField('usuario111@example.com');

    expect(text()).not.toContain('Ese correo ya está usado');
  });

  it('asks for the code in the row and says it went to the main mailbox', () => {
    clickLabel('Agregar correo');
    fixture.componentInstance.request('usuario17@example.com');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-drawer [role="dialog"]')).toBeNull();
    expect(host.querySelector('.srow generic-input')).not.toBeNull();
    expect(text()).toContain('Código');
    expect(text()).toContain('correo principal de tu cuenta');
  });

  it('shows a wrong code on the code field in the row, not in a toast', () => {
    api.confirm.mockReturnValue(throwError(() => problem('invalid-code')));
    clickLabel('Agregar correo');
    fixture.componentInstance.request('usuario17@example.com');
    fixture.detectChanges();

    fixture.componentInstance.confirm('123456');
    fixture.detectChanges();

    expect(toast.error).not.toHaveBeenCalled();
    expect(text()).toContain('El código no es válido');
    expect(text()).toContain('Código');
  });

  it('goes back to the address, filled in, when confirm fails because of the address', () => {
    api.confirm.mockReturnValue(throwError(() => problem('secondary-email-taken')));
    clickLabel('Agregar correo');
    fixture.componentInstance.request('usuario17@example.com');
    fixture.detectChanges();

    fixture.componentInstance.confirm('123456');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(toast.error).not.toHaveBeenCalled();
    expect(host.querySelector('generic-drawer [role="dialog"]')).not.toBeNull();
    expect(text()).toContain('Correo de respaldo');
    expect(text()).toContain('Ese correo ya está usado');
    expect(host.querySelector<HTMLInputElement>('generic-drawer input')?.value).toBe(
      'usuario17@example.com',
    );
  });

  it('keeps the confirmed address in the row while the profile reloads', () => {
    profile.me.mockReturnValue(NEVER);
    clickLabel('Agregar correo');
    fixture.componentInstance.request('usuario17@example.com');
    fixture.componentInstance.confirm('123456');
    fixture.detectChanges();

    expect(text()).toContain('usuario17@example.com');
    expect(text()).toContain('Pendiente');
    expect(text()).not.toContain('Agregar correo');
  });

  it('cancelling the code step goes back to the card without calling the backend', () => {
    clickLabel('Agregar correo');
    fixture.componentInstance.request('usuario17@example.com');
    fixture.detectChanges();
    api.request.mockClear();

    clickLabel('Cancelar');

    expect(text()).not.toContain('Código');
    expect(text()).toContain('Agregar correo');
    expect(api.request).not.toHaveBeenCalled();
    expect(api.confirm).not.toHaveBeenCalled();
  });

  it('keeps a toast for a failure of remove, where no field is open', () => {
    TestBed.inject(AccountLinksState).seed(
      me({ secondaryEmail: 'usuario17@example.com', secondaryEmailVerified: true }),
    );
    api.remove.mockReturnValue(throwError(() => problem('secondary-not-found')));
    fixture.detectChanges();

    (fixture.componentInstance as unknown as { remove: () => void }).remove();

    expect(toast.error).toHaveBeenCalledWith('No hay un correo secundario');
  });
});
