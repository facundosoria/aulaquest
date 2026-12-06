import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi, type MockInstance } from 'vitest';

import { GenericBadge, GenericNavTabs, GenericPagination, GenericSegmented } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { PAGE_SIZE_OPTIONS } from '../../../../core/pagination';
import { FeedCard, FeedQuery } from '../../data-access/feed-view';
import { CommunityPostCardComponent } from '../community-post-card/community-post-card.component';
import { tagTone } from '../tag-tone/tag-tone';
import { CommunityFeedComponent } from './community-feed.component';

const card = (id: string, overrides: Partial<FeedCard> = {}): FeedCard => ({
  id,
  title: `Pregunta ${id}`,
  status: 'unanswered',
  isFeatured: false,
  isHidden: false,
  tags: ['java'],
  extraTagCount: 0,
  authorName: 'Ana',
  avatarUrl: null,
  createdAt: '2026-10-17T12:00:00Z',
  createdAgo: 'hace 2 horas',
  score: 0,
  answersCount: 0,
  myVote: 0,
  excerpt: null,
  authorUserId: 'u1',
  postType: 'QUESTION',
  isLocked: false,
  images: [],
  files: [],
  ...overrides,
});

const QUERY: FeedQuery = { tab: 'recent', q: '', tags: [], page: 0, size: 10 };

