import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink } from '@angular/router';
import { filter, map } from 'rxjs';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericConfirmModal,
  GenericIcon,
  GenericPopover,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../i18n';
import { Role } from '../../models/auth.model';
import {
  scopeOrganizationPath,
  stripOrganizationRoutePrefix,
} from '../../organization/organization-route.util';
import { NoticeDotComponent } from '../../ui/notice-dot/notice-dot.component';
import { CountBubbleDirective } from '../../../shared/ui/count-bubble/count-bubble.directive';
import { HomeCoursePillComponent } from './home-course-pill/home-course-pill.component';
import { NotificationBellComponent } from '../../../features/notifications/ui/notification-bell/notification-bell.component';
import { AssistantKeyFacade } from '../../../features/profile/data-access/assistant-key.facade';
import { ChatPanelStateService } from '../../../features/chat/data-access/chat-panel-state.service';
import { ChatUnreadPollingService } from '../../../features/chat/data-access/chat-unread-polling.service';
import { ChatPanelPageComponent } from '../../../features/chat/pages/chat-panel-page/chat-panel-page.component';
import { AccountPreferencesComponent } from '../account-preferences/account-preferences.component';
import { CharacterModalComponent } from '../character-modal/character-modal.component';
import { CoursePillMenuComponent } from '../course-pill-menu/course-pill-menu.component';
import { CoursePickerComponent } from '../../../features/admin/ui/course-picker/course-picker.component';
import { AdminHomeCourseScopeService } from './admin-home-course-scope.service';
import { CHAT_ITEM, ROLES_WITH_CHAT } from '../navigation/navigation';
import { coursePlaceOf } from './student-course-pill/student-course-place';
import { StudentCoursePillComponent } from './student-course-pill/student-course-pill.component';
import { DesktopViewportService } from '../../services/desktop-viewport.service';
import { PermissionsService } from '../../services/permissions.service';
import { TokenStoreService } from '../../services/token-store.service';

/** Who is signed in, as the topbar shows it. */
export interface TopbarUser {
  readonly firstName: string;
  readonly lastName: string;
  readonly role: Role;
  readonly legajo?: string | null;
  /** Presigned photo url; the initials show when it is missing or no longer loads. */
  readonly avatarUrl?: string | null;
}

/**
 * Header actions of the shell (projected into `generic-app-shell`): chat,
 * notifications and the account menu with the appearance switches, language, terms and sign out.
 */
