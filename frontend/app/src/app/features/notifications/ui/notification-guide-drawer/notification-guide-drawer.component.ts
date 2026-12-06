import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  model,
  output,
  signal,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericIcon,
  GenericModal,
  type GenericIconName,
  type GenericTabItem,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { TelegramMarkComponent } from '../telegram-mark/telegram-mark.component';

export type GuideTopic = 'channels' | 'invitations';
export type GuideTabId = 'join' | 'send' | 'telegram' | 'personal' | 'alerts';

interface GuideStepIcon {
  readonly mark: 'telegram' | 'icon';
  readonly icon: GenericIconName;
}

const STEP_ICONS: Record<GuideTabId, readonly GuideStepIcon[]> = {
  telegram: [
    { mark: 'telegram', icon: 'chat' },
    { mark: 'icon', icon: 'bot' },
    { mark: 'icon', icon: 'link' },
    { mark: 'icon', icon: 'users' },
  ],
  personal: [
    { mark: 'icon', icon: 'lock' },
    { mark: 'telegram', icon: 'chat' },
    { mark: 'icon', icon: 'check' },
  ],
  alerts: [
    { mark: 'icon', icon: 'bell' },
    { mark: 'icon', icon: 'check' },
    { mark: 'icon', icon: 'clock' },
  ],
  join: [
    { mark: 'icon', icon: 'inbox' },
    { mark: 'telegram', icon: 'chat' },
    { mark: 'icon', icon: 'lock' },
  ],
  send: [
    { mark: 'icon', icon: 'book' },
    { mark: 'icon', icon: 'link' },
    { mark: 'icon', icon: 'users' },
    { mark: 'icon', icon: 'lock' },
  ],
};

export interface GuideStepView {
  readonly titleKey: string;
  readonly descKey: string;
  readonly mark: GuideStepIcon['mark'];
  readonly icon: GenericIconName;
}

/**
 * The long instructions. Channel settings opens the channel guide. Invitations opens
 * the invitation guide. Professors and students each see only their own steps.
 */
@Component({
  selector: 'app-notification-guide-drawer',
  standalone: true,
  imports: [
    GenericButtonStyle,
    GenericIcon,
    GenericModal,
    OverlayFocusDirective,
    TelegramMarkComponent,
    TPipe,
  ],
  templateUrl: './notification-guide-drawer.component.html',
  styleUrl: './notification-guide-drawer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotificationGuideDrawerComponent {
  private readonly i18n = inject(I18nPort);

  readonly open = model(false);
  /** Course setup is for the professor. Students get the steps that match their screen. */
  readonly forProfessor = input(false);
  /** Channel settings and invitations do not share one guide. */
  readonly topic = input<GuideTopic>('channels');
  readonly closed = output<void>();
  private readonly requestedTab = signal<GuideTabId | null>(null);

  readonly titleText = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.topic() === 'invitations'
        ? 'notifications.guide.invitations.title'
        : 'notifications.guide.title',
    );
  });

  readonly subtitleText = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.topic() === 'invitations'
        ? 'notifications.guide.invitations.subtitle'
        : 'notifications.guide.subtitle',
    );
  });

  readonly audienceKey = computed(() => {
    if (this.topic() === 'invitations') {
      return this.forProfessor()
        ? 'notifications.guide.invitations.audienceProfessor'
        : 'notifications.guide.invitations.audienceStudent';
    }
    return this.forProfessor()
      ? 'notifications.guide.audienceProfessor'
      : 'notifications.guide.audienceStudentChannels';
  });

  readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    if (this.topic() === 'invitations') {
      return this.forProfessor()
        ? [{ id: 'send', label: this.i18n.t('notifications.guide.invitations.tabs.send') }]
        : [{ id: 'join', label: this.i18n.t('notifications.guide.tabs.join') }];
    }
    if (this.forProfessor()) {
      return [
        { id: 'telegram', label: this.i18n.t('notifications.guide.tabs.telegram') },
        { id: 'personal', label: this.i18n.t('notifications.guide.tabs.personal') },
        { id: 'alerts', label: this.i18n.t('notifications.guide.tabs.alerts') },
      ];
    }
    return [{ id: 'personal', label: this.i18n.t('notifications.guide.tabs.personal') }];
  });

  readonly activeTab = computed<GuideTabId>(() => {
    const allowed = this.tabs().map(tab => tab.id);
    const requested = this.requestedTab();
    if (requested && allowed.includes(requested)) return requested;
    const first = allowed[0];
    return isGuideTab(first) ? first : 'personal';
  });

  readonly steps = computed<readonly GuideStepView[]>(() => {
    const tab = this.activeTab();
    const icons = STEP_ICONS[tab];
    const prefix =
      tab === 'send' ? 'notifications.guide.invitations.send' : `notifications.guide.${tab}`;
    return icons.map((icon, index) => ({
      titleKey: `${prefix}.step${index + 1}Title`,
      descKey: `${prefix}.step${index + 1}Desc`,
      mark: icon.mark,
      icon: icon.icon,
    }));
  });

  readonly activeTabLabel = computed(() => {
    const tabId = this.activeTab();
    return this.tabs().find(tab => tab.id === tabId)?.label ?? tabId;
  });

  /** The stored titles start with "1. ". The number already lives in the step marker. */
  heading(key: string): string {
    this.i18n.lang();
    return this.i18n.t(key).replace(/^\d+\.\s*/, '');
  }

  tabIcon(id: string): GenericIconName {
    if (id === 'alerts') return 'bell';
    if (id === 'personal') return 'user';
    return 'users';
  }

  onTabChange(tab: string | GenericTabItem): void {
    const id = typeof tab === 'string' ? tab : tab.id;
    if (isGuideTab(id)) this.requestedTab.set(id);
  }

  handleClose(): void {
    this.open.set(false);
    this.closed.emit();
  }
}

function isGuideTab(id: string | undefined): id is GuideTabId {
  return (
    id === 'join' || id === 'send' || id === 'telegram' || id === 'personal' || id === 'alerts'
  );
}
