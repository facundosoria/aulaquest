import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericInput,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { isCohortGitConfigured } from '../../data-access/cohort-git.models';
import { CoursesService } from '../../data-access/courses.service';
import { errorStatus } from '../../data-access/http-error.utils';

/** Outcome the settings page read from the callback redirect (`?git=...`). */
export interface GitLinkResult {
  status: 'linked' | 'cancelled' | 'error';
  code?: string;
}

/** Safe callback codes mapped to the message shown to the user. */
const INSTALLATION_ERROR_KEYS = new Map<string, string>([
  ['installation_id_invalid', 'courses.settingsForm.gitResult.errors.installationIdInvalid'],
  [
    'installation_not_found_for_app',
    'courses.settingsForm.gitResult.errors.installationNotFoundForApp',
  ],
  [
    'installation_target_not_organization',
    'courses.settingsForm.gitResult.errors.installationTargetNotOrganization',
  ],
  ['github_rate_limited', 'courses.settingsForm.gitResult.errors.githubRateLimited'],
  ['github_unavailable', 'courses.settingsForm.gitResult.errors.githubUnavailable'],
  [
    'github_installation_response_invalid',
    'courses.settingsForm.gitResult.errors.installationResponseInvalid',
  ],
  [
    'verification_service_auth_failed',
    'courses.settingsForm.gitResult.errors.verificationServiceAuthFailed',
  ],
  ['installation_state_invalid', 'courses.settingsForm.gitResult.errors.installationStateInvalid'],
  ['git_installation_failed', 'courses.settingsForm.gitResult.errors.gitInstallationFailed'],
]);

const GENERIC_ERROR_KEY = 'courses.settingsForm.gitResult.errors.generic';

/**
 * Git integration of a cohort. The organization is read-only and comes from the backend
 * (`GET .../git`). The button asks the container to start the GitHub App installation, which it
 * does and then navigates in the same tab; the container reports progress and failure back.
 * A 409 from the GET means "not linked yet", any other failure offers a retry.
 */
@Component({
  selector: 'app-cohort-git-integration',
  standalone: true,
  imports: [GenericBadge, GenericButton, GenericCallout, GenericInput, GenericSpinner, TPipe],
  templateUrl: './cohort-git-integration.component.html',
  styleUrl: './cohort-git-integration.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortGitIntegrationComponent {
  private readonly service = inject(CoursesService);

  readonly cohortId = input.required<string>();
  readonly readOnly = input(false);
  readonly unsavedChanges = input(false);
  readonly result = input<GitLinkResult | null>(null);
  /** True while the container starts the installation and until the browser navigates away. */
  readonly linking = input(false);
  /** i18n key of the failure to start the installation, or empty. */
  readonly linkError = input('');
  /** Emits the canonical linked state so the settings summary counts the integration. */
  readonly linkedChange = output<boolean>();
  /** The user asked to link the organization; the container starts the installation. */
  readonly linkRequested = output<void>();

  readonly gitResource = this.service.getCohortGitConfigResource(() => this.cohortId());

  /**
   * Organization read from the backend; empty when there is no active integration. The value is
   * only read once the resource has one: on an error status Angular's `value()` throws.
   */
  readonly organization = computed(() => {
    if (!this.gitResource.hasValue()) return '';
    const config = this.gitResource.value();
    return isCohortGitConfigured(config) ? (config?.organization ?? '').trim() : '';
  });
  readonly isLinked = computed(() => this.organization().length > 0);
  /** Only 409 is a valid "not linked" state; anything else is a failure with retry. */
  readonly loadFailed = computed(() => {
    const error = this.gitResource.error();
    if (!error) return false;
    const status = errorStatus(error);
    return status !== 409;
  });
  readonly linkDisabled = computed(
    () =>
      this.readOnly() ||
      this.unsavedChanges() ||
      this.linking() ||
      this.gitResource.isLoading() ||
      this.loadFailed(),
  );
  readonly resultErrorKey = computed(() => {
    const result = this.result();
    if (result?.status !== 'error') return '';
    return this.installationErrorKey(result.code);
  });

  private readonly publishLinked = effect(() => this.linkedChange.emit(this.isLinked()));

  link(): void {
    if (this.linkDisabled()) return;
    this.linkRequested.emit();
  }

  retry(): void {
    this.gitResource.reload();
  }

  private installationErrorKey(code: string | undefined): string {
    return code ? (INSTALLATION_ERROR_KEYS.get(code) ?? GENERIC_ERROR_KEY) : GENERIC_ERROR_KEY;
  }
}
