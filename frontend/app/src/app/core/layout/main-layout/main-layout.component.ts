import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  computed,
  effect,
  inject,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Params, Router, RouterLink, RouterOutlet } from '@angular/router';

import { filter, fromEvent } from 'rxjs';

import {
  GenericAppShell,
  GenericCallout,
  GenericShellItem,
  GenericShellItemIcon,
} from '@2026-p4-fe/ui';

import { environment } from '../../../../environments/environment';

import { MARKET_FIXED_VIEWPORT_QUERY } from '../market-viewport.constants';
import { signOutLoginPath } from '../../auth/auth-navigation.util';
import { AuthService } from '../../auth/auth.service';
import { BackLinkComponent } from '../../../shared/ui/back-link/back-link.component';
import { TermsNoticeSyncService } from '../../../features/auth/data-access/terms-notice-sync.service';
import { valueOr } from '../../http';
import { AccountingService } from '../../../features/accounting/data-access/accounting.service';
import { MarketReturnService } from '../../../features/marketplace/data-access/market-return.service';
import { CohortContextFacade } from '../../../features/courses/data-access/cohort-context.facade';
import { cohortDisplayName } from '../../../features/courses/data-access/cohort-settings.models';
import { AgentChatBubbleService } from '../../../features/courses/ui/course-agent-chat/agent-chat-bubble.service';
import { HelpAssistantComponent } from '../../../features/help/pages/help-assistant/help-assistant.component';
import { NotificationsService } from '../../../features/notifications/data-access/services/notifications.service';
import { BadgeAwardCelebrationHostComponent } from '../../../features/roadmap/ui/badge-award-celebration-host/badge-award-celebration-host.component';
import { I18nPort, TPipe } from '../../i18n';
import { OrganizationContextService } from '../../organization/organization-context.service';
import { organizationBrandName } from '../../organization/organization.models';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
  stripOrganizationRoutePrefix,
} from '../../organization/organization-route.util';
import { PermissionsService } from '../../services/permissions.service';
import { TokenStoreService } from '../../services/token-store.service';
import { BottomNavComponent } from '../bottom-nav/bottom-nav.component';
import { NavIconSpriteComponent } from '../nav-icon-sprite/nav-icon-sprite.component';
import {
  injectCurrentUrl,
  isNavItemActive,
  NavItem,
  navigationForRole,
  navItemLink,
  platformNavigation,
  primaryRole,
} from '../navigation/navigation';
import { OrganizationBrandComponent } from '../organization-brand/organization-brand.component';
import { BreadcrumbService } from '../breadcrumb/breadcrumb.service';
import { NavigationHistoryService } from '../navigation/navigation-history.service';
import { returnDestinationLabelKey } from '../navigation/return-destination.util';
import { ShellCrumbsComponent } from '../shell-crumbs/shell-crumbs.component';
import { TopbarComponent, TopbarUser } from '../topbar/topbar.component';

/** Help lives at the bottom of the rail, outside the role's navigation. */
const HELP_ITEM: NavItem = { path: '/help', labelKey: 'helpCenter.title', icon: 'help' };

/**
 * Path of an app URL, without its query and its fragment: the part that names the screen.
 *
 * Two navigations that keep it are the same screen (a search or a filter written to the URL), not
 * a new one to start at.
 *
 * @param url URL of the navigation, query and fragment included.
 * @returns the path, as the router matched it.
 */
function pathOf(url: string): string {
  return url.split('?')[0].split('#')[0];
}

/**
 * Shell for every authenticated route, built on the kit's `generic-app-shell`: a rail with the
 * destinations of the role (it unfolds into a floating panel), a header with chat, notifications
 * and the avatar that opens the account menu, and the rounded content panel with the breadcrumb line and
 * the active feature. On small screens the bottom tab bar still carries the navigation.
 */
