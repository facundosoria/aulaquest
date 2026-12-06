import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { FeedTab } from '../../data-access/feed.models';
import { CommunityViewsNavComponent } from './community-views-nav.component';

describe('CommunityViewsNavComponent', () => {
  let fixture: ComponentFixture<CommunityViewsNavComponent>;

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const items = (): HTMLElement[] =>
    Array.from(root().querySelectorAll<HTMLElement>('[role="list"] generic-list-item'));
  const button = (index: number): HTMLButtonElement | null =>
    items()[index]?.querySelector('button') ?? null;

  function render(tab: FeedTab): void {
    fixture.componentRef.setInput('tab', tab);
    fixture.detectChanges();
  }

  function emittedTabs(): FeedTab[] {
    const tabs: FeedTab[] = [];
    fixture.componentInstance.tabSelected.subscribe(tab => tabs.push(tab));
    return tabs;
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CommunityViewsNavComponent],
      providers: [provideFakeI18n()],
    });
    fixture = TestBed.createComponent(CommunityViewsNavComponent);
  });

  it('is a navigation landmark named by its «Explorar» heading', () => {
    render('recent');
    const heading = root().querySelector('h2');

    expect(heading?.textContent?.trim()).toBe('community.explore.title');
    expect(root().querySelector('nav')?.getAttribute('aria-labelledby')).toBe(heading?.id);
  });

  it('lists the five views in order', () => {
    render('recent');

    expect(items().map(item => item.querySelector('.title')?.textContent?.trim())).toEqual([
      'community.feed.tabs.all',
      'community.feed.tabs.featured',
      'community.feed.tabs.answered',
      'community.feed.tabs.unanswered',
      'community.feed.tabs.resolutions',
    ]);
  });

  it.each([
    ['recent', 0],
    ['popular', 0],
    ['featured', 1],
    ['answered', 2],
    ['unanswered', 3],
    ['resolutions', 4],
  ] as const)(
    'marks the current view of the %s tab with aria-current and a style',
    (tab, index) => {
      render(tab);

      items().forEach((item, i) => {
        expect(item.classList.contains('is-selected')).toBe(i === index);
        expect(button(i)?.getAttribute('aria-current')).toBe(i === index ? 'page' : null);
      });
    },
  );

  it('asks for the first tab of another view', () => {
    render('popular');
    const tabs = emittedTabs();

    button(1)?.click();
    button(2)?.click();
    button(3)?.click();
    button(4)?.click();

    expect(tabs).toEqual(['featured', 'answered', 'unanswered', 'resolutions']);
  });

  it('opens «Todas» on the recent tab, and keeps the sort when it is already open', () => {
    render('featured');
    const tabs = emittedTabs();
    button(0)?.click();
    expect(tabs).toEqual(['recent']);

    render('popular');
    button(0)?.click();
    expect(tabs).toEqual(['recent']);
  });
});
