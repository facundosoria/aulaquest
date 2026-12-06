import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericTimeline, GenericTimelineItem } from './timeline';

const ITEMS: GenericTimelineItem[] = [
  { id: 'a', title: 'First', timestamp: '2026-11-01T10:00:00Z', tone: 'success' },
  { id: 'b', title: 'Second', timestamp: '2026-11-01T12:00:00Z', tone: 'danger' },
  { id: 'c', title: 'Third', timestamp: '2026-12-05T09:00:00Z', tone: 'gold', icon: 'play' },
  { id: 'd', title: 'Undated', timestamp: 'not a date' },
];

describe('GenericTimeline variants', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericTimeline);
    fixture.componentRef.setInput('items', ITEMS);
    fixture.componentRef.setInput('ariaLabel', 'Events');
    fixture.componentRef.setInput('locale', 'en-US');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('keeps a single flat list without grouping', () => {
    const { el } = setup();
    expect(el.querySelectorAll('ol').length).toBe(1);
    expect(el.querySelector('h3')).toBeNull();
    expect(el.querySelector('ol')?.getAttribute('data-density')).toBe('comfortable');
  });

  it('groups by month under named headings', () => {
    const { el } = setup({ groupBy: 'month' });
    const titles = Array.from(el.querySelectorAll('h3')).map(h => h.textContent);
    expect(titles).toEqual(['November 2026', 'December 2026', 'Sin fecha']);
    const lists = el.querySelectorAll('ol.tpi-timeline');
    expect(lists[0].querySelectorAll('li.tpi-timeline-item').length).toBe(2);
    expect(lists[0].getAttribute('aria-labelledby')).toBe(el.querySelector('h3')?.id);
    expect(el.querySelector('ol.tpi-timeline-groups')?.getAttribute('aria-label')).toBe('Events');
  });

  it('groups by day', () => {
    const { el } = setup({ groupBy: 'day' });
    expect(el.querySelector('h3')?.textContent).toBe('November 1, 2026');
  });

  it('groups with a custom function, keeping first-seen order', () => {
    const { el } = setup({
      groupBy: (item: GenericTimelineItem) => (item.tone ? 'Toned' : 'Plain'),
    });
    expect(Array.from(el.querySelectorAll('h3')).map(h => h.textContent)).toEqual([
      'Toned',
      'Plain',
    ]);
  });

  it('puts the connector only between items of the same group', () => {
    const { el } = setup({ groupBy: 'month' });
    const first = el.querySelectorAll('ol.tpi-timeline')[0];
    const items = first.querySelectorAll('li.tpi-timeline-item');
    expect(items[0].querySelector('.tpi-timeline-connector')).not.toBeNull();
    expect(items[1].querySelector('.tpi-timeline-connector')).toBeNull();
  });

  it('applies compact density and horizontal orientation to grouped lists', () => {
    const { el } = setup({ groupBy: 'month', density: 'compact', orientation: 'horizontal' });
    const list = el.querySelector('ol.tpi-timeline');
    expect(list?.getAttribute('data-density')).toBe('compact');
    expect(list?.getAttribute('data-orientation')).toBe('horizontal');
  });

  it('shows tone glyphs only when toneIcons is on and the item has no icon', () => {
    const { fixture, el } = setup();
    expect(el.querySelectorAll('generic-icon').length).toBe(1);
    fixture.componentRef.setInput('toneIcons', true);
    fixture.detectChanges();
    expect(el.querySelectorAll('generic-icon').length).toBe(3);
    expect(el.querySelectorAll('.tpi-indicator-dot').length).toBe(1);
  });

  it('still emits itemSelect from grouped items', () => {
    const { fixture, el } = setup({ groupBy: 'month' });
    let selected: GenericTimelineItem | undefined;
    fixture.componentInstance.itemSelect.subscribe(item => (selected = item));
    (el.querySelectorAll('.tpi-timeline-content')[2] as HTMLElement).click();
    expect(selected?.id).toBe('c');
  });
});