describe('CommunityFeedComponent', () => {
  let fixture: ComponentFixture<CommunityFeedComponent>;
  let feed: CommunityFeedComponent;

  function render(inputs: Partial<Record<string, unknown>> = {}): HTMLElement {
    const defaults: Record<string, unknown> = {
      cohortId: 'c1',
      query: QUERY,
      cards: [card('p1'), card('p2')],
      total: 2,
      isLoading: false,
      hasError: false,
      canAskQuestion: true,
      ...inputs,
    };
    for (const [name, value] of Object.entries(defaults)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const emitted = <T>(subscribe: (next: (value: T) => void) => unknown): T[] => {
    const values: T[] = [];
    subscribe(value => values.push(value));
    return values;
  };

  const kit = <T>(type: new (...args: never[]) => T): T =>
    fixture.debugElement.query(By.directive(type)).componentInstance as T;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CommunityFeedComponent],
      providers: [
        provideRouter([]),
        provideFakeI18n({
          'community.feed.summary': '{{ from }}–{{ to }} of {{ total }}',
        }),
      ],
    });
    fixture = TestBed.createComponent(CommunityFeedComponent);
    feed = fixture.componentInstance;
  });

  describe('sort', () => {
    const sort = (): GenericSegmented | null =>
      (fixture.debugElement.query(By.directive(GenericSegmented))?.componentInstance as
        GenericSegmented | undefined) ?? null;

    it('has no tabs: the views live in the left column', () => {
      const host = render();

      expect(fixture.debugElement.query(By.directive(GenericNavTabs))).toBeNull();
      expect(host.querySelector('generic-nav-tabs')).toBeNull();
    });

    it.each(['recent', 'popular'] as const)(
      'offers Recientes/Populares in «Todas» (%s tab)',
      tab => {
        render({ query: { ...QUERY, tab } });

        expect(sort()?.label()).toBe('community.feed.tabs.sort');
        expect(
          sort()
            ?.options()
            .map(option => [option.value, option.label]),
        ).toEqual([
          ['recent', 'community.feed.tabs.recent'],
          ['popular', 'community.feed.tabs.popular'],
        ]);
        expect(sort()?.value()).toBe(tab);
      },
    );

    it.each(['featured', 'unanswered', 'resolutions'] as const)(
      'keeps the backend order in the %s view, with no sort control',
      tab => {
        render({ query: { ...QUERY, tab } });

        expect(sort()).toBeNull();
      },
    );

    it('asks for the other sort when the person switches it', () => {
      render();
      const sorts = emitted<string>(next => feed.sortChange.subscribe(next));

      sort()?.value.set('popular');
      fixture.detectChanges();

      expect(sorts).toEqual(['popular']);
    });
  });

  describe('toolbar', () => {
    it('shows the tag filter with a way to clear it', () => {
      const host = render({ query: { ...QUERY, tags: ['spring'] } });
      const removed = emitted<string>(next => feed.tagRemoved.subscribe(next));

      expect(host.querySelector('.active-tag')?.textContent).toContain('spring');
      host.querySelector<HTMLButtonElement>('.active-tag button')?.click();

      expect(removed).toEqual(['spring']);
    });

    it('paints each active tag with the same tone and chip as the post cards', () => {
      render({ query: { ...QUERY, tags: ['java', 'parcial', 'spring'] } });

      const chips = fixture.debugElement
        .queryAll(By.css('.active-tag .active-tag-name'))
        .map(chip => chip.componentInstance as GenericBadge);

      expect(chips.map(chip => chip.tone())).toEqual(['java', 'parcial', 'spring'].map(tagTone));
      expect(chips.map(chip => chip.appearance())).toEqual(['soft', 'soft', 'soft']);
    });

    it('shows one removable tag per active tag and removes only the one pressed', () => {
      const host = render({ query: { ...QUERY, tags: ['java', 'parcial'] } });
      const removed = emitted<string>(next => feed.tagRemoved.subscribe(next));

      const tags = host.querySelectorAll('.active-tag');
      expect(tags).toHaveLength(2);
      expect(tags[1]?.textContent).toContain('parcial');
      tags[1]?.querySelector<HTMLButtonElement>('button')?.click();

      expect(removed).toEqual(['parcial']);
    });

    it('offers «Volver a novedades» only when the full list was opened with «Ver todo»', () => {
      const host = render({ canReturnToNews: true });
      const backs = emitted<void>(next => feed.backToNews.subscribe(next));

      const button = host.querySelector<HTMLButtonElement>('.toolbar .back-to-news');
      expect(button?.textContent?.trim()).toBe('community.feed.backToNews');
      button?.click();

      expect(backs).toHaveLength(1);
    });

    it('has no «Volver a novedades» by default', () => {
      const host = render();

      expect(host.textContent).not.toContain('community.feed.backToNews');
    });

    it('has no tag filter when none is active', () => {
      expect(render().querySelector('.active-tag')).toBeNull();
    });
  });

  describe('states', () => {
    it('loading: skeletons and a busy results area', () => {
      const host = render({ isLoading: true, cards: [] });

      expect(host.querySelector('.results')?.getAttribute('aria-busy')).toBe('true');
      expect(host.querySelectorAll('generic-skeleton').length).toBeGreaterThan(0);
      expect(host.querySelector('ul[role="list"]')).toBeNull();
    });

    it('announces a load failure and offers retry until the feed recovers', () => {
      const host = render({ isLoading: true, cards: [] });
      const retries = emitted<void>(next => feed.retry.subscribe(next));
      expect(host.querySelector('[role="alert"]')).toBeNull();

      render({ hasError: true, cards: [] });
      const alert = host.querySelector('[role="alert"]');
      expect(alert).not.toBeNull();
      expect(alert?.textContent).toContain('community.feed.error.title');
      expect(alert?.textContent).toContain('community.feed.error.description');
      const retry = alert?.querySelector<HTMLButtonElement>('button');
      expect(retry?.textContent).toContain('community.feed.error.retry');
      retry?.click();
      expect(retries).toHaveLength(1);

      render({ isLoading: true, hasError: true, cards: [] });
      expect(host.querySelector('[role="alert"]')).toBeNull();
      expect(host.querySelector('.results')?.getAttribute('aria-busy')).toBe('true');
      expect(host.querySelectorAll('generic-skeleton').length).toBeGreaterThan(0);
      render();
      expect(host.querySelector('[role="alert"]')).toBeNull();
      expect(host.querySelectorAll('ul.list > li')).toHaveLength(2);
    });

    it.each([{}, { q: 'java' }, { tag: 'java' }])(
      'keeps recovery and pagination for an empty page with positive totals (%j)',
      filters => {
        const host = render({
          cards: [],
          total: 25,
          query: { ...QUERY, ...filters, page: 98, size: 10 },
        });
        const retries = emitted<void>(next => feed.retry.subscribe(next));
        const pages = emitted<number>(next => feed.pageChange.subscribe(next));
        expect(host.textContent).not.toContain('community.feed.empty.title');
        expect(host.textContent).not.toContain('community.feed.filteredOut.title');
        expect(host.textContent).toContain('community.feed.pageUnavailable.title');
        expect(host.textContent).toContain('community.feed.pageUnavailable.description');
        expect(host.querySelector('generic-pagination')).not.toBeNull();
        expect(host.querySelector('.results-summary')?.textContent).toContain('0–0 of 25');
        expect(host.querySelector('generic-pagination')?.textContent).toContain('0–0 of 25');
        host.querySelector<HTMLButtonElement>('.state-action button')?.click();
        expect(retries).toHaveLength(1);
        host
          .querySelector<HTMLButtonElement>(
            'generic-pagination button[aria-label="common.pagination.page 1"]',
          )
          ?.click();
        expect(pages).toEqual([0]);
      },
    );

    it('empty: invites to ask the first question', () => {
      const host = render({ cards: [], total: 0 });
      const asks = emitted<void>(next => feed.askQuestion.subscribe(next));

      expect(host.querySelector('generic-empty-state')?.textContent).toContain(
        'community.feed.empty.title',
      );
      host.querySelector<HTMLButtonElement>('.state-action button')?.click();

      expect(asks).toHaveLength(1);
    });

    it('empty and filtered actions follow the standards: primary sm, then ghost sm', () => {
      const empty = render({ cards: [], total: 0 }).querySelector('.state-action button');
      expect(empty?.getAttribute('variant')).toBe('primary');
      expect(empty?.getAttribute('size')).toBe('sm');

      const filtered = render({
        cards: [],
        total: 0,
        query: { ...QUERY, q: 'nada' },
      }).querySelector('.state-action button');
      expect(filtered?.getAttribute('variant')).toBe('ghost');
      expect(filtered?.getAttribute('size')).toBe('sm');
    });

    it('empty without permission to ask: no button', () => {
      const host = render({ cards: [], total: 0, canAskQuestion: false });

      expect(host.querySelector('.state-action button')).toBeNull();
    });

    it.each([
      ['a search', { q: 'nada' }],
      ['a tag', { tags: ['cobol'] }],
    ])('filtered out by %s: different words and a way to clear the filters', (_name, filters) => {
      const host = render({ cards: [], total: 0, query: { ...QUERY, ...filters } });
      const clears = emitted<void>(next => feed.clearFilters.subscribe(next));

      expect(host.querySelector('generic-empty-state')?.textContent).toContain(
        'community.feed.filteredOut.title',
      );
      host.querySelector<HTMLButtonElement>('.state-action button')?.click();

      expect(clears).toHaveLength(1);
    });
  });

  describe('list', () => {
    it('hands each card the vote and feature rules and passes its actions up with the post', () => {
      render({
        canVote: true,
        currentUserId: 'u9',
        canFeature: true,
        votingIds: new Set(['p2']),
      });
      const cards = fixture.debugElement
        .queryAll(By.directive(CommunityPostCardComponent))
        .map(debug => debug.componentInstance as CommunityPostCardComponent);
      const votes = emitted<{ postId: string; value: number }>(next => feed.vote.subscribe(next));
      const features = emitted<FeedCard>(next => feed.featureRequested.subscribe(next));

      expect(cards.map(c => [c.canVote(), c.currentUserId(), c.canFeature(), c.voting()])).toEqual([
        [true, 'u9', true, false],
        [true, 'u9', true, true],
      ]);

      cards[0]?.vote.emit(1);
      cards[1]?.featureRequested.emit();

      expect(votes).toEqual([{ postId: 'p1', value: 1 }]);
      expect(features.map(c => c.id)).toEqual(['p2']);
    });

    it('hands each card the viewer and passes edit and delete requests up with the post id', () => {
      const viewer = {
        userId: 'u9',
        cohortRole: 'STUDENT',
        isStaff: false,
        isReadOnly: false,
        permissions: null,
      };
      render({ viewer });
      const cards = fixture.debugElement
        .queryAll(By.directive(CommunityPostCardComponent))
        .map(debug => debug.componentInstance as CommunityPostCardComponent);
      const edits = emitted<string>(next => feed.editRequested.subscribe(next));
      const deletes = emitted<string>(next => feed.deleteRequested.subscribe(next));

      expect(cards.map(c => c.viewer())).toEqual([viewer, viewer]);

      cards[0]?.editRequested.emit('p1');
      cards[1]?.deleteRequested.emit('p2');

      expect(edits).toEqual(['p1']);
      expect(deletes).toEqual(['p2']);
    });

    it('is a list of cards, each one passing its tag up', () => {
      const host = render();
      const tags = emitted<string>(next => feed.tagSelected.subscribe(next));

      host.querySelector<HTMLButtonElement>('app-community-post-card .tags button')?.click();

      expect(host.querySelector('ul.list')?.getAttribute('role')).toBe('list');
      expect(tags).toEqual(['java']);
    });

    it('announces only the visible items on a partially filled last page', () => {
      const host = render({
        cards: [card('p1')],
        total: 25,
        query: { ...QUERY, page: 2, size: 10 },
      });
      expect(host.querySelector('.results-summary')?.textContent).toContain('21–21 of 25');
      expect(host.querySelector('generic-pagination')?.textContent).toContain('21–21 of 25');
    });

    it('announces the range shown', () => {
      const host = render({ total: 57, query: { ...QUERY, page: 1 } });

      expect(host.querySelector('.results-summary')?.getAttribute('aria-live')).toBe('polite');
      expect(host.querySelector('.results-summary')?.textContent).toContain('11–12 of 57');
      expect(host.querySelector('generic-pagination')?.textContent).toContain('11–12 of 57');
    });
  });

  describe('pagination', () => {
    it('pages with the kit pagination and the list page size options', () => {
      render({ total: 57, query: { ...QUERY, page: 1, size: 10 } });
      const pagination = kit(GenericPagination);

      expect(pagination.total()).toBe(57);
      expect(pagination.page()).toBe(1);
      expect(pagination.pageSize()).toBe(10);
      expect(pagination.pageSizeOptions()).toEqual(PAGE_SIZE_OPTIONS.list);
      expect(pagination.sizeOptions().map(option => option.value)).toEqual([
        '10',
        '20',
        '50',
        'custom',
      ]);
      expect(pagination.navLabel()).toBe('common.pagination.nav');
      // The picker is a generic-select since kit 0.19, so assert on the pager's own contract.
      expect(pagination.pageSizeLabel()).toBe('common.pagination.pageSize');
    });

    it('emits the size picked in the selector, back on the first page', () => {
      render({ total: 57, query: { ...QUERY, page: 2, size: 12 } });
      const pages = emitted<number>(next => feed.pageChange.subscribe(next));
      const sizes = emitted<number>(next => feed.pageSizeChange.subscribe(next));

      // The real pager sequence: picking a size goes through pickPageSize, which resets the page.
      kit(GenericPagination).pickPageSize('20');

      expect(pages).toEqual([0]);
      expect(sizes).toEqual([20]);
    });

    it('emits page and page size changes', () => {
      render({ total: 57 });
      const pages = emitted<number>(next => feed.pageChange.subscribe(next));
      const sizes = emitted<number>(next => feed.pageSizeChange.subscribe(next));
      const pagination = kit(GenericPagination);

      pagination.page.set(2);
      pagination.pageSize.set(20);

      expect(pages).toEqual([2]);
      expect(sizes).toEqual([20]);
    });

    it('is not there without posts', () => {
      render({ cards: [], total: 0 });

      expect(fixture.debugElement.query(By.directive(GenericPagination))).toBeNull();
    });
  });

  describe('focus after a page change', () => {
    const spyOnResultsFocus = (host: HTMLElement): MockInstance<HTMLElement['focus']> =>
      vi.spyOn(host.querySelector<HTMLElement>('.results')!, 'focus');

    it('does not move while the page it replaces is still on screen', () => {
      const focus = spyOnResultsFocus(render({ total: 57 }));

      // The container has not yet told that it is loading: the old page is all there is.
      kit(GenericPagination).page.set(1);
      fixture.detectChanges();

      expect(focus).not.toHaveBeenCalled();
    });

    it('moves to the top of the results once the new page is in', () => {
      const focus = spyOnResultsFocus(render({ total: 57 }));

      kit(GenericPagination).page.set(1);
      fixture.componentRef.setInput('isLoading', true);
      fixture.detectChanges();
      expect(focus).not.toHaveBeenCalled();

      fixture.componentRef.setInput('cards', [card('p3'), card('p4')]);
      fixture.componentRef.setInput('isLoading', false);
      fixture.detectChanges();

      expect(focus).toHaveBeenCalledTimes(1);
    });

    it('moves only once per page change', () => {
      const focus = spyOnResultsFocus(render({ total: 57 }));

      kit(GenericPagination).page.set(1);
      fixture.componentRef.setInput('cards', [card('p3')]);
      fixture.detectChanges();
      fixture.componentRef.setInput('cards', [card('p5')]);
      fixture.detectChanges();

      expect(focus).toHaveBeenCalledTimes(1);
    });

    it('stays put when the posts change without the person turning the page', () => {
      const focus = spyOnResultsFocus(render({ total: 57 }));

      fixture.componentRef.setInput('cards', [card('p3')]);
      fixture.detectChanges();

      expect(focus).not.toHaveBeenCalled();
    });
  });

  describe('resolutions tab and blocking notice (HU-C7.2-T3)', () => {
    it('shows the plural blocking callout when lockedCount > 1 on the resolutions tab', () => {
      const host = render({
        query: { ...QUERY, tab: 'resolutions' },
        lockedCount: 3,
        unlocksAt: null,
      });

      const banner = host.querySelector('.locked-banner');
      expect(banner).not.toBeNull();
      expect(banner?.getAttribute('role')).toBe('status');
      expect(banner?.textContent).toContain('community.feed.lockedResolutions.title');
      expect(banner?.textContent).toContain('community.feed.lockedResolutions.multiple');
      expect(host.querySelector('.locked-date')).toBeNull();
    });

    it('shows the singular blocking callout when lockedCount === 1 on the resolutions tab', () => {
      const host = render({
        query: { ...QUERY, tab: 'resolutions' },
        lockedCount: 1,
        unlocksAt: null,
      });

      const banner = host.querySelector('.locked-banner');
      expect(banner).not.toBeNull();
      expect(banner?.textContent).toContain('community.feed.lockedResolutions.single');
      expect(banner?.textContent).not.toContain('community.feed.lockedResolutions.multiple');
    });

    it('displays the estimated unlock date when unlocksAt is a valid ISO timestamp', () => {
      const host = render({
        query: { ...QUERY, tab: 'resolutions' },
        lockedCount: 2,
        unlocksAt: '2026-10-25T18:00:00Z',
      });

      const dateEl = host.querySelector('.locked-date');
      expect(dateEl).not.toBeNull();
      expect(dateEl?.textContent).toContain('community.feed.lockedResolutions.unlocksAt');
    });

    it('omits the unlock date gracefully when unlocksAt is malformed', () => {
      const host = render({
        query: { ...QUERY, tab: 'resolutions' },
        lockedCount: 2,
        unlocksAt: 'invalid-date-value',
      });

      expect(host.querySelector('.locked-banner')).not.toBeNull();
      expect(host.querySelector('.locked-date')).toBeNull();
    });

    it('hides the blocking callout when lockedCount is 0 or negative', () => {
      const hostZero = render({
        query: { ...QUERY, tab: 'resolutions' },
        lockedCount: 0,
      });
      expect(hostZero.querySelector('.locked-banner')).toBeNull();

      const hostNegative = render({
        query: { ...QUERY, tab: 'resolutions' },
        lockedCount: -1,
      });
      expect(hostNegative.querySelector('.locked-banner')).toBeNull();
    });

    it('hides the blocking callout on non-resolution tabs even if lockedCount > 0', () => {
      const host = render({
        query: { ...QUERY, tab: 'recent' },
        lockedCount: 5,
        unlocksAt: '2026-10-25T18:00:00Z',
      });

      expect(host.querySelector('.locked-banner')).toBeNull();
    });

    it('renders both the blocking callout and the resolutions empty state when all resolutions are locked', () => {
      const host = render({
        query: { ...QUERY, tab: 'resolutions' },
        cards: [],
        total: 0,
        lockedCount: 4,
        canAskQuestion: true,
      });
      const published = emitted<void>(next => feed.publishResolution.subscribe(next));

      expect(host.querySelector('.locked-banner')).not.toBeNull();
      expect(host.querySelector('generic-empty-state')?.textContent).toContain(
        'community.feed.emptyResolutions.title',
      );
      const actionBtn = host.querySelector<HTMLButtonElement>('.state-action button');
      expect(actionBtn?.textContent).toContain('community.feed.publishResolution');
      actionBtn?.click();
      expect(published).toHaveLength(1);
    });
  });

  it('forwards showForumName to cards', () => {
    render({ showForumName: true });
    const cardComp = fixture.debugElement.query(By.directive(CommunityPostCardComponent))
      .componentInstance as CommunityPostCardComponent;
    expect(cardComp.showForumName()).toBe(true);
  });
});
