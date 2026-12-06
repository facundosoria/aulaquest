import {
  afterRenderEffect,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericDataList,
  GenericEmptyState,
  GenericFilter,
  GenericFilterGroup,
  GenericFilterSelection,
  GenericIcon,
  GenericPagination,
  GenericSearchField,
  GenericSegmented,
  GenericSkeleton,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { errorStatus } from '../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { primaryRole } from '../../../../core/layout/navigation/navigation';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';
import { PAGE_SIZE_OPTIONS, persistedViewPageSize } from '../../../../core/pagination/pagination';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { TokenStoreService } from '../../../../core/services/token-store.service';

import {
  availableHelpGuides,
  chapterLook,
  guideAreas,
  guideIcon,
  guideScheme,
  guideSteps,
  guideTone,
  HelpGuide,
  normalizeHelpSearch,
} from '../../data-access/help-guides';
import { HelpManualService } from '../../data-access/help-manual.service';
import { HELP_FROM_MANUAL } from '../../data-access/help-source.config';
import { helpScreenRoute } from '../../data-access/help-screen-routes';
import { resolveHelpScreenPath } from '../../data-access/resolve-help-screen-path';
import { HelpArticleComponent } from '../../ui/help-article/help-article.component';
import {
  HelpGuideItemView,
  HelpGuideListComponent,
} from '../../ui/help-guide-list/help-guide-list.component';
import { HelpGuideArtComponent } from '../../ui/help-guide-art/help-guide-art.component';
import { HelpHeroComponent } from '../../ui/help-hero/help-hero.component';
import { HelpPreviewComponent } from '../../ui/help-preview/help-preview.component';

/** Key of the category group in the filter of the bar. */
const CATEGORY_FILTER = 'category';
@Component({
  selector: 'app-help-center-page',
  imports: [
    NgTemplateOutlet,
    RouterLink,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericDataList,
    GenericEmptyState,
    GenericFilter,
    GenericIcon,
    GenericPagination,
    GenericSearchField,
    GenericSegmented,
    GenericSkeleton,
    GenericViewToggle,
    TPipe,
    HelpGuideArtComponent,
    HelpGuideListComponent,
    HelpHeroComponent,
    HelpArticleComponent,
    ErrorStateComponent,
    HelpPreviewComponent,
  ],
  templateUrl: './help-center-page.component.html',
  styleUrl: './help-center-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HelpCenterPageComponent {
  private readonly permissions = inject(PermissionsService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly userRole = computed(() => primaryRole(this.tokenStore.roles()));
  private readonly i18n = inject(I18nPort);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly manual = inject(HelpManualService);
  private readonly params = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });
  private readonly heading = viewChild<ElementRef<HTMLHeadingElement>>('heading');
  private readonly listTop = viewChild<ElementRef<HTMLElement>>('listTop');
  private previousArticle: string | null = null;

  /** Tint, icon and illustration of a guide, for the art of its hero. */
  readonly guideTone = guideTone;
  readonly guideIcon = guideIcon;
  readonly guideScheme = guideScheme;
  readonly query = signal('');
  /** What the filter of the bar has selected, by group: only categories for now. */
  readonly filters = signal<GenericFilterSelection>({});
  readonly challengeGuideSteps = [0, 1, 2, 3, 4] as const;
  readonly commonRuleSteps = [0, 1, 2, 3, 4, 5, 6, 7] as const;
  readonly challengeSubsteps = {
    theoretical: [0, 1, 2, 3],
    practical: [0, 1, 2, 3, 4, 5, 6],
  } as const;
  readonly challengeOptionIds = {
    theoretical: [0, 1, 2, 3, 4, 5, 6, 7],
    practical: [0, 1, 2, 3],
  } as const;
  readonly challengeType = signal<'theoretical' | 'practical'>('theoretical');
  readonly challengeTypeOptions = computed(() => [
    {
      value: 'theoretical',
      label: this.i18n.t('helpCenter.guides.create-challenge.theoretical.title'),
    },
    {
      value: 'practical',
      label: this.i18n.t('helpCenter.guides.create-challenge.practical.title'),
    },
  ]);
  readonly commonRules = computed(() =>
    this.commonRuleSteps.map(rule => ({
      label: this.i18n.t(`helpCenter.guides.create-challenge.sharedRules.steps.${rule}.title`),
      value: this.i18n.t(`helpCenter.guides.create-challenge.sharedRules.steps.${rule}.body`),
    })),
  );
  readonly guides = computed(() =>
    availableHelpGuides(capability => this.permissions.can(capability), this.userRole()),
  );
  readonly articleId = computed(() => this.params().get('article'));
  readonly article = computed(() => this.guides().find(guide => guide.id === this.articleId()));
  /** What a screen guide lists under "what you will find": each area of the screen it explains. */
  readonly screenAreas = computed(() => {
    const guide = this.article();
    return guide
      ? guideAreas(guide).map(area => ({
          label: this.i18n.t(`helpCenter.guides.${guide.id}.areas.${area}.title`),
          value: this.i18n.t(`helpCenter.guides.${guide.id}.areas.${area}.body`),
        }))
      : [];
  });
  /** Chapters the filter keeps; none means every chapter. Only the manual has chapters. */
  readonly selectedCategories = computed(() => this.filters()[CATEGORY_FILTER] ?? []);
  /** The manual's filter offers its chapters. */
  readonly filterGroups = computed<GenericFilterGroup[]>(() => [
    {
      key: CATEGORY_FILTER,
      label: this.i18n.t('helpCenter.filters.category'),
      options: (this.manualIndex.value()?.groups ?? []).map(group => ({
        value: String(group.number),
        label: group.title,
      })),
    },
  ]);
  readonly results = computed(() => {
    const query = normalizeHelpSearch(this.query());
    return this.guides().filter(guide => {
      const text = [
        'title',
        'goal',
        'tip',
        ...this.stepsOf(guide).flatMap(step => [`steps.${step}.title`, `steps.${step}.body`]),
        ...(guide.screen
          ? [
              'location',
              ...guideAreas(guide).flatMap(area => [`areas.${area}.title`, `areas.${area}.body`]),
            ]
          : []),
        ...(guide.id === 'create-challenge'
          ? [
              'typeSelector.label',
              ...this.commonRuleSteps.flatMap(step => [
                `sharedRules.steps.${step}.title`,
                `sharedRules.steps.${step}.body`,
              ]),
              'theoretical.title',
              ...this.challengeOptionIds.theoretical.flatMap(option => [
                `theoretical.options.${option}.label`,
                `theoretical.options.${option}.description`,
              ]),
              ...this.challengeSubsteps.theoretical.flatMap(step => [
                `theoretical.steps.${step}.title`,
                `theoretical.steps.${step}.body`,
              ]),
              'practical.title',
              ...this.challengeOptionIds.practical.flatMap(option => [
                `practical.options.${option}.label`,
                `practical.options.${option}.description`,
              ]),
              ...this.challengeSubsteps.practical.flatMap(step => [
                `practical.steps.${step}.title`,
                `practical.steps.${step}.body`,
              ]),
            ]
          : []),
      ]
        .map(key => this.i18n.t(`helpCenter.guides.${guide.id}.${key}`))
        .concat(this.i18n.t(`helpCenter.categories.${guide.category}.title`))
        .join(' ');
      return normalizeHelpSearch(text).includes(query);
    });
  });

  /** How the guides are shown: cards by default, for the manual and for the hand-written guides. */
  readonly layout = signal<ViewMode>('cards');
  /** Guides per page; each layout remembers its own size (12 cards, 10 rows by default). */
  readonly pageSize = persistedViewPageSize(() => this.layout(), 'help.center');
  readonly pageSizeOptions = computed(
    () => PAGE_SIZE_OPTIONS[this.layout() === 'cards' ? 'cards' : 'list'],
  );
  /**
   * Zero-based page; a new search, filter or page size (which includes switching layout) goes back
   * to 0.
   */
  readonly page = linkedSignal<
    { query: string; filters: GenericFilterSelection; size: number },
    number
  >({
    source: () => ({ query: this.query(), filters: this.filters(), size: this.pageSize() }),
    computation: () => 0,
  });
  /** The results as the list draws them: title and purpose, with the tint and art of each guide. */
  private readonly guideItems = computed<readonly HelpGuideItemView[]>(() =>
    this.results().map(guide => ({
      id: guide.id,
      number: null,
      title: this.i18n.t(`helpCenter.guides.${guide.id}.title`),
      purpose: this.i18n.t(`helpCenter.guides.${guide.id}.goal`),
      tone: guideTone(guide),
      icon: guideIcon(guide),
      scheme: guideScheme(guide),
    })),
  );
  /**
   * The page the list and the pager show. The results can shrink with no new search (the language
   * or the permissions change), so it never goes past the last page that still exists.
   */
  readonly currentPage = computed(() => {
    const lastPage = Math.max(0, Math.ceil(this.items().length / this.pageSize()) - 1);
    return Math.min(this.page(), lastPage);
  });
  /** The guides of the current page. */
  readonly pagedGuides = computed(() => {
    const start = this.currentPage() * this.pageSize();
    return this.items().slice(start, start + this.pageSize());
  });
  /** True when the guides come from the manual of the audience instead of the hand-written ones. */
  readonly manualMode = inject(HELP_FROM_MANUAL);
  private readonly manualIndex = this.manual.index();
  readonly manualDetail = this.manual.detail(() => this.articleId());
  readonly manualInfo = computed(() => this.manualIndex.value()?.manual ?? null);
  /** What the manual list is doing: the page tells every failure itself, never the toast. */
  readonly manualState = computed<'loading' | 'ready' | 'empty' | 'forbidden' | 'failed'>(() => {
    const index = this.manualIndex;
    if (index.error()) return errorStatus(index.error()) === 403 ? 'forbidden' : 'failed';
    if (index.isLoading() && !index.hasValue()) return 'loading';
    return index.value()?.manual ? 'ready' : 'empty';
  });
  readonly manualArticleState = computed<'loading' | 'ready' | 'notFound' | 'forbidden' | 'failed'>(
    () => {
      const detail = this.manualDetail;
      if (detail.error()) {
        const status = errorStatus(detail.error());
        return status === 404 ? 'notFound' : status === 403 ? 'forbidden' : 'failed';
      }
      return detail.hasValue() ? 'ready' : 'loading';
    },
  );
  /** Route of the screen the open manual guide describes, inside the organization of the URL. */
  readonly manualScreenPath = computed(() => {
    const detail = this.manualDetail.value();
    // The backend's route first; the local table only while it does not send one.
    const route = detail
      ? (resolveHelpScreenPath(detail.route) ??
        helpScreenRoute(detail.manual.audience, detail.number))
      : null;
    return route ? this.screenPath(route) : null;
  });
  /** The guides' text comes from the manual, in Spanish only. */
  readonly spanishOnly = computed(() => this.manualMode && this.i18n.lang() !== 'es');
  /**
   * The guides of the manual after search and filter, in the manual's order. Each one carries its
   * chapter, and takes the look (tint, icon, illustration) its chapter title points to.
   */
  private readonly manualItems = computed<readonly HelpGuideItemView[]>(() => {
    const query = normalizeHelpSearch(this.query());
    const selected = this.selectedCategories();
    return (this.manualIndex.value()?.groups ?? [])
      .filter(group => !selected.length || selected.includes(String(group.number)))
      .flatMap(group => {
        const look = chapterLook(group.title);
        return group.features
          .filter(feature =>
            normalizeHelpSearch(
              `${feature.number} ${feature.title} ${feature.purpose} ${group.title}`,
            ).includes(query),
          )
          .map(feature => ({
            id: feature.number,
            number: feature.number,
            chapter: group.title,
            title: feature.title,
            purpose: feature.purpose,
            ...look,
          }));
      });
  });
  /** The guides the list pages through: the manual's, or the hand-written ones. */
  readonly items = computed<readonly HelpGuideItemView[]>(() =>
    this.manualMode ? this.manualItems() : this.guideItems(),
  );

  constructor() {
    inject(BreadcrumbService).bindPageCrumbs(() => {
      const id = this.articleId();
      if (!id) return [];
      const title = this.manualMode
        ? this.manualDetail.value()?.title
        : this.article()
          ? this.i18n.t(`helpCenter.guides.${id}.title`)
          : null;
      return title ? [{ label: title }] : [];
    });
    afterRenderEffect(() => {
      const article = this.articleId();
      const heading = this.heading();
      if (article !== this.previousArticle && heading) {
        heading.nativeElement.focus();
        this.previousArticle = article;
      }
    });
  }

  /** Numbered steps of a guide: the challenge guide keeps its own five. */
  stepsOf(guide: HelpGuide): readonly number[] {
    return guide.id === 'create-challenge' ? this.challengeGuideSteps : guideSteps(guide);
  }

  /** Route of the screen a guide explains, inside the organization of the URL when there is one. */
  screenPath(route: string): string {
    return scopeOrganizationPath(organizationPathPrefix(this.router.url), route);
  }

  /**
   * Changing only the page puts the focus back at the top of the list. A new page size also sends
   * the pager back to page 0, right before the size itself, so the focus waits a microtask and stays
   * on the size picker when the size changed too.
   */
  goToPage(page: number): void {
    const size = this.pageSize();
    this.page.set(page);
    queueMicrotask(() => {
      if (this.pageSize() === size) this.listTop()?.nativeElement.focus();
    });
  }

  reloadManual(): void {
    this.manualIndex.reload();
    this.manualDetail.reload();
  }

  clearFilters(): void {
    this.query.set('');
    this.filters.set({});
  }
}
