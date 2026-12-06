import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { MeResponse } from '../../../../core/models/auth.model';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { GoogleLinkApi } from '../../data-access/google-link.api';
import { AccountLinksState } from '../../data-access/account-links.state';
import { ProfileService } from '../../data-access/profile.service';
import { GoogleAccountCardComponent } from './google-account-card.component';
import { GoogleAccountPanelComponent } from './google-account-panel.component';

function me(partial: Partial<MeResponse>): MeResponse {
  return partial as MeResponse;
}

function problem(slug: string, extra: Partial<ProblemDetails> = {}): ApiError {
  const body: ProblemDetails = {
    type: `https://tpi.utn.frc/errors/${slug}`,
    title: slug,
    status: 409,
    detail: '',
    instance: '',
    requestId: '',
    ...extra,
  };
  return new ApiError(body, slug as never);
}

/** A token the panel can read the address from. The backend is what verifies it. */
function token(email: string): string {
  const payload = btoa(JSON.stringify({ email }))
    .replace(/\+/g, '-')
    .replace(/\//g, '_')
    .replace(/=+$/, '');
  return `header.${payload}.signature`;
}

describe('GoogleAccountPanelComponent', () => {
  let fixture: ComponentFixture<GoogleAccountPanelComponent>;
  let profile: { me: ReturnType<typeof vi.fn> };
  let api: {
    request: ReturnType<typeof vi.fn>;
    confirm: ReturnType<typeof vi.fn>;
    unlink: ReturnType<typeof vi.fn>;
  };
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };

  function create(profileAnswer: Partial<MeResponse>): void {
    profile = { me: vi.fn(() => of(me(profileAnswer))) };
    api = {
      request: vi.fn(() => of({ result: 'code_required' })),
      confirm: vi.fn(() => of(undefined)),
      unlink: vi.fn(() => of(undefined)),
    };
    toast = { success: vi.fn(), error: vi.fn() };
    TestBed.configureTestingModule({
      imports: [GoogleAccountPanelComponent],
      providers: [
        provideSpanishI18n(),
        { provide: ProfileService, useValue: profile },
        { provide: GoogleLinkApi, useValue: api },
        { provide: ToastService, useValue: toast },
      ],
    });
    // The profile page seeds the shared state with the `/me` it already read.
    TestBed.inject(AccountLinksState).seed(me(profileAnswer));
    fixture = TestBed.createComponent(GoogleAccountPanelComponent);
    fixture.detectChanges();
  }

  function card(): GoogleAccountCardComponent {
    return fixture.debugElement.children[0].componentInstance as GoogleAccountCardComponent;
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  /** The card emits what Google's button returned. */
  function pick(email: string): void {
    card().credential.emit(token(email));
    fixture.detectChanges();
  }

  beforeEach(() => TestBed.resetTestingModule());
  afterEach(() => fixture?.destroy());

  it('shows the profile the page already read, without reading it again', () => {
    create({ secondaryEmail: null, googleLinked: false });
    expect(profile.me).not.toHaveBeenCalled();
    expect(text()).toContain('Vincular Google');
  });

  it('asks for the code without reloading the profile or showing a success toast', () => {
    create({ secondaryEmail: null, googleLinked: false });
    pick('usuario17@example.com');
    expect(api.request).toHaveBeenCalledWith(expect.any(String), false);
    expect(text()).toContain('Código');
    expect(profile.me).not.toHaveBeenCalled();
    expect(toast.success).not.toHaveBeenCalled();
  });

  it('does not warn when the backup address is already the one Google reports', () => {
    create({ secondaryEmail: 'usuario17@example.com', secondaryEmailVerified: true, googleLinked: false });
    pick('usuario17@example.com');
    expect(api.request).toHaveBeenCalledWith(expect.any(String), false);
    expect(text()).not.toContain('Ya tenés otro correo secundario');
  });

  it('warns before sending when another backup address would be replaced', () => {
    create({ secondaryEmail: 'usuario114@example.com', secondaryEmailVerified: true, googleLinked: false });
    pick('usuario17@example.com');
    expect(api.request).not.toHaveBeenCalled();
    expect(text()).toContain('Ya tenés otro correo secundario');
  });

  it('cancelling the replacement notice calls nothing', () => {
    create({ secondaryEmail: 'usuario114@example.com', googleLinked: false });
    pick('usuario17@example.com');
    card().replacementCancel.emit();
    fixture.detectChanges();
    expect(api.request).not.toHaveBeenCalled();
    expect(text()).not.toContain('Ya tenés otro correo secundario');
  });

  it('accepting the replacement sends the credential with the replacement accepted', () => {
    create({ secondaryEmail: 'usuario114@example.com', googleLinked: false });
    pick('usuario17@example.com');
    card().replacementAccept.emit();
    fixture.detectChanges();
    expect(api.request).toHaveBeenCalledWith(expect.any(String), true);
    expect(text()).toContain('Código');
    expect(text()).not.toContain('Ya tenés otro correo secundario');
  });

  it('opens the replacement notice, with no toast, when the backend asks for it', () => {
    create({ secondaryEmail: null, googleLinked: false });
    api.request.mockReturnValueOnce(throwError(() => problem('replacement-required')));
    pick('usuario17@example.com');
    expect(text()).toContain('Ya tenés otro correo secundario');
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('reloads the profile and says Google is linked only after the code is right', () => {
    create({ secondaryEmail: null, googleLinked: false });
    pick('usuario17@example.com');
    profile.me.mockReturnValue(
      of(
        me({
          secondaryEmail: 'usuario17@example.com',
          secondaryEmailVerified: true,
          googleLinked: true,
          googleEmail: 'usuario17@example.com',
        }),
      ),
    );
    card().codeSubmit.emit('123456');
    fixture.detectChanges();
    expect(api.confirm).toHaveBeenCalledWith('123456');
    expect(profile.me).toHaveBeenCalledOnce();
    expect(toast.success).toHaveBeenCalledWith('Google quedó vinculado.');
    expect(text()).toContain('usuario17@example.com');
    expect(text()).toContain('Desvincular');
  });

  it('a wrong code leaves the code step open and shows a toast', () => {
    create({ secondaryEmail: null, googleLinked: false });
    pick('usuario17@example.com');
    api.confirm.mockReturnValue(throwError(() => problem('invalid-code', { status: 400 })));
    card().codeSubmit.emit('000000');
    fixture.detectChanges();
    expect(toast.error).toHaveBeenCalledWith('El código no es válido');
    expect(text()).toContain('Código');
    expect(toast.success).not.toHaveBeenCalled();
  });

  it('cancelling the code step does not call the backend and brings the button back', () => {
    create({ secondaryEmail: null, googleLinked: false });
    pick('usuario17@example.com');
    card().codeCancel.emit();
    fixture.detectChanges();
    expect(api.confirm).not.toHaveBeenCalled();
    expect(text()).toContain('Vincular Google');
  });

  it('unlinking reloads the profile and keeps the backup address', () => {
    create({
      secondaryEmail: 'usuario17@example.com',
      secondaryEmailVerified: true,
      googleLinked: true,
      googleEmail: 'usuario17@example.com',
    });
    profile.me.mockReturnValue(
      of(
        me({
          secondaryEmail: 'usuario17@example.com',
          secondaryEmailVerified: true,
          googleLinked: false,
          googleEmail: null,
        }),
      ),
    );
    card().unlinkConfirm.emit();
    fixture.detectChanges();
    expect(api.unlink).toHaveBeenCalledTimes(1);
    expect(profile.me).toHaveBeenCalledOnce();
    expect(text()).toContain('Vincular Google');
    expect(toast.success).toHaveBeenCalledWith('Desvinculamos Google.');
  });

  it('says Google is not linked when the unlink finds nothing to remove', () => {
    create({ secondaryEmail: null, googleLinked: true, googleEmail: 'usuario17@example.com' });
    api.unlink.mockReturnValue(throwError(() => problem('google-not-linked', { status: 404 })));
    card().unlinkConfirm.emit();
    expect(toast.error).toHaveBeenCalledWith('Google no está vinculado');
  });

  it('shows a toast for the type of an action error and draws nothing on the card', () => {
    create({ secondaryEmail: null, googleLinked: false });
    api.request.mockReturnValue(throwError(() => problem('google-subject-taken')));
    pick('usuario17@example.com');
    expect(toast.error).toHaveBeenCalledWith('Esa cuenta de Google ya está usada');
    expect(text()).not.toContain('Esa cuenta de Google ya está usada');
  });

  it('adds the seconds to wait when a limit is hit', () => {
    create({ secondaryEmail: null, googleLinked: false });
    api.request.mockReturnValue(
      throwError(() => problem('too-many-attempts', { status: 429, retryAfterSeconds: 42 })),
    );
    pick('usuario17@example.com');
    expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('42'));
  });

  it('uses a generic toast for a type it does not know', () => {
    create({ secondaryEmail: null, googleLinked: false });
    api.request.mockReturnValue(throwError(() => problem('something-new')));
    pick('usuario17@example.com');
    expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('tu cuenta de Google'));
    expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('Probá de nuevo'));
  });

  it('uses the same generic toast when unlinking fails with a type it does not know', () => {
    create({ secondaryEmail: null, googleLinked: true, googleEmail: 'usuario17@example.com' });
    api.unlink.mockReturnValue(throwError(() => problem('server-error', { status: 500 })));
    card().unlinkConfirm.emit();
    expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('tu cuenta de Google'));
    expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('Probá de nuevo'));
  });

  it('tells the person that Google is not available when the stand-in button is pressed', () => {
    create({ secondaryEmail: null, googleLinked: false });
    card().unavailable.emit();
    expect(toast.error).toHaveBeenCalledWith(expect.stringContaining('vinculación con Google'));
  });

  it('a Google link never touches the backup address by itself', () => {
    create({ secondaryEmail: null, googleLinked: false });
    pick('usuario17@example.com');
    expect(api.confirm).not.toHaveBeenCalled();
    expect(api.unlink).not.toHaveBeenCalled();
  });
});
