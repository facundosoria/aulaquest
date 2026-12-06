import { HttpContext } from '@angular/common/http';
import { Injectable, computed, inject } from '@angular/core';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { PermissionsService } from '../../../core/services/permissions.service';
import { AuthoringParameters } from '../types/challenge-response';

/**
 * Backoffice parameters (PAR-01, PAR-02, PAR-04, PAR-05, PAR-13) as the engine applies them, so
 * the authoring forms can show the real limits instead of a generic explanation.
 *
 * The values are help, never a requirement: an engine that does not expose them yet, or a
 * Backoffice that has not answered, leaves `parameters` null and the forms keep their static text.
 */
@Injectable({ providedIn: 'root' })
export class AuthoringParametersService {
  private readonly http = inject(HttpGenericService);
  private readonly permissions = inject(PermissionsService);

  private readonly resource = this.http.resource<AuthoringParameters>(() =>
    this.permissions.can('authorChallenges')
      ? {
          url: '/engine-challenge/challenges/authoring-parameters',
          // A missing optional hint must not raise the global error toast.
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        }
      : undefined,
  );

  /** The parameters, or null while they load, when they are not available or after a failure. */
  readonly parameters = computed<AuthoringParameters | null>(() =>
    this.resource.hasValue() && !this.resource.error() ? this.resource.value() : null,
  );

  /**
   * Whether the engine answered with an error. A form that needs a value from here (the base XP)
   * says so and offers `reload`, instead of leaving its field blocked without a reason.
   */
  readonly failed = computed(() => !!this.resource.error());

  /** Asks for the parameters again, after a failure. */
  reload(): void {
    this.resource.reload();
  }

  /** Highest retries a challenge may allow (PAR-13), or null when it is not known. */
  readonly maxRetries = computed(() => this.parameters()?.maxRetries ?? null);
}
