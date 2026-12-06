import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, forkJoin, map, of, switchMap } from 'rxjs';

import { HttpGenericService, putFileToPresignedUrl, skipErrorToast } from '../../../core/http';
import { API } from '../../../core/config/api.config';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { MeResponse, PublicProfile } from '../../../core/models/auth.model';
import {
  CreateWhitelistRequest,
  WhitelistRequest,
  WhitelistRequestsSummary,
} from '../../admin/data-access/admin-users.model';
import {
  OtherProfileDetails,
  ProfileDetails,
  UpdateProfileDetailsRequest,
} from './profile-details.models';
import {
  NotificationPreferenceKey,
  NotificationPreferencesResponse,
  NotificationPreferencesService,
} from './notification-preferences.service';

/** Presigned upload target returned by users-service for a profile-image PUT. */
export interface ProfileImageUploadUrl {
  url: string;
  key: string;
  expiresAt: string;
}

/** Image types and size users-service accepts for the avatar. */
export const AVATAR_CONTENT_TYPES: readonly string[] = ['image/jpeg', 'image/png', 'image/webp'];
export const AVATAR_MAX_BYTES = 5 * 1024 * 1024;
export const BANNER_CONTENT_TYPES = AVATAR_CONTENT_TYPES;
export const BANNER_MAX_BYTES = AVATAR_MAX_BYTES;

/**
 * Course (Tema 02) path with the enrollments of the signed-in student. Also read by
 * Accounting; duplicated on purpose so each feature keeps its own data-access.
 */
const MY_ENROLLMENTS_ENDPOINT = '/course/enrollments/me';

/** One active enrollment of the signed-in student (`GET /course/enrollments/me`). */
export interface StudentEnrollment {
  enrollmentId: string;
  cohortId: string;
  courseBaseName: string;
  /** e.g. `ACTIVE`. */
  cohortStatus: string;
  /** ISO date (`yyyy-MM-dd`). */
  startDate: string;
  /** ISO date (`yyyy-MM-dd`). */
  endDate: string;
}

/** Paginated active enrollments of the signed-in student (`GET /course/enrollments/me`). */
export interface StudentEnrollmentPageResponse {
  content: StudentEnrollment[];
  page: number;
  size: number;
  totalElements?: number;
  totalPages?: number;
  total_elements?: number;
  total_pages?: number;
}

/**
 * Data-access for the Profile feature.
 *
 * Migrated from `frontend-users` `core/services/profile.service.ts`.
 */
@Injectable({ providedIn: 'root' })
export class ProfileService {
  private readonly httpService = inject(HttpGenericService);
  private readonly notificationPreferencesService = inject(NotificationPreferencesService);

  notificationPreferences(): Observable<NotificationPreferencesResponse> {
    return this.notificationPreferencesService.get();
  }

  updateNotificationPreference(
    key: NotificationPreferenceKey,
    enabled: boolean,
  ): Observable<NotificationPreferencesResponse> {
    return this.notificationPreferencesService.update(key, enabled);
  }

  /**
   * The signed-in user, read from the Gateway.
   *
   * NOTE: this lives in the feature instead of `core/auth/auth.service.ts`
   * because that service is still wired to the local mock server and exposes
   * no `me()`. Move it to AuthService once it speaks the real
   * `/api/users/me` contract.
   * @param options `quiet` skips the interceptor's error toast, for a caller that explains the failure itself.
   */
  me(options: { quiet?: boolean } = {}): Observable<MeResponse> {
    return this.httpService.get<MeResponse>(API.me, {
      context: new HttpContext().set(SKIP_ERROR_TOAST, options.quiet ?? false),
    });
  }

  /**
   * The caller's extended profile as a resource: it loads on creation, exposes
   * loading and error state, and `set()` swaps in the answer of a save.
   * Fields never set come back `null`, never a 404.
   */
  profileDetailsResource(): HttpResourceRef<ProfileDetails | undefined> {
    return this.httpService.resource<ProfileDetails>(() => ({
      url: API.profileDetails,
    }));
  }

  /**
   * Partial update of the caller's extended profile; answers the profile after the change. The
   * bio and the details card explain a failure next to what was being saved.
   */
  updateProfileDetails(body: UpdateProfileDetailsRequest): Observable<ProfileDetails> {
    return this.httpService.patch<ProfileDetails, UpdateProfileDetailsRequest>(
      API.profileDetails,
      body,
      { context: skipErrorToast() },
    );
  }

  /**
   * Another user's public profile: first name, last name, GitHub handle, avatar.
   *
   * @param options `quiet` skips the interceptor's error toast, for a caller that explains the failure itself.
   */
  getPublicProfile(id: string, options: { quiet?: boolean } = {}): Observable<PublicProfile> {
    return this.httpService.get<PublicProfile>(API.profile(id), {
      context: new HttpContext().set(SKIP_ERROR_TOAST, options.quiet ?? false),
    });
  }

  /**
   * The extended profile of another account, scoped to the caller's role by the backend.
   * Read only: nothing here edits another account.
   *
   * @param options `quiet` skips the interceptor's error toast, for a caller that explains the failure itself.
   */
  getOtherProfileDetails(
    id: string,
    options: { quiet?: boolean } = {},
  ): Observable<OtherProfileDetails> {
    return this.httpService.get<OtherProfileDetails>(API.otherProfileDetails(id), {
      context: new HttpContext().set(SKIP_ERROR_TOAST, options.quiet ?? false),
    });
  }

