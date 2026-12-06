import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

import {
  GenericAvatar,
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericDropdown,
  GenericImportButton,
  GenericIcon,
  GenericMenuItem,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { MeResponse } from '../../../../core/models/auth.model';
import { HTML_LANG } from '../../../../core/i18n/i18n.models';
import { formatRelativeTime } from '../../../../core/format/relative-time';

/** How often the last access is recomputed; "x minutes ago" never needs finer. */
const CLOCK_INTERVAL_MS = 60_000;

/** One fact of the identity strip (legajo, member since, ...). */
interface IdentityFact {
  readonly labelKey: string;
  readonly value: string;
}

/**
 * Identity card at the top of the profile: avatar, name, role, email and account state,
 * the bio projected by the container, and a strip of facts that depends on the role
 * (students show their legajo), plus when the account last signed in. The photo can be changed or removed from its column.
 */
@Component({
  selector: 'app-profile-identity',
  standalone: true,
  imports: [
    GenericIcon,
    GenericAvatar,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericDropdown,
    GenericImportButton,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-card padding="none">
      <div class="banner" [class.fallback]="!me().bannerUrl || bannerImageError()">
        @if (me().bannerUrl && !bannerImageError()) {
          <img [src]="me().bannerUrl" alt="" (error)="markBannerUnavailable()" />
        }
        <div class="banner-actions">
          <generic-import-button
            variant="quiet"
            size="sm"
            [accept]="bannerAccept()"
            [disabled]="bannerBusy()"
            [label]="(bannerBusy() ? 'profile.banner.uploading' : 'profile.banner.change') | t"
            (filesSelected)="selectBanner($event[0])"
          />
          @if (me().bannerUrl) {
            <generic-button
              variant="quiet"
              size="sm"
              [destructive]="true"
              [disabled]="bannerBusy()"
              (click)="removeBanner()"
            >
              {{ 'profile.banner.remove' | t }}
            </generic-button>
          }
        </div>
      </div>

      <div class="banner-status">
        @if (bannerError(); as message) {
          <generic-callout tone="danger" density="compact">{{ message }}</generic-callout>
        }
      </div>

      <section class="identity" aria-labelledby="profile-name">
        <div class="photo-col">
          <generic-avatar [name]="fullName()" [src]="me().avatarUrl ?? undefined" size="2xl" />
          <generic-dropdown
            [label]="(photoBusy() ? 'profile.photo.uploading' : 'profile.photo.change') | t"
            [items]="photoMenu()"
            (itemSelect)="onPhotoAction($event)"
          />
          <!-- The kit's picker stays the real file input; "Agregar foto" opens it from the menu. -->
          <div #picker hidden>
            <generic-import-button
              [accept]="photoAccept()"
              [disabled]="photoBusy()"
              [label]="'profile.photo.add' | t"
              (filesSelected)="photoSelected.emit($event[0])"
            />
          </div>
        </div>

        <div class="main">
          <div class="head">
            <div class="name-row">
              <h1 id="profile-name">{{ fullName() }}</h1>
              <generic-badge tone="secondary" size="sm">
                {{ 'navbar.roles.' + me().role | t }}
              </generic-badge>
              <p class="email">
                {{ me().email }}
                @if (!me().emailVerified) {
                  <span class="unverified">{{ 'profile.identity.unverified' | t }}</span>
                }
              </p>
            </div>
            <generic-badge
              class="account-status"
              [class.account-status-active]="isActive()"
              [tone]="isActive() ? 'success' : 'gold'"
              size="sm"
            >
              @if (isActive()) {
                <generic-icon name="check" [size]="12" />
              }
              {{ 'profile.status.' + me().accountStatus | t }}
            </generic-badge>
          </div>

          <!-- Slot for the bio, between the header and the facts (as in the mock). -->
          <ng-content />

          @if (facts().length) {
            <dl class="facts">
              @for (fact of facts(); track fact.labelKey) {
                <div class="fact">
                  <dt>{{ fact.labelKey | t }}</dt>
                  <dd class="tpi-num">{{ fact.value }}</dd>
                </div>
              }
            </dl>
          }
        </div>
      </section>
    </generic-card>
  `,
  styleUrl: './profile-identity.component.css',
})
export class ProfileIdentityComponent {
  readonly me = input.required<MeResponse>();
  /** `accept` of the photo picker, e.g. `image/jpeg,image/png`. */
  readonly photoAccept = input('image/*');
  /** True while a photo is being uploaded or removed. */
  readonly photoBusy = input(false);
  readonly bannerAccept = input('image/*');
  readonly bannerBusy = input(false);
  readonly bannerError = input<string | null>(null);
  /** ISO date of the last sign-in, from the extended profile; `null` hides the fact. */
  readonly lastAccessAt = input<string | null>(null);

  /** The image the user picked; the container validates and uploads it. */
  readonly photoSelected = output<File>();
  readonly photoRemove = output<void>();
  readonly bannerSelected = output<File>();
  readonly bannerRemove = output<void>();

  private readonly failedBannerUrl = signal<string | null>(null);
  protected readonly bannerImageError = computed(() => {
    const bannerUrl = this.me().bannerUrl ?? null;
    return bannerUrl !== null && this.failedBannerUrl() === bannerUrl;
  });

  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  /** Ticks every minute so the relative last access stays right while the page sits open. */
  private readonly clock = signal(Date.now());
  private readonly picker = viewChild.required<ElementRef<HTMLElement>>('picker');

  private readonly addLabel = this.i18n.translate('profile.photo.add');
  private readonly removeLabel = this.i18n.translate('profile.photo.remove');

  protected readonly photoMenu = computed<GenericMenuItem[]>(() => [
    { id: 'add', label: this.addLabel(), disabled: this.photoBusy() },
    {
      id: 'remove',
      label: this.removeLabel(),
      danger: true,
      disabled: this.photoBusy() || !this.me().avatarUrl,
    },
  ]);

  /** "Agregar" opens the hidden picker inside the click, so the browser allows the file dialog. */
  protected onPhotoAction(item: GenericMenuItem): void {
    if (item.id === 'remove') {
      this.photoRemove.emit();
      return;
    }
    this.picker().nativeElement.querySelector<HTMLInputElement>('input[type="file"]')?.click();
  }

  constructor() {
    const clockId = setInterval(() => this.clock.set(Date.now()), CLOCK_INTERVAL_MS);
    inject(DestroyRef).onDestroy(() => clearInterval(clockId));
  }

  protected readonly fullName = computed(() => `${this.me().firstNames} ${this.me().lastNames}`);
  protected readonly isActive = computed(() => this.me().accountStatus === 'ACTIVE');

  protected markBannerUnavailable(): void {
    this.failedBannerUrl.set(this.me().bannerUrl ?? null);
  }

  protected selectBanner(file: File | undefined): void {
    if (!file) return;
    this.bannerSelected.emit(file);
  }

  protected removeBanner(): void {
    this.bannerRemove.emit();
  }

  protected readonly facts = computed<IdentityFact[]>(() => {
    const me = this.me();
    const facts: IdentityFact[] = [];
    if (me.role === 'STUDENT') {
      facts.push({ labelKey: 'profile.identity.legajo', value: me.legajo ?? '—' });
    } else if (me.legajo) {
      facts.push({ labelKey: 'profile.identity.legajo', value: me.legajo });
    }
    if (me.createdAt) {
      facts.push({
        labelKey: 'profile.identity.memberSince',
        value: this.format.date(me.createdAt),
      });
    }
    const lastAccessAt = this.lastAccessAt();
    const lastAccess = lastAccessAt ? new Date(lastAccessAt) : null;
    if (lastAccess && !Number.isNaN(lastAccess.getTime())) {
      facts.push({
        labelKey: 'profile.activity.last',
        value: formatRelativeTime(lastAccess, {
          locale: HTML_LANG[this.i18n.lang()],
          now: this.clock(),
        }),
      });
    }
    return facts;
  });
}
