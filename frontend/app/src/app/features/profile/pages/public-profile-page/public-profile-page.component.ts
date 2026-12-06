import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { catchError, forkJoin, map, Observable, of, startWith, switchMap } from 'rxjs';

import {
  GenericAvatar,
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericEmptyState,
  GenericPageLoading,
  GenericTitle,
  GenericIcon,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { ApiError, httpStatusOf } from '../../../../core/models/problem-details.model';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { MiniProfile } from '../../../../core/models/mini-profile.model';
import { PublicProfile } from '../../../../core/models/auth.model';
import { MiniProfileService } from '../../../../core/services/mini-profile.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { AdminUsersService } from '../../../admin/data-access/admin-users.service';
import { OtherProfileDetails } from '../../data-access/profile-details.models';
import { ProfileService } from '../../data-access/profile.service';
import {
  ProfileActivityViewComponent,
  hasAccessActivity,
} from '../../ui/profile-activity-view/profile-activity-view.component';
import { ProfileDetailsViewComponent } from '../../ui/profile-details-view/profile-details-view.component';

interface IdentityFact {
  readonly labelKey: string;
  readonly value: string;
}

/**
 * What a STUDENT may see of a classmate: `GET /profile/{id}` is closed to them, so the page is
 * built from the mini profile alone, with the fields only staff receive left empty.
 */
function publicProfileFromMini(mini: MiniProfile): PublicProfile {
  return {
    id: mini.id,
    firstNames: mini.firstNames,
    lastNames: mini.lastNames,
    githubUsername: mini.githubUsername ?? undefined,
    avatarUrl: mini.avatarUrl ?? null,
    bannerUrl: mini.bannerUrl ?? null,
    description: mini.description ?? null,
    email: null,
    legajo: null,
    accountStatus: null,
  };
}

/**
 * What the page could read of the account: the profile (`partial` when part of it could not be
 * read), or why there is none. `missing` is an account that does not exist or is closed to the
 * viewer; `unavailable` is a request that got no answer (offline, server down), worth retrying.
 */
type ProfileState =
  | {
      readonly status: 'ready';
      readonly profile: PublicProfile;
      readonly details: OtherProfileDetails | null;
      readonly partial: boolean;
    }
  | { readonly status: 'missing' }
  | { readonly status: 'unavailable' };

/** No answer at all, or a server failure: the account may well exist, so it is not "not found". */
function isUnavailable(error: unknown): boolean {
  const status = httpStatusOf(error);
  return status === 0 || (status !== null && status >= 500);
}

@Component({
  selector: 'app-public-profile-page',
  standalone: true,
  imports: [
    GenericIcon,
    GenericAvatar,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericEmptyState,
    GenericPageLoading,
    GenericTitle,
    TPipe,
    ProfileActivityViewComponent,
    ProfileDetailsViewComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './public-profile-page.component.html',
  styleUrl: './public-profile-page.component.css',
})
export class PublicProfilePageComponent {
  private readonly router = inject(Router);
  private readonly profileService = inject(ProfileService);
  private readonly miniProfiles = inject(MiniProfileService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly permissions = inject(PermissionsService);
  private readonly adminUsersService = inject(AdminUsersService, { optional: true });

  /** What the URL carries: the opaque public reference of the account (the id is accepted too). */
  readonly ref = input.required<string>();

  protected readonly avatarError = signal(false);
  protected readonly bannerError = signal(false);
  /** The administrative data (role, student number) could not be read, so the profile is partial. */
  protected readonly adminDataFailed = signal(false);

  // `currentUser().role` keeps the legacy spelling ('student', 'teacher'), not the API's `STUDENT`.
  private readonly viewerIsStudent = computed(
    () => (this.auth.currentUser()?.role ?? '').toUpperCase() === 'STUDENT',
  );

  /** Bumped by "Reintentar" to read the account again. */
  private readonly attempt = signal(0);
  private readonly request = computed(() => ({ ref: this.ref(), attempt: this.attempt() }));

  /** `undefined` while the account is being read. */
  protected readonly state = toSignal(
    toObservable(this.request).pipe(
      switchMap(({ ref }) => {
        this.avatarError.set(false);
        this.bannerError.set(false);
        this.adminDataFailed.set(false);
        // A failed read stays out of the page, but a request with no answer is remembered so the
        // page does not claim the account does not exist when it simply could not be reached.
        let unreachable = false;
        const orElse =
          <F>(fallback: F) =>
          <S>(source: Observable<S>): Observable<S | F> =>
            source.pipe(
              catchError((error: unknown) => {
                if (isUnavailable(error)) unreachable = true;
                return of(fallback);
              }),
            );
        // Staff get the full profile; a STUDENT is refused it by design, so it is not even asked.
        // Quiet, like the mini profile: the page itself says what could not be read.
        const publicReq = this.viewerIsStudent()
          ? of(null)
          : this.profileService.getPublicProfile(ref, { quiet: true }).pipe(orElse(null));
        // What this role may see of the optional profile; the backend decides, the page draws it.
        const detailsReq = this.viewerIsStudent()
          ? of(null)
          : this.profileService.getOtherProfileDetails(ref, { quiet: true }).pipe(orElse(null));
        const miniReq = this.miniProfiles.get(ref).pipe(orElse(null));
        const adminReq =
          this.adminUsersService && !this.viewerIsStudent()
            ? this.adminUsersService.listUsers({ quiet: true }).pipe(
                catchError((error: unknown) => {
                  // 401/403/404: this viewer is not an administrator, which is expected.
                  const status = error instanceof ApiError ? error.problem.status : 0;
                  this.adminDataFailed.set(![401, 403, 404].includes(status));
                  return of([]);
                }),
              )
            : of([]);

        return forkJoin({
          publicProfile: publicReq,
          mini: miniReq,
          details: detailsReq,
          adminUsers: adminReq,
        }).pipe(
          map(({ publicProfile, mini, details, adminUsers }): ProfileState => {
            const base = publicProfile ?? (mini ? publicProfileFromMini(mini) : null);
            if (!base) return { status: unreachable ? 'unavailable' : 'missing' };
            const adminUser = adminUsers.find(u => u.publicRef === ref || u.id === ref);
            return {
              status: 'ready',
              partial: unreachable,
              details,
              profile: {
                ...base,
                email: base.email ?? details?.email ?? null,
                bannerUrl: mini?.bannerUrl ?? null,
                description: base.description ?? mini?.description ?? null,
                role: base.role ?? adminUser?.role,
                createdAt: base.createdAt ?? adminUser?.createdAt,
                legajo: base.legajo ?? adminUser?.legajo ?? null,
                accountStatus: base.accountStatus ?? adminUser?.accountStatus ?? null,
              },
            };
          }),
          catchError(() => of<ProfileState>({ status: 'unavailable' })),
          startWith(undefined),
        );
      }),
    ),
    { initialValue: undefined },
  );

  /** The profile to show; `null` when there is none (see `state` for why). */
  protected readonly profile = computed(() => {
    const state = this.state();
    if (state === undefined) return undefined;
    return state.status === 'ready' ? state.profile : null;
  });

  /** The optional profile data this role may see, as the backend scoped it; `null` when there is none. */
  protected readonly details = computed(() => {
    const state = this.state();
    return state?.status === 'ready' ? state.details : null;
  });

  protected readonly hasActivity = computed(() => {
    const details = this.details();
    return details !== null && hasAccessActivity(details);
  });

  /** Part of the profile could not be read (no answer): the page shows the rest and says so. */
  protected readonly partial = computed(() => {
    const state = this.state();
    return state?.status === 'ready' && state.partial;
  });

  /** Reads the account again after it could not be reached. */
  protected retry(): void {
    this.attempt.update(n => n + 1);
  }

  protected readonly fullName = computed(() => {
    const p = this.profile();
    return p ? `${p.firstNames} ${p.lastNames}`.trim() : '';
  });

  protected readonly isActive = computed(() => this.profile()?.accountStatus === 'ACTIVE');

  protected readonly facts = computed<IdentityFact[]>(() => {
    const p = this.profile();
    if (!p) return [];
    const facts: IdentityFact[] = [];
    if (p.legajo) {
      facts.push({ labelKey: 'profile.identity.legajo', value: p.legajo });
    }
    if (p.createdAt) {
      facts.push({
        labelKey: 'profile.identity.memberSince',
        value: this.format.date(p.createdAt),
      });
    }
    return facts;
  });

  constructor() {
    inject(BreadcrumbService).bindPageCrumbs(() => {
      this.i18n.lang();
      const name = this.fullName() || this.i18n.t('breadcrumb.profile');
      // Only whoever manages users can open the directory: for the rest the trail starts at the profile.
      return this.permissions.can('manageUsers')
        ? [
            { label: this.i18n.t('admin.backoffice.sections.users'), path: '/admin/users' },
            { label: name },
          ]
        : [{ label: name }];
    });
    effect(() => {
      const p = this.profile();
      if (!p?.avatarUrl) {
        this.avatarError.set(false);
        return;
      }
      if (typeof Image !== 'undefined') {
        const img = new Image();
        img.onload = (): void => this.avatarError.set(false);
        img.onerror = (): void => this.avatarError.set(true);
        img.src = p.avatarUrl;
      }
    });
  }
}
