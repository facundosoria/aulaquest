import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { CommunityHeroSearchComponent } from './community-hero-search.component';

describe('CommunityHeroSearchComponent tag chips', () => {
  let fixture: ComponentFixture<CommunityHeroSearchComponent>;

  const chips = (): HTMLButtonElement[] =>
    Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
        '[aria-labelledby="hero-top-tags"] button',
      ),
    );

  function render(inputs: Record<string, unknown>): void {
    fixture.componentRef.setInput('suggestedTags', [
      { name: 'java', usageCount: 5 },
      { name: 'parcial', usageCount: 3 },
      { name: 'spring', usageCount: 1 },
    ]);
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CommunityHeroSearchComponent],
      providers: [provideFakeI18n({})],
    });
    fixture = TestBed.createComponent(CommunityHeroSearchComponent);
  });

  it('marks every selected tag as pressed, ignoring case', () => {
    render({ tags: ['Java', 'parcial'] });

    expect(chips().map(chip => chip.getAttribute('aria-pressed'))).toEqual([
      'true',
      'true',
      'false',
    ]);
  });

  it('applies secondary variant and check icon to selected tag chips', () => {
    render({ tags: ['java'] });

    const firstChip = chips()[0];
    const secondChip = chips()[1];

    expect(firstChip?.classList.contains('tpi-btn-secondary')).toBe(true);
    expect(firstChip?.querySelector('generic-icon[name="check"]')).not.toBeNull();

    expect(secondChip?.classList.contains('tpi-btn-secondary')).toBe(false);
    expect(secondChip?.querySelector('generic-icon[name="check"]')).toBeNull();
  });

  it('emits the chip tag on click so the page toggles it', () => {
    render({ tags: ['java'] });
    const picked: string[] = [];
    fixture.componentInstance.tagSelected.subscribe(tag => picked.push(tag));

    chips()[0]?.click();

    expect(picked).toEqual(['java']);
  });

  it('keeps the chip of the tag that stays when another tag chip is removed', () => {
    const java = { kind: 'tag', value: 'java' } as const;
    const parcial = { kind: 'tag', value: 'parcial' } as const;
    render({ filters: [java, parcial] });
    const items = (): Element[] =>
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll(
          '[aria-labelledby="hero-active-filters"] li',
        ),
      );
    const parcialItem = items()[1];

    fixture.componentRef.setInput('filters', [parcial]);
    fixture.detectChanges();

    expect(items()[0]).toBe(parcialItem);
  });

  it('disables the chips that are off once the limit is reached, and keeps the pressed ones', () => {
    render({ tags: ['java'], tagLimitReached: true });

    expect(chips().map(chip => chip.disabled)).toEqual([false, true, true]);
  });
});
