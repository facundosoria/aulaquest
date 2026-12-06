import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericStoryBars } from './story-bars';

describe('GenericStoryBars', () => {
  it('renders one button per slide when count > 1 and updates activeIndex on click', () => {
    const fixture = TestBed.createComponent(GenericStoryBars);
    fixture.componentRef.setInput('count', 3);
    fixture.componentRef.setInput('activeIndex', 0);
    fixture.detectChanges();

    const buttons = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('.sb-btn'),
    );
    expect(buttons.length).toBe(3);
    expect(buttons[0].getAttribute('aria-current')).toBe('true');

    buttons[2].click();
    fixture.detectChanges();

    expect(fixture.componentInstance.activeIndex()).toBe(2);
    expect(buttons[2].getAttribute('aria-current')).toBe('true');
  });

  it('navigates with ArrowRight and ArrowLeft keyboard events', () => {
    const fixture = TestBed.createComponent(GenericStoryBars);
    fixture.componentRef.setInput('count', 3);
    fixture.componentRef.setInput('activeIndex', 0);
    fixture.detectChanges();

    const group = (fixture.nativeElement as HTMLElement).querySelector('.sb-group')!;
    group.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.activeIndex()).toBe(1);

    group.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.activeIndex()).toBe(0);
  });

  it('advances one pass in auto mode and stops at the last slide', () => {
    const fixture = TestBed.createComponent(GenericStoryBars);
    fixture.componentRef.setInput('count', 2);
    fixture.componentRef.setInput('mode', 'auto');
    fixture.componentRef.setInput('activeIndex', 0);
    fixture.detectChanges();

    const fill = (fixture.nativeElement as HTMLElement).querySelector('.sb-fill')!;
    fill.dispatchEvent(new Event('animationend'));
    fixture.detectChanges();
    expect(fixture.componentInstance.activeIndex()).toBe(1);

    const fill2 = (fixture.nativeElement as HTMLElement).querySelector('.sb-fill')!;
    fill2.dispatchEvent(new Event('animationend'));
    fixture.detectChanges();
    expect(fixture.componentInstance.activeIndex()).toBe(1);
    expect(fill2.classList.contains('is-running')).toBe(false);
  });

  it('renders nothing when count <= 1', () => {
    const fixture = TestBed.createComponent(GenericStoryBars);
    fixture.componentRef.setInput('count', 1);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('.sb-group')).toBeNull();
  });
});