@Component({
  selector: 'app-main-layout',
  host: {
    '[style.--shell-side-panel-width]': "panelWidthPercent() + 'vw'",
  },
  standalone: true,
  imports: [
    RouterLink,
    RouterOutlet,
    BackLinkComponent,
    GenericAppShell,
    GenericShellItemIcon,
    GenericCallout,
    TPipe,
    NavIconSpriteComponent,
    OrganizationBrandComponent,
    ShellCrumbsComponent,
    TopbarComponent,
    BottomNavComponent,
    BadgeAwardCelebrationHostComponent,
    HelpAssistantComponent,
  ],
  template: `
    <a class="skip-link" href="#main" (click)="skipToMain($event)">
      {{ 'navbar.skipToContent' | t }}
    </a>
    <app-nav-icon-sprite />

    <div
      class="shell"
      [class.is-scrolled]="isScrolled()"
      [class.market-fixed-viewport]="marketFixedViewport() && !courseMarketRoute()"
    >
      <generic-app-shell
        [items]="railItems()"
        [secondaryItems]="railSecondaryItems()"
        [activeId]="activeId()"
        [(expanded)]="railExpanded"
        [nativeNavigation]="false"
        [navLabel]="'navbar.mainNav' | t"
        [expandLabel]="'navbar.sidebar.expand' | t"
        [collapseLabel]="'navbar.sidebar.collapse' | t"
        (itemSelected)="openItem($event)"
      >
        <!-- Rail items use the shell's own line glyphs (nav-icon-sprite), as the bottom nav does. -->
        <ng-template genericShellItemIcon let-item>
          <svg class="tpi-icon" width="20" height="20" focusable="false">
            <use [attr.href]="'#nav-' + item.icon" />
          </svg>
        </ng-template>
        @if (organizationRoutePrefix()) {
          <app-organization-brand
            shellBrand
            [homePath]="homePath()"
            [customBrand]="true"
            [organizationName]="brandName()"
            [organizationLogoUrl]="brandLogoUrl()"
          />
        } @else if (isPlatform()) {
          <a
            shellBrand
            [routerLink]="homePath()"
            [attr.aria-label]="'organization.platform.navigation.brand' | t"
          >
            <img src="assets/favicon.svg" width="24" height="24" alt="" />
          </a>
        } @else if (logoEnabled) {
          <app-organization-brand shellBrand [homePath]="homePath()" />
        } @else {
          <a shellBrand [routerLink]="homePath()" [attr.aria-label]="'navbar.home' | t">
            {{ brandName() || ('organization.platform.navigation.brand' | t) }}
          </a>
        }
        <app-topbar
          shellActions
          [user]="user()"
          [routePrefix]="organizationRoutePrefix()"
          [isPlatform]="isPlatform()"
          [termsPending]="termsPending()"
          (signOut)="signOut()"
          (photoExpired)="refreshAvatar()"
        />
        <!-- The topbar already carries the account menu; this empty slot keeps the kit's default
             account button out. TODO(ui-kit#499): an input to hide it. -->
        <span shellAccount hidden></span>

        <div class="shell-body" #shellBody>
          <app-shell-crumbs
            [homePath]="homePath()"
            [routePrefix]="organizationRoutePrefix()"
            [showHome]="!isPlatform() && !isStudentShell()"
          />
          @if (showOrganizationSessionNotice()) {
            <generic-callout
              class="organization-session-notice"
              tone="warning"
              [title]="'organization.sessionMismatch.title' | t"
            >
              {{ 'organization.sessionMismatch.description' | t }}
            </generic-callout>
          }
          <main id="main" class="content" tabindex="-1" #main>
            @if (backOrigin(); as origin) {
              <app-back-link
                class="shell-back-link"
                [to]="origin.path"
                [queryParams]="origin.queryParams"
                [fragment]="origin.fragment"
                [label]="origin.fullLabel"
              />
            }
            <router-outlet />
          </main>
          @if (!isPlatform() && !agentBubbleShown()) {
            <!-- Not on screen when the shell paints: its code arrives once the browser is idle. -->
            @defer (on idle) {
              <app-help-assistant />
            }
          }
        </div>
      </generic-app-shell>
      <div
        class="shell-panel-resize"
        role="separator"
        tabindex="0"
        aria-orientation="vertical"
        aria-controls="shell-side-panel"
        [attr.aria-label]="'navbar.panel.resize' | t"
        [attr.aria-valuenow]="panelWidthPercent()"
        aria-valuemin="28"
        aria-valuemax="58"
        [attr.aria-valuetext]="'navbar.panel.width' | t: { percent: panelWidthPercent() }"
        aria-describedby="shell-panel-resize-help"
        (pointerdown)="startPanelResize($event)"
        (pointermove)="movePanelResize($event)"
        (pointerup)="stopPanelResize($event)"
        (pointercancel)="stopPanelResize($event)"
        (lostpointercapture)="resizing = false"
        (keydown)="onPanelResizeKeydown($event)"
      ></div>
      <!-- The keyboard help is read with the separator instead of living in a native title. -->
      <span id="shell-panel-resize-help" class="tpi-sr-only shell-panel-resize-help">
        {{ 'navbar.panel.resizeHelp' | t }}
      </span>
    </div>

    <app-bottom-nav
      [items]="navigation().primary"
      [secondary]="navigation().secondary"
      [routePrefix]="organizationRoutePrefix()"
    />
    <!-- Celebrations happen after an attempt, never at load: the host arrives when idle. -->
    @defer (on idle) {
      <app-badge-award-celebration-host />
    }
  `,
  styles: [
    `
      :host {
        /* Height of the kit header; pages that lock to the viewport subtract it. */
        --shell-header-height: 3.5rem;
        /* Width the rail takes beside the content (it unfolds above the content, never pushes it). */
        --shell-rail-width: 96px;
        /* Gap between the top-level blocks of a page (the Ranking margins); pages inherit it. */
        --page-gap: 1.25rem;
        display: block;
        height: 100dvh;
        /* The kit panel scrolls but is not positioned, so an absolute element of the page (a
           screen-reader-only status near the end) takes the shell as its box and is not clipped
           by the panel: it stretched the document and the whole shell scrolled away. The shell
           is the only scroller, so nothing past the viewport is shown. */
        overflow: hidden;
        background-color: var(--bg-app);
      }

      .shell {
        height: 100%;
      }

      /*
       * The separator's keyboard help is visually hidden. Left at its static place, under the
       * full-height shell, it would make the document a pixel taller than the viewport.
       */
      .shell-panel-resize-help {
        top: 0;
      }

      /* The kit's content panel is the scroll container: this column fills it. */
      .shell-body {
        display: flex;
        flex-direction: column;
        min-height: 100%;
      }

      /* Sticky top header bar over the scroll container: transparent at scroll=0 (clean like Figma),
         fades in a blurred translucent surface on scroll so actions never collide with content. */
      .shell:not(
          :has([data-shell-mode='fullbleed'], [data-shell-fullbleed], [data-editor-viewport])
        )
        .shell-body
        > app-shell-crumbs {
        position: sticky;
        top: 0;
        z-index: 30;
        display: flex;
        align-items: center;
        min-height: var(--shell-header-height);
        padding-right: 12rem;
        background: transparent;
        border-bottom: var(--border-width) solid transparent;
        transition:
          background-color 180ms var(--ease-out),
          border-color 180ms var(--ease-out),
          backdrop-filter 180ms var(--ease-out);
      }

      .shell.is-scrolled:not(
          :has([data-shell-mode='fullbleed'], [data-shell-fullbleed], [data-editor-viewport])
        )
        .shell-body
        > app-shell-crumbs {
        background: color-mix(in srgb, var(--bg-surface) 84%, transparent);
        backdrop-filter: blur(10px);
        border-bottom-color: var(--border-subtle);
      }

      @media (prefers-reduced-motion: reduce) {
        .shell-body > app-shell-crumbs {
          transition: none;
        }
      }

      .shell-back-link {
        display: block;
        margin-bottom: var(--space-3);
      }

      .shell:has([data-shell-mode='fullbleed'], [data-shell-fullbleed], [data-editor-viewport])
        .shell-back-link {
        display: none;
      }

      /* Routed inspectors opt in to a reserved column without blocking the shell. */
      @media (width > 68rem) {
        .shell:has([data-shell-panel='right']) .content {
          width: calc(100% - var(--shell-side-panel-width));
          max-width: none;
          margin-inline: 0;
        }
        .shell:has([data-shell-panel='right']) .shell-panel-resize {
          display: block;
        }
      }

      .shell:has([data-shell-mode='fullbleed'], [data-shell-fullbleed], [data-editor-viewport])
        .shell-body {
        display: flex;
        flex-direction: column;
        height: 100%;
        min-height: 0;
        overflow: hidden;
      }

      .shell:has([data-shell-mode='fullbleed'], [data-shell-fullbleed]) .content {
        flex: 1;
        min-height: 0;
        max-width: none;
        margin: 0;
        padding: 0;
        display: flex;
        flex-direction: column;
        overflow: hidden;
      }

      /* Keep the fullbleed scene below a solid header-height strip so topbar controls never float over the sky. */
      .shell:has([data-shell-mode='fullbleed'], [data-shell-fullbleed])
        .shell-body
        > app-shell-crumbs {
        flex: 0 0 auto;
        display: flex;
        align-items: center;
        min-height: var(--shell-header-height);
        border-bottom: var(--border-width) solid var(--border-subtle);
      }

      /* The worlds map is full-bleed, so the floating kit header would sit over the map.
         The breadcrumb row grows to the header's height and keeps its own background behind chat,
         bell and avatar (the room on the right is theirs); the map starts below it. */
      .shell:has([data-worlds-header]) .shell-body > app-shell-crumbs {
        flex: 0 0 auto;
        display: flex;
        align-items: center;
        min-height: var(--shell-header-height);
        padding-right: 12rem;
      }

      .shell-panel-resize {
        display: none;
        position: fixed;
        inset-block: var(--shell-header-height) 0;
        inset-inline-end: calc(var(--shell-side-panel-width) - 0.75rem);
        width: 1.5rem;
        z-index: 101;
        cursor: col-resize;
        touch-action: none;
      }
      .shell-panel-resize::after {
        content: '';
        position: absolute;
        inset: 40% 0.625rem;
        border-radius: var(--radius-control);
        background: var(--tpi-border);
      }
      .shell-panel-resize:hover::after,
      .shell-panel-resize:focus-visible::after {
        background: var(--tpi-primary);
      }
      .shell-panel-resize:focus-visible {
        outline: 2px solid var(--tpi-primary);
        outline-offset: -2px;
      }

      .content {
        flex: 1;
        width: 100%;
        min-width: 0;
        padding: var(--shell-pad-top) var(--shell-pad-inline) var(--shell-pad-bottom);
      }

      /* Avoid duplicate back links when the active page already renders its own: app-page and
         the standalone links draw a back-link element, generic-page-header draws an anchor, the
         attempt review screens (practical and theoretical) draw an arrow of their own, and a page
         with its own way back in a toolbar marks it with data-own-back. */
      .content:has(
          router-outlet ~ * app-back-link,
          router-outlet ~ * generic-back-link,
          router-outlet ~ * generic-page-header a.back,
          router-outlet ~ * a[data-testid='review-back'],
          router-outlet ~ * a[data-own-back]
        )
        .shell-back-link {
        display: none;
      }

      /* Challenge authoring uses the available viewport instead of the shell's reading width. */
      .content:has(app-challenge-create-page) {
        max-width: none;
        margin-inline: 0;
        display: flex;
        flex-direction: column;
        min-height: calc(
          100dvh - var(--shell-header-height) - var(--shell-pad-top) - var(--shell-pad-bottom)
        );
      }

      .content:has(app-challenge-create-page) > app-challenge-create-page {
        flex: 1;
        min-height: 0;
      }

      /* The review of an attempt and its evidence (process, panels side by side, the chart of the code)
         read better wider than the reading width: most of the screen, never narrower than the usual
         width. The whole review takes it, so the width does not jump when the telemetry opens. */
      .content:has(app-practical-review-page),
      .content:has(app-evidence-panel-page) {
        max-width: max(1600px, 92%);
      }

      /* The node's challenge wizard is challenge authoring too: the same width, so its cards and its
         bar of actions run to the edges. Only the width: the wizard manages its own height. */
      .content:has(app-challenge-node-create-page),
      .content:has(app-resource-wizard-page) {
        max-width: none;
        margin-inline: 0;
      }

      .content:has([data-editor-viewport]) {
        max-width: none;
        margin-inline: 0;
        display: flex;
        flex-direction: column;
        min-height: calc(
          100dvh - var(--shell-header-height) - var(--shell-pad-top) - var(--shell-pad-bottom)
        );
      }

      @media (width <= 70rem), (height <= 44rem) {
        .shell:has([data-editor-viewport]) .shell-body {
          height: auto;
          min-height: 100%;
          overflow: visible;
        }
      }

      .content:focus {
        outline: none;
      }

      .skip-link {
        position: absolute;
        top: 8px;
        left: 8px;
        z-index: 100;
        padding: 8px 14px;
        border-radius: var(--radius-control);
        background: var(--accent-primary-fill);
        color: var(--on-accent-primary);
        font-weight: 700;
        text-decoration: none;
        transform: translateY(-200%);
      }

      .skip-link:focus-visible {
        transform: none;
      }

      /* Shell breakpoint. The mobile --shell-pad-* values in src/styles.css use the same 820px:
         change both. */
      @media (width <= 820px) {
        .shell:has([data-shell-mode='fullbleed'], [data-shell-fullbleed]) .content {
          padding: 0;
        }
      }

      .shell.market-fixed-viewport:has([data-market-viewport]) .shell-body {
        height: 100%;
        min-height: 0;
        overflow: hidden;
      }
      .shell.market-fixed-viewport:has([data-market-viewport]) .content {
        display: flex;
        flex-direction: column;
        min-height: 0;
        padding: var(--space-4) var(--space-5);
        overflow: hidden;
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MainLayoutComponent {
  private readonly authService = inject(AuthService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly permissions = inject(PermissionsService);
  private readonly termsSync = inject(TermsNoticeSyncService);
  private readonly organizationContext = inject(OrganizationContextService);
  private readonly notifications = inject(NotificationsService);
  private readonly cohortContext = inject(CohortContextFacade);
  private readonly accounting = inject(AccountingService);
  private readonly marketReturn = inject(MarketReturnService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly agentBubble = inject(AgentChatBubbleService);
  private readonly breadcrumb = inject(BreadcrumbService);

  /** The course agent's bubble is on screen: the help assistant waits so both never overlap. */
  protected readonly agentBubbleShown = computed(
    () => this.agentBubble.available() && !this.agentBubble.hidden(),
  );
  private readonly main = viewChild.required<ElementRef<HTMLElement>>('main');
  private readonly shellBody = viewChild<ElementRef<HTMLElement>>('shellBody');
  private readonly destroyRef = inject(DestroyRef);
  protected readonly isScrolled = signal(false);
  protected readonly panelWidthPercent = signal(36);
  protected readonly marketFixedViewport = signal(false);
  private readonly currentUrl = injectCurrentUrl();
  /** Embedded market pages scroll with the course instead of locking the shell's height. */
  protected readonly courseMarketRoute = computed(() =>
    /^\/courses\/[^/]+\/market(?:\/|$)/.test(stripOrganizationRoutePrefix(this.currentUrl())),
  );
  protected readonly isPlatform = computed(() => this.tokenStore.organizationId() === null);
  /**
   * The course on screen: the segment after `/courses/` once the course layout confirmed it loaded
   * that cohort (`/courses/surveys` and the menu shortcuts never match). The sidebar then links its
   * sections straight to this course instead of going through the last-course shortcut.
   */
  protected readonly currentCourseId = computed(() => {
    const id = /^\/courses\/([^/?#]+)/.exec(stripOrganizationRoutePrefix(this.currentUrl()))?.[1];
    return id && this.cohortContext.cohort()?.id === id ? id : null;
  });
  protected readonly organizationRoutePrefix = computed(() =>
    organizationPathPrefix(this.currentUrl()),
  );

  /** Navigation stack of visited routes so Back always returns to the real origin. */
  private readonly navigationHistory = inject(NavigationHistoryService);
  private readonly navHistory = this.navigationHistory.entries;

  /**
   * Top-level sidebar destinations (except Home itself) and their primary tabs all go back one
   * level to the role's home (`← Volver al inicio`). Deeper detail views return to their origin.
   */
  private goesBackToHome(cleanPath: string, trailLength: number): boolean {
    const homeClean = stripOrganizationRoutePrefix(this.homePath());
    if (cleanPath === homeClean) return false;
    if (/^\/roadmap\/(?:badges|play|student\/play)(?:\/|$)/.test(cleanPath)) return false;
    if (trailLength <= 1) return true;
    const marketTab = '(?:store|catalog|showcase|chests|auctions|goals|inventory|movements|course)';
    return (
      new RegExp(
        `^/courses/[^/]+/(general|progress(?:/(?:attempts|attendance(?:/ranking)?|wellbeing))?|ranking|community|market(?:/${marketTab})?|inventory(?:/equipment)?|notebook|my-ai-credits|dashboard|teacher-panel|participants|attendance|grades|submissions|ai-consumption(?:/[^/]+)?)/?$`,
      ).test(cleanPath) ||
      new RegExp(`^/marketplace(?:/${marketTab})?/?$`).test(cleanPath) ||
      /^\/accounting(?:\/[^/]+)?\/?$/.test(cleanPath) ||
      /^\/admin\/.+/.test(cleanPath) ||
      /^\/help\/?$/.test(cleanPath)
    );
  }

  private courseNameFor(courseId: string): string | null {
    const cohort = this.cohortContext.cohort();
    if (cohort?.id === courseId) return cohortDisplayName(cohort);
    const entry = valueOr(this.accounting.userAccounting, undefined)?.courses.find(
      c => c.courseId === courseId,
    );
    const name = entry?.courseName.trim();
    if (!name) return null;
    return name;
  }

  private labelForReturnPath(cleanPath: string): string | null {
    const key = returnDestinationLabelKey(cleanPath);
    return key ? this.i18n.t(key) : null;
  }

  private toBackOrigin(
    fullLabel: string,
    url: string,
  ): { fullLabel: string; path: string; queryParams: Params | null; fragment?: string } {
    const tree = this.router.parseUrl(url);
    const [path] = url.split(/[?#]/, 1);
    const hasQuery = Object.keys(tree.queryParams).length > 0;
    return {
      fullLabel,
      path,
      queryParams: hasQuery ? tree.queryParams : null,
      fragment: tree.fragment ?? undefined,
    };
  }

  /** Previous route (or role home on top-level sidebar sections/tabs), shown across levels. */
  protected readonly backOrigin = computed(() => {
    const trail = this.breadcrumb.trail();
    const rawUrl = this.currentUrl();
    const [rawPath, rawQuery = ''] = rawUrl.split('?');
    const currentClean = stripOrganizationRoutePrefix(rawPath.split('#', 1)[0]);
    const params = new URLSearchParams(rawQuery.split('#', 1)[0]);
    if (currentClean === '/help' && params.has('article')) {
      const helpUrl = scopeOrganizationPath(this.organizationRoutePrefix(), '/help');
      return this.toBackOrigin(this.i18n.t('helpCenter.back'), helpUrl);
    }
    if (this.goesBackToHome(currentClean, trail.length)) {
      // A market opened from the roadmap shows its own "back to the roadmap" link instead.
      // Router segments are decoded, like the course id MarketReturnService stores.
      const [feature, courseId, scope] =
        this.router.parseUrl(currentClean).root.children['primary']?.segments.map(s => s.path) ??
        [];
      if (feature === 'courses' && scope === 'market' && this.marketReturn.returnUrlFor(courseId)) {
        return null;
      }
      const home = this.homePath();
      return this.toBackOrigin(this.i18n.t('courses.layout.backToHome'), home);
    }
    const isCourseRoadmap = /^\/roadmap\/(?:badges|play|student\/play)(?:\/|$)/.test(currentClean);
    const sectionTitle = params.get('sectionTitle')?.trim().slice(0, 80);
    const returnUrl = this.navigationHistory.explicitReturnUrl();
    const history = this.navHistory();
    if (returnUrl) {
      const returnClean = stripOrganizationRoutePrefix(returnUrl.split(/[?#]/, 1)[0]);
      const returnCourseId = /^\/courses\/([^/]+)/.exec(returnClean)?.[1];
      const courseTarget = returnCourseId ? this.courseNameFor(returnCourseId) : null;
      let fullLabel: string;
      if (sectionTitle) {
        fullLabel = this.i18n.t('navbar.backTo', { target: sectionTitle });
      } else if (/^\/courses\/[^/]+\/general\/?$/.test(returnClean)) {
        fullLabel = courseTarget
          ? this.i18n.t('navbar.backTo', { target: courseTarget })
          : this.i18n.t('courses.preview.back');
      } else {
        const matchedHistory = [...history]
          .reverse()
          .find(entry => stripOrganizationRoutePrefix(entry.url) === returnClean);
        const matchedCrumb = trail
          .slice(0, -1)
          .reverse()
          .find(crumb => crumb.path && stripOrganizationRoutePrefix(crumb.path) === returnClean);
        const targetLabel = [
          matchedHistory?.label,
          matchedCrumb?.label,
          this.labelForReturnPath(returnClean),
        ].find(label => typeof label === 'string' && label.length > 0);
        fullLabel = targetLabel
          ? this.i18n.t('navbar.backTo', { target: targetLabel })
          : this.i18n.t('common.actions.back');
      }
      return this.toBackOrigin(fullLabel, returnUrl);
    }
    if (trail.length <= 1 && !isCourseRoadmap) return null;
    if ((this.navigationHistory.isChallengeScreen() || isCourseRoadmap) && history.length > 0) {
      const prev = history[history.length - 1];
      const prevClean = stripOrganizationRoutePrefix(prev.url.split(/[?#]/, 1)[0]);
      const prevCourseId = /^\/courses\/([^/]+)/.exec(prevClean)?.[1];
      const courseTarget = prevCourseId ? this.courseNameFor(prevCourseId) : null;
      let fullLabel = this.i18n.t('navbar.backTo', { target: prev.label });
      if (/^\/courses\/[^/]+\/general\/?$/.test(prevClean)) {
        fullLabel = courseTarget
          ? this.i18n.t('navbar.backTo', { target: courseTarget })
          : this.i18n.t('courses.preview.back');
      } else if (isCourseRoadmap && courseTarget) {
        fullLabel = this.i18n.t('navbar.backTo', { target: courseTarget });
      }
      return this.toBackOrigin(fullLabel, prev.url);
    }
    const roadmapCourseId = /^\/roadmap\/(?:badges|play)\/([^/]+)/.exec(currentClean)?.[1];
    if (roadmapCourseId) {
      const courseUrl = scopeOrganizationPath(
        this.organizationRoutePrefix(),
        `/courses/${roadmapCourseId}`,
      );
      const courseTarget = this.courseNameFor(roadmapCourseId);
      return this.toBackOrigin(
        courseTarget
          ? this.i18n.t('navbar.backTo', { target: courseTarget })
          : this.i18n.t('courses.preview.back'),
        courseUrl,
      );
    }
    const prefix = this.organizationRoutePrefix();
    const generalLabel = this.i18n.t('courses.nav.general');
    for (let i = trail.length - 2; i >= 0; i--) {
      const crumb = trail[i];
      if (!crumb.path) continue;
      const scoped = scopeOrganizationPath(prefix, crumb.path);
      const cleanCrumb = stripOrganizationRoutePrefix(scoped.split(/[?#]/, 1)[0]);
      if (cleanCrumb !== currentClean) {
        const generalCourseId = /^\/courses\/([^/]+)\/general\/?$/.exec(cleanCrumb)?.[1];
        let fullLabel: string;
        if (generalCourseId) {
          const courseTarget =
            (crumb.label && crumb.label !== generalLabel ? crumb.label : null) ??
            this.courseNameFor(generalCourseId);
          fullLabel = courseTarget
            ? this.i18n.t('navbar.backTo', { target: courseTarget })
            : this.i18n.t('courses.preview.back');
        } else {
          fullLabel = this.i18n.t('navbar.backTo', { target: crumb.label });
        }
        return this.toBackOrigin(fullLabel, scoped);
      }
    }
    return null;
  });
  protected readonly showOrganizationSessionNotice = computed(
    () =>
      this.router.parseUrl(this.currentUrl()).queryParams['notice'] ===
      'organization-session-mismatch',
  );
  protected readonly brandName = computed(() =>
    this.organizationRoutePrefix()
      ? organizationBrandName(this.organizationContext.organization())
      : '',
  );
  protected readonly brandLogoUrl = computed(() =>
    this.isPlatform() || !this.organizationRoutePrefix()
      ? null
      : (this.organizationContext.organization()?.logoUrl ?? null),
  );
  /** A newer terms version is waiting: the account menu points the user to the profile. */
  protected readonly termsPending = this.tokenStore.termsNoticePending;
  protected resizing = false;
  /** The rail is unfolded into the floating panel. */
  protected readonly railExpanded = signal(false);
  /** The organization logo replaces the text brand only when its flag is on (SYS-07). */
  protected readonly logoEnabled = environment.organizationLogoEnabled;

  protected startPanelResize(event: PointerEvent): void {
    if (event.button !== 0) return;
    event.preventDefault();
    this.resizing = true;
    const handle = event.currentTarget as HTMLElement;
    handle.focus({ preventScroll: true });
    handle.setPointerCapture(event.pointerId);
  }

  protected movePanelResize(event: PointerEvent): void {
    if (!this.resizing) return;
    this.panelWidthPercent.set(
      Math.round(
        Math.max(28, Math.min(58, ((window.innerWidth - event.clientX) / window.innerWidth) * 100)),
      ),
    );
  }

  protected stopPanelResize(event: PointerEvent): void {
    this.resizing = false;
    const handle = event.currentTarget as HTMLElement;
    if (handle.hasPointerCapture(event.pointerId)) handle.releasePointerCapture(event.pointerId);
  }

  protected onPanelResizeKeydown(event: KeyboardEvent): void {
    const widths: Record<string, number> = {
      ArrowLeft: this.panelWidthPercent() + 2,
      ArrowRight: this.panelWidthPercent() - 2,
      Home: 28,
      End: 58,
    };
    if (!(event.key in widths)) return;
    event.preventDefault();
    this.panelWidthPercent.set(Math.max(28, Math.min(58, widths[event.key])));
  }

  /** The session gets its regular destinations and every Backoffice group its permissions allow. */
  protected readonly navigation = computed(() => {
    if (this.isPlatform()) {
      return platformNavigation(capability => this.permissions.can(capability));
    }
    const role = primaryRole(this.tokenStore.roles());
    return navigationForRole(role, capability => this.permissions.can(capability));
  });

  /** The shell shows the student's navigation (its most privileged role is STUDENT). */
  protected readonly isStudentShell = computed(
    () => !this.isPlatform() && primaryRole(this.tokenStore.roles()) === 'STUDENT',
  );

  /** Help sits at the bottom of the rail for organization sessions. */
  private readonly secondaryNavItems = computed<readonly NavItem[]>(() => [
    ...this.navigation().secondary,
    ...(this.isPlatform() ? [] : [HELP_ITEM]),
  ]);

  /** The destination on screen, by path: the first item that owns the current route. */
  protected readonly activeId = computed(() => {
    const url = this.currentUrl();
    const all = [...this.navigation().primary, ...this.secondaryNavItems()];
    return all.find(item => isNavItemActive(item, url))?.path ?? null;
  });

  protected readonly railItems = computed(() =>
    this.navigation().primary.map(item => this.toShellItem(item)),
  );
  protected readonly railSecondaryItems = computed(() =>
    this.secondaryNavItems().map(item => this.toShellItem(item)),
  );

  private toShellItem(item: NavItem): GenericShellItem {
    return {
      id: item.path,
      label: this.i18n.t(item.labelKey),
      icon: item.icon,
      href: scopeOrganizationPath(
        this.organizationRoutePrefix(),
        navItemLink(item, this.currentCourseId()),
      ),
    };
  }

  /** The kit prevents the native navigation, so the router keeps it a single-page one. */
  protected openItem(item: GenericShellItem): void {
    if (item.href) void this.router.navigateByUrl(item.href);
  }

  protected readonly homePath = computed(() => {
    const path =
      this.navigation().primary[0]?.path ?? (this.isPlatform() ? '/platform' : '/dashboard');
    return scopeOrganizationPath(this.organizationRoutePrefix(), path);
  });

  protected readonly user = computed<TopbarUser | null>(() => {
    const current = this.authService.currentUser();
    if (!current) return null;
    return {
      firstName: current.firstName,
      lastName: current.lastName,
      legajo: current.legajo ?? null,
      avatarUrl: current.avatarUrl ?? null,
      role: primaryRole(this.tokenStore.roles()),
    };
  });

  constructor() {
    effect(() => {
      const url = this.currentUrl();
      const trail = this.breadcrumb.trail();
      const label = trail.at(-1)?.label ?? '';
      untracked(() => this.navigationHistory.rememberLabel(url, label, trail));
    });
    // An admin scheduling a version must reach people who are already inside, so the dots show up
    // without a reload. No timer: read the flag when the shell starts, when the live notifications
    // stream (re)connects (it may have missed something while it was down) and the moment a terms
    // notice arrives on it.
    effect(() => {
      this.notifications.termsNotices();
      this.notifications.streamOpens();
      untracked(() => this.termsSync.check());
    });
    if (typeof globalThis.matchMedia === 'function') {
      const marketViewport = globalThis.matchMedia(MARKET_FIXED_VIEWPORT_QUERY);
      this.marketFixedViewport.set(marketViewport.matches);
      fromEvent<MediaQueryListEvent>(marketViewport, 'change')
        .pipe(takeUntilDestroyed())
        .subscribe(event => this.marketFixedViewport.set(event.matches));
    }
    afterNextRender(() => {
      const scroller = this.shellBody()?.nativeElement.parentElement;
      if (!scroller) return;
      this.isScrolled.set(scroller.scrollTop > 8);
      fromEvent(scroller, 'scroll', { passive: true })
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe(() => this.isScrolled.set(scroller.scrollTop > 8));
    });
    // After each in-app navigation, start keyboard and screen reader users at the new content.
    // The navigation that only changes the query (a search or a filter written to the URL) or the
    // fragment stays on the same screen: moving the focus to the content would take it out of the
    // field the user is typing in, so it is left where it is.
    let lastPath: string | null = null;
    this.router.events
      .pipe(
        filter(event => event instanceof NavigationEnd),
        takeUntilDestroyed(),
      )
      .subscribe((event: NavigationEnd) => {
        const path = pathOf(event.urlAfterRedirects);
        // The first navigation is the one that brought the user here: it starts them nowhere.
        if (lastPath === null) {
          lastPath = path;
          return;
        }
        if (path === lastPath) {
          return;
        }
        lastPath = path;
        // The scroll lives in the shell scroller: a new screen starts at its top, not mid-page.
        const scroller = this.shellBody()?.nativeElement.parentElement;
        if (scroller) scroller.scrollTop = 0;
        this.main().nativeElement.focus({ preventScroll: true });
      });
  }

  /** Moves focus to the page content so the next Tab starts there, not in the rail. */
  protected skipToMain(event: Event): void {
    event.preventDefault();
    this.main().nativeElement.focus();
  }

  protected refreshAvatar(): void {
    this.authService.refreshAvatarUrl();
  }

  protected signOut(): void {
    const loginPath = signOutLoginPath(this.router, this.tokenStore);
    this.authService.logout().subscribe({
      next: () => void this.router.navigateByUrl(loginPath),
      error: () => void this.router.navigateByUrl(loginPath),
    });
  }
}
