import '@angular/compiler';
import { TestBed, type ComponentFixture } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from 'vitest';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { WorldMinimapComponent } from './world-minimap.component';
import { genOrganicSectionWorld } from '../../domain/world-gen/organic-world';
import type { WorldMinimapSnapshot } from '../../domain/world-minimap';

describe('collapsible world minimap', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(null);
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });
  afterEach(() => {
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
    vi.useRealTimers();
  });

  function mount(): {
    fixture: ComponentFixture<WorldMinimapComponent>;
    read: Mock<() => WorldMinimapSnapshot>;
    button: () => HTMLButtonElement;
    toggle: () => void;
  } {
    const fixture = TestBed.createComponent(WorldMinimapComponent);
    const read = vi.fn((): WorldMinimapSnapshot => ({
      player: { x: 0, z: 0, heading: 0 },
      sx: 2,
      sz: Math.sqrt(3),
      points: [],
      route: [],
      targetId: null,
    }));
    fixture.componentRef.setInput(
      'layout',
      genOrganicSectionWorld(
        {
          id: 'radar',
          title: 'Map',
          description: '',
          order: 1,
          biome: 'japan',
          modules: [],
        },
        'course',
      ),
    );
    fixture.componentRef.setInput('readFrame', read);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const button = (): HTMLButtonElement => host.querySelector<HTMLButtonElement>('.radar-toggle')!;
    const toggle = (): void => {
      if (button().hidden) host.querySelector<HTMLButtonElement>('.radar-collapse')!.click();
      else button().click();
      fixture.detectChanges();
      TestBed.tick();
    };
    return { fixture, read, button, toggle };
  }

  it('starts folded without reading world state and stops all updates when closed or destroyed', () => {
    const { fixture, read, button, toggle } = mount();
    expect(button()).not.toBeNull();
    expect(button().getAttribute('aria-expanded')).toBe('false');
    vi.advanceTimersByTime(1000);
    expect(read).not.toHaveBeenCalled();
    toggle();
    expect(button().getAttribute('aria-expanded')).toBe('true');
    vi.advanceTimersByTime(650);
    expect(read).toHaveBeenCalled();
    toggle();
    const closedCalls = read.mock.calls.length;
    vi.advanceTimersByTime(1000);
    expect(read).toHaveBeenCalledTimes(closedCalls);
    toggle();
    vi.advanceTimersByTime(300);
    expect(read.mock.calls.length).toBeGreaterThan(closedCalls);
    fixture.destroy();
    const destroyedCalls = read.mock.calls.length;
    vi.advanceTimersByTime(1000);
    expect(read).toHaveBeenCalledTimes(destroyedCalls);
  });

  it('closes with Escape and restores focus to the disclosure button', () => {
    const { fixture, button, toggle } = mount();
    toggle();
    const viewport = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
      '.radar-viewport',
    )!;
    viewport.focus();
    viewport.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    TestBed.tick();
    expect(button().getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(button());
  });

  it('tracks movement at a bounded screen cadence instead of five jumps per second', () => {
    const { read, toggle } = mount();
    toggle();
    read.mockClear();
    vi.advanceTimersByTime(1000);
    expect(read.mock.calls.length).toBeGreaterThanOrEqual(25);
    expect(read.mock.calls.length).toBeLessThanOrEqual(31);
  });

  it('keeps a single update loop when rapidly reopening during the exit transition', () => {
    const { read, toggle } = mount();
    for (let i = 0; i < 8; i++) {
      toggle();
      vi.advanceTimersByTime(16);
      toggle();
      vi.advanceTimersByTime(16);
    }
    toggle();
    read.mockClear();
    vi.advanceTimersByTime(1000);
    expect(read.mock.calls.length).toBeGreaterThanOrEqual(25);
    expect(read.mock.calls.length).toBeLessThanOrEqual(31);
    toggle();
    const closedCalls = read.mock.calls.length;
    vi.advanceTimersByTime(1000);
    expect(read).toHaveBeenCalledTimes(closedCalls);
  });

  it('keeps the canvas for the exit transition but immediately disables folded controls', () => {
    const { fixture, toggle } = mount();
    const panel = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.radar')!;
    const canvas = panel.querySelector('canvas');
    expect(panel.hasAttribute('inert')).toBe(true);
    toggle();
    expect(panel.hasAttribute('inert')).toBe(false);
    expect(panel.getAttribute('aria-hidden')).toBe('false');
    toggle();
    expect(panel.hidden).toBe(false);
    expect(panel.hasAttribute('inert')).toBe(true);
    expect(panel.getAttribute('aria-hidden')).toBe('true');
    toggle();
    expect(panel.querySelector('canvas')).toBe(canvas);
    expect(panel.hasAttribute('inert')).toBe(false);
  });

  it('pauses updates in a hidden tab and resumes only while expanded', () => {
    const { read, toggle } = mount();
    toggle();
    vi.advanceTimersByTime(300);
    expect(read).toHaveBeenCalled();
    const hidden = vi.spyOn(document, 'hidden', 'get').mockReturnValue(true);
    document.dispatchEvent(new Event('visibilitychange'));
    const pausedCalls = read.mock.calls.length;
    vi.advanceTimersByTime(1000);
    expect(read).toHaveBeenCalledTimes(pausedCalls);
    hidden.mockReturnValue(false);
    document.dispatchEvent(new Event('visibilitychange'));
    vi.advanceTimersByTime(300);
    expect(read.mock.calls.length).toBeGreaterThan(pausedCalls);
  });

  it('puts the collapse action inside the open panel and returns focus to its launcher', () => {
    const { fixture, button, toggle } = mount();
    toggle();
    expect(button().hidden).toBe(true);
    const collapse = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '#world-minimap-panel .radar-collapse',
    );
    expect(collapse).not.toBeNull();
    collapse!.click();
    fixture.detectChanges();
    TestBed.tick();
    expect(button().hidden).toBe(false);
    expect(document.activeElement).toBe(button());
  });

  it('toggles with M without requiring a hold and ignores key repeats', () => {
    const { fixture, button } = mount();
    const key = (type: string, repeat = false): void => {
      document.body.dispatchEvent(new KeyboardEvent(type, { key: 'm', repeat, bubbles: true }));
      fixture.detectChanges();
      TestBed.tick();
    };
    expect(button().querySelector('kbd')?.textContent).toBe('M');
    key('keydown');
    expect(button().getAttribute('aria-expanded')).toBe('true');
    key('keydown', true);
    key('keyup');
    expect(button().getAttribute('aria-expanded')).toBe('true');
    key('keydown');
    expect(button().getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(button());
  });

  it('leaves text entry and modified M shortcuts alone', () => {
    const { fixture, button } = mount();
    const input = document.createElement('input');
    document.body.append(input);
    try {
      input.dispatchEvent(new KeyboardEvent('keydown', { key: 'm', bubbles: true }));
      document.body.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'm', ctrlKey: true, bubbles: true }),
      );
      fixture.detectChanges();
      TestBed.tick();
      expect(button().getAttribute('aria-expanded')).toBe('false');
    } finally {
      input.remove();
    }
  });

  it('includes annexes separately from challenges in the legend', () => {
    const { fixture } = mount();
    const legend = (fixture.nativeElement as HTMLElement).querySelector('.radar-legend');
    expect(legend?.textContent).toContain('Anexos');
    expect(legend?.textContent).toContain('Desafíos');
  });
});
