import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { Observable, Subject, of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { MeResponse } from '../../../../core/models/auth.model';
import { ApiError } from '../../../../core/models/problem-details.model';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { GitLinkService } from '../../../onboarding/data-access/git-link.service';
import {
  ProfileDetails,
  UpdateProfileDetailsRequest,
} from '../../data-access/profile-details.models';
import { ProfileService } from '../../data-access/profile.service';
import { PersonalPreferencesService } from '../../../notifications/data-access/services/personal-preferences.service';
import { ProfileDetailsCardComponent } from '../../ui/profile-details-card/profile-details-card.component';
import { AccessHistoryPanelComponent } from '../access-history-panel/access-history-panel.component';
import { ProfilePageComponent } from './profile-page.component';

const ME: MeResponse = {
  id: 'u-1',
  firstNames: 'Ana',
  lastNames: 'Perez',
  legajo: '12345',
  email: 'usuario25@example.com',
  role: 'STUDENT',
  accountStatus: 'ACTIVE',
  mustChangePassword: false,
  firstLogin: false,
  guidedTourCompleted: true,
  emailVerified: true,
};

const DETAILS: ProfileDetails = {
  country: 'AR',
  city: 'Córdoba',
  timeZone: 'America/Argentina/Cordoba',
  description: 'Estudiante de la TUP',
  emailVisibleToCourse: false,
  firstAccessAt: '2026-09-01T12:00:00Z',
  lastAccessAt: '2026-10-01T15:30:00Z',
  workplace: null,
  socialLinks: [],
};

/** Stands in for the HttpResourceRef of the extended profile: a value that is there or not. */
class DetailsResourceStub {
  private readonly current = signal<ProfileDetails | undefined>(DETAILS);

  hasValue = (): boolean => this.current() !== undefined;
  value = (): ProfileDetails | undefined => this.current();
  set = (value: ProfileDetails): void => this.current.set(value);
  /** A failed load leaves the resource without a value. */
  fail = (): void => this.current.set(undefined);
}

class ProfileServiceStub {
  readonly resource = new DetailsResourceStub();
  update$: Observable<ProfileDetails> = of({ ...DETAILS, city: 'Rosario' });
  updateCalls: UpdateProfileDetailsRequest[] = [];

  me(): Observable<MeResponse> {
    return of(ME);
  }

  myEnrollments(): Observable<never[]> {
    return of([]);
  }

  profileDetailsResource(): DetailsResourceStub {
    return this.resource;
  }

  updateProfileDetails(body: UpdateProfileDetailsRequest): Observable<ProfileDetails> {
    this.updateCalls.push(body);
    return this.update$;
  }

  notificationPreferences(): Observable<{ preferences: [] }> {
    return of({ preferences: [] });
  }

  updateNotificationPreference(): Observable<{ preferences: { key: string; enabled: boolean }[] }> {
    return of({ preferences: [{ key: 'STAFF_ACCESS_REQUESTED', enabled: true }] });
  }
}

describe('ProfilePageComponent (extended profile)', () => {
  let fixture: ComponentFixture<ProfilePageComponent>;
  let service: ProfileServiceStub;

  function setUp(configure?: (stub: ProfileServiceStub) => void): HTMLElement {
    service = new ProfileServiceStub();
    configure?.(service);
    TestBed.configureTestingModule({
      imports: [ProfilePageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: ProfileService, useValue: service },
        {
          provide: GitLinkService,
          useValue: { list: (): Observable<never[]> => of([]), takeNotice: (): null => null },
        },
        { provide: AuthService, useValue: { logout: (): Observable<void> => of(undefined) } },
        { provide: PermissionsService, useValue: { can: (): boolean => false } },
        {
          provide: PersonalPreferencesService,
          useValue: {
            createPreferencesResource: () => ({
              value: () => ({
                telegram_linked: false,
                discord_linked: false,
                telegram_categories: [],
                discord_categories: [],
              }),
              isLoading: () => false,
              reload: vi.fn(),
            }),
            getPreferences: () => of({}),
          },
        },
      ],
    });
    fixture = TestBed.createComponent(ProfilePageComponent);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function buttonByText(root: HTMLElement, text: string): HTMLElement {
    const found = Array.from(root.querySelectorAll('generic-button, button')).find(
      button => button.textContent?.trim() === text,
    );
    if (!found) throw new Error(`No button with text "${text}"`);
    return found as HTMLElement;
  }

  function drawerDialog(root: HTMLElement): HTMLElement | null {
    return root.querySelector<HTMLElement>(
      'app-profile-details-card generic-drawer [role="dialog"]',
    );
  }

  function readView(root: HTMLElement): HTMLElement | null {
    return root.querySelector<HTMLElement>('app-profile-details-card app-profile-details-view');
  }

  it('shows the stored profile data and the access times', () => {
    const root = setUp();
    const text = root.textContent ?? '';

    expect(text).toContain('Datos del perfil');
    expect(text).toContain('Córdoba');
    expect(text).toContain('Argentina');
    // The description is the bio of the identity card.
    expect(text).toContain('Estudiante de la TUP');
    // The last access sits with the other facts of the identity card, not in a card of its own.
    expect(root.querySelector('dl.facts')?.textContent).toContain('Último acceso');
    expect(text).not.toContain('Actividad de la cuenta');
  });

  it('leaves the last access out when the user has not logged in yet', () => {
    const root = setUp(stub => {
      stub.resource.set({ ...DETAILS, firstAccessAt: null, lastAccessAt: null });
    });

    expect(root.textContent).toContain('Datos del perfil');
    expect(root.textContent).not.toContain('Último acceso');
  });

  it('leaves the extended profile out, without breaking the page, when it fails to load', () => {
    const root = setUp(stub => {
      stub.resource.fail();
    });

    expect(root.textContent).not.toContain('Datos del perfil');
    expect(root.textContent).not.toContain('Actividad de la cuenta');
    expect(root.textContent).toContain('Ana Perez');
    expect(root.textContent).toContain('Mi cuenta');
    // The linked providers moved to the connections tab, which is one click away.
    expect(root.textContent).toContain('Conexiones');
    expect(root.textContent).not.toContain('Proveedores vinculados');
  });

  it('shows no second factor section in the account tab, which lives in the security tab', () => {
    const root = setUp();

    expect(root.textContent).not.toContain('Segundo factor');
    expect(root.textContent).not.toContain('2FA');
  });

  describe('tabs', () => {
    function openTab(root: HTMLElement, label: string): void {
      const tab = Array.from(root.querySelectorAll<HTMLElement>('[role="tab"], button')).find(
        item => item.textContent?.includes(label),
      );
      if (!tab) throw new Error(`No tab "${label}"`);
      tab.click();
      fixture.detectChanges();
    }

    /** The tab that names the panel through aria-labelledby, after checking it controls it. */
    function tabNamingPanel(root: HTMLElement): Element | null {
      const panel = root.querySelector('[role="tabpanel"]');
      const tab = root.querySelector(`[id="${panel?.getAttribute('aria-labelledby')}"]`);
      expect(tab?.getAttribute('aria-controls')).toBe(panel?.id);
      return tab;
    }

    it('starts on the account tab', () => {
      const root = setUp();

      expect(tabNamingPanel(root)?.textContent?.trim()).toBe('Mi cuenta');
      expect(root.textContent).toContain('Datos del perfil');
    });

    it('shows the appearance settings and hides the account data in the appearance tab', () => {
      const root = setUp();

      openTab(root, 'Apariencia y color');

      expect(tabNamingPanel(root)?.textContent?.trim()).toBe('Apariencia y color');
      expect(root.querySelector('app-language-switcher')).not.toBeNull();
      expect(root.textContent).not.toContain('Datos del perfil');
    });

    it('shows the password and sign-out cards in the security tab', () => {
      const root = setUp();

      openTab(root, 'Seguridad y sesión');

      expect(root.textContent).toContain('Cambiar contraseña');
      expect(root.textContent).not.toContain('Gestioná la contraseña de tu cuenta institucional.');
      expect(root.querySelector('.sec-group app-help-hint')).not.toBeNull();
      expect(root.textContent).toContain('Cerrar sesión');
      expect(root.textContent).not.toContain('Datos del perfil');
    });

    it('hides the access history panel and its link while it is turned off', () => {
      const root = setUp();

      expect(root.textContent).not.toContain('Ver historial');
      expect(fixture.debugElement.query(By.directive(AccessHistoryPanelComponent))).toBeNull();
    });
  });

  describe('editing', () => {
    function openEditor(root: HTMLElement): void {
      buttonByText(root, 'Editar datos').click();
      fixture.detectChanges();
    }

    function submit(root: HTMLElement): void {
      const form = drawerDialog(root)?.querySelector('form#profile-details-form');
      if (!form) throw new Error('No profile details form inside the open drawer');
      form.dispatchEvent(new Event('submit'));
      fixture.detectChanges();
    }

    /** The city control of the card, to type into the form without a real keyboard. */
    function cityControl(): { setValue(value: string): void } {
      const card = fixture.debugElement.query(By.directive(ProfileDetailsCardComponent));
      return (
        card.componentInstance as unknown as {
          form: { controls: { city: { setValue(value: string): void } } };
        }
      ).form.controls.city;
    }

    it('opens the form inside the drawer while keeping the read view visible', () => {
      const root = setUp();

      expect(drawerDialog(root)).toBeNull();
      expect(root.querySelector('form#profile-details-form')).toBeNull();

      openEditor(root);

      const dialog = drawerDialog(root);
      expect(dialog).toBeTruthy();
      expect(dialog?.querySelector('form#profile-details-form')).toBeTruthy();
      expect(readView(root)).toBeTruthy();
      expect(dialog?.textContent).toContain('Guardar cambios');
      expect(dialog?.textContent).toContain('Cancelar');
    });

    it('keeps the stored data in the read view behind the drawer while editing', () => {
      const root = setUp();

      openEditor(root);
      cityControl().setValue('Rosario');
      fixture.detectChanges();

      const dialog = drawerDialog(root);
      const view = readView(root);
      expect(dialog).toBeTruthy();
      expect(view).toBeTruthy();
      expect(dialog?.contains(view)).toBe(false);
      expect(view?.textContent).toContain('Argentina');
      expect(view?.textContent).toContain('Córdoba');
      expect(view?.textContent).toContain('GMT-03:00 · Argentina');
      expect(view?.textContent).not.toContain('Rosario');
    });

    it('saves, shows the answer of the backend in the read view and closes the drawer', () => {
      const root = setUp();
      openEditor(root);
      cityControl().setValue('Rosario');

      submit(root);

      expect(service.updateCalls).toEqual([{ city: 'Rosario' }]);
      expect(drawerDialog(root)).toBeNull();
      expect(root.querySelector('form#profile-details-form')).toBeNull();
      expect(readView(root)?.textContent).toContain('Rosario');
      expect(readView(root)?.textContent).not.toContain('Córdoba');
    });

    it('does not call the backend and closes the drawer when nothing changed', () => {
      const root = setUp();
      openEditor(root);

      submit(root);

      expect(service.updateCalls).toEqual([]);
      expect(drawerDialog(root)).toBeNull();
      expect(root.querySelector('form#profile-details-form')).toBeNull();
      expect(readView(root)).toBeTruthy();
    });

    it('keeps the drawer and form open and explains a validation rejection', () => {
      const root = setUp(stub => {
        stub.update$ = throwError(
          () =>
            new ApiError(
              {
                type: 'https://tpi/errors/validation',
                title: 'Validation',
                status: 400,
                detail: 'The city cannot contain HTML.',
                instance: '/api/users/me/profile-details',
                requestId: 'req-1',
              },
              'validation',
            ),
        );
      });
      openEditor(root);
      cityControl().setValue('Rosario');

      submit(root);

      const dialog = drawerDialog(root);
      expect(dialog).toBeTruthy();
      expect(dialog?.querySelector('form#profile-details-form')).toBeTruthy();
      expect(dialog?.textContent).toContain('Revisá los datos: algún campo no es válido.');
      expect(readView(root)).toBeTruthy();
    });

    it('keeps the drawer and form open and shows a generic message on any other failure', () => {
      const root = setUp(stub => {
        stub.update$ = throwError(() => new Error('network down'));
      });
      openEditor(root);
      cityControl().setValue('Rosario');

      submit(root);

      const dialog = drawerDialog(root);
      expect(dialog).toBeTruthy();
      expect(dialog?.querySelector('form#profile-details-form')).toBeTruthy();
      expect(dialog?.textContent).toContain(
        'Puede ser un problema de conexión o del servicio. Revisá los campos y probá de nuevo en unos minutos.',
      );
      expect(readView(root)).toBeTruthy();
    });

    it('locks every field, selects included, while the save is in flight', () => {
      const pending = new Subject<ProfileDetails>();
      const root = setUp(stub => {
        stub.update$ = pending;
      });
      openEditor(root);
      cityControl().setValue('Rosario');

      submit(root);

      // Country and time zone (the kit's selects, which lock through their own trigger), city,
      // workplace, four links, and the switch.
      const dialog = drawerDialog(root);
      const fields = Array.from(
        dialog?.querySelectorAll(
          'form#profile-details-form input, form#profile-details-form generic-select button',
        ) ?? [],
      );
      expect(fields.length).toBe(9);
      for (const field of fields) {
        expect(field.matches(':disabled')).toBe(true);
      }
      expect(dialog?.querySelector('form#profile-details-form')).toBeTruthy();
      expect(readView(root)).toBeTruthy();

      pending.next({ ...DETAILS, city: 'Rosario' });
      pending.complete();
      fixture.detectChanges();

      expect(drawerDialog(root)).toBeNull();
      expect(root.querySelector('form#profile-details-form')).toBeNull();
      expect(readView(root)?.textContent).toContain('Rosario');
    });

    it('cancels without saving, closes the drawer and keeps the stored data', () => {
      const root = setUp();
      openEditor(root);
      cityControl().setValue('Rosario');

      buttonByText(root, 'Cancelar').click();
      fixture.detectChanges();

      expect(service.updateCalls).toEqual([]);
      expect(drawerDialog(root)).toBeNull();
      expect(root.querySelector('form#profile-details-form')).toBeNull();
      expect(readView(root)?.textContent).toContain('Córdoba');
      expect(readView(root)?.textContent).not.toContain('Rosario');
    });
  });
});
