import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericDisclosure,
  GenericInput,
  GenericSpinner,
  GenericSwitch,
} from '@2026-p4-fe/ui';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import {
  CourseChestConfigService,
  type SaveChestConfigRequest,
} from '../../data-access/chest-game/course-chest-config.service';
import type { CourseChestConfig } from '../../domain/chest-game';

const DEFAULT_REWARD_COINS = 2;
const DEFAULT_COOLDOWN_HOURS = 6;
const DEFAULT_JITTER_PERCENT = 25;
const DEFAULT_EXPIRATION_HOURS = 2;

@Component({
  selector: 'app-course-chest-settings',
  imports: [
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericDisclosure,
    GenericInput,
    GenericSpinner,
    GenericSwitch,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './course-chest-settings.component.html',
  styleUrl: './course-chest-settings.component.css',
})
export class CourseChestSettingsComponent {
  readonly courseId = input.required<string>();

  private readonly configService = inject(CourseChestConfigService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  readonly configResource = rxResource({
    params: () => this.courseId() || undefined,
    stream: ({ params }) => this.configService.fetch(params),
  });

  protected readonly enabled = signal(true);
  protected readonly rewardCoins = signal(DEFAULT_REWARD_COINS);
  protected readonly cooldownHours = signal(DEFAULT_COOLDOWN_HOURS);
  // Keep hour fields intact for existing clients; minutes are the remainder (0–59).
  protected readonly cooldownMinutes = signal(0);
  protected readonly expirationMinutes = signal(0);
  protected readonly showCountdown = signal(true);
  protected readonly hasExpiration = signal(false);
  protected readonly expirationHours = signal(DEFAULT_EXPIRATION_HOURS);

  protected readonly saving = signal(false);
  protected readonly errorMessage = signal('');

  private readonly initialLoaded = signal<CourseChestConfig | null>(null);

  constructor() {
    effect(() => {
      const config = this.configResource.value();
      if (config) {
        untracked(() => this.applyConfig(config));
      }
    });
  }

  /** Loads the saved duration; only a zero total duration means no expiration. */
  private applyConfig(config: CourseChestConfig): void {
    const expiration =
      config.expirationHours !== null &&
      (config.expirationHours > 0 || (config.expirationMinutes ?? 0) > 0)
        ? config.expirationHours
        : null;
    this.initialLoaded.set({ ...config, expirationHours: expiration });
    this.enabled.set(config.enabled);
    this.rewardCoins.set(config.rewardCoins);
    this.cooldownHours.set(config.cooldownHours);
    this.cooldownMinutes.set(config.cooldownMinutes ?? 0);
    this.expirationMinutes.set(config.expirationMinutes ?? 0);
    // Older servers omit the preference; preserve their visible-countdown behavior.
    this.showCountdown.set(config.showCountdown ?? true);
    this.hasExpiration.set(expiration !== null);
    this.expirationHours.set(expiration ?? DEFAULT_EXPIRATION_HOURS);
  }

  protected readonly hasChanges = computed(() => {
    const initial = this.initialLoaded();
    if (!initial) return false;
    const currentExp = this.hasExpiration() ? this.expirationHours() : null;
    return (
      this.enabled() !== initial.enabled ||
      this.rewardCoins() !== initial.rewardCoins ||
      this.cooldownHours() !== initial.cooldownHours ||
      this.cooldownMinutes() !== (initial.cooldownMinutes ?? 0) ||
      this.showCountdown() !== (initial.showCountdown ?? true) ||
      (this.hasExpiration() ? this.expirationMinutes() : 0) !== (initial.expirationMinutes ?? 0) ||
      currentExp !== initial.expirationHours
    );
  });

  protected readonly isValid = computed(() => {
    return (
      this.rewardCoins() >= 1 &&
      this.cooldownHours() * 60 + this.cooldownMinutes() >= 1 &&
      (!this.hasExpiration() || this.expirationHours() * 60 + this.expirationMinutes() >= 1)
    );
  });

  protected onCoinsChange(val: string): void {
    const num = parseInt(val, 10);
    this.rewardCoins.set(isNaN(num) || num < 1 ? 1 : Math.min(100, num));
  }

  // Preserve the API hour range; only minute remainders have a 0–59 upper bound.
  protected onCooldownChange(val: string): void {
    const num = parseInt(val, 10);
    this.cooldownHours.set(!Number.isFinite(num) || num < 0 ? 0 : num);
  }

  protected onExpirationChange(val: string): void {
    const num = parseInt(val, 10);
    this.expirationHours.set(!Number.isFinite(num) || num < 0 ? 0 : num);
  }

  protected onCooldownMinutesChange(val: string): void {
    this.cooldownMinutes.set(Math.min(59, Math.max(0, parseInt(val, 10) || 0)));
  }

  protected onExpirationMinutesChange(val: string): void {
    this.expirationMinutes.set(Math.min(59, Math.max(0, parseInt(val, 10) || 0)));
  }

  protected save(): void {
    if (!this.isValid() || this.saving()) return;
    this.saving.set(true);
    this.errorMessage.set('');

    const payload: SaveChestConfigRequest = {
      enabled: this.enabled(),
      rewardCoins: this.rewardCoins(),
      cooldownHours: this.cooldownHours(),
      cooldownMinutes: this.cooldownMinutes(),
      expirationMinutes: this.hasExpiration() ? this.expirationMinutes() : 0,
      showCountdown: this.showCountdown(),
      jitterPercent: this.initialLoaded()?.jitterPercent ?? DEFAULT_JITTER_PERCENT,
      expirationHours: this.hasExpiration() ? this.expirationHours() : null,
    };

    this.configService
      .save(this.courseId(), payload)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: updated => {
          this.saving.set(false);
          this.applyConfig(updated);
          this.toast.show('success', this.i18n.t('chestSettings.savedToast'));
        },
        error: () => {
          this.saving.set(false);
          this.errorMessage.set(this.i18n.t('chestSettings.saveError'));
        },
      });
  }
}
