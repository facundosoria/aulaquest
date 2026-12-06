import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericBadge, GenericDropdown, GenericIcon, GenericTooltip } from '@2026-p4-fe/ui';

import es from '../../../../../assets/i18n/es.json';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { FeedCard } from '../../data-access/feed-view';
import { ThreadViewerContext } from '../../data-access/thread-permissions';
import { CommunityPostCardComponent, tagTone } from './community-post-card.component';

const card = (overrides: Partial<FeedCard> = {}): FeedCard => ({
  id: 'p1',
  title: 'Excepción en el controlador',
  status: 'unanswered',
  isFeatured: false,
  isHidden: false,
  tags: [],
  extraTagCount: 0,
  authorName: 'Ana María López',
  avatarUrl: null,
  createdAt: '2026-10-17T12:00:00Z',
  createdAgo: 'hace 2 horas',
  score: 3,
  answersCount: 1,
  myVote: 0,
  excerpt: null,
  authorUserId: 'u1',
  postType: 'QUESTION',
  isLocked: false,
  images: [],
  files: [],
  ...overrides,
});

describe('CommunityPostCardComponent', () => {
  let fixture: ComponentFixture<CommunityPostCardComponent>;
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };

  function render(value: FeedCard): HTMLElement {
    fixture.componentRef.setInput('card', value);
    fixture.componentRef.setInput('cohortId', 'c1');
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const text = (host: HTMLElement, selector: string): string =>
    host.querySelector(selector)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

  /** What each kit tooltip of the card says, in the order they appear. */
  const tooltipTexts = (): string[] =>
    fixture.debugElement
      .queryAll(By.directive(GenericTooltip))
      .map(tooltip => (tooltip.componentInstance as GenericTooltip).text());

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CommunityPostCardComponent],
      providers: [
        provideRouter([]),
        provideFakeI18n(),
        { provide: ToastService, useValue: (toast = { success: vi.fn(), error: vi.fn() }) },
      ],
    });
    fixture = TestBed.createComponent(CommunityPostCardComponent);
  });

  it('is an article whose heading is the one link to the thread', () => {
    const host = render(card());
    const link = host.querySelector('article h3 a');

    expect(link?.textContent?.trim()).toBe('Excepción en el controlador');
    expect(link?.getAttribute('href')).toBe('/courses/c1/community/posts/p1');
    expect(host.querySelector('article')?.getAttribute('aria-labelledby')).toBe(
      host.querySelector('article h3')?.id,
    );
  });

  it('opens the thread from one link only, with the tag filters outside it', () => {
    const host = render(card({ tags: ['java', 'spring'] }));
    const links = host.querySelectorAll('article a');

    expect(links).toHaveLength(1);
    expect(links[0]?.classList).toContain('title-link');
    expect(links[0]?.querySelector('button, a, [tabindex]')).toBeNull();
    for (const button of host.querySelectorAll('.tags button')) {
      expect(button.closest('a')).toBeNull();
    }
  });

  it.each([
    ['resolved', 'community.feed.status.resolved'],
    ['answered', 'community.feed.status.answered'],
    ['unanswered', 'community.feed.status.unanswered'],
  ] as const)('shows one status badge: %s', (status, key) => {
    const host = render(card({ status }));

    expect(host.querySelectorAll('generic-badge')).toHaveLength(1);
    expect(text(host, 'generic-badge')).toBe(key);
  });

  describe('challenge resolution', () => {
    const badgeTexts = (host: HTMLElement): string[] =>
      Array.from(host.querySelectorAll('.detail generic-badge')).map(
        badge => badge.textContent?.replace(/\s+/g, ' ').trim() ?? '',
      );

    it.each(['unanswered', 'answered', 'resolved'] as const)(
      'shows the resolution badge and no state badge (%s)',
      status => {
        const host = render(card({ postType: 'CHALLENGE_RESOLUTION', status }));

        expect(badgeTexts(host)).toEqual(['community.feed.card.resolution']);
      },
    );

    it('gives the resolution badge a gold tone, a small size and an icon hidden from readers', () => {
      render(card({ postType: 'CHALLENGE_RESOLUTION' }));
      const badge = fixture.debugElement.query(By.css('generic-badge.resolution-badge'));
      const icon = (badge.nativeElement as HTMLElement).querySelector('generic-icon');

      expect((badge.componentInstance as GenericBadge).tone()).toBe('gold');
      expect((badge.componentInstance as GenericBadge).size()).toBe('sm');
      expect(icon?.getAttribute('aria-hidden')).toBe('true');
      expect(text(fixture.nativeElement as HTMLElement, 'generic-badge.resolution-badge')).toBe(
        'community.feed.card.resolution',
      );
    });

    it('says «Resolución» in the real Spanish dictionary', () => {
      expect(
        (es as { community: { feed: { card: Record<string, string> } } }).community.feed.card[
          'resolution'
        ],
      ).toBe('Resolución');
    });

    it('adds the teacher validation badge only when a teacher validated it', () => {
      const validated = render(
        card({ postType: 'CHALLENGE_RESOLUTION', isTeacherValidated: true }),
      );
      expect(badgeTexts(validated)).toEqual([
        'community.feed.card.resolution',
        'community.feed.card.teacherValidated',
      ]);

      const plain = render(card({ postType: 'CHALLENGE_RESOLUTION', isTeacherValidated: false }));
      expect(badgeTexts(plain)).toEqual(['community.feed.card.resolution']);
    });

    it('keeps the lifecycle badge of a locked resolution', () => {
      const host = render(card({ postType: 'CHALLENGE_RESOLUTION', lifecycleStatus: 'LOCKED' }));

      expect(badgeTexts(host)).toEqual([
        'community.feed.card.resolution',
        'community.thread.status.LOCKED',
      ]);
    });

    it.each(['unanswered', 'answered', 'resolved'] as const)(
      'leaves a question exactly as before (%s): its state badge, no resolution badge',
      status => {
        const host = render(card({ postType: 'QUESTION', status, isTeacherValidated: true }));

        expect(badgeTexts(host)).toEqual([`community.feed.status.${status}`]);
        expect(host.querySelector('.resolution-badge')).toBeNull();
      },
    );
  });

  it.each([
    [
      'DUPLICATE',
      'neutral',
      'community.thread.status.DUPLICATE',
      'community.feedLifecycleExplanation.DUPLICATE',
    ],
    [
      'CLOSED',
      'neutral',
      'community.thread.status.CLOSED',
      'community.feedLifecycleExplanation.CLOSED',
    ],
    [
      'LOCKED',
      'danger',
      'community.thread.status.LOCKED',
      'community.feedLifecycleExplanation.LOCKED',
    ],
  ] as const)(
    'shows the lifecycle status badge (%s) with its explanation and tone',
    (lifecycleStatus, expectedTone, expectedLabel, expectedExplanation) => {
      const host = render(card({ lifecycleStatus }));
      const badge = fixture.debugElement.query(By.css('generic-badge.lifecycle-status'));

      expect(badge).not.toBeNull();
      expect((badge.componentInstance as GenericBadge).tone()).toBe(expectedTone);
      expect((badge.componentInstance as GenericBadge).explanation()).toBe(expectedExplanation);
      expect(text(host, 'generic-badge.lifecycle-status')).toBe(expectedLabel);
    },
  );

  it('does not render a lifecycle status badge for open posts', () => {
    const host = render(card({ lifecycleStatus: null }));
    expect(host.querySelector('generic-badge.lifecycle-status')).toBeNull();
  });

  it('puts the small status badges in the meta row, next to the time', () => {
    const host = render(card({ status: 'answered', isFeatured: true }));
    const detail = host.querySelector('.meta > .detail');
    const badge = fixture.debugElement.query(By.css('.detail generic-badge'));

    expect(detail).not.toBeNull();
    expect(host.querySelector('.head .detail')).toBeNull();
    expect((badge.componentInstance as GenericBadge).size()).toBe('sm');
    expect(detail?.querySelector('.featured')).not.toBeNull();
  });

  it('marks a featured post with a gold «Destacada» badge, in text', () => {
    render(card({ isFeatured: true }));
    const featured = fixture.debugElement.query(By.css('generic-badge.featured'));

    expect((featured.componentInstance as GenericBadge).tone()).toBe('gold');
    expect(text(fixture.nativeElement as HTMLElement, '.featured')).toBe(
      'community.feed.card.featured',
    );

    const plain = render(card({ isFeatured: false }));
    expect(plain.querySelector('.featured')).toBeNull();
  });

  describe('vote column', () => {
    const buttons = (host: HTMLElement): HTMLButtonElement[] =>
      Array.from(host.querySelectorAll<HTMLButtonElement>('.vote-rail app-vote-buttons button'));

    it('stacks the vote buttons on the left of the content and emits the vote', () => {
      fixture.componentRef.setInput('canVote', true);
      const host = render(card({ score: 7, myVote: 1 }));
      const votes: number[] = [];
      fixture.componentInstance.vote.subscribe(value => votes.push(value));

      const rail = host.querySelector('.vote-rail');
      expect(rail?.nextElementSibling?.classList).toContain('content');
      expect(rail?.querySelector('.community-vote-pill')?.classList).toContain('is-vertical');
      expect(text(host, '.community-vote-score [aria-hidden="true"]')).toBe('7');
      expect(buttons(host)[0]?.getAttribute('aria-pressed')).toBe('true');

      buttons(host)[1]?.click();
      expect(votes).toEqual([-1]);
    });

    it('is disabled without the permission to vote, on a locked post and while voting', () => {
      expect(buttons(render(card())).every(button => button.disabled)).toBe(true);

      fixture.componentRef.setInput('canVote', true);
      expect(buttons(render(card())).some(button => button.disabled)).toBe(false);
      expect(buttons(render(card({ isLocked: true }))).every(button => button.disabled)).toBe(true);

      fixture.componentRef.setInput('voting', true);
      expect(buttons(render(card())).every(button => button.disabled)).toBe(true);
    });

    it('is disabled on the own post and says why', () => {
      fixture.componentRef.setInput('canVote', true);
      fixture.componentRef.setInput('currentUserId', 'u1');
      const host = render(card({ authorUserId: 'u1' }));

      expect(buttons(host).every(button => button.disabled)).toBe(true);
      expect(text(host, '.community-vote-own')).toBe('community.votes.ownContent');
    });
  });

  it('shows the excerpt text only when the post has one, and keeps an empty area otherwise', () => {
    expect(text(render(card({ excerpt: 'Me falla el mapeo' })), '.excerpt')).toBe(
      'Me falla el mapeo',
    );
    expect(text(render(card({ excerpt: null })), '.excerpt')).toBe('');
  });

  describe('actions row', () => {
    const action = (host: HTMLElement, label: string): HTMLButtonElement | undefined =>
      Array.from(host.querySelectorAll<HTMLButtonElement>('.icon-actions button')).find(
        button => button.getAttribute('aria-label') === label,
      );

    it('says how many answers there are, as text and not as a second link', () => {
      const host = render(card({ answersCount: 3 }));

      expect(text(host, '.actions .answers')).toBe('community.feed.card.answersCount');
      expect(host.querySelector('.actions a')).toBeNull();
      expect(text(render(card({ answersCount: 1 })), '.actions .answers')).toBe(
        'community.feed.card.answersCountOne',
      );
    });

    it('offers «Destacar» only to who may feature, on questions, and asks for it', () => {
      expect(action(render(card()), 'community.feed.card.feature')).toBeUndefined();

      fixture.componentRef.setInput('canFeature', true);
      expect(
        action(render(card({ postType: 'CHALLENGE_RESOLUTION' })), 'community.feed.card.feature'),
      ).toBeUndefined();
      expect(
        action(render(card({ isFeatured: true })), 'community.feed.card.unfeature'),
      ).toBeDefined();

      const requests: unknown[] = [];
      fixture.componentInstance.featureRequested.subscribe(() => requests.push(true));
      action(render(card()), 'community.feed.card.feature')?.click();
      expect(requests).toHaveLength(1);
    });

    /** The kit tooltip that wraps the icon-only button with the given accessible name. */
    const tooltipOf = (label: string): GenericTooltip | undefined =>
      fixture.debugElement
        .queryAll(By.directive(GenericTooltip))
        .filter(
          tooltip =>
            (tooltip.nativeElement as HTMLElement)
              .querySelector(':scope > button')
              ?.getAttribute('aria-label') === label,
        )
        .map(tooltip => tooltip.componentInstance as GenericTooltip)[0];

    it('shows a tooltip on the star with the same text as its accessible name', () => {
      fixture.componentRef.setInput('canFeature', true);

      render(card({ isFeatured: false }));
      expect(tooltipOf('community.feed.card.feature')?.text()).toBe('community.feed.card.feature');
      expect(tooltipOf('community.feed.card.feature')?.position()).toBe('top');

      render(card({ isFeatured: true }));
      expect(tooltipOf('community.feed.card.unfeature')?.text()).toBe(
        'community.feed.card.unfeature',
      );
    });

    it('shows a tooltip on the link button with the same text as its accessible name', () => {
      render(card());

      expect(tooltipOf('community.feed.card.share')?.text()).toBe('community.feed.card.share');
      expect(tooltipOf('community.feed.card.share')?.position()).toBe('top');
    });

    it('keeps the star pressed state and hides it when featuring is not allowed', () => {
      const host = render(card());
      expect(host.querySelector('.icon-actions button[aria-pressed]')).toBeNull();

      fixture.componentRef.setInput('canFeature', true);
      expect(
        action(render(card({ isFeatured: false })), 'community.feed.card.feature')?.getAttribute(
          'aria-pressed',
        ),
      ).toBe('false');
      expect(
        action(render(card({ isFeatured: true })), 'community.feed.card.unfeature')?.getAttribute(
          'aria-pressed',
        ),
      ).toBe('true');
    });

    it('copies the absolute link of the thread and says so', async () => {
      const writeText = vi.fn().mockResolvedValue(undefined);
      Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
      const host = render(card());

      action(host, 'community.feed.card.share')?.click();
      await fixture.whenStable();

      expect(writeText).toHaveBeenCalledWith(`${location.origin}/courses/c1/community/posts/p1`);
      expect(toast.success).toHaveBeenCalledWith('community.feed.card.shareCopied');
    });

    it('says so when the browser refuses to copy', async () => {
      const writeText = vi.fn().mockRejectedValue(new Error('denied'));
      Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
      const host = render(card());

      action(host, 'community.feed.card.share')?.click();
      await fixture.whenStable();

      expect(toast.error).toHaveBeenCalledWith('community.feed.card.shareFailed');
      expect(toast.success).not.toHaveBeenCalled();
    });
  });

  it('paints only the outline with the color of the cohort, and keeps it neutral without one', () => {
    fixture.componentRef.setInput('accentColor', '#3A86FF');
    const painted = render(card()).querySelector('article')!;

    expect(painted.classList).toContain('has-color');
    expect(painted.getAttribute('style')?.toLowerCase()).toContain('#3a86ff');

    fixture.componentRef.setInput('accentColor', null);
    fixture.detectChanges();
    const neutral = (fixture.nativeElement as HTMLElement).querySelector('article')!;

    expect(neutral.classList).not.toContain('has-color');
  });

  it('marks a hidden post, in text', () => {
    expect(text(render(card({ isHidden: true })), '.hidden-mark')).toBe(
      'community.feed.card.hidden',
    );
    expect(render(card({ isHidden: false })).querySelector('.hidden-mark')).toBeNull();
  });

  it('shows the tags it is given as filters, plus the count of the rest', () => {
    const host = render(card({ tags: ['java', 'spring'], extraTagCount: 2 }));
    const buttons = Array.from(host.querySelectorAll<HTMLButtonElement>('.tags button'));

    expect(buttons.map(button => button.textContent?.trim())).toEqual(['java', 'spring']);
    expect(buttons[0]?.getAttribute('aria-label')).toBe('community.feed.card.filterByTag');
    expect(text(host, '.extra-tags')).toContain('+2');
  });

  it('emits the tag the person touches', () => {
    const host = render(card({ tags: ['java', 'spring'] }));
    const selected: string[] = [];
    fixture.componentInstance.tagSelected.subscribe(tag => selected.push(tag));

    host.querySelectorAll<HTMLButtonElement>('.tags button')[1]?.click();

    expect(selected).toEqual(['spring']);
  });

  it('has no tag list when the post has no tags', () => {
    expect(render(card()).querySelector('.tags')).toBeNull();
  });

  it('draws each tag as an interactive kit badge, so the tone is never overridden by a button', () => {
    const host = render(card({ tags: ['java', 'spring'] }));
    const chips = host.querySelectorAll(
      '.tags li.tag-item > generic-tooltip > generic-badge[interactive]',
    );

    expect(chips).toHaveLength(2);
    expect(Array.from(chips).map(chip => chip.textContent?.trim())).toEqual(['java', 'spring']);
  });

  it('paints each tag with its tone: the outline appearance would ignore it', () => {
    render(card({ tags: ['java', 'spring'] }));
    const chips = fixture.debugElement
      .queryAll(By.css('.tag-chip'))
      .map(chip => chip.componentInstance as GenericBadge);

    expect(chips.map(chip => chip.appearance())).toEqual(['soft', 'soft']);
    expect(chips.map(chip => chip.tone())).toEqual([tagTone('java'), tagTone('spring')]);
  });

  it('keeps the whole name of a long tag in the page and cuts only how it looks', () => {
    // 50 characters is the longest name the back accepts for a tag (TAGS.md).
    const longTag = 'programacion-orientada-a-objetos-con-herencia-multiple'.slice(0, 50);
    const host = render(card({ tags: [longTag] }));
    const label = host.querySelector('.tag-label');

    expect(longTag).toHaveLength(50);
    expect(label?.textContent?.trim()).toBe(longTag);
    expect(tooltipTexts()).toContain(longTag);
  });

  it('cuts a long author name with an ellipsis and has no tooltip on the author', () => {
    const name = 'Juan Cruz Carreggio de la Vega Montenegro y Etcheverry';
    const host = render(card({ authorName: name }));

    expect(text(host, '.author .author-name')).toBe(name);
    expect(tooltipTexts()).not.toContain(name);
  });

  it.each(['', '   ', 'd249ab58-85b9-4a91-9727-411cdd934abc'])(
    'shows an honest fallback for author %j',
    authorName => {
      const host = render(card({ authorName }));

      expect(text(host, 'app-community-author generic-text')).toBe('community.author.unknown');
      expect(host.querySelector('app-community-author generic-avatar')).not.toBeNull();
      if (authorName.trim()) expect(host.textContent).not.toContain(authorName);
    },
  );

  it('renders a trimmed author through the shared kit text without changing navigation or tag filters', () => {
    const host = render(card({ authorName: '  Ada Lovelace  ', tags: ['java'] }));
    const selected: string[] = [];
    fixture.componentInstance.tagSelected.subscribe(tag => selected.push(tag));

    expect(text(host, 'app-community-author generic-text')).toBe('Ada Lovelace');
    expect(host.querySelector('h3 a')?.getAttribute('href')).toBe('/courses/c1/community/posts/p1');
    host.querySelector<HTMLButtonElement>('.tags button')?.click();
    expect(selected).toEqual(['java']);
  });

  it('shows the author avatar, decorative, left of the author name', () => {
    const host = render(card());
    const author = host.querySelector('.meta app-community-author');
    const avatar = author?.querySelector('generic-avatar');
    const name = author?.querySelector('generic-text');

    expect(avatar?.getAttribute('aria-hidden')).toBe('true');
    expect(avatar && name && avatar.compareDocumentPosition(name)).toBe(
      Node.DOCUMENT_POSITION_FOLLOWING,
    );
  });

  it('shows the author photo when there is one, and the initials otherwise', () => {
    const withPhoto = render(card({ avatarUrl: 'https://cdn.test/u1.png' }));

    expect(withPhoto.querySelector('.meta generic-avatar img')?.getAttribute('src')).toBe(
      'https://cdn.test/u1.png',
    );
    expect(render(card()).querySelector('.meta generic-avatar img')).toBeNull();
  });

  it('puts the meta row (author, time) above the title', () => {
    const host = render(card());
    const meta = host.querySelector('.content > .meta');

    expect(meta?.nextElementSibling?.classList).toContain('head');
    expect(text(host, '.meta .author .author-name')).toBe('Ana María López');
    expect(host.querySelector('.meta time')?.getAttribute('datetime')).toBe('2026-10-17T12:00:00Z');
    expect(text(host, '.meta time')).toBe('hace 2 horas');
  });

  it('is a plain list row, not a card', () => {
    expect(render(card()).querySelector('article generic-card')).toBeNull();
  });

  describe('row size', () => {
    it('reserves the excerpt area when there is no excerpt, so every row has the same height', () => {
      const host = render(card({ excerpt: null }));
      expect(host.querySelector('.post-card .excerpt')).not.toBeNull();
    });

    it('keeps the whole title and excerpt in title attributes', () => {
      const host = render(card({ title: 'Un titulo largo', excerpt: 'Un texto largo' }));
      expect(host.querySelector('.title-link')?.getAttribute('title')).toBe('Un titulo largo');
      expect(host.querySelector('.excerpt')?.getAttribute('title')).toBe('Un texto largo');
    });
  });

  describe('attachments', () => {
    const images = [
      { id: 'a1', name: 'uno.png', url: 'https://s3.test/a1' },
      { id: 'a2', name: 'dos.jpg', url: 'https://s3.test/a2' },
      { id: 'a3', name: 'tres.png', url: 'https://s3.test/a3' },
    ];

    const shownImage = (host: HTMLElement): HTMLImageElement | null =>
      host.querySelector<HTMLImageElement>('.gallery img');

    const button = (host: HTMLElement, selector: string): HTMLButtonElement =>
      host.querySelector<HTMLButtonElement>(selector)!;

    it('shows no gallery and no chips without attachments', () => {
      const host = render(card());
      expect(host.querySelector('.gallery')).toBeNull();
      expect(host.querySelector('.files')).toBeNull();
    });

    it('shows a single image complete, lazily, named by its file and without controls', () => {
      const host = render(card({ images: [images[0]] }));
      const img = shownImage(host);

      expect(img?.getAttribute('src')).toBe('https://s3.test/a1');
      expect(img?.getAttribute('alt')).toBe('uno.png');
      expect(img?.getAttribute('loading')).toBe('lazy');
      expect(host.querySelector('.gallery-prev')).toBeNull();
      expect(host.querySelector('.gallery-count')).toBeNull();
    });

    it('browses several images with labelled previous and next buttons and an n / total count', () => {
      const host = render(card({ images }));

      expect(text(host, '.gallery-count')).toBe('1 / 3');
      expect(button(host, '.gallery-next').getAttribute('aria-label')).toBe(
        'community.thread.attachments.preview.next',
      );
      expect(button(host, '.gallery-prev').getAttribute('aria-label')).toBe(
        'community.thread.attachments.preview.previous',
      );

      button(host, '.gallery-next').click();
      fixture.detectChanges();
      expect(shownImage(host)?.getAttribute('src')).toBe('https://s3.test/a2');
      expect(text(host, '.gallery-count')).toBe('2 / 3');

      button(host, '.gallery-prev').click();
      button(host, '.gallery-prev').click();
      fixture.detectChanges();
      expect(shownImage(host)?.getAttribute('src')).toBe('https://s3.test/a3');
      expect(text(host, '.gallery-count')).toBe('3 / 3');
    });

    it('keeps the gallery controls out of the thread link', () => {
      const host = render(card({ images }));
      expect(host.querySelector('.gallery-next')?.closest('a')).toBeNull();
    });

    it('hides an image that fails to load, and the gallery when none is left', () => {
      const host = render(card({ images: images.slice(0, 2) }));

      shownImage(host)!.dispatchEvent(new Event('error'));
      fixture.detectChanges();
      expect(shownImage(host)?.getAttribute('src')).toBe('https://s3.test/a2');
      expect(host.querySelector('.gallery-count')).toBeNull();

      shownImage(host)!.dispatchEvent(new Event('error'));
      fixture.detectChanges();
      expect(host.querySelector('.gallery')).toBeNull();
    });

    it('shows every other file as a chip with its icon, name and size', () => {
      const host = render(
        card({ files: [{ id: 'f1', name: 'guia.pdf', size: '1.0 MB', icon: 'pdf' }] }),
      );
      const chip = host.querySelector('.files li');

      expect(chip?.querySelector('.file-name')?.textContent?.trim()).toBe('guia.pdf');
      expect(chip?.querySelector('.file-size')?.textContent?.trim()).toBe('1.0 MB');
      const icon = fixture.debugElement.query(By.css('.files generic-icon'));
      expect((icon.componentInstance as GenericIcon).name()).toBe('pdf');
    });
  });

  describe('forum badge', () => {
    it('shows the forum name badge when showForumName is true and card has forumTitle', () => {
      fixture.componentRef.setInput('showForumName', true);
      const host = render(card({ forumTitle: 'Consultas Generales' }));
      const badge = host.querySelector('.forum-badge');
      expect(badge).not.toBeNull();
      expect(badge?.textContent?.trim()).toBe('Consultas Generales');
    });

    it('does not show forum name badge when showForumName is false', () => {
      fixture.componentRef.setInput('showForumName', false);
      const host = render(card({ forumTitle: 'Consultas Generales' }));
      expect(host.querySelector('.forum-badge')).toBeNull();
    });

    it('does not show forum name badge when forumTitle is missing even if showForumName is true', () => {
      fixture.componentRef.setInput('showForumName', true);
      const host = render(card({ forumTitle: undefined }));
      expect(host.querySelector('.forum-badge')).toBeNull();
    });
  });

  describe('⋮ menu of the post', () => {
    const viewer = (overrides: Partial<ThreadViewerContext> = {}): ThreadViewerContext => ({
      userId: 'someone',
      cohortRole: 'STUDENT',
      isStaff: false,
      isReadOnly: false,
      permissions: null,
      ...overrides,
    });

    const dropdown = (): GenericDropdown | null =>
      (fixture.debugElement.query(By.directive(GenericDropdown))?.componentInstance as
        GenericDropdown | undefined) ?? null;

    const itemIds = (): string[] =>
      dropdown()
        ?.items()
        .map(item => item.id) ?? [];

    function renderWith(value: FeedCard, context: ThreadViewerContext | null): HTMLElement {
      fixture.componentRef.setInput('viewer', context);
      return render(value);
    }

    it('is not there without a viewer, nor for another student', () => {
      renderWith(card(), null);
      expect(dropdown()).toBeNull();

      renderWith(card(), viewer());
      expect(dropdown()).toBeNull();
    });

    it('lists Edit and Delete (danger, last) for the author, in the meta row next to the icon actions', () => {
      const host = renderWith(card({ authorUserId: 'me' }), viewer({ userId: 'me' }));

      expect(dropdown()?.items()).toEqual([
        { id: 'edit', label: 'community.thread.actions.edit' },
        { id: 'delete', label: 'community.thread.actions.delete', danger: true },
      ]);
      expect(dropdown()?.iconOnly()).toBe(true);
      expect(dropdown()?.label()).toBe('community.thread.actions.postLabel');
      expect(host.querySelector('.meta .icon-actions generic-dropdown')).not.toBeNull();
    });

    it('lists both for staff on a post of someone else, also when it is locked', () => {
      renderWith(card({ isLocked: true }), viewer({ cohortRole: 'PROFESSOR', isStaff: true }));

      expect(itemIds()).toEqual(['edit', 'delete']);
    });

    it('lists only Delete for the author of a locked post', () => {
      renderWith(card({ authorUserId: 'me', isLocked: true }), viewer({ userId: 'me' }));

      expect(itemIds()).toEqual(['delete']);
    });

    it('lists only Edit for who may edit titles and tags', () => {
      renderWith(
        card(),
        viewer({
          permissions: { canEditTagsAndTitles: true } as ThreadViewerContext['permissions'],
        }),
      );

      expect(itemIds()).toEqual(['edit']);
    });

    it('is not there in a read-only community', () => {
      renderWith(card({ authorUserId: 'me' }), viewer({ userId: 'me', isReadOnly: true }));

      expect(dropdown()).toBeNull();
    });

    it('asks to edit or delete with the id of the post', () => {
      renderWith(card({ id: 'p9', authorUserId: 'me' }), viewer({ userId: 'me' }));
      const edits: string[] = [];
      const deletes: string[] = [];
      fixture.componentInstance.editRequested.subscribe(id => edits.push(id));
      fixture.componentInstance.deleteRequested.subscribe(id => deletes.push(id));

      dropdown()?.itemSelect.emit({ id: 'edit', label: 'x' });
      dropdown()?.itemSelect.emit({ id: 'delete', label: 'x' });

      expect(edits).toEqual(['p9']);
      expect(deletes).toEqual(['p9']);
    });

    it('does not open the thread when the menu is used', () => {
      const host = renderWith(card({ authorUserId: 'me' }), viewer({ userId: 'me' }));
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigateByUrl');

      host.querySelector<HTMLButtonElement>('generic-dropdown button')?.click();

      expect(navigate).not.toHaveBeenCalled();
      expect(host.querySelectorAll('article a')).toHaveLength(1);
    });
  });
});
