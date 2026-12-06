import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { SystemSettingsService } from '../../config/system-settings';
import { TPipe } from '../../i18n';

/**
 * Brand of the shell: the logo configured for the organization (SYS-07) or, when there is
 * none or it cannot be loaded, the institutional text. The desktop rail and the top bar
 * (which shows the brand on narrow screens) share it.
 */
@Component({
  selector: 'app-organization-brand',
  standalone: true,
  imports: [RouterLink, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <a
      class="brand-link"
      [routerLink]="homePath()"
      [attr.aria-label]="
        customBrand()
          ? brandText() || ('organization.platform.navigation.brand' | t)
          : ('navbar.home' | t)
      "
    >
      @if (logoUrl(); as logo) {
        <!-- width/height only give a provisional ratio, so the box is reserved before it loads. -->
        <img
          class="brand-logo"
          [src]="logo"
          alt=""
          width="40"
          height="40"
          decoding="async"
          (error)="onLogoError()"
        />
      }
      @if (showText()) {
        <span class="brand-text" [class.has-logo]="logoUrl()">
          {{ brandText() || ('organization.platform.navigation.brand' | t) }}
        </span>
      }
    </a>
  `,
  styleUrl: './organization-brand.component.css',
})
export class OrganizationBrandComponent {
  /** Where the brand takes the user: the first destination of their role. */
  readonly homePath = input('/dashboard');
  /** Organization-scoped branding takes precedence over the system-wide logo. */
  readonly customBrand = input(false);
  readonly organizationName = input('');
  readonly organizationLogoUrl = input<string | null>(null);

  private readonly settings = inject(SystemSettingsService);

  /** Logo that failed to load, so a later, different one is still tried. */
  private readonly failedLogo = signal<string | null>(null);

  /** The current logo to draw, or null when none is configured or it failed to load. */
  protected readonly logoUrl = computed(() => {
    const logo = this.currentLogo();
    return logo && logo !== this.failedLogo() ? logo : null;
  });

  /** An organization's own logo wins; without one, the system-wide logo (SYS-07) applies. */
  private readonly currentLogo = computed(() => {
    const systemLogo = this.settings.settings().organizationLogo;
    if (!this.customBrand()) return systemLogo;
    // An empty string is "no logo of its own" too, so the system logo still applies.
    const ownLogo = this.organizationLogoUrl()?.trim();
    if (ownLogo) return ownLogo;
    return systemLogo;
  });

  /** The name accompanies tenant logos; the system logo keeps its existing image-only treatment. */
  protected readonly showText = computed(() => this.customBrand() || !this.logoUrl());

  protected readonly brandText = computed(() =>
    this.customBrand() ? this.organizationName().trim() : '',
  );

  protected onLogoError(): void {
    this.failedLogo.set(this.currentLogo());
  }
}