  /**
   * Ask for an email to be whitelisted.
   *
   * NOTE: the call lives here, duplicated from `AdminUsersService`, because
   * this is the self-service request (any professor/gestor asking for an
   * email), not the admin review of it — different roles, different vertical
   * slice, per the Container/Presentational + feature-slice convention. The drawer explains a
   * failure in its own callout.
   */
  createWhitelistRequest(body: CreateWhitelistRequest): Observable<WhitelistRequest> {
    return this.httpService.post<WhitelistRequest>(API.whitelistRequests, body, {
      context: skipErrorToast(),
    });
  }

  /** Step 1: ask users-service for a presigned PUT url. */
  requestAvatarUpload(file: File): Observable<ProfileImageUploadUrl> {
    return this.requestImageUpload(API.avatarUploadUrl, file);
  }

  requestBannerUpload(file: File): Observable<ProfileImageUploadUrl> {
    return this.requestImageUpload(API.bannerUploadUrl, file);
  }

  /** Every photo and banner request below is explained by the profile next to the image. */
  private requestImageUpload(endpoint: string, file: File): Observable<ProfileImageUploadUrl> {
    return this.httpService.post<ProfileImageUploadUrl>(
      endpoint,
      { contentType: file.type, size: file.size },
      { context: skipErrorToast() },
    );
  }

  /** Step 2: PUT the bytes straight to object storage (see `putFileToPresignedUrl`). */
  uploadImageBytes(url: string, file: File): Observable<void> {
    return putFileToPresignedUrl(url, file);
  }

  /** Step 3: tell users-service the object is uploaded. */
  confirmAvatar(key: string): Observable<MeResponse> {
    return this.httpService.put<MeResponse>(API.avatar, { key }, { context: skipErrorToast() });
  }

  confirmBanner(key: string): Observable<MeResponse> {
    return this.httpService.put<MeResponse>(API.banner, { key }, { context: skipErrorToast() });
  }

  deleteAvatar(): Observable<void> {
    return this.httpService.delete<void>(API.avatar, { context: skipErrorToast() });
  }

  deleteBanner(): Observable<void> {
    return this.httpService.delete<void>(API.banner, { context: skipErrorToast() });
  }

  /**
   * Whitelist requests, so the admin profile can count the pending ones.
   * ADMIN/GESTOR only; same endpoint the admin slice reviews them with.
   */
  whitelistRequests(): Observable<WhitelistRequest[]> {
    return this.httpService.get<WhitelistRequest[]>(API.whitelistRequests);
  }

  /**
   * Per-status counts of the whitelist review queue, so the admin profile can show how many
   * requests are pending without downloading the queue. ADMIN/GESTOR only. The page shows its
   * own failure state, so the interceptor does not toast it.
   */
  whitelistRequestsSummaryResource(): HttpResourceRef<WhitelistRequestsSummary | undefined> {
    return this.httpService.resource<WhitelistRequestsSummary>(() => ({
      url: API.whitelistRequestsSummary,
      context: new HttpContext().set(SKIP_ERROR_TOAST, true),
    }));
  }

  /**
   * Active enrollments of the signed-in student (STUDENT only). The profile shows its own
   * failure state with a retry, so the interceptor does not toast it.
   * Traverses all available pages concurrently (up to a safety cap of 50 pages / 5,000 enrollments).
   */
  myEnrollments(): Observable<StudentEnrollment[]> {
    const pageSizeAll = 100;
    const maxPages = 50;
    const fetchPage = (
      page: number,
    ): Observable<StudentEnrollmentPageResponse | StudentEnrollment[]> =>
      this.httpService.get<StudentEnrollmentPageResponse | StudentEnrollment[]>(
        MY_ENROLLMENTS_ENDPOINT,
        {
          params: { page, size: pageSizeAll },
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        },
      );

    return fetchPage(0).pipe(
      switchMap(
        (
          first: StudentEnrollmentPageResponse | StudentEnrollment[],
        ): Observable<StudentEnrollment[]> => {
          if (Array.isArray(first)) {
            return of(first);
          }
          const total = first.totalPages ?? first.total_pages ?? 1;
          if (total <= 1) {
            return of(first.content ?? []);
          }
          const pagesToFetch = Math.min(total, maxPages);
          const rest = Array.from({ length: pagesToFetch - 1 }, (_, index) => fetchPage(index + 1));
          return forkJoin(rest).pipe(
            map((others): StudentEnrollment[] =>
              [first, ...others].flatMap((p): StudentEnrollment[] =>
                Array.isArray(p) ? p : (p.content ?? []),
              ),
            ),
          );
        },
      ),
    );
  }

  /** Request url, PUT bytes, confirm; emits the updated profile. */
  uploadAvatar(file: File): Observable<MeResponse> {
    return this.requestAvatarUpload(file).pipe(
      switchMap(({ url, key }) => this.uploadImageBytes(url, file).pipe(map(() => key))),
      switchMap(key => this.confirmAvatar(key)),
    );
  }

  /** Request url, PUT bytes, confirm; emits the updated profile. */
  uploadBanner(file: File): Observable<MeResponse> {
    return this.requestBannerUpload(file).pipe(
      switchMap(({ url, key }) => this.uploadImageBytes(url, file).pipe(map(() => key))),
      switchMap(key => this.confirmBanner(key)),
    );
  }
}
