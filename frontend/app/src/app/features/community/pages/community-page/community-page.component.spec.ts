import { HttpErrorResponse } from '@angular/common/http';
import { WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { provideRouter, Router } from '@angular/router';
import { Observable, Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { GenericConfirmModal, GenericSearchField, ToastService } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { ApiError } from '../../../../core/models/problem-details.model';
import { MyAttemptsService } from '../../../challenges/data-access/my-attempts.service';
import { CohortCommunity, CohortMe, Forum } from '../../data-access/community.models';
import { CommunityCohortLoader } from '../../data-access/community-cohort-loader';
import { CommunityService } from '../../data-access/community.service';
import { CommunityStore } from '../../data-access/community.store';
import { CommunityFeedStore } from '../../data-access/community-feed.store';
import { CommunityDiscoveryStore } from '../../data-access/community-discovery.store';
import { FeedCard } from '../../data-access/feed-view';
import { CommunityDiscoveryComponent } from '../../ui/community-discovery/community-discovery.component';
import { CommunityFeedComponent } from '../../ui/community-feed/community-feed.component';
import { PostModerationPanelComponent } from '../../ui/post-moderation-panel/post-moderation-panel.component';
import { CommunityForumReorderComponent } from '../../ui/community-forum-reorder/community-forum-reorder.component';
import { CommunityForumSelectorComponent } from '../../ui/community-forum-selector/community-forum-selector.component';
import { CommunitySideBlocksComponent } from '../../ui/community-side-blocks/community-side-blocks.component';
import { CommunityViewsNavComponent } from '../../ui/community-views-nav/community-views-nav.component';
import { PostEditorComponent } from '../../ui/post-editor/post-editor.component';
import { PostEditorPageComponent } from '../post-editor-page/post-editor-page.component';
import { CommunityPageComponent } from './community-page.component';

/**
 * Buttons of the «Acerca de» body of the aside, ignoring the help hint ("i") next to a stat: the
 * aside must not repeat a «Crear publicación» button, but a help button is expected there.
 */
function aboutBodyButtons(root: ParentNode): HTMLButtonElement[] {
  return Array.from(
    root.querySelectorAll<HTMLButtonElement>('aside.community-aside .about-body button'),
  ).filter(button => button.closest('app-help-hint') === null);
}

describe('CommunityPageComponent', () => {
  let component: CommunityPageComponent;
  let fixture: ComponentFixture<CommunityPageComponent>;
  let store: CommunityStore;
  let cohortLoader: { retry: ReturnType<typeof vi.fn> };
  let router: Router;
  let communityService: {
    getCommunity: ReturnType<typeof vi.fn>;
    getMe: ReturnType<typeof vi.fn>;
    getForums: ReturnType<typeof vi.fn>;
    forums: ReturnType<typeof vi.fn>;
    loadCohortData: ReturnType<typeof vi.fn>;
    createForum: ReturnType<typeof vi.fn>;
    reorderForums: ReturnType<typeof vi.fn>;
    updateForum: ReturnType<typeof vi.fn>;
    deleteForum: ReturnType<typeof vi.fn>;
    createPost: ReturnType<typeof vi.fn>;
    moderate: ReturnType<typeof vi.fn>;
    deletePost: ReturnType<typeof vi.fn>;
    popularTags: ReturnType<typeof vi.fn>;
    stats: ReturnType<typeof vi.fn>;
    postsPreview: ReturnType<typeof vi.fn>;
    reportPage: ReturnType<typeof vi.fn>;
  };

  /** Controllable stand-in for the forums resource used to re-read the list after a change. */
  let forumsStatus: WritableSignal<'idle' | 'loading' | 'resolved' | 'error'>;
  let forumsValue: WritableSignal<Forum[] | undefined>;
  let forumsRequest: (() => string | undefined) | undefined;

  const answerForums = (forums: Forum[]): void => {
    forumsValue.set(forums);
    forumsStatus.set('resolved');
    fixture.detectChanges();
  };
  const failForums = (): void => {
    forumsValue.set(undefined);
    forumsStatus.set('error');
    fixture.detectChanges();
  };

  /** Stands in for an `HttpResourceRef` that already answered. */
  const answered = <T>(
    value: T,
  ): {
    value: () => T;
    hasValue: () => boolean;
    isLoading: () => boolean;
    error: () => undefined;
    reload: () => void;
  } => ({
    value: () => value,
    hasValue: () => true,
    isLoading: () => false,
    error: () => undefined,
    reload: vi.fn(),
  });

  const mockCohortId = 'c-100';

  const mockCommunity: CohortCommunity = {
    id: 'comm-1',
    cohortId: mockCohortId,
    courseBaseId: 'base-1',
    name: 'Comunidad Programación IV',
    status: 'ACTIVE',
    createdAt: '2026-10-19T00:00:00Z',
    archivedAt: null,
  };

  const mockMe: CohortMe = {
    userId: 'u-1',
    cohortId: mockCohortId,
    cohortRole: 'PROFESSOR',
    isCohortModerator: false,
    isReadOnly: false,
    permissions: {
      canCreatePosts: true,
      canReply: true,
      canVote: true,
      canEditTagsAndTitles: false,
      canCloseQuestions: false,
      canMarkDuplicates: false,
      canHideContent: false,
      canManageReports: false,
      canValidateOfficially: false,
      canLockPosts: false,
      canFeaturePosts: false,
      canAssignModerators: false,
      canViewAudit: false,
      canCreateForums: false,
    },
  };

  /** Total of pending reports the badge reads; a test raises it before building the page. */
  let pendingReportsTotal = 0;

  const mockForums: Forum[] = [
    {
      id: 'f-1',
      cohortId: mockCohortId,
      title: 'General',
      description: 'Consultas generales del curso',
      displayOrder: 1,
      isOfficial: true,
      isArchived: false,
      createdByUserId: 't-1',
      createdAt: '2026-10-19T00:00:00Z',
    },
    {
      id: 'f-2',
      cohortId: mockCohortId,
      title: 'Dudas TP',
      description: 'Consultas sobre el TP',
      displayOrder: 2,
      isOfficial: false,
      isArchived: false,
      createdByUserId: 't-1',
      createdAt: '2026-10-19T00:00:00Z',
    },
    {
      id: 'f-archived',
      cohortId: mockCohortId,
      title: 'Foro Viejo',
      description: null,
      displayOrder: 0,
      isOfficial: false,
      isArchived: true,
      createdByUserId: 't-1',
      createdAt: '2026-10-19T00:00:00Z',
    },
  ];

  beforeEach(async () => {
    pendingReportsTotal = 0;
    forumsStatus = signal('idle');
    forumsValue = signal(undefined);
    forumsRequest = undefined;
    cohortLoader = { retry: vi.fn() };
    communityService = {
      getCommunity: vi.fn().mockReturnValue(of(mockCommunity)),
      getMe: vi.fn().mockReturnValue(of(mockMe)),
      getForums: vi.fn().mockReturnValue(of(mockForums)),
      forums: vi.fn((request: () => string | undefined) => {
        forumsRequest = request;
        return { status: forumsStatus, value: forumsValue, error: signal(undefined) };
      }),
      loadCohortData: vi.fn().mockReturnValue(
        of({
          me: mockMe,
          community: mockCommunity,
          forums: mockForums,
        }),
      ),
      createForum: vi.fn(),
      reorderForums: vi.fn(),
      updateForum: vi.fn(),
      deleteForum: vi.fn(),
      createPost: vi.fn(),
      moderate: vi.fn(),
      deletePost: vi.fn(),
      popularTags: vi.fn(() => answered([{ id: 't1', name: 'java', normalizedName: 'java' }])),
      stats: vi.fn(() =>
        answered({
          posts: 7,
          questionsUnanswered: 2,
          activeParticipants_7d: 4,
          medianFirstResponseSeconds: 3600,
        }),
      ),
      postsPreview: vi.fn(() => answered({ items: [], page: 0, size: 3, total: 0 })),
      reportPage: vi.fn(() =>
        answered({ items: [], page: 0, size: 1, total: pendingReportsTotal }),
      ),
    };

    await TestBed.configureTestingModule({
      imports: [CommunityPageComponent],
      providers: [
        CommunityStore,
        { provide: CommunityService, useValue: communityService },
        { provide: CommunityCohortLoader, useValue: cohortLoader },
        // The question editor drawer hosts the editor page, which reads the person's attempts.
        {
          provide: MyAttemptsService,
          useValue: {
            resource: vi.fn(() => ({
              value: signal(undefined),
              hasValue: vi.fn(() => false),
              isLoading: signal(false),
              error: signal(undefined),
              reload: vi.fn(),
            })),
          },
        },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ firstName: 'Ana', lastName: 'Gómez', avatarUrl: null }),
          },
        },
        provideRouter([]),
        provideFakeI18n(),
      ],
    }).compileComponents();

    store = TestBed.inject(CommunityStore);
    router = TestBed.inject(Router);

    store.reset();
    store.setCohortId(mockCohortId);
    store.setCommunity(mockCommunity);
    store.setMe(mockMe);
    store.setForums(mockForums);
    store.setSelectedForumId('f-1');

    // Most tests exercise the list of one forum; the default state shows the discovery sections
    // instead, and no ?foro= is the «All forums» view.
    await router.navigateByUrl('/?browse=1&foro=f-1');
    fixture = TestBed.createComponent(CommunityPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  });

  it('renders the Comunidad heading and the help hint, not the course name', () => {
    const root = fixture.nativeElement as HTMLElement;
    const title = root.querySelector('generic-title');
    expect(title?.textContent).toContain('community.title');
    expect(title?.textContent).not.toContain('Comunidad Programación IV');

    const helpHint = root.querySelector('app-help-hint');
    expect(helpHint).toBeTruthy();
  });

  it('keeps the selected forum next to the heading', () => {
    const title = (fixture.nativeElement as HTMLElement).querySelector('generic-title');
    expect(title?.querySelector('.title-forum')?.textContent).toContain(mockForums[0].title);
  });

  it('leaves the course crumb to the course layout', () => {
    const bind = vi.spyOn(BreadcrumbService.prototype, 'bindPageCrumbs');
    TestBed.createComponent(CommunityPageComponent);
    const placements = bind.mock.calls.map(([, placement]) => placement);
    bind.mockRestore();

    // The course layout already puts the course in front of the trail.
    expect(placements).not.toContain('before');
  });

  it('hands the cohort color to the feed, for the outline of its cards', () => {
    const feed = (): CommunityFeedComponent =>
      fixture.debugElement.query(By.directive(CommunityFeedComponent))
        .componentInstance as CommunityFeedComponent;
    expect(feed().accentColor()).toBeNull();

    store.setCommunity({ ...mockCommunity, cohortColor: '#3A86FF' });
    fixture.detectChanges();

    expect(feed().accentColor()).toBe('#3A86FF');
  });

  it('shows read-only callout when community is archived', () => {
    store.setCommunity({ ...mockCommunity, status: 'READ_ONLY' });
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const callout = root.querySelector('generic-callout');
    expect(callout).toBeTruthy();
  });

  describe('three-column layout', () => {
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const asideCreate = (): HTMLButtonElement | null =>
      root().querySelector<HTMLButtonElement>('.community-main .composer button');

    it('lays out the forums, the feed and the aside in that DOM order', () => {
      const forums = root().querySelector('.community-forums');
      const main = root().querySelector('.community-main');
      const aside = root().querySelector('aside.community-aside');

      expect(forums?.querySelector('app-community-forum-selector')).toBeTruthy();
      expect(main?.querySelector('app-community-feed')).toBeTruthy();
      expect(aside).toBeTruthy();
      expect(
        forums!.compareDocumentPosition(main!) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
      expect(main!.compareDocumentPosition(aside!) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    });

    it('has no back link: the shell breadcrumb already leads up', () => {
      expect(root().textContent).not.toContain('community.backToCohort');
      expect(root().querySelector('a[href*="general"]')).toBeNull();
    });

    it('shows the community name in the «Acerca de» section of the aside', () => {
      const about = root().querySelector('aside.community-aside generic-section-card');

      expect(about?.textContent).toContain('community.about.title');
      expect(about?.textContent).toContain('Comunidad Programación IV');
    });

    it('opens the question drawer from the composer, and the aside has no duplicate button', () => {
      expect(aboutBodyButtons(root())).toEqual([]);

      asideCreate()!.click();
      fixture.detectChanges();

      expect(component.isQuestionDrawerOpen()).toBe(true);
    });

    it('keeps a single create action: none in the header', () => {
      const header = root().querySelector('.header-row')?.textContent ?? '';

      expect(header).not.toContain('community.postEditor.titleQuestion');
      expect(header).not.toContain('community.about.createPost');
    });

    it('hides «Crear publicación» without permission to create posts', () => {
      store.setMe({ ...mockMe, permissions: { ...mockMe.permissions, canCreatePosts: false } });
      fixture.detectChanges();

      expect(asideCreate()).toBeNull();
    });
  });

  describe('mobile layout', () => {
    let resize: ((entries: { contentRect: { width: number } }[]) => void) | undefined;

    const renderAt = async (width: number): Promise<HTMLElement> => {
      vi.stubGlobal(
        'ResizeObserver',
        class {
          constructor(callback: typeof resize) {
            resize = callback;
          }
          observe = vi.fn();
          disconnect = vi.fn();
        },
      );
      fixture = TestBed.createComponent(CommunityPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();
      resize?.([{ contentRect: { width } }]);
      fixture.detectChanges();
      vi.unstubAllGlobals();
      return fixture.nativeElement as HTMLElement;
    };

    it('folds the forum list into «Foros (N)» on a narrow container, above the feed', async () => {
      const root = await renderAt(320);
      const disclosure = root.querySelectorAll('.community-forums generic-disclosure')[1];

      expect(disclosure?.querySelector('app-community-forum-selector')).not.toBeNull();
      expect(disclosure?.textContent).toContain('community.forums.listTitle');
      expect(disclosure?.textContent).toContain(String(mockForums.length));
    });

    it('folds the views into their own «Explorar» disclosure on a narrow container', async () => {
      const root = await renderAt(320);
      const disclosures = root.querySelectorAll('.community-forums generic-disclosure');

      expect(disclosures).toHaveLength(2);
      expect(disclosures[0].querySelector('app-community-views-nav')).not.toBeNull();
      expect(disclosures[0].textContent).toContain('community.explore.title');
      expect(disclosures[1].querySelector('app-community-views-nav')).toBeNull();
    });

    it('keeps the forum list open on a wide container', async () => {
      const root = await renderAt(1200);

      expect(root.querySelector('generic-disclosure')).toBeNull();
      expect(root.querySelector('.community-forums app-community-forum-selector')).not.toBeNull();
    });
  });

  describe('landmarks and headings', () => {
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

    it('names the forums navigation, the feed region and the aside', () => {
      expect(root().querySelector('.community-forums nav[aria-labelledby]')).not.toBeNull();
      expect(
        root().querySelector('.community-main section.forum-feed[aria-labelledby]'),
      ).not.toBeNull();
      expect(root().querySelector('aside.community-aside')?.getAttribute('aria-label')).toBe(
        'community.about.title',
      );
    });

    it('has no h1 (the course header owns it) and an h2 heading each section', () => {
      const level1 = root().querySelectorAll('h1, [role="heading"][aria-level="1"]');
      expect(level1).toHaveLength(0);
      expect(
        root().querySelector('.header-row [role="heading"][aria-level="2"], .header-row h2'),
      ).not.toBeNull();
      expect(root().querySelector('.community-forums h2')).not.toBeNull();
      expect(root().querySelector('.forum-hero h2')).not.toBeNull();
    });
  });

  describe('composer', () => {
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const composer = (): HTMLButtonElement | null =>
      root().querySelector<HTMLButtonElement>('.community-main .composer button');

    it('opens the question drawer from «¿Qué querés compartir?»', () => {
      expect(composer()?.textContent).toContain('community.composer.prompt');

      composer()!.click();
      fixture.detectChanges();

      expect(component.isQuestionDrawerOpen()).toBe(true);
    });

    it('shows the avatar of the person next to the prompt', () => {
      expect(root().querySelector('.composer generic-avatar')?.textContent).toContain('AG');
    });

    it('is hidden without permission to create posts', () => {
      store.setMe({ ...mockMe, permissions: { ...mockMe.permissions, canCreatePosts: false } });
      fixture.detectChanges();

      expect(root().querySelector('.composer')).toBeNull();
    });

    it('is hidden while the community is read only', () => {
      store.setCommunity({ ...mockCommunity, status: 'READ_ONLY' });
      fixture.detectChanges();

      expect(root().querySelector('.composer')).toBeNull();
    });
  });

  describe('hero', () => {
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const hero = (): HTMLElement | null => root().querySelector('.forum-hero');
    const grantForumPermission = (): void =>
      store.setMe({ ...mockMe, permissions: { ...mockMe.permissions, canCreateForums: true } });

    it('opens the feed column, above the composer', () => {
      const composer = root().querySelector('.community-main .composer');

      expect(hero()).not.toBeNull();
      expect(hero()!.compareDocumentPosition(composer!) & Node.DOCUMENT_POSITION_FOLLOWING).toBe(
        Node.DOCUMENT_POSITION_FOLLOWING,
      );
    });

    it('puts «Comunidad - forum» in the section heading, and the forum title as h2 with its description in the hero', () => {
      expect(hero()?.querySelector('.hero-label')).toBeNull();
      expect(
        root().querySelector('#community-page-title')?.textContent?.replace(/s+/g, ' ').trim(),
      ).toBe('community.title - General');
      expect(hero()?.querySelector('h2#selected-forum-title')?.textContent?.trim()).toBe('General');
      expect(hero()?.querySelector('.hero-description')?.textContent?.trim()).toBe(
        'Consultas generales del curso',
      );
    });

    it('leaves the description out when the forum has none', () => {
      store.setSelectedForumId('f-archived');
      fixture.detectChanges();

      expect(hero()?.querySelector('h2')?.textContent?.trim()).toBe('Foro Viejo');
      expect(hero()?.querySelector('.hero-description')).toBeNull();
    });

    it('replaces the old forum heading above the feed', () => {
      expect(root().querySelector('.forum-header')).toBeNull();
      expect(root().querySelectorAll('#selected-forum-title')).toHaveLength(1);
    });

    it('keeps every forum menu out of the banner: they live in the rows of the forum list', () => {
      grantForumPermission();
      fixture.detectChanges();

      expect(hero()?.querySelector('app-community-forum-actions')).toBeNull();
      expect(hero()?.querySelector('generic-dropdown')).toBeNull();
      const forumNav = root().querySelector('app-community-forum-selector');
      expect(forumNav?.querySelector('button[data-action="create"]')).not.toBeNull();
      // One ⋮ menu per forum, and the icon button of the header to reorder them.
      expect(forumNav?.querySelectorAll('generic-list-item generic-dropdown')).toHaveLength(3);
      expect(forumNav?.querySelector('.forum-nav-head [data-action="reorder"]')).not.toBeNull();
      expect(forumNav?.querySelector('.forum-nav-head generic-dropdown')).toBeNull();
    });

    it('has no forum actions for students', () => {
      expect(hero()?.querySelector('app-community-forum-actions button')).toBeNull();
      expect(root().querySelector('app-community-forum-selector generic-dropdown')).toBeNull();
    });
  });

  describe('side blocks', () => {
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const sideBlocks = (): CommunitySideBlocksComponent =>
      fixture.debugElement.query(By.directive(CommunitySideBlocksComponent))
        .componentInstance as CommunitySideBlocksComponent;

    it('fills the aside below «Acerca de» with the community-wide blocks', () => {
      const about = root().querySelector('aside.community-aside generic-section-card');
      const blocks = root().querySelector('aside.community-aside app-community-side-blocks');

      expect(blocks).not.toBeNull();
      expect(about!.compareDocumentPosition(blocks!) & Node.DOCUMENT_POSITION_FOLLOWING).toBe(
        Node.DOCUMENT_POSITION_FOLLOWING,
      );
      expect(sideBlocks().cohortId()).toBe(mockCohortId);
      expect(
        sideBlocks()
          .tags()
          .map(tag => tag.name),
      ).toEqual(['java']);
      expect(sideBlocks().unanswered()).toEqual([]);
    });

    it('filters the feed by a popular tag, keeping the forum', async () => {
      sideBlocks().tagSelected.emit('java');
      await fixture.whenStable();

      const params = new URLSearchParams(router.url.split('?')[1] ?? '');
      expect(params.get('tag')).toBe('java');
      expect(params.get('foro')).toBe('f-1');
    });

    it('adds a second popular tag to the filter instead of replacing the first', async () => {
      sideBlocks().tagSelected.emit('parcial');
      await fixture.whenStable();
      sideBlocks().tagSelected.emit('java');
      await fixture.whenStable();

      const params = new URLSearchParams(router.url.split('?')[1] ?? '');
      expect(params.getAll('tag')).toEqual(['parcial', 'java']);
      expect(params.get('foro')).toBe('f-1');
    });
  });

  describe('management links', () => {
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const links = (): HTMLAnchorElement[] =>
      Array.from(
        root().querySelectorAll<HTMLAnchorElement>(
          '.community-forums nav.management-nav [role="list"] generic-list-item a',
        ),
      );
    const grant = (permissions: Partial<CohortMe['permissions']>): void => {
      store.setMe({ ...mockMe, permissions: { ...mockMe.permissions, ...permissions } });
      fixture.detectChanges();
    };

    it('is not there for students', () => {
      expect(root().querySelector('.management-nav')).toBeNull();
    });

    it('sits below the forums, named by its «Gestión» heading', () => {
      grant({ canManageReports: true, canAssignModerators: true });
      const nav = root().querySelector('nav.management-nav');
      const forums = root().querySelector('.community-forums app-community-forum-selector');

      expect(nav?.getAttribute('aria-labelledby')).toBe(nav?.querySelector('h2')?.id);
      expect(nav?.querySelector('h2')?.textContent?.trim()).toBe('community.management.title');
      expect(forums!.compareDocumentPosition(nav!) & Node.DOCUMENT_POSITION_FOLLOWING).toBe(
        Node.DOCUMENT_POSITION_FOLLOWING,
      );
    });

    it('has a decorative icon in its heading, like the other blocks of the column', () => {
      grant({ canManageReports: true, canAssignModerators: true });
      const icon = root().querySelector('nav.management-nav h2 generic-icon');

      expect(icon?.getAttribute('name')).toBe('sliders');
      expect(icon?.getAttribute('aria-hidden')).toBe('true');
    });

    it('links the single moderation screen with canManageReports', () => {
      grant({ canManageReports: true, canAssignModerators: true });

      expect(links().map(link => [link.textContent?.trim(), link.getAttribute('href')])).toEqual([
        ['community.management.moderation', `/courses/${mockCohortId}/community/moderation`],
      ]);
    });

    it('is not there with only the moderators permission: that panel lives inside moderation', () => {
      grant({ canManageReports: false, canAssignModerators: true, canViewAudit: true });

      expect(root().querySelector('.management-nav')).toBeNull();
    });

    it('gives a student moderator the same single link', () => {
      store.setMe({
        ...mockMe,
        cohortRole: 'STUDENT',
        isCohortModerator: true,
        permissions: { ...mockMe.permissions, canManageReports: true, canAssignModerators: false },
      });
      fixture.detectChanges();

      expect(links().map(link => [link.textContent?.trim(), link.getAttribute('href')])).toEqual([
        ['community.management.moderation', `/courses/${mockCohortId}/community/moderation`],
      ]);
    });
  });

  describe('pending reports badge', () => {
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const badge = (): HTMLElement | null =>
      root().querySelector('nav.management-nav generic-badge');
    const grant = (permissions: Partial<CohortMe['permissions']>): void => {
      store.setMe({ ...mockMe, permissions: { ...mockMe.permissions, ...permissions } });
      fixture.detectChanges();
    };
    /** Builds the page again so its pending-reports resource reads the new total. */
    const rerender = async (): Promise<void> => {
      fixture = TestBed.createComponent(CommunityPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
    };

    it('shows no badge while no report waits', () => {
      grant({ canManageReports: true });

      expect(badge()).toBeNull();
    });

    it('counts the pending reports in a red badge named for screen readers', async () => {
      grant({ canManageReports: true });
      pendingReportsTotal = 7;
      await rerender();

      expect(badge()).not.toBeNull();
      expect(badge()?.textContent?.trim()).toBe('7');
      expect(badge()?.getAttribute('tone')).toBe('danger');
      expect(badge()?.getAttribute('aria-label')).toBe('community.management.pendingAria');
    });

    it('reads the reports only when the person may moderate', () => {
      const query = communityService.reportPage.mock.calls[0][0] as () => unknown;
      expect(query()).toBeUndefined();

      grant({ canManageReports: true });
      expect(query()).toEqual({ cohortId: mockCohortId, status: 'PENDING', page: 0, size: 1 });
    });
  });

  describe('feed views', () => {
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const viewsNav = (): CommunityViewsNavComponent =>
      fixture.debugElement.query(By.directive(CommunityViewsNavComponent))
        .componentInstance as CommunityViewsNavComponent;
    const feedCmp = (): CommunityFeedComponent =>
      fixture.debugElement.query(By.directive(CommunityFeedComponent))
        .componentInstance as CommunityFeedComponent;
    const urlParams = (): URLSearchParams => new URLSearchParams(router.url.split('?')[1] ?? '');

    it('lists the views in the left column, above the forums', () => {
      const views = root().querySelector('.community-forums app-community-views-nav');
      const forums = root().querySelector('.community-forums app-community-forum-selector');

      expect(views).not.toBeNull();
      expect(views!.compareDocumentPosition(forums!) & Node.DOCUMENT_POSITION_FOLLOWING).toBe(
        Node.DOCUMENT_POSITION_FOLLOWING,
      );
      expect(viewsNav().tab()).toBe('recent');
    });

    it('opens a view keeping the forum and going back to the first page', async () => {
      await router.navigate([], { queryParams: { foro: 'f-2', page: 3 } });
      await fixture.whenStable();

      viewsNav().tabSelected.emit('unanswered');
      await fixture.whenStable();

      expect(urlParams().get('tab')).toBe('unanswered');
      expect(urlParams().get('foro')).toBe('f-2');
      expect(urlParams().has('page')).toBe(false);
    });

    it('switches the sort of «Todas» through the URL', async () => {
      feedCmp().sortChange.emit('popular');
      await fixture.whenStable();

      expect(urlParams().get('tab')).toBe('popular');
      expect(urlParams().get('foro')).toBe('f-1');
    });
  });

  describe('selection and URL', () => {
    it('selects the forum and replaces the URL entry instead of pushing history', () => {
      const navigateSpy = vi.spyOn(router, 'navigate');
      navigateSpy.mockClear();

      component.onForumSelected('f-2');

      expect(store.selectedForumId()).toBe('f-2');
      expect(navigateSpy).toHaveBeenCalledWith(
        [],
        // Another forum starts at its first page.
        expect.objectContaining({ queryParams: { foro: 'f-2', page: null }, replaceUrl: true }),
      );
    });

    it('follows ?foro= when the URL changes, as on back and forward', async () => {
      await router.navigate([], { queryParams: { foro: 'f-2' } });
      await fixture.whenStable();

      expect(store.selectedForumId()).toBe('f-2');
    });

    it('falls back to All Forums and removes ?foro= from the URL when the forum does not exist', async () => {
      await router.navigate([], { queryParams: { foro: 'ghost' } });
      await fixture.whenStable();

      expect(store.selectedForumId()).toBeNull();
      expect(router.url).not.toContain('foro=');
    });

    it('selects All Forums and removes ?foro= from the URL when selecting the empty option', () => {
      const navigateSpy = vi.spyOn(router, 'navigate');
      navigateSpy.mockClear();

      component.onForumSelected('');

      expect(store.selectedForumId()).toBeNull();
      expect(navigateSpy).toHaveBeenCalledWith(
        [],
        expect.objectContaining({ queryParams: { foro: null, page: null }, replaceUrl: true }),
      );
    });

    it('shows the feed of every forum, titled «All forums», when no forum is selected', async () => {
      await router.navigate([], { queryParams: { foro: null }, queryParamsHandling: 'merge' });
      await fixture.whenStable();
      fixture.detectChanges();

      const root = fixture.nativeElement as HTMLElement;
      expect(store.selectedForum()).toBeNull();
      expect(root.querySelector('#selected-forum-title')?.textContent?.trim()).toBe(
        'community.forums.allForums',
      );
      expect(fixture.debugElement.query(By.directive(CommunityFeedComponent))).not.toBeNull();
      expect(root.querySelector('.forum-hero app-community-forum-actions')).toBeNull();
    });

    it('keeps the selection when the list is reloaded before the URL catches up', () => {
      store.setSelectedForumId('f-2');

      store.replaceForums([...mockForums]);
      fixture.detectChanges();

      expect(store.selectedForumId()).toBe('f-2');
    });

    it('lets an archived forum be selected from the URL', async () => {
      await router.navigate([], { queryParams: { foro: 'f-archived' } });
      await fixture.whenStable();

      expect(store.selectedForumId()).toBe('f-archived');
    });
  });

  describe('forum list and panel', () => {
    it('lists the forums in the left area, with the management actions next to the heading', () => {
      store.setMe({ ...mockMe, permissions: { ...mockMe.permissions, canCreateForums: true } });
      fixture.detectChanges();

      const left = (fixture.nativeElement as HTMLElement).querySelector('.community-forums');
      expect(
        left?.querySelectorAll('app-community-forum-selector [role="list"] generic-list-item')
          .length,
      ).toBe(3);
      expect(left?.querySelector('nav app-community-forum-actions button')).toBeTruthy();
    });

    it('passes every forum, archived ones included, to the selector', () => {
      const selector = fixture.debugElement.query(By.directive(CommunityForumSelectorComponent));
      const forums = (selector.componentInstance as CommunityForumSelectorComponent).forums();

      expect(forums.length).toBe(3);
      expect(forums.some(f => f.isArchived)).toBe(true);
    });

    it('puts the search in the full-width hero, above the sort', () => {
      const root = fixture.nativeElement as HTMLElement;
      const search = root.querySelector('.forum-hero generic-search-field');
      const sort = root.querySelector('app-community-feed generic-segmented');

      expect(search).toBeTruthy();
      expect(sort).toBeTruthy();
      expect(search!.compareDocumentPosition(sort!) & Node.DOCUMENT_POSITION_FOLLOWING).toBe(
        Node.DOCUMENT_POSITION_FOLLOWING,
      );
      expect(root.querySelector('#selected-forum-title')?.textContent?.trim()).toBe('General');
    });

    it('binds the search field two ways to the feed search text', () => {
      const field = fixture.debugElement.query(By.directive(GenericSearchField))
        .componentInstance as GenericSearchField;

      expect(field.label()).toBe('community.feed.search.label');
      field.value.set('spring');
      expect(component.feed.searchText()).toBe('spring');

      component.feed.searchText.set('jpa');
      fixture.detectChanges();
      expect(field.value()).toBe('jpa');
    });

    it('marks an archived forum with a badge and an explanatory notice', () => {
      store.setSelectedForumId('f-archived');
      fixture.detectChanges();

      const root = fixture.nativeElement as HTMLElement;
      expect(root.querySelector('.forum-hero generic-badge')?.textContent).toContain(
        'community.forums.archivedBadge',
      );
      expect(root.textContent).toContain('community.forums.archivedNotice');
    });

    it('offers no composer and opens no drawer for an archived selected forum', () => {
      store.setSelectedForumId('f-archived');
      fixture.detectChanges();

      expect(component.canCompose()).toBe(false);
      expect((fixture.nativeElement as HTMLElement).querySelector('.composer')).toBeNull();
      component.openQuestionDrawer();
      expect(component.isQuestionDrawerOpen()).toBe(false);
    });

    it('shows no archived notice for an active forum', () => {
      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelector('.forum-hero generic-badge')).toBeNull();
      expect(root.textContent).not.toContain('community.forums.archivedNotice');
    });
  });

  describe('permissions', () => {
    const grantForumPermission = (): void =>
      store.setMe({ ...mockMe, permissions: { ...mockMe.permissions, canCreateForums: true } });

    it('renders no management controls without can_create_forums', () => {
      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelector('app-community-forum-actions button')).toBeNull();
    });

    it('renders the management controls with can_create_forums', () => {
      grantForumPermission();
      fixture.detectChanges();

      const root = fixture.nativeElement as HTMLElement;
      expect(root.querySelector('app-community-forum-actions button')).toBeTruthy();
    });

    it('keeps the controls visible but disabled when the community is read only', () => {
      grantForumPermission();
      store.setCommunity({ ...mockCommunity, status: 'READ_ONLY' });
      fixture.detectChanges();

      const root = fixture.nativeElement as HTMLElement;
      const control = root.querySelector('app-community-forum-actions button');
      expect(control?.getAttribute('aria-disabled')).toBe('true');
    });
  });

  describe('forum limit', () => {
    const manyForums = (count: number): Forum[] =>
      Array.from({ length: count }, (_, index) => ({
        ...mockForums[0],
        id: `g-${index}`,
        title: `Foro ${index}`,
        displayOrder: index,
      }));
    const createButton = (): HTMLButtonElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
        'app-community-forum-actions button[data-action="create"]',
      );

    beforeEach(() => {
      store.setMe({ ...mockMe, permissions: { ...mockMe.permissions, canCreateForums: true } });
    });

    it('keeps «Nuevo foro» enabled with room left', () => {
      store.setForums(manyForums(49));
      fixture.detectChanges();

      expect(component.isForumLimitReached()).toBe(false);
      expect(createButton()?.getAttribute('aria-disabled')).toBeNull();
    });

    it('disables «Nuevo foro» with a hint at 50 forums, archived ones included', () => {
      store.setForums([...manyForums(49), { ...mockForums[2], id: 'g-last' }]);
      fixture.detectChanges();

      expect(component.isForumLimitReached()).toBe(true);
      expect(createButton()?.getAttribute('aria-disabled')).toBe('true');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector(
          'app-community-forum-actions [data-role="limit-hint"]',
        ),
      ).not.toBeNull();
    });

    it('does not open the create drawer at the limit', () => {
      store.setForums(manyForums(50));

      component.openCreateForm();

      expect(component.isFormOpen()).toBe(false);
    });

    it('shows the limit message, with the max, in the drawer when the server refuses', () => {
      communityService.createForum.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: {
                type: 'https://tpi.utn.edu.ar/problems/forum-limit-reached',
                params: { max: 50 },
              },
            }),
        ),
      );
      component.openCreateForm();

      component.submitForm({ title: 'Uno más', description: '' });

      expect(component.isFormOpen()).toBe(true);
      expect(component.formError()).toBe('community.forums.errors.limitReached');
      expect(component.formErrorParams()).toEqual({ max: 50 });
    });

    it('clears the message and its values when the drawer is opened again', () => {
      communityService.createForum.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: { type: 'https://tpi.utn.edu.ar/problems/forum-limit-reached' },
            }),
        ),
      );
      component.openCreateForm();
      component.submitForm({ title: 'Uno más', description: '' });

      component.openCreateForm();

      expect(component.formError()).toBeNull();
      expect(component.formErrorParams()).toEqual({});
    });
  });

  describe('create and edit', () => {
    const value = { title: 'Nuevo', description: 'Desc' };
    const created: Forum = {
      ...mockForums[0],
      id: 'f-new',
      title: 'Nuevo',
      description: 'Desc',
      displayOrder: 3,
    };

    it('opens the drawer empty to create', () => {
      component.openCreateForm();

      expect(component.isFormOpen()).toBe(true);
      expect(component.editingForum()).toBeNull();
    });

    it('opens the drawer with the selected forum to edit', () => {
      component.openEditForm(mockForums[0]);

      expect(component.isFormOpen()).toBe(true);
      expect(component.editingForum()?.id).toBe('f-1');
    });

    it('creates, reloads the list from the server, selects the new forum and closes', () => {
      communityService.createForum.mockReturnValue(of(created));
      const toast = vi.spyOn(TestBed.inject(ToastService), 'show');
      component.openCreateForm();

      expect(forumsRequest?.()).toBeUndefined();
      component.submitForm(value);

      expect(communityService.createForum).toHaveBeenCalledWith(mockCohortId, value);
      expect(forumsRequest?.()).toBe(mockCohortId);
      expect(store.forums().map(f => f.id)).not.toContain('f-new');
      answerForums([...mockForums, created]);
      expect(store.forums().map(f => f.id)).toContain('f-new');
      expect(store.selectedForumId()).toBe('f-new');
      expect(component.isFormOpen()).toBe(false);
      expect(component.isSubmitting()).toBe(false);
      expect(toast).toHaveBeenCalledWith('community.forums.toast.created', { tone: 'success' });
    });

    it('updates the edited forum and keeps the server order', () => {
      const updated: Forum = { ...mockForums[0], title: 'General 2', displayOrder: 5 };
      communityService.updateForum.mockReturnValue(of(updated));
      component.openEditForm(mockForums[0]);

      component.submitForm({ title: 'General 2', description: 'Desc' });
      answerForums([mockForums[2], mockForums[1], updated]);

      expect(communityService.updateForum).toHaveBeenCalledWith('f-1', {
        title: 'General 2',
        description: 'Desc',
      });
      expect(store.forums().map(f => f.id)).toEqual(['f-archived', 'f-2', 'f-1']);
      expect(component.isFormOpen()).toBe(false);
    });

    it('merges the saved forum locally when the reload fails, so the list is never stale', () => {
      communityService.createForum.mockReturnValue(of(created));
      component.openCreateForm();

      component.submitForm(value);
      failForums();

      expect(store.forums().map(f => f.id)).toContain('f-new');
    });

    it('keeps the drawer open and maps a 422 to the matching field', () => {
      communityService.createForum.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 422,
              error: {
                type: 'https://community/problems/validation-failed',
                errors: [{ field: 'title', message: 'must not be blank' }],
              },
            }),
        ),
      );
      component.openCreateForm();

      component.submitForm(value);

      expect(component.isFormOpen()).toBe(true);
      expect(component.isSubmitting()).toBe(false);
      expect(component.fieldErrors()).toEqual({
        title: 'community.forums.errors.field.title',
      });
    });

    it('shows a callout message for a read-only 409 and does not close the drawer', () => {
      communityService.createForum.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: { type: 'https://community/problems/community-read-only' },
            }),
        ),
      );
      component.openCreateForm();

      component.submitForm(value);

      expect(component.isFormOpen()).toBe(true);
      expect(component.formError()).toBe('community.forums.errors.readOnly');
    });

    it('ignores a second submit while one is in flight', () => {
      communityService.createForum.mockReturnValue(new Observable<Forum>());
      component.openCreateForm();

      component.submitForm(value);
      component.submitForm(value);

      expect(communityService.createForum).toHaveBeenCalledTimes(1);
      expect(component.isSubmitting()).toBe(true);
    });

    it('closes an untouched drawer right away', () => {
      component.openCreateForm();
      fixture.detectChanges();

      component.closeForm();

      expect(component.isFormOpen()).toBe(false);
      expect(component.isForumDiscardConfirmOpen()).toBe(false);
    });

    it('asks before dropping a changed draft, and keeps it when the person goes back', () => {
      component.openCreateForm();
      fixture.detectChanges();
      const title = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
        'app-community-forum-form input',
      )!;
      title.value = 'Dudas del parcial';
      title.dispatchEvent(new Event('input'));
      fixture.detectChanges();

      component.closeForm();
      expect(component.isFormOpen()).toBe(true);
      expect(component.isForumDiscardConfirmOpen()).toBe(true);

      component.cancelForumDiscard();
      expect(component.isFormOpen()).toBe(true);
      expect(component.isForumDiscardConfirmOpen()).toBe(false);

      component.closeForm();
      component.confirmForumDiscard();
      expect(component.isFormOpen()).toBe(false);
    });

    it('does not close the drawer while submitting', () => {
      communityService.createForum.mockReturnValue(new Observable<Forum>());
      component.openCreateForm();
      component.submitForm(value);

      component.closeForm();

      expect(component.isFormOpen()).toBe(true);
    });
  });

  describe('reorder forums', () => {
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const selector = (): CommunityForumSelectorComponent =>
      fixture.debugElement.query(By.directive(CommunityForumSelectorComponent))
        .componentInstance as CommunityForumSelectorComponent;
    const grantForumPermission = (): void =>
      store.setMe({ ...mockMe, permissions: { ...mockMe.permissions, canCreateForums: true } });
    const ids = (): string[] => store.forums().map(f => f.id);
    const reorderButton = (): HTMLButtonElement | null =>
      root().querySelector<HTMLButtonElement>(
        'app-community-forum-selector [data-action="reorder"]',
      );
    const reorderList = (): CommunityForumReorderComponent | null =>
      (fixture.debugElement.query(By.directive(CommunityForumReorderComponent))
        ?.componentInstance as CommunityForumReorderComponent | undefined) ?? null;
    const openDrawer = (): void => {
      reorderButton()?.click();
      fixture.detectChanges();
    };
    const reordered = ['f-archived', 'f-1', 'f-2'];
    const serverList: Forum[] = reordered.map((id, index) => ({
      ...mockForums.find(f => f.id === id)!,
      displayOrder: index,
    }));

    it('makes the selector sortable only for staff with a writable community', () => {
      expect(selector().sortable()).toBe(false);

      grantForumPermission();
      fixture.detectChanges();
      expect(selector().sortable()).toBe(true);

      store.setCommunity({ ...mockCommunity, status: 'READ_ONLY' });
      fixture.detectChanges();
      expect(selector().sortable()).toBe(false);
    });

    it('does not make the selector sortable for a student', () => {
      store.setMe({
        ...mockMe,
        cohortRole: 'STUDENT',
        permissions: { ...mockMe.permissions, canCreateForums: true },
      });
      fixture.detectChanges();

      expect(selector().sortable()).toBe(false);
    });

    it('shows the new order at once, saves the full list and adopts the server list', () => {
      grantForumPermission();
      fixture.detectChanges();
      openDrawer();
      const pending = new Subject<Forum[]>();
      communityService.reorderForums.mockReturnValue(pending);

      reorderList()?.orderChanged.emit(reordered);
      fixture.detectChanges();

      expect(communityService.reorderForums).toHaveBeenCalledWith(mockCohortId, reordered);
      expect(ids()).toEqual(reordered);
      expect(component.isReordering()).toBe(true);
      expect(reorderList()?.busy()).toBe(true);

      pending.next(serverList);
      pending.complete();
      fixture.detectChanges();

      expect(component.isReordering()).toBe(false);
      expect(reorderList()?.busy()).toBe(false);
      expect(store.forums()).toEqual(serverList);
      expect(store.selectedForumId()).toBe('f-1');
    });

    it('goes back to the previous order and tells the person when saving fails', () => {
      grantForumPermission();
      const toast = vi.spyOn(TestBed.inject(ToastService), 'show');
      const before = store.forums();
      communityService.reorderForums.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );

      component.onForumsReordered(reordered);
      fixture.detectChanges();

      expect(store.forums()).toBe(before);
      expect(ids()).toEqual(['f-1', 'f-2', 'f-archived']);
      expect(component.isReordering()).toBe(false);
      expect(toast).toHaveBeenCalledWith('community.forums.errors.unavailable', { tone: 'danger' });
    });

    it('explains a rejected list (422) with the reorder message, never with a form field', () => {
      grantForumPermission();
      const toast = vi.spyOn(TestBed.inject(ToastService), 'show');
      communityService.reorderForums.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 422,
              error: { type: 'https://community/problems/validation-failed' },
            }),
        ),
      );

      component.onForumsReordered(reordered);

      expect(ids()).toEqual(['f-1', 'f-2', 'f-archived']);
      expect(toast).toHaveBeenCalledWith('community.forums.errors.reorderFailed', {
        tone: 'danger',
      });
    });

    it('tells a read-only 409 with its own message and restores the order', () => {
      grantForumPermission();
      const toast = vi.spyOn(TestBed.inject(ToastService), 'show');
      communityService.reorderForums.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: { type: 'https://community/problems/community-read-only' },
            }),
        ),
      );

      component.onForumsReordered(reordered);

      expect(ids()).toEqual(['f-1', 'f-2', 'f-archived']);
      expect(toast).toHaveBeenCalledWith('community.forums.errors.readOnly', { tone: 'danger' });
    });

    it('ignores a new drop while the previous order is being saved', () => {
      grantForumPermission();
      communityService.reorderForums.mockReturnValue(new Observable<Forum[]>());

      component.onForumsReordered(reordered);
      component.onForumsReordered(['f-2', 'f-1', 'f-archived']);

      expect(communityService.reorderForums).toHaveBeenCalledTimes(1);
      expect(ids()).toEqual(reordered);
    });

    it('does nothing without permission or in a read-only community', () => {
      component.onForumsReordered(reordered);
      expect(communityService.reorderForums).not.toHaveBeenCalled();

      grantForumPermission();
      store.setCommunity({ ...mockCommunity, status: 'READ_ONLY' });
      component.onForumsReordered(reordered);

      expect(communityService.reorderForums).not.toHaveBeenCalled();
      expect(ids()).toEqual(['f-1', 'f-2', 'f-archived']);
    });

    it('offers «Ordenar foros» to staff, and the drawer with the list only once it is used', () => {
      grantForumPermission();
      fixture.detectChanges();

      expect(reorderButton()).not.toBeNull();
      expect(component.isReorderOpen()).toBe(false);
      expect(reorderList()).toBeNull();
      expect(root().querySelector('generic-reorder-list')).toBeNull();
      // The forum column keeps its plain rows whatever happens in the drawer.
      expect(
        root().querySelectorAll('app-community-forum-selector generic-list-item'),
      ).toHaveLength(3);

      openDrawer();

      expect(component.isReorderOpen()).toBe(true);
      expect(reorderList()).not.toBeNull();
      expect(root().querySelector('app-community-forum-selector generic-reorder-list')).toBeNull();
      expect(
        root().querySelectorAll('app-community-forum-selector generic-list-item'),
      ).toHaveLength(3);
    });

    it('titles the drawer with the dictionary and lists every forum, archived included', () => {
      grantForumPermission();
      fixture.detectChanges();

      openDrawer();

      const drawer = root().querySelector('generic-drawer [role="dialog"]');
      expect(drawer?.textContent).toContain('community.forums.reorder.drawerTitle');
      expect(drawer?.textContent).toContain('community.forums.reorder.drawerSubtitle');
      expect(
        reorderList()
          ?.forums()
          .map(f => f.id),
      ).toEqual(['f-1', 'f-2', 'f-archived']);
      expect(root().querySelectorAll('generic-drawer .tpi-reorder-item')).toHaveLength(3);
    });

    it('saves the order of a move made in the kit list of the drawer', () => {
      grantForumPermission();
      communityService.reorderForums.mockReturnValue(new Observable<Forum[]>());
      fixture.detectChanges();
      openDrawer();

      root()
        .querySelectorAll<HTMLElement>('generic-drawer .tpi-reorder-item')[0]
        .querySelectorAll<HTMLButtonElement>('.tpi-move-btn')[1]
        .click();

      expect(communityService.reorderForums).toHaveBeenCalledWith(mockCohortId, [
        'f-2',
        'f-1',
        'f-archived',
      ]);
      expect(ids()).toEqual(['f-2', 'f-1', 'f-archived']);
    });

    it('disables the list of the drawer while the order is being saved', () => {
      grantForumPermission();
      communityService.reorderForums.mockReturnValue(new Observable<Forum[]>());
      fixture.detectChanges();
      openDrawer();

      reorderList()?.orderChanged.emit(reordered);
      fixture.detectChanges();

      expect(reorderList()?.busy()).toBe(true);
      const handles = root().querySelectorAll<HTMLButtonElement>('generic-drawer .tpi-drag-handle');
      expect(handles.length).toBe(3);
      expect(Array.from(handles).every(handle => handle.disabled)).toBe(true);
    });

    it('puts the list of the drawer back to the previous order when saving fails', () => {
      grantForumPermission();
      communityService.reorderForums.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );
      fixture.detectChanges();
      openDrawer();

      reorderList()?.orderChanged.emit(reordered);
      fixture.detectChanges();

      expect(ids()).toEqual(['f-1', 'f-2', 'f-archived']);
      const labels = Array.from(root().querySelectorAll('generic-drawer .tpi-item-label'), label =>
        label.textContent?.trim(),
      );
      expect(labels).toEqual(['General', 'Dudas TP', 'Foro Viejo']);
    });

    it('lets the drawer be closed, even while saving, and the save goes on', () => {
      grantForumPermission();
      const pending = new Subject<Forum[]>();
      communityService.reorderForums.mockReturnValue(pending);
      fixture.detectChanges();
      openDrawer();
      reorderList()?.orderChanged.emit(reordered);
      fixture.detectChanges();

      component.closeReorder();
      fixture.detectChanges();
      expect(component.isReorderOpen()).toBe(false);
      expect(reorderList()).toBeNull();
      expect(component.isReordering()).toBe(true);

      pending.next(serverList);
      pending.complete();
      expect(component.isReordering()).toBe(false);
      expect(store.forums()).toEqual(serverList);
    });

    it('closes the drawer when reordering stops being possible', () => {
      grantForumPermission();
      fixture.detectChanges();
      openDrawer();
      expect(component.isReorderOpen()).toBe(true);

      store.setCommunity({ ...mockCommunity, status: 'READ_ONLY' });
      fixture.detectChanges();

      expect(component.isReorderOpen()).toBe(false);
      expect(reorderList()).toBeNull();
    });

    it('does not open the drawer without permission or with a single forum', () => {
      component.openReorder();
      expect(component.isReorderOpen()).toBe(false);

      grantForumPermission();
      store.setForums([mockForums[0]]);
      component.openReorder();

      expect(component.isReorderOpen()).toBe(false);
    });

    it('offers no «Ordenar» button to people who cannot manage forums', () => {
      expect(
        root().querySelector('app-community-forum-selector [data-action="reorder"]'),
      ).toBeNull();
    });
  });

  describe('question editor drawer', () => {
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const drawerEditor = (): Element | null =>
      root().querySelector('.question-drawer [role="dialog"] app-post-editor');
    const editorPage = (): PostEditorPageComponent =>
      fixture.debugElement.query(By.directive(PostEditorPageComponent))
        .componentInstance as PostEditorPageComponent;
    const closeButton = (): HTMLButtonElement | null =>
      root().querySelector(
        '.question-drawer [role="dialog"] button[aria-label="community.questionDrawer.close"]',
      );

    function openFromHeader(): void {
      root().querySelector<HTMLButtonElement>('.community-main .composer button')?.click();
      fixture.detectChanges();
    }

    it('opens the editor in a drawer, on the current forum, without leaving the feed', () => {
      const navigate = vi.spyOn(router, 'navigate');
      const navigateByUrl = vi.spyOn(router, 'navigateByUrl');

      expect(drawerEditor()).toBeNull();
      openFromHeader();

      expect(drawerEditor()).not.toBeNull();
      const editor = fixture.debugElement.query(By.directive(PostEditorComponent))
        .componentInstance as PostEditorComponent;
      expect(editor.selectedForumId()).toBe('f-1');
      expect(navigate).not.toHaveBeenCalled();
      expect(navigateByUrl).not.toHaveBeenCalled();
    });

    it('closes right away when nothing was written', () => {
      openFromHeader();

      closeButton()?.click();
      fixture.detectChanges();

      expect(drawerEditor()).toBeNull();
    });

    it('asks before closing when there are unsaved changes, and keeps the drawer open', () => {
      openFromHeader();
      editorPage().formDirty.set(true);
      fixture.detectChanges();

      closeButton()?.click();
      fixture.detectChanges();

      expect(drawerEditor()).not.toBeNull();
      expect(root().querySelector('[role="alertdialog"]')).not.toBeNull();
    });

    it('closes once the person confirms they want to discard the question', async () => {
      openFromHeader();
      editorPage().formDirty.set(true);
      fixture.detectChanges();
      closeButton()?.click();
      fixture.detectChanges();

      editorPage().resolveLeave(true);
      await fixture.whenStable();
      fixture.detectChanges();

      expect(drawerEditor()).toBeNull();
    });

    it('closes after publishing without navigating', () => {
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      communityService.createPost.mockReturnValue(
        of({ id: 'post-9', forumId: 'f-1', postType: 'QUESTION' }),
      );
      openFromHeader();

      editorPage().onSubmit({
        forumId: 'f-1',
        postType: 'QUESTION',
        challengeId: null,
        title: '¿Cómo implementar DFS en Java?',
        contentMarkdown: 'Tengo una duda con el algoritmo...',
        tags: ['java'],
      });
      fixture.detectChanges();

      expect(drawerEditor()).toBeNull();
      expect(navigate).not.toHaveBeenCalled();
    });
  });

  describe('actions of a forum row', () => {
    const selector = (): CommunityForumSelectorComponent =>
      fixture.debugElement.query(By.directive(CommunityForumSelectorComponent))
        .componentInstance as CommunityForumSelectorComponent;
    const other = mockForums[1];

    beforeEach(() => {
      // f-1 is the selected forum; every action below is about f-2 or the archived one.
      store.setMe({ ...mockMe, permissions: { ...mockMe.permissions, canCreateForums: true } });
      fixture.detectChanges();
    });

    it('lets the selector manage the rows only for staff of a writable community', () => {
      expect(selector().manageable()).toBe(true);

      store.setCommunity({ ...mockCommunity, status: 'READ_ONLY' });
      fixture.detectChanges();
      expect(selector().manageable()).toBe(false);
    });

    it('opens the edit drawer on the given forum and keeps the selection', () => {
      selector().forumAction.emit({ action: 'edit', forum: other });

      expect(component.isFormOpen()).toBe(true);
      expect(component.editingForum()?.id).toBe('f-2');
      expect(store.selectedForumId()).toBe('f-1');
    });

    it('saving the edit of another forum keeps the current selection', () => {
      const updated: Forum = { ...other, title: 'Dudas TP 2' };
      communityService.updateForum.mockReturnValue(of(updated));
      selector().forumAction.emit({ action: 'edit', forum: other });

      component.submitForm({ title: 'Dudas TP 2', description: '' });
      answerForums([mockForums[0], updated, mockForums[2]]);

      expect(communityService.updateForum).toHaveBeenCalledWith('f-2', {
        title: 'Dudas TP 2',
        description: '',
      });
      expect(store.selectedForumId()).toBe('f-1');
    });

    it('asks to archive the given forum and archives it without selecting it', () => {
      const archivedOther: Forum = { ...other, isArchived: true };
      communityService.updateForum.mockReturnValue(of(archivedOther));
      selector().forumAction.emit({ action: 'archive', forum: other });

      expect(component.isArchiveConfirmOpen()).toBe(true);
      expect(component.forumToArchive()?.id).toBe('f-2');

      component.confirmArchive();

      expect(communityService.updateForum).toHaveBeenCalledWith('f-2', { isArchived: true });
      expect(store.forums().find(f => f.id === 'f-2')?.isArchived).toBe(true);
      expect(store.selectedForumId()).toBe('f-1');
    });

    it('restores the given archived forum right away and keeps the selection', () => {
      const restored: Forum = { ...mockForums[2], isArchived: false };
      communityService.updateForum.mockReturnValue(of(restored));
      selector().forumAction.emit({ action: 'restore', forum: mockForums[2] });

      expect(communityService.updateForum).toHaveBeenCalledWith('f-archived', {
        isArchived: false,
      });
      expect(store.forums().find(f => f.id === 'f-archived')?.isArchived).toBe(false);
      expect(store.selectedForumId()).toBe('f-1');
    });

    it('asks to delete the given forum, not the selected one', () => {
      selector().forumAction.emit({ action: 'delete', forum: other });

      expect(component.isForumDeleteConfirmOpen()).toBe(true);
      expect(component.forumToDelete()?.id).toBe('f-2');
      expect(communityService.deleteForum).not.toHaveBeenCalled();
    });
  });

  describe('archive and restore', () => {
    const archived: Forum = { ...mockForums[0], isArchived: true };

    it('asks with a destructive confirmation, since it blocks new questions for the whole cohort', () => {
      component.requestArchive(mockForums[0]);
      fixture.detectChanges();

      const modal = fixture.debugElement
        .queryAll(By.directive(GenericConfirmModal))
        .map(debug => debug.componentInstance as GenericConfirmModal)
        .find(candidate => candidate.title() === 'community.forums.archiveConfirm.title');

      expect(modal?.open()).toBe(true);
      expect(modal?.destructive()).toBe(true);
    });

    it('asks for confirmation before archiving and does not call the server yet', () => {
      component.requestArchive(mockForums[0]);

      expect(component.isArchiveConfirmOpen()).toBe(true);
      expect(component.forumToArchive()?.id).toBe('f-1');
      expect(communityService.updateForum).not.toHaveBeenCalled();
    });

    it('archives after the confirmation, updates the forum in place and stays on it', () => {
      communityService.updateForum.mockReturnValue(of(archived));
      communityService.getForums.mockClear();
      component.requestArchive(mockForums[0]);

      component.confirmArchive();

      expect(communityService.updateForum).toHaveBeenCalledWith('f-1', { isArchived: true });
      expect(communityService.getForums).not.toHaveBeenCalled();
      expect(store.forums().find(f => f.id === 'f-1')?.isArchived).toBe(true);
      expect(store.forums().map(f => f.id)).toEqual(mockForums.map(f => f.id));
      expect(store.selectedForumId()).toBe('f-1');
      expect(component.isArchiveConfirmOpen()).toBe(false);
    });

    it('does nothing when the confirmation is cancelled', () => {
      component.requestArchive(mockForums[0]);

      component.cancelArchive();

      expect(communityService.updateForum).not.toHaveBeenCalled();
      expect(component.isArchiveConfirmOpen()).toBe(false);
      expect(component.forumToArchive()).toBeNull();
    });

    it('does not offer to archive a forum that is already archived', () => {
      store.setSelectedForumId('f-archived');

      component.requestArchive(mockForums[2]);

      expect(component.isArchiveConfirmOpen()).toBe(false);
    });

    it('restores an archived forum right away, without a confirmation', () => {
      const restored: Forum = { ...mockForums[2], isArchived: false };
      communityService.updateForum.mockReturnValue(of(restored));
      communityService.getForums.mockClear();
      store.setSelectedForumId('f-archived');

      component.restoreForum(mockForums[2]);

      expect(component.isArchiveConfirmOpen()).toBe(false);
      expect(communityService.updateForum).toHaveBeenCalledWith('f-archived', {
        isArchived: false,
      });
      expect(communityService.getForums).not.toHaveBeenCalled();
      expect(store.forums().find(f => f.id === 'f-archived')?.isArchived).toBe(false);
      expect(store.selectedForumId()).toBe('f-archived');
    });

    it('reports a failed archive with a danger toast and leaves the list untouched', () => {
      communityService.updateForum.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 503 })),
      );
      const toast = vi.spyOn(TestBed.inject(ToastService), 'show');
      component.requestArchive(mockForums[0]);

      component.confirmArchive();

      expect(toast).toHaveBeenCalledWith('community.forums.errors.unavailable', {
        tone: 'danger',
      });
      expect(store.forums().find(f => f.id === 'f-1')?.isArchived).toBe(false);
    });
  });

  describe('delete forum', () => {
    const conflict = (): HttpErrorResponse =>
      new HttpErrorResponse({
        status: 409,
        error: { type: 'https://tpi.utn.edu.ar/problems/conflict', status: 409 },
      });

    it('asks for confirmation first and does not call the server yet', () => {
      component.requestForumDelete(mockForums[0]);

      expect(component.isForumDeleteConfirmOpen()).toBe(true);
      expect(component.forumToDelete()?.id).toBe('f-1');
      expect(communityService.deleteForum).not.toHaveBeenCalled();
    });

    it('does nothing when the confirmation is cancelled', () => {
      component.requestForumDelete(mockForums[0]);

      component.cancelForumDelete();

      expect(communityService.deleteForum).not.toHaveBeenCalled();
      expect(component.isForumDeleteConfirmOpen()).toBe(false);
      expect(component.forumToDelete()).toBeNull();
    });

    it('deletes the forum in place and sends the selection to all forums', async () => {
      communityService.deleteForum.mockReturnValue(of(undefined));
      communityService.getForums.mockClear();
      const toast = vi.spyOn(TestBed.inject(ToastService), 'show');
      component.requestForumDelete(mockForums[0]);

      component.confirmForumDelete();
      await fixture.whenStable();

      expect(communityService.deleteForum).toHaveBeenCalledWith('f-1');
      expect(communityService.getForums).not.toHaveBeenCalled();
      expect(store.forums().map(f => f.id)).toEqual(['f-2', 'f-archived']);
      expect(store.selectedForumId()).toBeNull();
      expect(router.url).not.toContain('foro=');
      expect(toast).toHaveBeenCalledWith('community.forums.toast.deleted', { tone: 'success' });
      expect(component.isForumDeleteConfirmOpen()).toBe(false);
    });

    it('keeps the selection when the deleted forum was not the selected one', () => {
      communityService.deleteForum.mockReturnValue(of(undefined));
      store.setSelectedForumId('f-1');
      component.requestForumDelete(mockForums[1]);

      expect(component.forumToDelete()?.id).toBe('f-2');
      component.confirmForumDelete();

      expect(communityService.deleteForum).toHaveBeenCalledWith('f-2');
      expect(store.forums().map(f => f.id)).toEqual(['f-1', 'f-archived']);
      expect(store.selectedForumId()).toBe('f-1');
    });

    it('explains the refusal of a forum with posts and leaves the list untouched', () => {
      communityService.deleteForum.mockReturnValue(throwError(conflict));
      const toast = vi.spyOn(TestBed.inject(ToastService), 'show');
      component.requestForumDelete(mockForums[0]);

      component.confirmForumDelete();

      expect(toast).toHaveBeenCalledWith('community.forums.errors.hasPosts', { tone: 'danger' });
      expect(store.forums().map(f => f.id)).toEqual(mockForums.map(f => f.id));
      expect(store.selectedForumId()).toBe('f-1');
    });

    it('uses its own text for an unexpected failure', () => {
      communityService.deleteForum.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 418 })),
      );
      const toast = vi.spyOn(TestBed.inject(ToastService), 'show');
      component.requestForumDelete(mockForums[0]);

      component.confirmForumDelete();

      expect(toast).toHaveBeenCalledWith('community.forums.errors.deleteUnknown', {
        tone: 'danger',
      });
    });
  });

  describe('states', () => {
    it('renders the loading skeleton while loading', () => {
      store.setLoading(true);
      fixture.detectChanges();

      expect((fixture.nativeElement as HTMLElement).querySelector('generic-skeleton')).toBeTruthy();
    });

    it('renders the empty state when there are no forums', () => {
      store.setForums([]);
      fixture.detectChanges();

      const root = fixture.nativeElement as HTMLElement;
      expect(root.querySelector('generic-empty-state')).toBeTruthy();
      expect(root.querySelector('app-community-feed')).toBeNull();
    });

    it('invites a teacher to create the first forum in the empty state', () => {
      store.setMe({ ...mockMe, permissions: { ...mockMe.permissions, canCreateForums: true } });
      store.setForums([]);
      fixture.detectChanges();

      expect((fixture.nativeElement as HTMLElement).textContent).toContain(
        'community.forums.emptyManageDescription',
      );
    });

    it('renders the shared error state with a retry when the error signal is set', () => {
      store.setError('community.errorState');
      fixture.detectChanges();

      const root = fixture.nativeElement as HTMLElement;
      const error = root.querySelector('app-error-state');
      expect(error?.textContent).toContain('community.errorState.retry');
      expect(root.querySelector('app-community-forum-selector')).toBeNull();

      error!.querySelector<HTMLButtonElement>('button')!.click();
      expect(cohortLoader.retry).toHaveBeenCalledWith(mockCohortId, 'f-1');
    });

    it('lets a teacher create the first forum from the empty state', () => {
      store.setMe({ ...mockMe, permissions: { ...mockMe.permissions, canCreateForums: true } });
      store.setForums([]);
      fixture.detectChanges();

      const action = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
        '.community-main generic-empty-state button',
      );
      expect(action?.textContent).toContain('community.forums.actions.create');
      action!.click();
      expect(component.isFormOpen()).toBe(true);
    });

    it('gives a student only a short text when there are no forums', () => {
      store.setForums([]);
      fixture.detectChanges();

      const empty = (fixture.nativeElement as HTMLElement).querySelector(
        '.community-main generic-empty-state',
      );
      expect(empty?.textContent).toContain('community.emptyForums.description');
      expect(empty?.querySelector('button')).toBeNull();
    });

    it('hides the composer and «Crear publicación» without an active forum to post in', () => {
      store.setForums(mockForums.filter(forum => forum.isArchived));
      fixture.detectChanges();

      const root = fixture.nativeElement as HTMLElement;
      expect(root.querySelector('.composer')).toBeNull();
      expect(aboutBodyButtons(root)).toEqual([]);
    });

    it('navigates to the resolution editor when onPublishResolution is invoked', () => {
      const router = TestBed.inject(Router);
      const navSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      component.onPublishResolution();

      expect(navSpy).toHaveBeenCalledTimes(1);
      expect(navSpy.mock.calls[0]?.[0]).toEqual(['new']);
      expect(navSpy.mock.calls[0]?.[1]?.queryParams).toEqual({
        tipo: 'CHALLENGE_RESOLUTION',
        foro: 'f-1',
        tab: null,
      });
    });

    it('does not navigate in onPublishResolution when community is read-only', () => {
      store.setMe({ ...mockMe, isReadOnly: true });
      const router = TestBed.inject(Router);
      const navSpy = vi.spyOn(router, 'navigate');

      component.onPublishResolution();

      expect(navSpy).not.toHaveBeenCalled();
    });
  });

  describe('feed card actions', () => {
    const feedCmp = (): CommunityFeedComponent =>
      fixture.debugElement.query(By.directive(CommunityFeedComponent))
        .componentInstance as CommunityFeedComponent;

    const feedCard = (overrides: Partial<FeedCard> = {}): FeedCard =>
      ({ id: 'p1', isFeatured: false, postType: 'QUESTION', ...overrides }) as FeedCard;

    const panel = (): PostModerationPanelComponent | undefined =>
      fixture.debugElement.query(By.directive(PostModerationPanelComponent))?.componentInstance as
        PostModerationPanelComponent | undefined;

    it('hands the feed the vote and feature rules of the viewer', () => {
      expect(feedCmp().canVote()).toBe(true);
      expect(feedCmp().currentUserId()).toBe('u-1');
      expect(feedCmp().canFeature()).toBe(false);

      store.setMe({ ...mockMe, permissions: { ...mockMe.permissions, canFeaturePosts: true } });
      fixture.detectChanges();
      expect(feedCmp().canFeature()).toBe(true);

      store.setMe({
        ...mockMe,
        isReadOnly: true,
        permissions: { ...mockMe.permissions, canFeaturePosts: true },
      });
      fixture.detectChanges();
      expect(feedCmp().canVote()).toBe(false);
      expect(feedCmp().canFeature()).toBe(false);
    });

    it('votes through the feed store', () => {
      const vote = vi.spyOn(component.feed, 'vote').mockImplementation(() => undefined);

      feedCmp().vote.emit({ postId: 'p1', value: -1 });

      expect(vote).toHaveBeenCalledWith('p1', -1);
    });

    it('features a question with the reason written in a modal, then reloads the feed and the side column', () => {
      communityService.moderate.mockReturnValue(of({}));
      const reload = vi.spyOn(component.feed, 'reload').mockImplementation(() => undefined);
      const sideReload = vi.spyOn(component.side, 'reload').mockImplementation(() => undefined);
      const toast = vi.spyOn(TestBed.inject(ToastService), 'show');

      feedCmp().featureRequested.emit(feedCard());
      fixture.detectChanges();

      expect((fixture.nativeElement as HTMLElement).querySelector('generic-modal')).not.toBeNull();
      expect(panel()?.action()).toBe('FEATURE');

      panel()?.confirmed.emit({ reason: 'Explica muy bien el error' });
      fixture.detectChanges();

      expect(communityService.moderate).toHaveBeenCalledWith('POST', 'p1', {
        action: 'FEATURE',
        reason: 'Explica muy bien el error',
        reportId: null,
      });
      expect(toast).toHaveBeenCalledWith('community.postModeration.toast.FEATURE', {
        tone: 'success',
      });
      expect(reload).toHaveBeenCalled();
      expect(sideReload).toHaveBeenCalledTimes(1);
      expect(panel()).toBeUndefined();
    });

    it('asks to unfeature a featured question with the same backend action', () => {
      communityService.moderate.mockReturnValue(of({}));
      vi.spyOn(component.feed, 'reload').mockImplementation(() => undefined);

      feedCmp().featureRequested.emit(feedCard({ isFeatured: true }));
      fixture.detectChanges();
      expect(panel()?.action()).toBe('UNFEATURE');

      panel()?.confirmed.emit({ reason: 'Ya no aplica' });

      expect(communityService.moderate).toHaveBeenCalledWith('POST', 'p1', {
        action: 'FEATURE',
        reason: 'Ya no aplica',
        reportId: null,
      });
    });

    it('keeps the modal open with the error when featuring fails, and closes on cancel', () => {
      communityService.moderate.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );

      feedCmp().featureRequested.emit(feedCard());
      fixture.detectChanges();
      panel()?.confirmed.emit({ reason: 'Explica muy bien el error' });
      fixture.detectChanges();

      expect(panel()?.errorKey()).toBe('community.postModeration.errors.generic');

      panel()?.cancelled.emit();
      fixture.detectChanges();
      expect(panel()).toBeUndefined();
    });
  });

  describe('⋮ menu of the cards', () => {
    const feedCmp = (): CommunityFeedComponent =>
      fixture.debugElement.query(By.directive(CommunityFeedComponent))
        .componentInstance as CommunityFeedComponent;

    const discoveryCmp = (): CommunityDiscoveryComponent =>
      fixture.debugElement.query(By.directive(CommunityDiscoveryComponent))
        .componentInstance as CommunityDiscoveryComponent;

    const deleteModal = (): GenericConfirmModal | undefined =>
      fixture.debugElement
        .queryAll(By.directive(GenericConfirmModal))
        .map(debug => debug.componentInstance as GenericConfirmModal)
        // The forum delete confirmation is destructive too, so the post one is told by its title.
        .find(
          modal =>
            modal.destructive() && modal.title() === 'community.thread.deleteConfirm.postTitle',
        );

    const failure = (status: number, type = 'about:blank'): ApiError =>
      new ApiError(
        { type, title: '', status, detail: 'raw backend text', instance: '/x', requestId: 'r' },
        null,
      );

    const editUrl = ['/courses', mockCohortId, 'community', 'posts', 'p1', 'edit'];

    it('hands the cards who is looking, so each one decides its own menu', () => {
      expect(feedCmp().viewer()).toEqual({
        userId: 'u-1',
        cohortRole: 'PROFESSOR',
        isStaff: true,
        isReadOnly: false,
        permissions: mockMe.permissions,
      });

      store.setMe({ ...mockMe, isReadOnly: true });
      fixture.detectChanges();
      expect(feedCmp().viewer()?.isReadOnly).toBe(true);
    });

    it('goes to the unified editor when a feed card asks to edit', () => {
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      feedCmp().editRequested.emit('p1');

      expect(navigate).toHaveBeenCalledWith(editUrl);
    });

    it('goes to the unified editor when a discovery card asks to edit', async () => {
      await router.navigateByUrl('/?foro=f-1');
      await fixture.whenStable();
      fixture.detectChanges();
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      discoveryCmp().editRequested.emit('p1');

      expect(navigate).toHaveBeenCalledWith(editUrl);
    });

    it('asks to confirm with a destructive modal before deleting, and sends nothing yet', () => {
      feedCmp().deleteRequested.emit('p1');
      fixture.detectChanges();

      expect(deleteModal()?.open()).toBe(true);
      expect(deleteModal()?.title()).toBe('community.thread.deleteConfirm.postTitle');
      expect(communityService.deletePost).not.toHaveBeenCalled();
    });

    it('deletes on confirm, drops the post from both stores, refreshes the side column and toasts, without reloading the lists', () => {
      communityService.deletePost.mockReturnValue(of(undefined));
      const sideReload = vi.spyOn(component.side, 'reload').mockImplementation(() => undefined);
      const feedRemove = vi.spyOn(component.feed, 'removePost').mockImplementation(() => undefined);
      const discoveryRemove = vi
        .spyOn(component.discovery, 'removePost')
        .mockImplementation(() => undefined);
      const feedReload = vi.spyOn(component.feed, 'reload');
      const discoveryReload = vi.spyOn(component.discovery, 'reloadAll');
      const toast = vi.spyOn(TestBed.inject(ToastService), 'show');

      feedCmp().deleteRequested.emit('p1');
      fixture.detectChanges();
      deleteModal()?.confirmed.emit();
      fixture.detectChanges();

      expect(communityService.deletePost).toHaveBeenCalledWith('p1');
      expect(feedRemove).toHaveBeenCalledWith('p1');
      expect(discoveryRemove).toHaveBeenCalledWith('p1');
      expect(feedReload).not.toHaveBeenCalled();
      expect(discoveryReload).not.toHaveBeenCalled();
      expect(sideReload).toHaveBeenCalledTimes(1);
      expect(toast).toHaveBeenCalledWith('community.thread.deleteConfirm.successPost', {
        tone: 'success',
      });
      expect(deleteModal()?.open()).toBe(false);
    });

    it('does nothing when the confirmation is cancelled', () => {
      const feedRemove = vi.spyOn(component.feed, 'removePost').mockImplementation(() => undefined);

      feedCmp().deleteRequested.emit('p1');
      fixture.detectChanges();
      deleteModal()?.cancelled.emit();
      fixture.detectChanges();

      expect(communityService.deletePost).not.toHaveBeenCalled();
      expect(feedRemove).not.toHaveBeenCalled();
      expect(deleteModal()?.open()).toBe(false);
    });

    it.each([
      [failure(409), 'community.thread.errors.locked'],
      [failure(409, 'https://x/errors/community-read-only'), 'community.thread.errors.readOnly'],
      [failure(409, 'https://x/errors/forum-archived'), 'errors.byCode.COMMUNITY_FORUM_ARCHIVED'],
      [failure(403), 'community.thread.errors.accessDenied'],
      [failure(500), 'community.thread.deleteConfirm.error'],
    ])('keeps the post and says why when the delete fails (%#)', (error, key) => {
      communityService.deletePost.mockReturnValue(throwError(() => error));
      const sideReload = vi.spyOn(component.side, 'reload').mockImplementation(() => undefined);
      const feedRemove = vi.spyOn(component.feed, 'removePost').mockImplementation(() => undefined);
      const discoveryRemove = vi
        .spyOn(component.discovery, 'removePost')
        .mockImplementation(() => undefined);
      const toast = vi.spyOn(TestBed.inject(ToastService), 'show');

      feedCmp().deleteRequested.emit('p1');
      fixture.detectChanges();
      deleteModal()?.confirmed.emit();
      fixture.detectChanges();

      expect(feedRemove).not.toHaveBeenCalled();
      expect(discoveryRemove).not.toHaveBeenCalled();
      expect(sideReload).not.toHaveBeenCalled();
      expect(toast).toHaveBeenCalledWith(key, { tone: 'danger' });
      expect(deleteModal()?.open()).toBe(false);
    });
  });

  describe('search and discovery', () => {
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

    const open = async (url: string): Promise<void> => {
      await router.navigateByUrl(url);
      await fixture.whenStable();
      fixture.detectChanges();
    };

    it('puts the search with its filters in the hero, as a labelled search landmark', () => {
      const search = root().querySelector('.forum-hero [role="search"]');
      expect(search?.getAttribute('aria-label')).toBe('community.hero.search.landmark');
      expect(search?.querySelector('generic-search-field')).toBeTruthy();
      expect(search?.querySelectorAll('.search-bar generic-select').length).toBe(2);
      expect(search?.querySelector('generic-combobox')).toBeNull();
    });

    it('shows the discovery sections, not the list, in the default state', async () => {
      await open('/?foro=f-1');

      expect(component.feed.isDiscovery()).toBe(true);
      expect(root().querySelector('app-community-discovery')).toBeTruthy();
      expect(root().querySelector('app-community-feed')).toBeNull();
    });

    it('reloads only the discovery sections in discovery mode', async () => {
      await open('/?foro=f-1');
      const feedStore = fixture.debugElement.injector.get(CommunityFeedStore);
      const discoveryStore = fixture.debugElement.injector.get(CommunityDiscoveryStore);
      const reloadAll = vi.spyOn(discoveryStore, 'reloadAll');
      const reload = vi.spyOn(feedStore, 'reload');

      component.onQuestionPublished();

      expect(reloadAll).toHaveBeenCalledTimes(1);
      expect(reload).not.toHaveBeenCalled();
    });

    it('reloads only the list after publishing in list mode', async () => {
      await open('/?tab=recent&browse=1&foro=f1');
      const feedStore = fixture.debugElement.injector.get(CommunityFeedStore);
      const discoveryStore = fixture.debugElement.injector.get(CommunityDiscoveryStore);
      const reload = vi.spyOn(feedStore, 'reload');
      const reloadAll = vi.spyOn(discoveryStore, 'reloadAll');
      const navigate = vi.spyOn(router, 'navigate');
      const url = router.url;

      component.onQuestionPublished();

      expect(reload).toHaveBeenCalledTimes(1);
      expect(reloadAll).not.toHaveBeenCalled();
      expect(navigate).not.toHaveBeenCalled();
      expect(router.url).toBe(url);
    });

    it.each(['/?foro=f-1', '/?tab=recent&browse=1&foro=f1'])(
      'refreshes the side column after publishing with %s',
      async url => {
        await open(url);
        const sideReload = vi.spyOn(component.side, 'reload').mockImplementation(() => undefined);

        component.onQuestionPublished();

        expect(sideReload).toHaveBeenCalledTimes(1);
      },
    );

    it.each(['/?foro=f-1&q=jpa', '/?foro=f-1&tag=java', '/?foro=f-1&tab=unanswered'])(
      'swaps the discovery sections for the results with %s',
      async url => {
        await open(url);

        expect(root().querySelector('app-community-discovery')).toBeNull();
        expect(root().querySelector('app-community-feed')).toBeTruthy();
      },
    );

    it('keeps the full list open after «Ver todo» of a section', async () => {
      await open('/?foro=f-1');

      component.feed.browseTab('popular');
      await fixture.whenStable();
      fixture.detectChanges();

      expect(router.url).toContain('tab=popular');
      expect(router.url).toContain('browse=1');
      expect(root().querySelector('app-community-feed')).toBeTruthy();
    });

    it('shows a chip for each active filter and clears them all back to discovery', async () => {
      await open('/?foro=f-1&q=jpa&tag=java');

      const chips = root().querySelectorAll('.forum-hero .active ul button');
      // Search and tag, plus «Limpiar filtros».
      expect(chips.length).toBe(3);

      component.feed.resetAll();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(router.url).not.toContain('q=');
      expect(router.url).not.toContain('tag=');
      expect(root().querySelector('app-community-discovery')).toBeTruthy();
    });

    it('maps the status filter to the tab, and «Todas» back to the default sort', async () => {
      await open('/?foro=f-1');

      component.feed.setStatus('unanswered');
      await fixture.whenStable();
      expect(router.url).toContain('tab=unanswered');

      component.feed.setStatus('all');
      await fixture.whenStable();
      expect(router.url).not.toContain('tab=');
    });

    it('remembers a search that reached the URL and offers it again as a chip', async () => {
      // Earlier tests in this file left searches in the storage the page restored.
      component.clearRecentSearches();
      await open('/?foro=f-1&q=Spring%20Boot');

      expect(component.recentSearches()).toEqual(['Spring Boot']);
      expect(localStorage.getItem('tpi.community.recentSearches.c-100')).toBe('["Spring Boot"]');

      component.clearRecentSearches();
      expect(component.recentSearches()).toEqual([]);
      expect(localStorage.getItem('tpi.community.recentSearches.c-100')).toBeNull();
    });
  });
});
