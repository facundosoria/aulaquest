import { Injectable, OnDestroy, computed, effect, inject, untracked } from '@angular/core';

import { Router } from '@angular/router';

import { AuthService } from '../../../../core/auth/auth.service';
import { I18nPort } from '../../../../core/i18n';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { AssistantHelpOffer } from '../../../../core/ui/assistant-chat/assistant-chat-help';
import {
  AssistantChatMessage,
  AssistantGuideActions,
  AssistantChatNotice,
  AssistantChatTarget,
} from '../../../../core/ui/assistant-chat/assistant-chat.models';
import { HelpChatConversation } from '../../data-access/help-chat.conversation';
import { HELP_CHAT_MAX_LENGTH } from '../../data-access/help-chat.models';
import { HelpChatService } from '../../data-access/help-chat.service';
import { HELP_FROM_MANUAL } from '../../data-access/help-source.config';
import { resolveHelpScreenPath } from '../../data-access/resolve-help-screen-path';

/** Id of the help target in the assistant's selector. */
export const HELP_TARGET_ID = 'help';

/**
 * The person's conversation with the help bot and what the chats draw from it. It lives in the
 * root, not in a component, because two places show the same conversation (the standalone bubble
 * and the help destination of the course agent's panel) and swapping them must not lose it.
 * Leaving the app erases the conversation on the server too.
 */
@Injectable({ providedIn: 'root' })
export class HelpAssistantStore implements AssistantHelpOffer, OnDestroy {
  private readonly permissions = inject(PermissionsService);
  private readonly i18n = inject(I18nPort);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly fromManual = inject(HELP_FROM_MANUAL);

  readonly chat = new HelpChatConversation(inject(HelpChatService));

  /** Who the conversation belongs to: `undefined` until the first session is read. */
  private owner: string | null | undefined;

  constructor() {
    // The store outlives the session: a log (and a server session) must never pass to the next
    // person who signs in without reloading, and a `forbidden` of the old session must not stick.
    effect(() => {
      const id = this.auth.currentUser()?.id ?? null;
      untracked(() => {
        if (this.owner !== undefined && id !== this.owner) this.chat.reset();
        this.owner = id;
      });
    });
  }

  readonly visible = computed(
    () => this.permissions.can('useHelpChat') && this.chat.failure() !== 'forbidden',
  );

  readonly target = computed<AssistantChatTarget>(() => ({
    id: HELP_TARGET_ID,
    label: this.i18n.t('helpAssistant.label'),
    title: this.i18n.t('helpAssistant.title'),
    legend: this.i18n.t('helpAssistant.legend'),
    author: this.i18n.t('helpAssistant.author'),
    icon: 'book',
    emptyTitle: this.i18n.t('helpAssistant.emptyTitle'),
    emptyBody: this.i18n.t('helpAssistant.emptyBody'),
    placeholder: this.i18n.t('helpAssistant.placeholder'),
    maxLength: HELP_CHAT_MAX_LENGTH,
    available: true,
  }));

  /** What a guide card's buttons do. One object, so a card is not redrawn by a new log line. */
  private readonly guideActions: AssistantGuideActions = {
    openScreen: route => this.openScreen(route),
    // The Help Center opens a guide by number only from the manual: without it, no such exit.
    ...(this.fromManual ? { viewInHelpCenter: (n: string) => this.openHelpCenter(n) } : {}),
  };

  readonly messages = computed<readonly AssistantChatMessage[]>(() =>
    this.chat.messages().map(message => ({
      id: message.id,
      from: message.role === 'student' ? 'me' : 'them',
      text: message.text,
      ...(message.guide ? { guide: message.guide, guideActions: this.guideActions } : {}),
    })),
  );

  readonly pending = this.chat.pending;
  readonly sending = this.chat.sending;
  readonly draft = this.chat.draft;

  readonly notice = computed<AssistantChatNotice | null>(() => {
    switch (this.chat.failure()) {
      case 'unavailable':
        return { tone: 'info', text: this.i18n.t('helpAssistant.failure.unavailable') };
      case 'blocked':
        return { tone: 'warning', text: this.i18n.t('helpAssistant.failure.blocked') };
      case 'failed':
        return { tone: 'danger', text: this.i18n.t('helpAssistant.failure.failed') };
      default:
        return null;
    }
  });

  setDraft(text: string): void {
    this.chat.setDraft(text);
  }

  send(): void {
    this.chat.send();
  }

  /** Sends `text` as the next question, as if the person had written it. */
  ask(text: string): void {
    if (this.chat.sending()) return;
    this.chat.setDraft(text);
    this.chat.send();
  }

  private openScreen(route: string): void {
    const path = resolveHelpScreenPath(route);
    if (!path) return;
    void this.router.navigateByUrl(
      scopeOrganizationPath(organizationPathPrefix(this.router.url), path),
    );
  }

  private openHelpCenter(featureNumber: string): void {
    const path = scopeOrganizationPath(organizationPathPrefix(this.router.url), '/help');
    void this.router.navigate([path], {
      queryParams: { article: featureNumber },
    });
  }

  ngOnDestroy(): void {
    this.chat.reset();
  }
}
