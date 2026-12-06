import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { MeResponse } from '../../../../core/models/auth.model';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { WhitelistRequestsSummary } from '../../../admin/data-access/admin-users.model';
import { GitLinkService } from '../../../onboarding/data-access/git-link.service';
import { ProfileService } from '../../data-access/profile.service';
import { PersonalPreferencesService } from '../../../notifications/data-access/services/personal-preferences.service';
import { ProfilePageComponent } from './profile-page.component';

const ME: MeResponse = {
  id: 'u-1',
  firstNames: 'Ana',
  lastNames: 'Perez',
  email: 'usuario25@example.com',
  role: 'ADMIN',
  accountStatus: 'ACTIVE',
  mustChangePassword: false,
  firstLogin: false,
  guidedTourCompleted: true,
  emailVerified: true,
};

function summary(pending: number): WhitelistRequestsSummary {
  return { totalElements: pending + 3, pending, approved: 1, rejected: 1, expired: 1 };
}

interface SummaryResourceStub {
  hasValue(): boolean;
  value(): WhitelistRequestsSummary;
  error(): Error | undefined;
  reload: ReturnType<typeof vi.fn>;
}

/** Stand-in for the summary `httpResource`: a value, or a failure the retry clears. */
function summaryResource(initial: WhitelistRequestsSummary | Error): SummaryResourceStub {
  const state = signal(initial);
  return {
    hasValue: (): boolean => !(state() instanceof Error),
    value: (): WhitelistRequestsSummary => state() as WhitelistRequestsSummary,
    error: (): Error | undefined => (state() instanceof Error ? (state() as Error) : undefined),
    reload: vi.fn((): boolean => {
      state.set(summary(4));
      return true;
    }),
  };
}

describe('ProfilePageComponent pending access notice', () => {
  let fixture: ComponentFixture<ProfilePageComponent>;
  let resource: SummaryResourceStub;
  let fullQueueRequested: boolean;

  function render(initial: WhitelistRequestsSummary | Error): HTMLElement {
    resource = summaryResource(initial);
    fullQueueRequested = false;
    TestBed.configureTestingModule({
      imports: [ProfilePageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        {
          provide: ProfileService,
          useValue: {
            me: (): Observable<MeResponse> => of(ME),
            myEnrollments: (): Observable<never[]> => of([]),
            whitelistRequests: (): Observable<never[]> => {
              fullQueueRequested = true;
              return of([]);
            },
            whitelistRequestsSummaryResource: (): SummaryResourceStub => resource,
            notificationPreferences: (): Observable<{ preferences: [] }> => of({ preferences: [] }),
            updateNotificationPreference: (): Observable<{
              preferences: { key: string; enabled: boolean }[];
            }> => of({ preferences: [] }),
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
        { provide: AuthService, useValue: { logout: (): Observable<void> => of(undefined) } },
        {
          provide: PermissionsService,
          useValue: { can: (capability: string): boolean => capability === 'manageWhitelist' },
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
    fixture = TestBed.createComponent(ProfilePageComponent);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function notice(root: HTMLElement): string {
    return root.querySelector('#profile-access-title')?.parentElement?.textContent ?? '';
  }

  it('shows a zero badge when there are no pending requests', () => {
    const root = render(summary(0));

    const panel = root.querySelector('#profile-access-title')?.parentElement;

    expect(notice(root)).toContain('0');
    expect(notice(root)).toContain('No hay solicitudes pendientes.');
    expect(panel?.querySelector('generic-badge')).not.toBeNull();
  });

  it('keeps the count badge when there are pending requests', () => {
    const root = render(summary(2));
    const text = notice(root);

    expect(text).toContain('2');
    expect(text).toContain('solicitudes pendientes');
    expect(text).not.toContain('No hay solicitudes pendientes.');
  });

  it('counts with the summary instead of downloading the whole review queue', () => {
    render(summary(2));

    expect(fullQueueRequested).toBe(false);
  });

  it('says the count failed and recovers it with a retry instead of hiding the notice', () => {
    const root = render(new Error('summary unavailable'));
    const panel = root.querySelector('#profile-access-title')?.parentElement;

    expect(notice(root)).toContain('No pudimos contar las solicitudes pendientes.');
    expect(panel?.querySelector('generic-callout')).not.toBeNull();
    expect(panel?.querySelector('generic-badge')).toBeNull();

    const retry = Array.from(panel?.querySelectorAll<HTMLButtonElement>('button') ?? []).find(
      button => button.textContent?.trim() === 'Reintentar',
    );
    retry!.click();
    fixture.detectChanges();

    expect(resource.reload).toHaveBeenCalledTimes(1);
    expect(notice(root)).toContain('4');
    expect(notice(root)).not.toContain('No pudimos contar las solicitudes pendientes.');
  });
});
