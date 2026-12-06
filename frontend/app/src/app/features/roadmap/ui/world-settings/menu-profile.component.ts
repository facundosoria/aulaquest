import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  output,
  signal,
  TemplateRef,
  viewChild,
} from '@angular/core';
import { GenericButton, GenericIcon, GenericProgress } from '@2026-p4-fe/ui';
import { AuthService } from '../../../../core/auth/auth.service';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { AccountingApiService } from '../../../accounting/data-access/accounting-http/accounting-api.service';
import { AvatarModularService } from '../../../harbor/data-access/avatar-modular.service';
import {
  sanitizeModularConfig,
  type AvatarModularConfig,
} from '../../../harbor/data-access/avatar-config';
import { HarborAvatarHudComponent } from '../../../harbor/ui/harbor-avatar-hud/harbor-avatar-hud.component';
import type { StudentLevel } from '../../data-access/roadmap/roadmap.models';
import { MentorPreviewComponent } from '../mentor-preview/mentor-preview.component';

@Component({
  selector: 'app-menu-profile',
  host: { class: 'world-menu-profile' },
  imports: [
    NgTemplateOutlet,
    TPipe,
    GenericButton,
    GenericIcon,
    GenericProgress,
    MentorPreviewComponent,
    HarborAvatarHudComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './menu-profile.component.css',
  template: `
    <!-- Keep feedback separate from Save so the menu can project it into its own footer. -->
    <ng-template #profileStatus>
      <div class="world-menu-profile-feedback" role="status">
        @if (avatars.saveFailed()) {
          <span>{{ 'worldMenu.avatarLocalOnly' | t }}</span>
        } @else if (applied()) {
          <span>{{ 'worldMenu.avatarApplied' | t }}</span>
        }
        @if (!loaded() || account.isLoading()) {
          <span>{{ 'worldMenu.loading' | t }}</span>
        } @else if (!account.hasValue()) {
          <span>{{ 'worldMenu.balanceUnavailable' | t }}</span>
          @if (account.error()) {
            <generic-button size="sm" variant="quiet" (click)="account.reload()">
              {{ 'worldMenu.retry' | t }}
            </generic-button>
          }
        }
      </div>
    </ng-template>
    <div class="world-menu-profile-summary">
      <strong class="world-menu-profile-name">{{ name() }}</strong>
      <div class="world-menu-profile-balances">
        <span class="world-menu-profile-stat">
          <span>
            <generic-icon name="heart" [size]="16" />
            {{ 'worldMenu.lives' | t }}
          </span>
          <generic-progress
            [label]="'worldMenu.lives' | t"
            [hearts]="true"
            [value]="account.hasValue() ? account.value().currentLives : 0"
            [max]="account.hasValue() ? account.value().maxLives : 5"
            size="sm"
          />
          <strong>
            {{
              account.hasValue()
                ? account.value().currentLives + ' / ' + account.value().maxLives
                : '—'
            }}
          </strong>
        </span>
        @if (account.hasValue() && account.value().reservedLives > 0) {
          <!-- The life is still the student's but an open attempt holds it: the lock and the text
               say it, never the colour alone. It is a row of its own; the stats are top-aligned,
               so it does not move the others. -->
          <span class="world-menu-profile-stat">
            <span>
              <generic-icon name="lock" [size]="16" />
              {{ 'worldMenu.livesReserved' | t: { count: account.value().reservedLives } }}
            </span>
          </span>
        }
        <span class="world-menu-profile-stat">
          <span>
            <generic-icon name="coin" [size]="16" />
            {{ 'worldMenu.coins' | t }}
          </span>
          <strong>{{ account.hasValue() ? account.value().availableBalance : '—' }}</strong>
        </span>
      </div>
      <div class="world-menu-profile-level">
        <div class="world-menu-profile-level-copy">
          <strong>{{ 'worldMenu.level' | t: { level: levelView()?.level ?? '—' } }}</strong>
          @if (levelView(); as progress) {
            @if (progress.required) {
              <span>{{ progress.earned }} / {{ progress.required }} {{ 'worldMenu.xp' | t }}</span>
            } @else {
              <span>{{ progress.earned }} {{ 'worldMenu.xp' | t }}</span>
            }
          } @else {
            <span>{{ xpTotal() ?? '—' }} {{ 'worldMenu.xp' | t }}</span>
          }
        </div>
        @if (levelView(); as progress) {
          <!-- ui-review: the requested circular level indicator has no circular GenericProgress variant; expose the standard progressbar semantics. -->
          <div
            class="world-menu-profile-xp-ring"
            role="progressbar"
            [attr.aria-label]="'worldMenu.levelProgressAria' | t: { level: progress.level }"
            aria-valuemin="0"
            aria-valuemax="100"
            [attr.aria-valuenow]="progress.percent"
            [style.--xp-angle]="progress.percent * 3.6 + 'deg'"
          >
            <strong>{{ progress.level }}</strong>
          </div>
        }
      </div>
    </div>
    <!-- Render the local avatar immediately; the remote load only updates its baseline later. -->
    <app-harbor-avatar-hud
      class="world-menu-avatar-editor"
      [embedded]="true"
      [config]="draft()"
      (configChange)="updateDraft($event)"
    >
      @if (active()) {
        <app-mentor-preview
          avatarPreview
          class="world-menu-avatar-preview"
          [avatarConfig]="draft()"
          [name]="name()"
          [transparent]="true"
        />
      }
      <ng-template #profileActions>
        <div class="world-menu-profile-actions">
          <ng-container [ngTemplateOutlet]="status() ?? null" />
          <generic-button size="sm" [disabled]="!dirty()" data-world-sound="save" (click)="save()">
            {{ 'worldMenu.saveAvatar' | t }}
          </generic-button>
        </div>
      </ng-template>
      @if (!externalActions()) {
        <div avatarActions><ng-container [ngTemplateOutlet]="actions() ?? null" /></div>
      }
    </app-harbor-avatar-hud>
  `,
})
/** The compact profile edits appearance only; identity and economic counters remain read-only. */
export class MenuProfileComponent {
  readonly externalActions = input(false);
  readonly actions = viewChild<TemplateRef<unknown>>('profileActions');
  readonly status = viewChild<TemplateRef<unknown>>('profileStatus');
  readonly courseId = input('');
  /** Reuse the map's course progress; unknown XP stays unknown instead of displaying a fake zero. */
  readonly xpTotal = input<number | null>(null);
  /** Reuse the roadmap's server-resolved level and XP curve without deriving it in the UI. */
  readonly level = input<StudentLevel | null>(null);
  readonly active = input(true);
  readonly avatarChanged = output<void>();
  protected readonly avatars = inject(AvatarModularService);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly auth = inject(AuthService);
  private readonly accounting = inject(AccountingApiService);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly account = this.accounting.myAccountResource(() =>
    this.courseId() && this.auth.roles() === 'student' ? this.courseId() : undefined,
  );
  protected readonly name = computed(() => {
    const user = this.auth.currentUser();
    return user ? `${user.firstName ?? ''} ${user.lastName ?? ''}`.trim() : '';
  });
  protected readonly levelView = computed(() => {
    const level = this.level();
    if (!level) return null;
    if (level.maxLevel || level.nextLevelXp === null || level.xpToNextLevel === null) {
      const total = Math.max(0, level.totalXp);
      return {
        level: level.level,
        earned: this.regionalFormat.number(total),
        required: null,
        percent: 100,
      };
    }
    const required = Math.max(1, level.nextLevelXp - level.currentLevelXp);
    const earned = Math.min(required, Math.max(0, level.totalXp - level.currentLevelXp));
    return {
      level: level.level,
      earned: this.regionalFormat.number(earned),
      required: this.regionalFormat.number(required),
      percent: Math.round((earned / required) * 100),
    };
  });
  protected readonly draft = signal(sanitizeModularConfig(this.avatars.read()));
  private readonly saved = signal(this.draft());
  protected readonly loaded = signal(false);
  protected readonly applied = signal(false);
  readonly dirty = computed(() => JSON.stringify(this.saved()) !== JSON.stringify(this.draft()));

  constructor() {
    // A late profile load must not write into a menu that has already been closed.
    void this.avatars
      .load()
      .then(() => {
        if (this.destroyRef.destroyed) return;
        const config = sanitizeModularConfig(this.avatars.read());
        // A late remote baseline must not overwrite choices already made in this menu.
        const edited = this.dirty();
        this.saved.set(config);
        if (!edited) this.draft.set(config);
        this.loaded.set(true);
      })
      .catch(() => {
        if (!this.destroyRef.destroyed) this.loaded.set(true);
      });
  }

  /** Share every harbor option, including colors, cosmetics, equipment and pets. */
  protected updateDraft(config: AvatarModularConfig): void {
    this.draft.set(sanitizeModularConfig(config));
    this.applied.set(false);
  }

  save(): void {
    if (!this.dirty()) return;
    // Share the harbor editor's persistence and flush its debounce before notifying the stage.
    const config: AvatarModularConfig = this.avatars.save(this.draft());
    this.draft.set(config);
    this.saved.set(config);
    this.avatars.flush();
    this.applied.set(true);
    this.avatarChanged.emit();
  }
}
