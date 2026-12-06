import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, NavigationEnd, Router, RouterLink, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericCallout,
  GenericSpinner,
  GenericTabs,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  BreadcrumbService,
  PageCrumb,
} from '../../../../core/layout/breadcrumb/breadcrumb.service';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';
import { injectCourseName } from '../../data-access/course-name';
import {
  countableActivityCountOf,
  minXpRuleCountOf,
} from '../../data-access/roadmap/roadmap.models';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { RoadmapCourseStatusComponent } from '../../embeds/course-status/roadmap-course-status.component';
import { CourseChestSettingsComponent } from '../../ui/course-chest-settings/course-chest-settings.component';
import { LevelHudComponent } from '../../ui/level-hud/level-hud.component';
import { StreakComponent } from '../../ui/streak/streak.component';
import { BackLinkComponent } from '../../../../shared/ui/back-link/back-link.component';

/** Tabs of the course editor: the nodes map, the roadmaps of the course (T-57.3), the badges and the chest. */
type EditorTab = 'nodes' | 'roadmaps' | 'badges' | 'chest';

/** Child route of the roadmaps tab (T-57.3). */
const ROADMAPS_PATH = 'roadmaps';

/** Setup is part of the roadmaps tab, never the nodes map. */
const ROADMAP_SETUP_PATH = `${ROADMAPS_PATH}/setup`;

/** Child route of the badges tab; it reuses the existing badge catalog page. */
const BADGES_PATH = 'badges';

/** Child route of each tab that has its own page in the outlet; the nodes map is `map`. */
const TAB_PATHS: Readonly<Record<string, string>> = {
  roadmaps: ROADMAPS_PATH,
  badges: BADGES_PATH,
};

/** Value of `?tab=` that opens the chest tab. */
const CHEST_TAB_PARAM = 'cofre';

/** Tabs that show one roadmap of the course, and so keep the picked one (`?roadmap=`, REPO-03). */
function isRoadmapTab(id: string): boolean {
  return id === 'nodes';
}

/**
 * Map of a course roadmap for the teacher (`teacher/course/:id/map`). The nodes of each unit are
 * edited inside its section, in the course content of Courses; this page draws the whole roadmap
 * as a tree and is reached from there («Ver mapa»). It opens the course and syncs it with Courses
 * like the course content does (`RoadmapCourseStatusComponent`), and leads back to the course.
 *
 * The roadmaps tab (T-57.3) is the child route `roadmaps`; `?roadmap=<id>` on the map opens one
 * of the course's non-primary roadmaps instead of the primary one.
 */
@Component({
  selector: 'app-course-editor-page',
  standalone: true,
  imports: [
    BackLinkComponent,
    GenericTitle,
    RouterLink,
    RouterOutlet,
    RoadmapCourseStatusComponent,
    LevelHudComponent,
    CourseChestSettingsComponent,
    StreakComponent,
    GenericBadge,
    GenericButtonStyle,
    GenericCallout,
    GenericSpinner,
    GenericTabs,
    TPipe,
  ],
  templateUrl: './course-editor-page.component.html',
  styleUrl: './course-editor-page.component.css',
})
export class CourseEditorPageComponent {
  readonly store = inject(RoadmapStore);
  private readonly route = inject(ActivatedRoute);

  /** Course of the route; reading it as a signal keeps the page right if only `:id` changes. */
  readonly courseCohortId = toSignal(
    this.route.paramMap.pipe(map(params => params.get('id') ?? '')),
    { initialValue: this.route.snapshot.paramMap.get('id') ?? '' },
  );

  /** Non-primary roadmap the map opens (`?roadmap=<id>`, T-57.3); `null` is the primary one. */
  readonly roadmapId = toSignal(
    this.route.queryParamMap.pipe(map(params => params.get('roadmap'))),
    { initialValue: this.route.snapshot.queryParamMap.get('roadmap') },
  );

  /** Name of the course from Courses: the roadmap itself only knows the course id. */
  readonly courseName = injectCourseName(this.courseCohortId);

  /** Destination label for the back link above the title. */
  readonly backLabel = computed(() => {
    this.i18n.lang();
    const name = this.courseName();
    return name
      ? this.i18n.t('navbar.backTo', { target: name })
      : this.i18n.t('courseEditor.backToCourse');
  });

  readonly counts = computed(() => {
    const sections = this.store.sections();
    return {
      sections: sections.length,
      nodes: countableActivityCountOf(sections),
      // A rule with only a minimum XP draws no connection, but it is still a prerequisite.
      prerequisites: this.store.connections().length + minXpRuleCountOf(sections),
    };
  });

