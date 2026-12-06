import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';

import { GenericBadge } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { FeedTag } from '../../data-access/feed.models';
import { tagTone } from '../tag-tone/tag-tone';
import {
  CommunityTagExplorerComponent,
  TAG_EXPLORER_INLINE_COUNT,
} from './community-tag-explorer.component';

const tags = (count: number): FeedTag[] =>
  Array.from({ length: count }, (_, i) => ({
    id: `t${i}`,
    name: `tag${i}`,
    normalizedName: `tag${i}`,
    usageCount: count - i,
  }));

describe('CommunityTagExplorerComponent', () => {
  let fixture: ComponentFixture<CommunityTagExplorerComponent>;
  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const viewAll = (): HTMLButtonElement | null => root().querySelector('.view-all');

  function render(count: number): void {
    fixture = TestBed.createComponent(CommunityTagExplorerComponent);
    fixture.componentRef.setInput('heading', 'Tags');
    fixture.componentRef.setInput('tags', tags(count));
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CommunityTagExplorerComponent],
      providers: [provideFakeI18n()],
    });
  });

  it('shows the top tags inline and no «Ver todos» when they all fit', () => {
    render(TAG_EXPLORER_INLINE_COUNT);

    expect(root().querySelectorAll('.topics .topic')).toHaveLength(TAG_EXPLORER_INLINE_COUNT);
    expect(viewAll()).toBeNull();
  });

  it('expands in place with every tag and no drawer, then collapses again', () => {
    render(TAG_EXPLORER_INLINE_COUNT + 6);
    const toggle = viewAll();
    expect(toggle?.getAttribute('aria-expanded')).toBe('false');
    const listId = toggle?.getAttribute('aria-controls') ?? '';
    expect(listId).not.toBe('');

    toggle?.click();
    fixture.detectChanges();

    expect(viewAll()?.getAttribute('aria-expanded')).toBe('true');
    expect(root().querySelectorAll('.topics .topic')).toHaveLength(TAG_EXPLORER_INLINE_COUNT + 6);
    expect(root().querySelector(`#${listId}`)?.classList).toContain('is-scrollable');
    expect(root().querySelector('generic-drawer')).toBeNull();

    viewAll()?.click();
    fixture.detectChanges();
    expect(viewAll()?.getAttribute('aria-expanded')).toBe('false');
    expect(root().querySelectorAll('.topics .topic')).toHaveLength(TAG_EXPLORER_INLINE_COUNT);
  });

  it('filters the expanded list by name and emits the picked tag', () => {
    render(TAG_EXPLORER_INLINE_COUNT + 6);
    const picked: string[] = [];
    fixture.componentInstance.tagSelected.subscribe(tag => picked.push(tag));
    viewAll()?.click();
    fixture.detectChanges();
    expect(root().querySelector('generic-search-field')).not.toBeNull();

    fixture.componentInstance.query.set('tag11');
    fixture.detectChanges();
    const rows = root().querySelectorAll<HTMLElement>('.topics .topic');
    expect(rows).toHaveLength(1);

    rows[0]?.click();
    fixture.detectChanges();
    expect(picked).toEqual(['tag11']);
    expect(viewAll()?.getAttribute('aria-expanded')).toBe('false');
  });

  it('shows the empty state when no tag matches the filter', () => {
    render(TAG_EXPLORER_INLINE_COUNT + 6);
    viewAll()?.click();
    fixture.detectChanges();
    fixture.componentInstance.query.set('zzz');
    fixture.detectChanges();

    expect(root().querySelectorAll('.topics .topic')).toHaveLength(0);
    expect(root().querySelector('generic-empty-state')).not.toBeNull();
  });

  it('paints inline and expanded tags with the tone of the post cards and keeps the usage', () => {
    render(TAG_EXPLORER_INLINE_COUNT + 6);
    const tones = (): string[] =>
      fixture.debugElement.queryAll(By.css('.topics .topic')).map(chip => {
        const badge = chip.componentInstance as GenericBadge;
        return badge.tone();
      });
    const names = (): string[] => tags(TAG_EXPLORER_INLINE_COUNT + 6).map(tag => tag.name);

    expect(tones()).toEqual(names().slice(0, TAG_EXPLORER_INLINE_COUNT).map(tagTone));
    expect(root().querySelector('.topics .topic')?.textContent).toContain('#tag0');
    expect(root().querySelector('.topics .topic .topic-usage')?.textContent?.trim()).not.toBe('');

    viewAll()?.click();
    fixture.detectChanges();
    expect(tones()).toEqual(names().map(tagTone));
  });

  it('still emits the tag when an inline one is picked', () => {
    render(TAG_EXPLORER_INLINE_COUNT);
    const picked: string[] = [];
    fixture.componentInstance.tagSelected.subscribe(tag => picked.push(tag));

    root().querySelector<HTMLElement>('.topics .topic')?.click();

    expect(picked).toEqual(['tag0']);
  });
});
