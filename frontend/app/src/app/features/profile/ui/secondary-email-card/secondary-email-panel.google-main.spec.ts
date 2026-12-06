import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { MeResponse } from '../../../../core/models/auth.model';
import { ToastService } from '../../../../core/services/toast.service';
import { AccountLinksState } from '../../data-access/account-links.state';
import { ProfileService } from '../../data-access/profile.service';
import { SecondaryEmailApi } from '../../data-access/secondary-email.api';
import { SecondaryEmailCardComponent } from './secondary-email-card.component';
import { SecondaryEmailPanelComponent } from './secondary-email-panel.component';

/** The backup-email panel when Google is linked with the account's main e-mail. */
describe('SecondaryEmailPanelComponent with Google on the main e-mail', () => {
  let fixture: ComponentFixture<SecondaryEmailPanelComponent>;
  let api: { request: ReturnType<typeof vi.fn>; confirm: ReturnType<typeof vi.fn> };
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };

  function create(me: Partial<MeResponse>): void {
    TestBed.resetTestingModule();
    api = {
      request: vi.fn(() => of({ result: 'code_required' })),
      confirm: vi.fn(() => of(undefined)),
    };
    toast = { success: vi.fn(), error: vi.fn() };
    TestBed.configureTestingModule({
      imports: [SecondaryEmailPanelComponent],
      providers: [
        provideSpanishI18n(),
        { provide: ProfileService, useValue: { me: vi.fn(() => of(me as MeResponse)) } },
        { provide: SecondaryEmailApi, useValue: api },
        { provide: ToastService, useValue: toast },
      ],
    });
    TestBed.inject(AccountLinksState).seed(me as MeResponse);
    fixture = TestBed.createComponent(SecondaryEmailPanelComponent);
    fixture.detectChanges();
  }

  function card(): SecondaryEmailCardComponent {
    return fixture.debugElement.children[0].componentInstance as SecondaryEmailCardComponent;
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  beforeEach(() =>
    create({
      email: 'usuario17@example.com',
      secondaryEmail: null,
      secondaryEmailVerified: false,
      googleLinked: true,
      googleEmail: 'usuario17@example.com',
    }),
  );

  afterEach(() => fixture.destroy());

  it('treats Google as not tied to the backup address, so no unlink is ever asked', () => {
    expect(card().googleLinked()).toBe(false);
    expect(text()).not.toContain('Esto desvincula Google');
  });

  it('a new backup is saved with a verification link, not as proved by Google', () => {
    fixture.componentInstance.request('usuario117@example.com');
    fixture.componentInstance.confirm('123456');
    fixture.detectChanges();

    expect(api.request).toHaveBeenCalledWith('usuario117@example.com', false);
    expect(toast.success).not.toHaveBeenCalledWith(
      'Guardamos el correo. Quedó verificado con tu cuenta de Google.',
    );
    expect(toast.success).toHaveBeenCalledWith(
      expect.any(String),
      'Enviamos un enlace de verificación a usuario117@example.com.',
    );
  });

  it('still ties Google to the backup address when Google is linked with another address', () => {
    create({
      email: 'usuario49@example.com',
      secondaryEmail: 'usuario17@example.com',
      secondaryEmailVerified: true,
      googleLinked: true,
      googleEmail: 'usuario17@example.com',
    });

    expect(card().googleLinked()).toBe(true);
  });
});