  /** Header badges in order, each with its singular text when the count is 1 («1 unidad»). */
  readonly countBadges = computed(() => {
    const counts = this.counts();
    const badge = (key: string, n: number): { key: string; n: number } => ({
      key: n === 1 ? `${key}One` : key,
      n,
    });
    return [
      badge('courseEditor.unitsBadge', counts.sections),
      badge('courseEditor.nodesBadge', counts.nodes),
      badge('courseEditor.prereqBadge', counts.prerequisites),
    ];
  });

  private readonly i18n = inject(I18nPort);

  private readonly router = inject(Router);

  constructor() {
    inject(BreadcrumbService).bindPageCrumbs(() => {
      this.i18n.lang();
      const courseId = this.courseCohortId();
      const name = this.courseName();
      const crumbs: PageCrumb[] = [
        { label: this.i18n.t('navbar.items.courses'), path: '/courses' },
      ];
      if (courseId && name) {
        crumbs.push({
          label: name,
          path: `/courses/${encodeURIComponent(courseId)}/general`,
        });
      }
      return crumbs;
    }, 'section');
  }

  /** Child route shown in the outlet (`map` or `roadmaps`), kept up to date on every navigation. */
  private readonly childPath = toSignal(
    this.router.events.pipe(
      filter(event => event instanceof NavigationEnd),
      map(() => this.currentChildPath()),
    ),
    { initialValue: this.currentChildPath() },
  );

  private readonly chestQuery = toSignal(
    this.route.queryParamMap.pipe(map(params => params.get('tab') === CHEST_TAB_PARAM)),
    { initialValue: this.route.snapshot.queryParamMap.get('tab') === CHEST_TAB_PARAM },
  );

  /**
   * Tab whose page the child route holds: the nodes map (default, as «Ver mapa» always opened),
   * the roadmaps of the course (T-57.3) or the badges. The chest keeps normal tab routes;
   * opening it from setup first returns to the roadmaps list.
   */
  private readonly routedTab = computed<Exclude<EditorTab, 'chest'>>(() => {
    if (this.childPath() === ROADMAPS_PATH || this.childPath() === ROADMAP_SETUP_PATH)
      return 'roadmaps';
    if (this.childPath() === BADGES_PATH) return 'badges';
    return 'nodes';
  });

  /** Tab of the page: the routed one, or the chest settings while `?tab=cofre` is set. */
  readonly activeTab = computed<EditorTab>(() => (this.chestQuery() ? 'chest' : this.routedTab()));

  /**
   * Tab whose route panel is in the outlet; the chest tab has its own panel. Under the chest tab
   * the outlet still holds the routed page, so its panel keeps that tab's id and label.
   */
  readonly outletTab = this.routedTab;

  /**
   * A non-primary roadmap is open on a tab that edits it (map): the page says so and
   * offers the way back to the list of roadmaps.
   */
  readonly showOtherRoadmap = computed(() => !!this.roadmapId() && isRoadmapTab(this.activeTab()));

  readonly tabs = computed(() => [
    { id: 'nodes', label: this.i18n.t('courseEditor.tabGraph') },
    { id: 'roadmaps', label: this.i18n.t('courseEditor.tabRoadmaps') },
    { id: 'badges', label: this.i18n.t('courseEditor.tabBadges') },
    { id: 'chest', label: this.i18n.t('courseEditor.tabChest') },
  ]);

  /**
   * Opens a tab. The chest tab is kept in the address (`?tab=cofre`), so a reload or a shared link
   * lands on it; the nodes, roadmaps and badges ones are the child routes `map`, `roadmaps` and `badges`.
   * @param id tab to open
   */
  selectTab(id: string): void {
    if (id === 'chest') {
      // Leave setup so the chest does not inherit its URL and breadcrumb.
      const leavingSetup = this.childPath() === ROADMAP_SETUP_PATH;
      void this.router.navigate(leavingSetup ? [ROADMAPS_PATH] : [], {
        relativeTo: this.route,
        queryParams: leavingSetup
          ? { tab: CHEST_TAB_PARAM, roadmap: null }
          : { tab: CHEST_TAB_PARAM },
        queryParamsHandling: 'merge',
        replaceUrl: true,
      });
      return;
    }
    // The map edits one roadmap (`?roadmap=`); the roadmaps tab drops it, and leaving that tab
    // opens the primary roadmap.
    const keepRoadmap = isRoadmapTab(id) && this.routedTab() !== 'roadmaps';
    const path = TAB_PATHS[id] ?? 'map';
    void this.router.navigate([path], {
      relativeTo: this.route,
      queryParams: { tab: null, roadmap: keepRoadmap ? this.roadmapId() : null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  private currentChildPath(): string | undefined {
    return this.route.snapshot.firstChild?.routeConfig?.path;
  }

  /** Course content in Courses, where the nodes of each unit are edited and the map is opened from. */
  courseLink(): string[] {
    const prefix = organizationPathPrefix(this.router.url);
    return [scopeOrganizationPath(prefix, '/courses'), this.courseCohortId(), 'general'];
  }
}
