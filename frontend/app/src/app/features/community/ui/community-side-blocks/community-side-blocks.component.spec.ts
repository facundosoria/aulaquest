import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { SidePost } from '../../data-access/community-side.store';
import { CommunitySideBlocksComponent } from './community-side-blocks.component';

const sidePost = (id: string): SidePost => ({
  id,
  title: `Pregunta ${id}`,
  meta: 'General · ayer',
  authorName: 'Ana Pérez',
  avatarUrl: null,
});

describe('CommunitySideBlocksComponent', () => {
  let fixture: ComponentFixture<CommunitySideBlocksComponent>;

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const block = (title: string): HTMLElement | null =>
    Array.from(root().querySelectorAll<HTMLElement>('generic-section-card')).find(card =>
      card.textContent?.includes(title),
    ) ?? null;

  function render(inputs: Record<string, unknown> = {}): void {
    const values: Record<string, unknown> = {
      cohortId: 'c1',
      tags: [
        { id: 't1', name: 'java', normalizedName: 'java', usageCount: 5 },
        { id: 't2', name: 'spring', normalizedName: 'spring', usageCount: 3 },
      ],
      unanswered: [sidePost('p1'), sidePost('p2')],
      featured: [sidePost('p3')],
      ...inputs,
    };
    for (const [name, value] of Object.entries(values)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CommunitySideBlocksComponent],
      providers: [provideRouter([]), provideFakeI18n()],
    });
    fixture = TestBed.createComponent(CommunitySideBlocksComponent);
  });

  it('shows three titled sections with level-2 headings', () => {
    render();

    expect(block('community.side.tags.title')).not.toBeNull();
    expect(block('community.side.unanswered.title')).not.toBeNull();
    expect(block('community.side.featured.title')).not.toBeNull();
    expect(root().querySelectorAll('h2')).toHaveLength(3);
  });

  it('lists the popular tags as filter buttons that pass the tag up', () => {
    render();
    const tags: string[] = [];
    fixture.componentInstance.tagSelected.subscribe(tag => tags.push(tag));
    const buttons = Array.from(
      block('community.side.tags.title')!.querySelectorAll<HTMLButtonElement>('.topics button'),
    );

    expect(buttons.map(button => button.querySelector('.topic-name')?.textContent?.trim())).toEqual(
      ['#java', '#spring'],
    );
    expect(buttons[0].getAttribute('aria-label')).toBe('community.discovery.trending.tagAria');
    buttons[1].click();
    expect(tags).toEqual(['spring']);
  });

  it('links each post to its thread, with the forum and the time as a second line', () => {
    render();
    const links = Array.from(
      block('community.side.unanswered.title')!.querySelectorAll<HTMLAnchorElement>(
        '[role="list"] .row-title',
      ),
    );

    expect(links.map(link => link.getAttribute('href'))).toEqual([
      '/courses/c1/community/posts/p1',
      '/courses/c1/community/posts/p2',
    ]);
    expect(links[0].textContent?.trim()).toBe('Pregunta p1');
    expect(links[0].closest('.row')?.querySelector('.row-meta')?.textContent?.trim()).toBe(
      'General · ayer',
    );
    expect(
      block('community.side.featured.title')!.querySelector('.row-title')?.getAttribute('href'),
    ).toBe('/courses/c1/community/posts/p3');
  });

  it('hides each block that has nothing to show', () => {
    render({ tags: [], unanswered: [], featured: [sidePost('p3')] });

    expect(block('community.side.tags.title')).toBeNull();
    expect(block('community.side.unanswered.title')).toBeNull();
    expect(block('community.side.featured.title')).not.toBeNull();
  });

  it.each([
    ['tags', 'tagsFailed'],
    ['featured', 'featuredFailed'],
    ['unanswered', 'unansweredFailed'],
  ])('shows the failure instead of hiding the %s block', (name, flag) => {
    render({ tags: [], unanswered: [], featured: [], [flag]: true });

    const callout = block(`community.side.${name}.title`)?.querySelector('generic-callout');
    expect(callout?.textContent).toContain(`community.side.${name}.error`);
  });

  it('does not interrupt with an alert when the optional blocks fail', () => {
    render({ tagsFailed: true, featuredFailed: true, unansweredFailed: true });

    expect(root().querySelector('[role="alert"]')).toBeNull();
  });

  it('respects the column of a failed block', () => {
    render({ tags: [], showTags: false, tagsFailed: true });
    expect(block('community.side.tags.title')).toBeNull();

    render({
      unanswered: [],
      featured: [],
      showActivity: false,
      unansweredFailed: true,
      featuredFailed: true,
    });
    expect(block('community.side.unanswered.title')).toBeNull();
    expect(block('community.side.featured.title')).toBeNull();
  });

  it('puts «Destacadas» above «Ayuda a un compañero»', () => {
    render();
    const titles = Array.from(root().querySelectorAll('h2')).map(h => h.textContent?.trim());
    expect(titles.indexOf('community.side.featured.title')).toBeLessThan(
      titles.indexOf('community.side.unanswered.title'),
    );
  });

  it('can show only the tags or only the activity', () => {
    render({ showActivity: false });
    expect(block('community.side.tags.title')).not.toBeNull();
    expect(block('community.side.featured.title')).toBeNull();

    render({ showActivity: true, showTags: false });
    expect(block('community.side.tags.title')).toBeNull();
    expect(block('community.side.featured.title')).not.toBeNull();
  });

  it('shows the first six tags and leaves the rest for the drawer', () => {
    const many = Array.from({ length: 9 }, (_, i) => ({
      id: 't' + String(i),
      name: 'tag' + String(i),
      normalizedName: 'tag' + String(i),
      usageCount: 9 - i,
    }));
    render({ tags: many });

    expect(root().querySelectorAll('.topics .topic')).toHaveLength(6);
    expect(root().querySelector('.view-all')).not.toBeNull();
  });
});
