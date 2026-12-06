import { WorldUiSoundDirective } from '../../../roadmap/ui/world-ui-sound.directive';
import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  OnDestroy,
  computed,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';

import { GenericButton, GenericCallout, GenericText, GenericTitle } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { valueOr } from '../../../../core/http';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { stripOrganizationRoutePrefix } from '../../../../core/organization/organization-route.util';
import { StageMusicService } from '../../../../core/services/stage-music.service';
import { WorldAudioPreferences } from '../../../../core/services/world-audio-preferences.service';
import { safeReturnUrl } from '../../../../core/utils/safe-return-url';
import { BackLinkComponent } from '../../../../shared/ui/back-link/back-link.component';
import { CourseBalance } from '../../../accounting/data-access/accounting.models';
import { AccountingService } from '../../../accounting/data-access/accounting.service';
import { CohortFacade } from '../../../courses/data-access/cohort.facade';
import {
  StudentCourse,
  toStudentCourse,
} from '../../../courses/data-access/student-courses.models';
import { sanitizeModularConfig, type AvatarModularConfig } from '../../data-access/avatar-config';
import { AvatarModularService } from '../../data-access/avatar-modular.service';
import type { AvatarDanceId } from '../../data-access/avatar-dances';
import { markBalanceUnavailable } from '../../data-access/balance-unavailable';
import { Harbor3dService, type HudCategory } from '../../data-access/harbor-3d.service';
import { HarborAvatarHudComponent } from '../../ui/harbor-avatar-hud/harbor-avatar-hud.component';
import { AvatarRunLoaderComponent } from '../../../roadmap/ui/avatar-run-loader/avatar-run-loader.component';
import { ThemeService } from '../../../roadmap/data-access/theme/theme.service';
import { WorldSettingsComponent } from '../../../roadmap/ui/world-settings/world-settings.component';
import { HarborCourseSidebarComponent } from '../../ui/harbor-course-sidebar/harbor-course-sidebar.component';

/**
 * Harbor 3D World stage container component with avatar HUD customization and course sidebar.
 */
