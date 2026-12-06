import { ComponentFixture, TestBed } from '@angular/core/testing';

import { describe, expect, it, vi, beforeEach } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { HudCategoryRailComponent } from './hud-category-rail.component';

describe('HudCategoryRailComponent', () => {
  let fixture: ComponentFixture<HudCategoryRailComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [HudCategoryRailComponent],
      providers: [provideFakeI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(HudCategoryRailComponent);
    fixture.componentRef.setInput('categories', [
      { id: 'head', labelKey: 'head', hintKey: 'headHint' },
      { id: 'body', labelKey: 'body', hintKey: 'bodyHint' },
    ]);
    fixture.componentRef.setInput('current', 'head');
    fixture.componentRef.setInput('ariaLabel', 'Sections');
  });

  it('renders one tab per category with pressed state', () => {
    fixture.detectChanges();

    const tabs = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll('.hud-rail-tab'),
    ] as HTMLButtonElement[];
    expect(tabs.length).toBe(2);
    expect(tabs[0].getAttribute('aria-pressed')).toBe('true');
    expect(tabs[1].getAttribute('aria-pressed')).toBe('false');
    expect(tabs[0].querySelector('.hud-tab-icon')).toBeNull();
  });

  it('emits selected with the category id on click', () => {
    fixture.detectChanges();

    const selectedSpy = vi.fn();
    fixture.componentInstance.selected.subscribe(selectedSpy);

    const tabs = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll('.hud-rail-tab'),
    ] as HTMLButtonElement[];
    tabs[1].click();
    expect(selectedSpy).toHaveBeenCalledWith('body');
  });

  it('centers the category text inside each rail button', () => {
    fixture.detectChanges();

    const tab = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'button.hud-rail-tab',
    )!;
    const computedStyle = getComputedStyle(tab);
    expect(computedStyle.justifyContent).toBe('center');
    expect(computedStyle.textAlign).toBe('center');
  });
});
