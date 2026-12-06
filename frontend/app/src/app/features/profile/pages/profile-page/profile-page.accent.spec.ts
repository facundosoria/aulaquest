import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AccentService, AppearanceService } from '@2026-p4-fe/ui';
import { Observable, of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ACCENT_PRESETS, moderateAccent } from '../../../../core/accent/accent-color';
import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { MeResponse } from '../../../../core/models/auth.model';
import { ToastService } from '../../../../core/services/toast.service';
import { GitLinkService } from '../../../onboarding/data-access/git-link.service';
import { ProfileService } from '../../data-access/profile.service';
import { PersonalPreferencesService } from '../../../notifications/data-access/services/personal-preferences.service';
import { ProfilePageComponent } from './profile-page.component';

const me: MeResponse = {
  id: 'u-1',
  firstNames: 'Ana',
  lastNames: 'Perez',
  email: 'usuario25@example.com',
  role: 'STUDENT',
  accountStatus: 'ACTIVE',
  mustChangePassword: false,
  firstLogin: false,
  guidedTourCompleted: true,
  emailVerified: true,
};

describe('ProfilePageComponent accent colour', () => {
  const root = document.documentElement;
  let fixture: ComponentFixture<ProfilePageComponent>;
  let host: HTMLElement;
  let accent: AccentService;
  let toasts: { kind: string; title: string }[];

  beforeEach(() => {
    localStorage.clear();
    root.removeAttribute('style');
    toasts = [];

    TestBed.configureTestingModule({
      imports: [ProfilePageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        {
          provide: ProfileService,
          useValue: {
            me: (): Observable<MeResponse> => of(me),
            myEnrollments: (): Observable<never[]> => of([]),
            notificationPreferences: () => of({ preferences: [] }),
            updateNotificationPreference: () =>
              of({ preferences: [{ key: 'STAFF_ACCESS_REQUESTED', enabled: true }] }),
            profileDetailsResource: (): object => ({
              hasValue: (): boolean => false,
              value: (): undefined => undefined,
              set: (): void => undefined,
            }),
          },
        },
        {
          provide: GitLinkService,
          useValue: { list: (): Observable<never[]> => of([]), takeNotice: (): null => null },
        },
        { provide: AuthService, useValue: {} },
        {
          provide: ToastService,
          useValue: {
            show: (kind: string, title: string): string => {
              toasts.push({ kind, title });
              return String(toasts.length);
            },
            dismiss: (id: string): void => void toasts.splice(Number(id) - 1, 1),
          },
        },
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

    accent = TestBed.inject(AccentService);
    fixture = TestBed.createComponent(ProfilePageComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    root.removeAttribute('style');
  });

  function openTab(label: string): void {
    Array.from(host.querySelectorAll<HTMLElement>('[role="tab"], button'))
      .find(item => item.textContent?.includes(label))
      ?.click();
    fixture.detectChanges();
  }

  function button(text: string): HTMLButtonElement {
    const found = Array.from(host.querySelectorAll('button')).find(
      item => item.textContent?.trim() === text,
    );
    if (!found) throw new Error(`Missing button "${text}"`);
    return found;
  }

  function pickPreset(index: number): void {
    host.querySelectorAll<HTMLButtonElement>('.palette')[index].click();
    fixture.detectChanges();
  }

  /**
   * `--accent-primary` the kit writes for `hex`. The page hands the colour to `AccentService`,
   * which may move that token lighter or darker until it reads on the theme surfaces, so the
   * expected value comes from the kit and not from the colour itself. The colour on screen is
   * put back afterwards.
   */
  function accentPrimaryFor(hex: string): string {
    const shown = accent.active();
    accent.preview(hex);
    const token = root.style.getPropertyValue('--accent-primary');
    if (shown) accent.preview(shown);
    else accent.discardPreview();
    return token;
  }

  it('shows the picker only in the appearance tab', () => {
    expect(host.querySelector('app-accent-picker')).toBeNull();
    openTab('Apariencia y color');
    expect(host.querySelector('app-accent-picker')).not.toBeNull();
  });

  it('previews a colour on the page without saving it', () => {
    openTab('Apariencia y color');
    pickPreset(2);

    expect(root.style.getPropertyValue('--accent-primary')).toBe(
      moderateAccent(ACCENT_PRESETS[2].hex),
    );
    expect(accent.accent()).toBeNull();
    expect(localStorage.getItem('generic-ui-accent')).toBeNull();
    expect(toasts).toEqual([]);
  });

  it('saves the colour and says so', () => {
    openTab('Apariencia y color');
    pickPreset(2);
    button('Guardar').click();
    fixture.detectChanges();

    expect(accent.accent()).toBe(moderateAccent(ACCENT_PRESETS[2].hex));
    expect(localStorage.getItem('generic-ui-accent')).toBe(moderateAccent(ACCENT_PRESETS[2].hex));
    expect(toasts).toEqual([
      {
        kind: 'success',
        title: 'Color guardado',
      },
    ]);
  });

  it('keeps a single notice on screen when the colour is saved again and again', () => {
    openTab('Apariencia y color');
    pickPreset(2);
    button('Guardar').click();
    button('Guardar').click();
    button('Guardar').click();
    fixture.detectChanges();

    expect(toasts).toEqual([{ kind: 'success', title: 'Color guardado' }]);
  });

  it('goes back to the theme accent on reset and says so', () => {
    accent.set(ACCENT_PRESETS[3].hex);
    openTab('Apariencia y color');
    button('Restablecer').click();
    fixture.detectChanges();

    expect(accent.accent()).toBeNull();
    expect(root.style.getPropertyValue('--accent-primary')).toBe('');
    expect(toasts).toEqual([{ kind: 'info', title: 'Color restablecido al del tema' }]);
  });

  it('drops an unsaved preview when leaving the appearance tab', () => {
    accent.set(ACCENT_PRESETS[3].hex);
    const saved = accentPrimaryFor(ACCENT_PRESETS[3].hex);
    const previewed = accentPrimaryFor(moderateAccent(ACCENT_PRESETS[4].hex));
    expect(previewed).not.toBe(saved);
    openTab('Apariencia y color');
    pickPreset(4);
    expect(root.style.getPropertyValue('--accent-primary')).toBe(previewed);

    openTab('Mi cuenta');
    expect(root.style.getPropertyValue('--accent-primary')).toBe(saved);
  });

  it('drops an unsaved preview when the page is destroyed', () => {
    const previewed = accentPrimaryFor(moderateAccent(ACCENT_PRESETS[4].hex));
    expect(previewed).not.toBe('');
    openTab('Apariencia y color');
    pickPreset(4);
    expect(root.style.getPropertyValue('--accent-primary')).toBe(previewed);

    fixture.destroy();
    expect(root.style.getPropertyValue('--accent-primary')).toBe('');
  });

  it('shows the picker while the sober style is active, saying the color shows in Arcade', () => {
    openTab('Apariencia y color');
    expect(host.textContent).not.toContain('El estilo Sobrio usa su propia paleta');
    TestBed.inject(AppearanceService).set('sober');
    fixture.detectChanges();

    expect(host.querySelector('app-accent-picker')).not.toBeNull();
    expect(host.textContent).toContain(
      'El estilo Sobrio usa su propia paleta. Tu color queda guardado y se ve en el estilo Arcade.',
    );
  });
});
