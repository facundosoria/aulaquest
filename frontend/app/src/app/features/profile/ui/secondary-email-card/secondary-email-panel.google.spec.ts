import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { MeResponse } from '../../../../core/models/auth.model';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { AccountLinksState } from '../../data-access/account-links.state';
import { ProfileService } from '../../data-access/profile.service';
import { SecondaryEmailApi } from '../../data-access/secondary-email.api';
import { SecondaryEmailCardComponent } from './secondary-email-card.component';
import { SecondaryEmailPanelComponent } from './secondary-email-panel.component';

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

/** The backup-email panel when a Google account is involved. */
describe('SecondaryEmailPanelComponent with Google', () => {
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
    TestBed.resetTestingModule();
    profile = {
      me: vi.fn(() =>
        of({
          secondaryEmail: 'usuario17@example.com',
          secondaryEmailVerified: true,
          googleLinked: true,
          googleEmail: 'usuario17@example.com',
        } as MeResponse),
      ),
    };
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
    TestBed.inject(AccountLinksState).seed({
      secondaryEmail: 'usuario17@example.com',
      secondaryEmailVerified: true,
      googleLinked: true,
      googleEmail: 'usuario17@example.com',
    } as MeResponse);
    fixture = TestBed.createComponent(SecondaryEmailPanelComponent);
    fixture.detectChanges();
  });

  afterEach(() => fixture.destroy());

  function card(): SecondaryEmailCardComponent {
    return fixture.debugElement.children[0].componentInstance as SecondaryEmailCardComponent;
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  it('shows the Google address as the backup address, with no sentence about where it comes from', () => {
    expect(text()).toContain('usuario17@example.com');
    expect(text()).not.toContain('viene de tu cuenta de Google');
  });

  it('sends a plain request without the unlink flag', () => {
    fixture.componentInstance.request('usuario111@example.com');
    expect(api.request).toHaveBeenCalledWith('usuario111@example.com', false);
  });

  it('opens the unlink notice, with no toast, when the backend asks for it', () => {
    api.request.mockReturnValue(throwError(() => problem('google-unlink-required')));
    fixture.componentInstance.request('usuario111@example.com');
    fixture.detectChanges();
    expect(text()).toContain('Esto desvincula Google');
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('accepting the notice sends the same address with the unlink accepted', () => {
    card().unlinkAccepted.emit('usuario111@example.com');
    expect(api.request).toHaveBeenCalledWith('usuario111@example.com', true);
  });

  it('does not claim a verification link was sent when the address is the linked Google email', () => {
    fixture.componentInstance.request('usuario17@example.com');
    fixture.componentInstance.confirm('123456');
    fixture.detectChanges();
    expect(toast.success).toHaveBeenCalledWith(
      'Guardamos el correo. Quedó verificado con tu cuenta de Google.',
    );
    expect(text()).not.toContain('Enviamos un enlace de verificación');
  });

  it('confirming an address that unlinks Google reads the profile again for both cards', () => {
    card().unlinkAccepted.emit('usuario111@example.com');
    profile.me.mockReturnValue(
      of({
        secondaryEmail: 'usuario111@example.com',
        secondaryEmailVerified: false,
        googleLinked: false,
        googleEmail: null,
      } as MeResponse),
    );
    fixture.componentInstance.confirm('123456');
    fixture.detectChanges();
    expect(api.confirm).toHaveBeenCalledWith('usuario111@example.com', '123456');
    expect(profile.me).toHaveBeenCalledOnce();
    expect(text()).toContain('usuario111@example.com');
    expect(text()).toContain('Pendiente');
    expect(text()).not.toContain('viene de tu cuenta de Google');
  });

  it('removing the address leaves Google linked on the shared state', () => {
    profile.me.mockReturnValue(
      of({
        secondaryEmail: null,
        secondaryEmailVerified: false,
        googleLinked: true,
        googleEmail: 'usuario17@example.com',
      } as MeResponse),
    );
    card().remove.emit();
    fixture.detectChanges();
    expect(api.remove).toHaveBeenCalledTimes(1);
    expect(text()).toContain('Agregar correo');
  });
});
