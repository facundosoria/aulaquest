import { ChangeDetectionStrategy, Component, computed, input, linkedSignal } from '@angular/core';

import { TPipe } from '../../../../core/i18n';

/**
 * Shows how the organization brand (logo + name) will look on its sign-in screen. It mirrors the
 * markup of the login card header (`AuthStage`); the sidebar and topbar render the same pair.
 */
@Component({
  selector: 'app-organization-brand-preview',
  standalone: true,
  imports: [TPipe],
  templateUrl: './organization-brand-preview.component.html',
  styleUrl: './organization-brand-preview.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OrganizationBrandPreviewComponent {
  readonly name = input.required<string>();
  /** A valid https URL, or an empty string while there is no usable logo. */
  readonly logoUrl = input('');

  /** Set when the browser cannot load the image, reset whenever the URL changes. */
  protected readonly logoFailed = linkedSignal(() => (this.logoUrl(), false));
  protected readonly showLogo = computed(() => !!this.logoUrl() && !this.logoFailed());
}
