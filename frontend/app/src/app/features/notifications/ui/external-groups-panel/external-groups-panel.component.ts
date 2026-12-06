import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericIcon,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import { extractStateFromAuthorizeUrl, parseDiscordReturn } from '../../data-access/discord-return';
import type {
  DiscordBotInviteResponse,
  DiscordGuildChannelView,
  ExternalGroupView,
  TelegramBindCodeResponse,
  UpdateExternalGroupRequest,
} from '../../data-access/external-groups.model';
import { ExternalGroupsService } from '../../data-access/services/external-groups.service';
import { DiscordReturnDrawerComponent } from '../discord-return-drawer/discord-return-drawer.component';
import { ExternalGroupLinksComponent } from '../external-group-links/external-group-links.component';
import { ExternalGroupsFormComponent } from '../external-groups-form/external-groups-form.component';
import { NotificationGuideDrawerComponent } from '../notification-guide-drawer/notification-guide-drawer.component';

/**
 * Course external groups.
 * Students see join links. A docente who can configure also edits URLs, invites the
 * faculty Discord bot, picks a channel, requests a Telegram bind code, and pauses,
 * reopens or purges the campaign.
 */
@Component({
  selector: 'app-external-groups-panel',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericIcon,
    GenericSkeleton,
    TPipe,
    DiscordReturnDrawerComponent,
    ExternalGroupLinksComponent,
    ExternalGroupsFormComponent,
    NotificationGuideDrawerComponent,
  ],
  templateUrl: './external-groups-panel.component.html',
  styleUrl: './external-groups-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ExternalGroupsPanelComponent {
  private readonly groupsApi = inject(ExternalGroupsService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  readonly courseId = input('');
  readonly courseName = input('');
  readonly canConfigure = input(false);
  readonly refreshed = output<void>();

  readonly groupsResource = this.groupsApi.watch(this.courseId);
  readonly saving = signal(false);
  readonly saveError = signal<string | null>(null);
  readonly bindResult = signal<TelegramBindCodeResponse | null>(null);
  readonly discordInvite = signal<DiscordBotInviteResponse | null>(null);
  readonly discordChannels = signal<readonly DiscordGuildChannelView[]>([]);
  readonly invitingDiscord = signal(false);
  readonly confirmingDiscord = signal(false);
  readonly discordReturnOpen = signal(false);
  readonly discordReturnError = signal<string | null>(null);
  readonly confirmCloseOpen = signal(false);
  readonly confirmPurgeOpen = signal(false);
  readonly closingCampaign = signal(false);
  readonly reopeningCampaign = signal(false);
  readonly purging = signal(false);
  readonly guideOpen = signal(false);

  readonly heading = computed(() => {
    this.i18n.lang();
    const name = this.courseName().trim();
    return name.length > 0 ? name : this.i18n.t('notifications.externalGroups.title');
  });
  /**
   * The saved groups, or nothing while they load or when the read failed. Reading `value()` of a
   * resource in error throws, so a 403 on this request must never reach it: the template shows its
   * own error notice, and the rest of the page keeps working.
   */
  private readonly groups = computed(() =>
    this.groupsResource.hasValue() ? this.groupsResource.value() : undefined,
  );
  readonly groupStatus = computed(() => this.groups()?.status ?? 'ACTIVE');
  readonly isCampaignClosed = computed(() => this.groupStatus() === 'CLOSED');
  readonly closedAt = computed(() => this.groups()?.closed_at ?? null);
  readonly hasActiveChannels = computed(() => {
    const g = this.groups();
    return (g?.telegram_ready ?? false) || (g?.discord_ready ?? false);
  });
  readonly telegramJoinUrl = computed(() => joinUrl(this.groups(), 'telegram'));
  readonly discordJoinUrl = computed(() => joinUrl(this.groups(), 'discord'));

  constructor() {
    effect(() => {
      const guildId = this.groups()?.discord_guild_id;
      const courseId = this.courseId();
      if (!guildId || !courseId || !this.canConfigure()) {
        return;
      }
      untracked(() => this.loadChannels());
    });
  }

  openCloseCampaignModal(): void {
    this.confirmCloseOpen.set(true);
  }

  onCancelCloseCampaign(): void {
    this.confirmCloseOpen.set(false);
  }

  openPurgeModal(): void {
    this.confirmPurgeOpen.set(true);
  }

  onCancelPurge(): void {
    this.confirmPurgeOpen.set(false);
  }

  openGuide(): void {
    this.guideOpen.set(true);
  }

  /** Reloads the group status and asks the course list to refresh its badges. */
  refreshStatus(): void {
    this.groupsResource.reload();
    if (this.groups()?.discord_guild_id) {
      this.loadChannels();
    }
    this.refreshed.emit();
  }

  onGuideClosed(): void {
    this.guideOpen.set(false);
  }

  save(update: UpdateExternalGroupRequest): void {
    const courseId = this.courseId();
    if (!courseId || this.saving()) {
      return;
    }
    this.saving.set(true);
    this.saveError.set(null);
    this.groupsApi.save(courseId, update).subscribe({
      next: () => {
        this.saving.set(false);
        this.groupsResource.reload();
        this.toast.show('success', this.i18n.t('notifications.externalGroups.savedSuccess'));
      },
      // The callout next to the form is the only message of a failed save.
      error: () => {
        this.saving.set(false);
        this.saveError.set(this.i18n.t('notifications.externalGroups.saveError'));
      },
    });
  }

  requestBindCode(): void {
    const courseId = this.courseId();
    if (!courseId || this.saving()) {
      return;
    }
    this.saving.set(true);
    this.saveError.set(null);
    this.groupsApi.createBindCode(courseId).subscribe({
      next: result => {
        this.saving.set(false);
        this.bindResult.set(result);
        this.toast.show('success', this.i18n.t('notifications.externalGroups.bindCodeGenerated'));
      },
      error: () => {
        this.saving.set(false);
        this.saveError.set(this.i18n.t('notifications.externalGroups.bindCodeError'));
      },
    });
  }

  requestDiscordInvite(): void {
    const courseId = this.courseId();
    if (!courseId || this.invitingDiscord()) {
      return;
    }
    this.invitingDiscord.set(true);
    this.discordReturnError.set(null);
    this.groupsApi.issueDiscordInvite(courseId).subscribe({
      next: result => {
        this.invitingDiscord.set(false);
        this.discordInvite.set(result);
        this.discordReturnOpen.set(true);
        try {
          localStorage.setItem('discord_bot_course_id', courseId);
          sessionStorage.setItem('discord_bot_course_id', courseId);
        } catch {
          // ignore
        }
        openExternal(result.invite_url);
      },
      error: () => {
        this.invitingDiscord.set(false);
        this.toast.show('error', this.i18n.t('notifications.externalGroups.inviteBotError'));
      },
    });
  }

  reopenDiscordAuthorize(): void {
    const url = this.discordInvite()?.invite_url;
    if (url) {
      const courseId = this.courseId();
      if (courseId) {
        try {
          localStorage.setItem('discord_bot_course_id', courseId);
          sessionStorage.setItem('discord_bot_course_id', courseId);
        } catch {
          // ignore
        }
      }
      openExternal(url);
    }
  }

  confirmDiscordReturn(pasted: string): void {
    const courseId = this.courseId();
    const issued = this.discordInvite();
    if (!courseId || !issued || this.confirmingDiscord()) {
      return;
    }
    const fallbackState = extractStateFromAuthorizeUrl(issued.invite_url);
    const parsed = parseDiscordReturn(pasted, fallbackState);
    if (!parsed.state || !parsed.code) {
      this.discordReturnError.set('notifications.discordReturn.invalidBot');
      return;
    }
    this.confirmingDiscord.set(true);
    this.discordReturnError.set(null);
    this.groupsApi
      .confirmDiscordInvite(courseId, {
        state: parsed.state,
        code: parsed.code,
        guild_id: parsed.guild_id ?? undefined,
      })
      .subscribe({
        next: () => {
          this.confirmingDiscord.set(false);
          this.discordReturnOpen.set(false);
          try {
            localStorage.removeItem('discord_bot_course_id');
            sessionStorage.removeItem('discord_bot_course_id');
          } catch {
            // ignore
          }
          this.groupsResource.reload();
          this.loadChannels();
          this.toast.show('success', this.i18n.t('notifications.externalGroups.inviteBotSuccess'));
        },
        error: () => {
          this.confirmingDiscord.set(false);
          this.discordReturnError.set('notifications.externalGroups.inviteBotError');
        },
      });
  }

  onDiscordReturnClosed(): void {
    this.discordReturnOpen.set(false);
    this.discordReturnError.set(null);
  }

  loadChannels(): void {
    const courseId = this.courseId();
    if (!courseId) {
      return;
    }
    this.groupsApi.listDiscordChannels(courseId).subscribe({
      next: response => this.discordChannels.set(response.channels),
      error: () => this.discordChannels.set([]),
    });
  }

  onConfirmCloseCampaign(): void {
    const courseId = this.courseId();
    if (!courseId || this.closingCampaign()) {
      return;
    }
    this.closingCampaign.set(true);
    this.groupsApi.closeCampaign(courseId).subscribe({
      next: () => {
        this.closingCampaign.set(false);
        this.confirmCloseOpen.set(false);
        this.toast.show('success', this.i18n.t('notifications.externalGroups.closeSuccess'));
        this.groupsResource.reload();
      },
      error: () => {
        this.closingCampaign.set(false);
        this.confirmCloseOpen.set(false);
        this.toast.show('error', this.i18n.t('notifications.externalGroups.closeError'));
      },
    });
  }

  reopenCampaign(): void {
    const courseId = this.courseId();
    if (!courseId || this.reopeningCampaign()) {
      return;
    }
    this.reopeningCampaign.set(true);
    this.groupsApi.reopenCampaign(courseId).subscribe({
      next: () => {
        this.reopeningCampaign.set(false);
        this.toast.show('success', this.i18n.t('notifications.externalGroups.reopenSuccess'));
        this.groupsResource.reload();
      },
      error: () => {
        this.reopeningCampaign.set(false);
        this.toast.show('error', this.i18n.t('notifications.externalGroups.reopenError'));
      },
    });
  }

  onConfirmPurge(): void {
    const courseId = this.courseId();
    if (!courseId || this.purging()) {
      return;
    }
    this.purging.set(true);
    this.groupsApi.purge(courseId).subscribe({
      next: () => {
        this.purging.set(false);
        this.confirmPurgeOpen.set(false);
        this.bindResult.set(null);
        this.discordInvite.set(null);
        this.discordChannels.set([]);
        try {
          localStorage.removeItem('discord_bot_course_id');
          sessionStorage.removeItem('discord_bot_course_id');
        } catch {
          // ignore
        }
        this.toast.show('success', this.i18n.t('notifications.externalGroups.purgeSuccess'));
        this.groupsResource.reload();
      },
      error: () => {
        this.purging.set(false);
        this.confirmPurgeOpen.set(false);
        this.toast.show('error', this.i18n.t('notifications.externalGroups.purgeError'));
      },
    });
  }
}

function joinUrl(
  view: ExternalGroupView | undefined,
  network: 'telegram' | 'discord',
): string | null {
  if (!view) {
    return null;
  }
  if (network === 'telegram') {
    return view.telegram_ready && view.telegram_join_url ? view.telegram_join_url : null;
  }
  return view.discord_ready && view.discord_join_url ? view.discord_join_url : null;
}

function openExternal(url: string): void {
  window.open(url, '_blank', 'noopener,noreferrer');
}