@Component({
  selector: 'app-topbar',
  standalone: true,
  imports: [
    RouterLink,
    HomeCoursePillComponent,
    ChatPanelPageComponent,
    CountBubbleDirective,
    GenericBadge,
    GenericButtonStyle,
    GenericConfirmModal,
    GenericIcon,
    GenericPopover,
    AccountPreferencesComponent,
    CharacterModalComponent,
    CoursePickerComponent,
    CoursePillMenuComponent,
    NotificationBellComponent,
    NoticeDotComponent,
    StudentCoursePillComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './topbar.component.html',
  styleUrl: './topbar.component.css',
  host: {
    '(document:click)': 'onDocumentClick($event)',
    '(document:keydown.escape)': 'closeMenu(true)',
  },
})
export class TopbarComponent {
  readonly user = input<TopbarUser | null>(null);
  readonly routePrefix = input('');
  readonly isPlatform = input(false);
  /** A newer terms version is waiting: dots on the account chip and on "My profile". */
  readonly termsPending = input(false);
  readonly signOut = output<void>();
  /** The photo url stopped loading (they expire), so the owner should fetch a fresh one. */
  readonly photoExpired = output<void>();

  private readonly account = viewChild.required<ElementRef<HTMLElement>>('account');
  private readonly trigger = viewChild.required<ElementRef<HTMLButtonElement>>('trigger');

  protected readonly chatPanel = inject(ChatPanelStateService);
  protected readonly adminHomeCourseScope = inject(AdminHomeCourseScopeService);
  /** Full-screen chat is portaled to the page, so the popover must not dismiss under it. */
  protected readonly chatExpanded = signal(false);
  private readonly injector = inject(Injector);
  private readonly tokenStore = inject(TokenStoreService);
  private chatPolling: ChatUnreadPollingService | null = null;
  private readonly router = inject(Router);
  private readonly permissions = inject(PermissionsService);
  private readonly assistantKey = inject(AssistantKeyFacade);
  protected readonly hasOrganizationContext = computed(() => {
    const organizationId = this.tokenStore.organizationId();
    return organizationId !== null && organizationId !== undefined;
  });
  protected readonly unreadTotal = computed(() =>
    this.hasChat() ? this.getChatPolling().total() : 0,
  );
  protected readonly unreadLabel = computed(() => {
    const total = this.unreadTotal();
    return total > 99 ? '99+' : String(total);
  });
  private readonly currentUrl = toSignal(
    this.router.events.pipe(
      filter((event): event is NavigationEnd => event instanceof NavigationEnd),
      map(event => event.urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );
  protected readonly chat = CHAT_ITEM;
  protected readonly hasChat = computed(() => {
    const role = this.user()?.role;
    return this.hasOrganizationContext() && role !== undefined && ROLES_WITH_CHAT.includes(role);
  });

  protected onChatOpenChange(open: boolean): void {
    if (open) {
      this.chatPanel.open();
      return;
    }
    this.chatPanel.close();
    this.chatExpanded.set(false);
  }

  constructor() {
    effect(() => {
      this.user();
      if (this.permissions.can('manageOwnAssistantKey')) this.assistantKey.ensureLoaded();
    });
    // The unread badge needs fresh counts only for the roles that have the chat, and only
    // those roles may have a chat notification opened in the panel.
    effect(() => {
      const hasChat = this.hasChat();
      this.chatPanel.setAvailable(hasChat);
      const polling = hasChat ? this.getChatPolling() : this.chatPolling;
      if (hasChat && polling?.sessionOpen()) {
        polling.start();
      } else {
        polling?.stop();
      }
    });

    // The full chat page replaces the floating panel, so the panel gets out of its way.
    effect(() => {
      const url = this.currentUrl();
      const path = stripOrganizationRoutePrefix(url.split(/[?#]/)[0] ?? '/');
      if (path === '/chat' || path.startsWith('/chat/')) {
        this.chatPanel.close();
      }
    });
  }

  protected readonly menuOpen = signal(false);
  /** Open while the rapid-access character editor modal is displayed. */
  protected readonly characterModalOpen = signal(false);
  /** Open while the user confirms signing out from the account menu. */
  protected readonly signOutConfirmOpen = signal(false);

  protected readonly fullName = computed(() => {
    const user = this.user();
    return user ? `${user.firstName} ${user.lastName}`.trim() : '';
  });

  protected readonly initials = computed(() => {
    const user = this.user();
    if (!user) return '';
    return `${user.firstName.charAt(0)}${user.lastName.charAt(0)}`.toUpperCase();
  });

  private readonly failedPhoto = signal<string | null>(null);
  private photoRetried = false;

  /** The photo to show: none when the user has no photo or this url already failed to load. */
  protected readonly photoUrl = computed(() => {
    const url = this.user()?.avatarUrl ?? null;
    return url && url !== this.failedPhoto() ? url : null;
  });

  protected readonly isStudent = computed(() => this.user()?.role === 'STUDENT');
  /** The course pill is the student's course picker in the store and the backpack only. */
  protected readonly showCoursePill = computed(
    () => this.isStudent() && coursePlaceOf(this.currentUrl()) !== null,
  );
  /** Rapid character customization shortcut for teachers. */
  protected readonly canEditCharacter = computed(() => this.user()?.role === 'PROFESSOR');
  /** The student edits the character in the harbor, which only opens on a desktop. */
  protected readonly canOpenHarbor = inject(DesktopViewportService).isDesktop;
  /**
   * The fullscreen harbor destroys this layout. Carry the origin in the link itself so a reload
   * still returns to the same organization, course, filters and fragment rather than router history.
   */
  protected readonly characterQueryParams = computed(() => ({
    editor: true,
    returnUrl: this.currentUrl(),
  }));

  /** "Mis keys de IA": only the roles llm-service lets manage personal keys. */
  protected readonly managesAiKeys = computed(() => {
    this.user();
    return this.permissions.can('managePersonalAiKeys');
  });

  /** "Mi key de IA": the student's own assistant key (BYOK), also the gate of its route. */
  protected readonly managesOwnAssistantKey = computed(() => {
    this.user();
    return (
      this.permissions.can('manageOwnAssistantKey') && this.assistantKey.status() !== 'unavailable'
    );
  });

  /** "Mis credenciales de Git": the read capability that also gates the profile route. */
  protected readonly viewsGitCredentials = computed(() => {
    this.user();
    return this.permissions.can('viewPersonalGitCredentials');
  });

  protected readonly legajo = computed(() => this.user()?.legajo ?? null);

  protected readonly roleKey = computed(() =>
    this.isPlatform() || this.tokenStore.organizationId() === null
      ? 'organization.platform.navigation.label'
      : `navbar.roles.${this.user()?.role ?? 'STUDENT'}`,
  );

  private getChatPolling(): ChatUnreadPollingService {
    return (this.chatPolling ??= this.injector.get(ChatUnreadPollingService));
  }

  protected scopePath(path: string): string {
    return scopeOrganizationPath(this.routePrefix(), path);
  }

  /** Platform accounts have no organization prefix; their profile lives beneath `/platform`. */
  protected readonly profilePath = computed(() =>
    this.isPlatform() || this.tokenStore.organizationId() === null
      ? '/platform/profile'
      : this.scopePath('/profile'),
  );

  protected openCharacterModal(): void {
    this.closeMenu();
    this.characterModalOpen.set(true);
  }

  protected toggleMenu(): void {
    this.menuOpen.update(open => !open);
  }

  /** Closes the menu; with `restoreFocus`, focus goes back to the button that opened it. */
  closeMenu(restoreFocus = false): void {
    if (!this.menuOpen()) return;
    this.menuOpen.set(false);
    if (restoreFocus) this.trigger().nativeElement.focus();
  }

  onDocumentClick(event: Event): void {
    if (!this.account().nativeElement.contains(event.target as Node)) this.closeMenu();
  }

  /** Falls back to the initials, and asks once for a fresh url in case this one expired. */
  protected onPhotoError(): void {
    this.failedPhoto.set(this.user()?.avatarUrl ?? null);
    if (this.photoRetried) return;
    this.photoRetried = true;
    this.photoExpired.emit();
  }

  protected onPhotoLoad(): void {
    this.photoRetried = false;
  }

  /** Closes the menu and asks before ending the session; `signOut` goes out on confirm. */
  protected onSignOut(): void {
    this.closeMenu();
    this.signOutConfirmOpen.set(true);
  }
}