@Component({
  selector: 'app-harbor-page',
  hostDirectives: [WorldUiSoundDirective],
  standalone: true,
  imports: [
    TPipe,
    BackLinkComponent,
    GenericButton,
    GenericCallout,
    AvatarRunLoaderComponent,
    GenericText,
    GenericTitle,
    HarborAvatarHudComponent,
    HarborCourseSidebarComponent,
    WorldSettingsComponent,
  ],
  template: `
    <section class="harbor" [attr.aria-label]="'courses.harbor.title' | t">
      <header class="harbor-head">
        <app-back-link
          class="harbor-back-btn"
          [to]="backTarget()"
          [label]="backLabel()"
          [ariaLabel]="backAriaLabel()"
        />
        <div class="harbor-title-group">
          <generic-title [level]="1">{{ 'courses.harbor.title' | t }}</generic-title>
          <generic-text [muted]="true">
            {{ 'courses.harbor.subtitle' | t }}
          </generic-text>
        </div>
      </header>

      <div class="harbor-stage">
        <canvas #skyCanvas class="harbor-sky" aria-hidden="true"></canvas>
        <canvas
          #sceneCanvas
          class="harbor-scene"
          role="img"
          [attr.aria-label]="'courses.harbor.sceneAria' | t"
        ></canvas>

        @if (loading3d()) {
          <div class="harbor-overlay" aria-live="polite">
            <app-avatar-run-loader [label]="'courses.harbor.loading'" />
          </div>
        }

        @if (error3d(); as err) {
          <div class="harbor-overlay">
            <div class="harbor-error-box">
              <generic-callout tone="danger" [title]="'courses.harbor.errorTitle' | t">
                <p class="harbor-error-msg">{{ err }}</p>
                <generic-button variant="primary" size="sm" (click)="retryInit()">
                  {{ 'courses.harbor.retry' | t }}
                </generic-button>
              </generic-callout>
            </div>
          </div>
        }

        @if (!loading3d() && !error3d()) {
          <div class="harbor-controls" [class.is-editing]="editorMode()">
            @if (!editorMode()) {
              <generic-button
                class="harbor-avatar-btn"
                variant="secondary"
                size="sm"
                (click)="openAvatarEditor()"
              >
                <span aria-hidden="true">✨</span>
                <span>{{ 'courses.harbor.editAvatar' | t }}</span>
              </generic-button>
              <generic-button
                class="harbor-menu-btn"
                variant="secondary"
                size="sm"
                [ariaLabel]="'worldMenu.title' | t"
                [ariaExpanded]="settingsOpen()"
                (click)="settingsOpen.set(true)"
              >
                {{ 'worldMenu.title' | t }}
              </generic-button>
            } @else {
              <!-- The options menu is hidden while editing, but the music keeps playing. -->
              <generic-button
                class="harbor-music-btn"
                variant="secondary"
                size="sm"
                [icon]="audio.musicMuted() ? 'volume-off' : 'volume'"
                (click)="audio.toggleMusic()"
              >
                {{
                  (audio.musicMuted() ? 'courses.harbor.unmuteMusic' : 'courses.harbor.muteMusic')
                    | t
                }}
              </generic-button>
            }
          </div>

          @if (editorMode() && avatarConfig(); as cfg) {
            <app-harbor-avatar-hud
              [config]="cfg"
              [showDances]="true"
              [danceState]="danceState()"
              [danceReducedMotion]="danceReducedMotion()"
              (danceRequested)="onDanceRequested($event)"
              (configChange)="onConfigChange($event)"
              (categoryFocus)="onCategoryFocus($event)"
              (subtabFocus)="onSubtabFocus($event)"
              (itemHover)="onItemHover($event)"
              (ready)="closeAvatarEditor()"
            />
          }

          <div #sidebarDock class="harbor-sidebar-dock">
            <app-harbor-course-sidebar
              [courses]="courses()"
              [isLoading]="isLoadingCourses()"
              [hasError]="coursesError()"
              [editorHidden]="editorMode()"
              (courseOpened)="openCourse($event)"
              (retryRequested)="reloadCourses()"
            />
          </div>
        }
      </div>
      @if (settingsOpen()) {
        <app-world-settings
          [(open)]="settingsOpen"
          [overview]="true"
          [optionsOnly]="true"
          [camera]="optionsTheme.cameraView()"
          [effects]="optionsTheme.effects()"
          (cameraChange)="optionsTheme.setCameraView($event)"
          (effectsChange)="optionsTheme.setEffects($event)"
        />
      }
    </section>
  `,
  styles: `
    .harbor {
      display: flex;
      flex-direction: column;
      min-height: 100dvh;
      background: var(--tpi-bg);
      color: var(--tpi-text);
    }
    .harbor-head {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: var(--tpi-space-4, 1rem);
      padding: var(--tpi-space-4, 1rem) var(--tpi-space-5, 1.25rem);
      border-bottom: var(--border-width, 1px) solid var(--tpi-border);
    }
    .harbor-title-group {
      min-width: 0;
      flex: 1;
      display: flex;
      flex-direction: column;
      align-items: flex-end;
      text-align: end;
    }
    .harbor-title-group generic-text {
      max-width: 100%;
    }
    .harbor-back-btn {
      flex-shrink: 0;
      white-space: nowrap;
    }
    .harbor-stage {
      position: relative;
      flex: 1;
      min-height: 60dvh;
      overflow: hidden;
      background: var(--tpi-secondary);
    }
    .harbor-sky,
    .harbor-scene {
      position: absolute;
      inset: 0;
      width: 100%;
      height: 100%;
      display: block;
    }
    .harbor-overlay {
      position: absolute;
      inset: 0;
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      gap: var(--tpi-space-3, 0.75rem);
      background: color-mix(in srgb, var(--tpi-bg) 80%, transparent);
      z-index: 30;
      backdrop-filter: blur(4px);
    }
    .harbor-error-box {
      max-width: 28rem;
      padding: var(--tpi-space-4, 1rem);
    }
    .harbor-error-msg {
      margin: 0 0 var(--tpi-space-3, 0.75rem);
      font-size: var(--fs-micro);
    }
    .harbor-controls {
      /* Pin dark-surface kit tokens so floating secondary buttons stay dark with light ink in both light and dark themes. */
      --bg-surface: #0f172a;
      --bg-surface-alt: #1e293b;
      --text-primary: #f8fafc;
      --border-control: #64748b;
      --border-highlight: #38bdf8;
      position: absolute;
      top: var(--tpi-space-4, 1rem);
      left: var(--tpi-space-4, 1rem);
      z-index: 20;
      display: flex;
      align-items: center;
      gap: var(--tpi-space-3, 0.75rem);
    }
    /* Solid dark surface backing keeps floating harbor buttons legible over daytime sky and sails. */
    .harbor-controls generic-button {
      background: var(--bg-surface);
      border-radius: var(--radius-control);
    }
    .harbor-controls.is-editing {
      left: 50%;
      transform: translateX(-50%);
      z-index: 35;
    }
    .harbor-sidebar-dock {
      position: absolute;
      top: 0;
      right: 0;
      z-index: 10;
      height: 100%;
      width: 100%;
      pointer-events: none;
    }
    .harbor-sidebar-dock app-harbor-course-sidebar {
      display: block;
      height: 100%;
      pointer-events: auto;
    }
    @media (min-width: 640px) {
      .harbor-sidebar-dock {
        width: 357px;
      }
    }
    @media (min-width: 768px) {
      .harbor-sidebar-dock {
        width: 391px;
      }
    }
    @media (min-width: 1280px) {
      .harbor-sidebar-dock {
        width: 416px;
      }
    }
    @media (max-width: 639px) {
      .harbor-head {
        padding: var(--tpi-space-2, 0.5rem) var(--tpi-space-3, 0.75rem);
        gap: var(--tpi-space-2, 0.5rem);
      }
      .harbor-title-group generic-text {
        display: -webkit-box;
        -webkit-line-clamp: 1;
        -webkit-box-orient: vertical;
        overflow: hidden;
      }
      .harbor-controls {
        top: var(--tpi-space-2, 0.5rem);
        left: var(--tpi-space-2, 0.5rem);
        gap: var(--tpi-space-2, 0.5rem);
        flex-wrap: wrap;
      }
      .harbor-controls.is-editing {
        top: 4.1rem;
        left: 50%;
        transform: translateX(-50%);
        align-items: center;
      }
      .harbor-sidebar-dock {
        top: auto;
        bottom: 0;
        left: 0;
        right: 0;
        width: 100%;
        height: auto;
        max-height: 70dvh;
        z-index: 25;
        pointer-events: none;
      }
      .harbor-sidebar-dock app-harbor-course-sidebar {
        height: auto;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HarborPageComponent implements AfterViewInit, OnDestroy {
  private musicPageDestroyed = false;
  private readonly stageMusic = inject(StageMusicService);
  protected readonly audio = inject(WorldAudioPreferences);
  /** Optional cohort id bound from route param `:cohortId`. */
  readonly cohortId = input<string | undefined>(undefined);

  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly harbor3d = inject(Harbor3dService);
  private readonly avatars = inject(AvatarModularService);
  readonly danceState = this.harbor3d.danceState;
  readonly danceReducedMotion = this.harbor3d.danceReducedMotion;
  private readonly facade = inject(CohortFacade);
  private readonly accounting = inject(AccountingService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nPort);

  /** Capture the entry once: toggling the avatar editor must not replace the way back. */
  private readonly entryNavigation = this.router.currentNavigation()
    ? this.router.currentNavigation()?.previousNavigation
    : this.router.lastSuccessfulNavigation();
  /** URL parameters survive a reload, but must pass the shared same-origin redirect check. */
  private readonly explicitReturnUrl = safeReturnUrl(
    this.route.snapshot.queryParamMap.get('returnUrl'),
  );
  private readonly entryUrl = this.explicitReturnUrl
    ? this.router.parseUrl(this.explicitReturnUrl)
    : this.entryNavigation?.finalUrl;
  /** A harbor URL is not an exit: refuse self-links before choosing the legacy course fallback. */
  private readonly originUrl =
    this.entryUrl &&
    !/^\/harbor(?:\/|$)/.test(stripOrganizationRoutePrefix(this.entryUrl.toString()))
      ? this.entryUrl
      : null;

  readonly backTarget = computed(
    () => this.originUrl ?? (this.cohortId() ? ['/courses', this.cohortId()] : ['/courses']),
  );
  readonly backLabel = computed(() => this.i18n.t('common.actions.back'));
  /** Name known destinations without exposing URL parameters or fetching another page's data. */
  readonly backAriaLabel = computed(() => {
    const path = this.originUrl
      ? stripOrganizationRoutePrefix(this.originUrl.toString().split(/[?#]/, 1)[0])
      : this.cohortId()
        ? `/courses/${this.cohortId()}`
        : '/courses';
    let destinationKey: string;
    if (/^\/(?:market|marketplace|courses\/market|courses\/[^/]+\/market)(?:\/|$)/.test(path))
      destinationKey = 'navbar.items.marketplace';
    else if (/^\/profile(?:\/|$)/.test(path)) destinationKey = 'navbar.items.profile';
    else if (/^\/courses\/?$/.test(path)) destinationKey = 'navbar.items.courses';
    else if (path.startsWith('/courses/')) return this.i18n.t('courses.preview.back');
    else return this.backLabel();
    return this.i18n.t('navbar.backTo', { target: this.i18n.t(destinationKey) });
  });

  private readonly skyCanvas = viewChild.required<ElementRef<HTMLCanvasElement>>('skyCanvas');
  private readonly sceneCanvas = viewChild.required<ElementRef<HTMLCanvasElement>>('sceneCanvas');
  private readonly sidebarDock = viewChild<ElementRef<HTMLElement>>('sidebarDock');

  constructor() {
    this.facade.pageSize.set(100);
    this.facade.setTab('ALL');
  }

  /** True while student cohorts are loading. */
  readonly isLoadingCourses = this.facade.isLoading;

  /** True when loading student cohorts failed. */
  readonly coursesError = computed(() => Boolean(this.facade.error()));

  /** Enrolled student courses mapped from active/archived cohorts and accounting ledger. */
  readonly courses = computed<StudentCourse[]>(() => {
    // value() of a failed resource throws: the sidebar shows its own error instead of the list.
    if (this.coursesError()) return [];
    const cohorts = this.facade.cohorts();
    const accountingData = valueOr(this.accounting.userAccounting, undefined);
    const courseAccountingMap = new Map<string, CourseBalance>();
    accountingData?.courses.forEach(c => {
      courseAccountingMap.set(c.courseId, c);
    });

    const currentUser = this.auth.currentUser();

    const mapped = cohorts
      .filter(cohort => cohort.status === 'ACTIVE' || cohort.status === 'ARCHIVED')
      .map(cohort => {
        const acc = courseAccountingMap.get(cohort.id);
        return toStudentCourse(cohort, acc, undefined, undefined, currentUser);
      });

    const marked = markBalanceUnavailable(mapped, new Set(accountingData?.failedCourseIds ?? []));
    const activeId = this.cohortId();
    if (!activeId) return marked;
    return [...marked].sort((a, b) => (a.id === activeId ? -1 : b.id === activeId ? 1 : 0));
  });

  /** 3D initialization loading state. */
  readonly loading3d = signal(true);

  /** 3D initialization error message if WebGL or asset loading fails. */
  readonly error3d = signal<string | null>(null);

  /** Avatar editor overlay open. */
  readonly editorMode = signal(false);

  /** Game menu modal open. */
  readonly settingsOpen = signal(false);

  protected readonly optionsTheme = inject(ThemeService);

  /** Active modular avatar config. */
  readonly avatarConfig = signal<AvatarModularConfig>(
    this.avatars.read() ?? sanitizeModularConfig(null),
  );

  private readonly onWindowResize = (): void => {
    this.setSidebarWidth();
  };

  ngAfterViewInit(): void {
    if (typeof window !== 'undefined') {
      window.addEventListener('resize', this.onWindowResize);
    }
    void this.loadAvatarAndBoot();
  }

  ngOnDestroy(): void {
    this.musicPageDestroyed = true;
    this.stageMusic.stop();
    if (typeof window !== 'undefined') {
      window.removeEventListener('resize', this.onWindowResize);
    }
    this.avatars.flush();
    this.harbor3d.destroy();
  }

  protected reloadCourses(): void {
    this.facade.reload();
  }

  protected openCourse(cohortId: string): void {
    void this.router.navigate(['/roadmap/play', cohortId], {
      queryParams: { from: 'harbor' },
      state: { from: 'harbor' },
    });
  }

  protected retryInit(): void {
    if (this.musicPageDestroyed) return;
    this.bootHarbor();
  }

  protected openAvatarEditor(): void {
    this.editorMode.set(true);
    this.setSidebarWidth();
    this.harbor3d.startAvatarEditor();
  }

  protected closeAvatarEditor(): void {
    this.editorMode.set(false);
    this.setSidebarWidth();
    this.harbor3d.endAvatarEditor();
    this.avatars.flush();
  }

  protected onConfigChange(newConfig: AvatarModularConfig): void {
    const previous = this.avatarConfig();
    this.avatars.save(newConfig);
    this.avatarConfig.set(newConfig);
    const appearanceChanged = (Object.keys(newConfig) as (keyof AvatarModularConfig)[]).some(
      key => key !== 'danceId' && newConfig[key] !== previous[key],
    );
    if (appearanceChanged) void this.harbor3d.updateLiveAvatar(newConfig);
  }

  protected onDanceRequested(id: AvatarDanceId | null): void {
    if (id) void this.harbor3d.previewDance(id);
    else this.harbor3d.stopAvatarDance();
  }

  protected onCategoryFocus(cat: HudCategory): void {
    this.harbor3d.focusCamera(cat);
    this.avatars.preloadCategory?.(cat);
  }

  protected onSubtabFocus(subtab: string): void {
    this.avatars.preloadSubtab?.(subtab);
  }

  protected onItemHover(event: { subtab: string; value: string }): void {
    this.avatars.preloadSingleItem?.(event.subtab, event.value);
  }

  /**
   * Loads the student's global avatar before the 3D stage reads it, so the harbor always starts
   * with the same character as every course and device.
   */
  private async loadAvatarAndBoot(): Promise<void> {
    this.loading3d.set(true);
    await this.avatars.load();
    this.avatarConfig.set(this.avatars.read() ?? sanitizeModularConfig(null));
    if (this.musicPageDestroyed) return;
    this.bootHarbor();
  }

  private bootHarbor(): void {
    this.loading3d.set(true);
    this.error3d.set(null);

    const sky = this.skyCanvas().nativeElement;
    const scene = this.sceneCanvas().nativeElement;

    void this.harbor3d
      .init(scene, { onPlayerClick: () => this.openAvatarEditor() }, sky)
      .then(() => {
        if (this.musicPageDestroyed) return;
        this.loading3d.set(false);
        this.stageMusic.select('harbor');
        if (this.route.snapshot.queryParamMap.get('editor') === 'true') {
          this.openAvatarEditor();
        } else {
          this.setSidebarWidth();
          if (typeof requestAnimationFrame === 'function') {
            requestAnimationFrame(() => this.setSidebarWidth());
          }
        }
      })
      .catch(() => {
        if (this.musicPageDestroyed) return;
        this.loading3d.set(false);
        this.stageMusic.stop();
        this.error3d.set(this.i18n.t('courses.harbor.errorInit'));
      });
  }

  /** Keeps the 3D framing clear of the course dock: hidden in editor mode or on small screens. */
  private setSidebarWidth(): void {
    if (typeof window === 'undefined') return;
    if (this.editorMode()) {
      this.harbor3d.setSidebarWidth(0);
      return;
    }
    if (window.innerWidth < 640) {
      this.harbor3d.setSidebarWidth(0);
      return;
    }
    const measuredWidth = this.sidebarDock()?.nativeElement.offsetWidth ?? 0;
    const fallbackWidth = window.innerWidth >= 1280 ? 416 : window.innerWidth >= 768 ? 391 : 357;
    this.harbor3d.setSidebarWidth(measuredWidth > 0 ? measuredWidth : fallbackWidth);
  }
}
