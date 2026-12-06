import { ChangeDetectionStrategy, Component, inject, OnInit } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';

import { GenericPageLoading } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import { ExternalGroupsService } from '../../data-access/services/external-groups.service';

/**
 * Handles the redirect return from Discord bot installation OAuth2.
 * Confirms code, state and guild_id with backend, notifies user, and navigates back to invitations.
 */
@Component({
  selector: 'app-discord-bot-callback-page',
  standalone: true,
  imports: [GenericPageLoading, TPipe],
  template: `
    <generic-page-loading
      [title]="'notifications.externalGroups.inviteBotConfirming' | t"
      [level]="1"
      [loading]="true"
    />
  `,
  styles: [
    `
      :host {
        display: block;
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DiscordBotCallbackPageComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly groupsApi = inject(ExternalGroupsService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  ngOnInit(): void {
    const params = this.route.snapshot.queryParamMap;
    const error = params.get('error');
    const code = params.get('code');
    const state = params.get('state');
    const guildId = params.get('guild_id');

    let courseId = params.get('course_id');
    if (!courseId) {
      try {
        courseId =
          localStorage.getItem('discord_bot_course_id') ??
          sessionStorage.getItem('discord_bot_course_id');
      } catch {
        // storage unavailable
      }
    }

    if (error) {
      this.clearPendingStorage();
      this.toast.error(this.i18n.t('notifications.externalGroups.inviteBotCancelled'));
      void this.navigateBack();
      return;
    }

    if (!code || !state || !courseId) {
      this.clearPendingStorage();
      this.toast.error(this.i18n.t('notifications.externalGroups.inviteBotInvalid'));
      void this.navigateBack();
      return;
    }

    this.groupsApi
      .confirmDiscordInvite(courseId, {
        state,
        code,
        guild_id: guildId ?? undefined,
      })
      .subscribe({
        next: () => {
          this.clearPendingStorage();
          this.toast.success(this.i18n.t('notifications.externalGroups.inviteBotSuccess'));
          void this.navigateBack();
        },
        error: () => {
          this.clearPendingStorage();
          this.toast.error(this.i18n.t('notifications.externalGroups.inviteBotError'));
          void this.navigateBack();
        },
      });
  }

  private clearPendingStorage(): void {
    try {
      localStorage.removeItem('discord_bot_course_id');
      sessionStorage.removeItem('discord_bot_course_id');
    } catch {
      // storage unavailable
    }
  }

  private navigateBack(): Promise<boolean> {
    return this.router.navigate(['/notifications'], { queryParams: { tab: 'invitations' } });
  }
}
