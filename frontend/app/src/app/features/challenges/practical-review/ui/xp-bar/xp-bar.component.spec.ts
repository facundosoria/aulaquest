import { ComponentFixture, TestBed } from '@angular/core/testing';

import { afterEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { XpBarComponent, XpBarSegment } from './xp-bar.component';

function render(inputs: {
  segments: readonly XpBarSegment[];
  fillPercent?: number | null;
  ariaLabel?: string;
  interactive?: boolean;
  animationActive?: boolean;
  animationKey?: string | null;
  penalty?: { xp: number; name: string; xpText: string } | null;
  showLegend?: boolean;
}): ComponentFixture<XpBarComponent> {
  TestBed.configureTestingModule({
    imports: [XpBarComponent],
    providers: [provideSpanishI18n()],
  });
  const fixture = TestBed.createComponent(XpBarComponent);
  fixture.componentRef.setInput('segments', inputs.segments);
  if (inputs.fillPercent !== undefined) {
    fixture.componentRef.setInput('fillPercent', inputs.fillPercent);
  }
  if (inputs.ariaLabel !== undefined) {
    fixture.componentRef.setInput('ariaLabel', inputs.ariaLabel);
  }
  if (inputs.interactive !== undefined) {
    fixture.componentRef.setInput('interactive', inputs.interactive);
  }
  if (inputs.animationActive !== undefined) {
    fixture.componentRef.setInput('animationActive', inputs.animationActive);
  }
  if (inputs.animationKey !== undefined) {
    fixture.componentRef.setInput('animationKey', inputs.animationKey);
  }
  if (inputs.penalty !== undefined) fixture.componentRef.setInput('penalty', inputs.penalty);
  if (inputs.showLegend !== undefined)
    fixture.componentRef.setInput('showLegend', inputs.showLegend);
  fixture.detectChanges();
  return fixture;
}

describe('XpBarComponent', () => {
  const sampleSegments: readonly XpBarSegment[] = [
    {
      id: 'c1',
      name: 'Correctitud',
      xp: 120,
      xpText: '120',
      color: 'var(--accent-primary)',
      striped: false,
    },
    {
      id: 'b1',
      name: 'Boost',
      xp: 70,
      xpText: '70',
      color: 'var(--accent-gold)',
      striped: true,
    },
  ];

  it('fills the track proportionally when fillPercent is provided', () => {
    const fixture = render({
      segments: sampleSegments,
      fillPercent: 76,
      ariaLabel: 'Recompensa: Total: 190 de 250 XP',
    });
    const host = fixture.nativeElement as HTMLElement;
    const fill = host.querySelector<HTMLElement>('.bar-fill');
    const bar = host.querySelector<HTMLElement>('.bar');

    expect(fill?.style.width).toBe('76%');
    expect(bar?.getAttribute('aria-label')).toBe('Recompensa: Total: 190 de 250 XP');
  });

  it('defaults to 100% fill when fillPercent is null', () => {
    const fixture = render({ segments: sampleSegments, fillPercent: null });
    const fill = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.bar-fill');

    expect(fill?.style.width).toBe('100%');
  });

  it('leaves the track empty when fillPercent is 0', () => {
    const fixture = render({ segments: sampleSegments, fillPercent: 0 });
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelector('.bar')).not.toBeNull();
    expect(host.querySelector('.bar-fill')).toBeNull();
  });

  it('renders 15+ criteria and 6+ boosts proportionally inside the filled track', () => {
    const manySegments: XpBarSegment[] = [
      ...Array.from({ length: 15 }, (_, index) => ({
        id: `c-${index}`,
        name: `Criterio ${index + 1}`,
        xp: 10 + index,
        xpText: `${10 + index}`,
        color: 'var(--accent-primary)',
        striped: false,
      })),
      ...Array.from({ length: 6 }, (_, index) => ({
        id: `b-${index}`,
        name: `Boost ${index + 1}`,
        xp: 5 + index,
        xpText: `${5 + index}`,
        color: 'var(--accent-gold)',
        striped: true,
      })),
    ];

    const fixture = render({ segments: manySegments, fillPercent: 76 });
    const buttons = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
      '.segment',
    );

    expect(buttons).toHaveLength(21);
    // The widths are shares of a thousand: the same XP is the same width, and the shares fill it.
    expect(buttons[0].style.flexGrow).toBe(buttons[20].style.flexGrow);
    const shares = Array.from(buttons).map(node => Number(node.style.flexGrow));
    expect(shares.reduce((sum, value) => sum + value, 0)).toBeCloseTo(1000, 3);
    expect(shares[14] / shares[0]).toBeCloseTo(24 / 10, 5);
  });

  it('shows a static availability note instead of an inert button when interactive is false', () => {
    const fixture = render({ segments: sampleSegments, interactive: false });
    const host = fixture.nativeElement as HTMLElement;

    host.querySelector<HTMLButtonElement>('.segment')?.dispatchEvent(new FocusEvent('focus'));
    fixture.detectChanges();

    expect(host.querySelector('.bar-active-trigger')).toBeNull();
    expect(host.querySelector('.bar-active-static')?.textContent).toContain(
      'Sin detalle disponible',
    );
  });

  it('emits segmentActivated once when clicking a segment directly, and ignores clicks when non-interactive', () => {
    const fixture = render({ segments: sampleSegments });
    const emitted: { id: string; kind: string }[] = [];
    fixture.componentInstance.segmentActivated.subscribe(target => emitted.push(target));

    const buttons = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
      '.segment',
    );
    buttons[0].click();
    buttons[1].click();

    expect(emitted).toEqual([
      { id: 'c1', kind: 'criterion' },
      { id: 'b1', kind: 'boost' },
    ]);

    fixture.componentRef.setInput('interactive', false);
    fixture.detectChanges();
    buttons[0].click();

    expect(emitted).toHaveLength(2);
  });

  describe('sequential highlight animation', () => {
    const originalMatchMedia = window.matchMedia;

    afterEach(() => {
      vi.useRealTimers();
      vi.restoreAllMocks();
      Object.defineProperty(window, 'matchMedia', {
        configurable: true,
        writable: true,
        value: originalMatchMedia,
      });
    });

    /** The bar and its labels run on one clock: fake the frames, not only the timeouts. */
    const useFrames = (): void => {
      vi.useFakeTimers({
        toFake: [
          'setTimeout',
          'clearTimeout',
          'requestAnimationFrame',
          'cancelAnimationFrame',
          'performance',
          'Date',
        ],
      });
    };
    const label = (host: HTMLElement): Element | null =>
      host.querySelector('[data-testid="bar-active"]');

    /** Moves the clock to `ms` after the bar started (the first frame is the start). */
    const clockAt = (fixture: ComponentFixture<XpBarComponent>, ms: number): void => {
      const elapsed = fixture.componentInstance.elapsedMs() ?? 0;
      vi.advanceTimersByTime(Math.max(0, ms - elapsed));
      fixture.detectChanges();
    };
    const threeSegments: readonly XpBarSegment[] = [
      ...sampleSegments,
      {
        id: 'b2',
        name: 'Racha',
        xp: 30,
        xpText: '30',
        color: 'var(--accent-gold)',
        striped: true,
      },
    ];

    it('draws each segment and hangs its label on the drawn part, from one clock', () => {
      useFrames();
      const fixture = render({
        segments: sampleSegments,
        animationActive: true,
        animationKey: 'attempt-1',
      });
      const host = fixture.nativeElement as HTMLElement;
      const bar = fixture.componentInstance;
      const [first, second] = bar.timeline();

      // The first segment starts empty and already has its label, above the bar.
      expect(label(host)?.textContent).toContain('Correctitud');
      expect(label(host)?.classList.contains('is-below')).toBe(false);
      expect(bar.revealOf(0)).toBe(0);

      // Halfway through its growth: half drawn, and the label is over the middle of the drawn half.
      clockAt(fixture, first.start + first.grow / 2);
      const drawn = bar.revealOf(0);
      expect(drawn).toBeCloseTo(0.5, 1);
      expect(bar.revealOf(1)).toBe(0);
      expect(
        (host.querySelectorAll('.segment')[0] as HTMLElement).style.getPropertyValue('--reveal'),
      ).toBe(String(drawn));
      expect(bar.activeSegmentCenter()).toBeCloseTo(((120 * drawn) / 2 / 190) * 100, 5);
      expect(host.querySelectorAll('.segment')[0].classList.contains('is-active')).toBe(true);

      // The next step: the second segment draws itself, its label hangs below the bar.
      clockAt(fixture, second.start + second.grow / 2);
      expect(bar.revealOf(0)).toBe(1);
      expect(label(host)?.textContent).toContain('Boost');
      expect(label(host)?.classList.contains('is-below')).toBe(true);
      expect(bar.activeSegmentCenter()).toBeCloseTo(
        ((120 + (70 * bar.revealOf(1)) / 2) / 190) * 100,
        5,
      );

      // Done: every segment whole, no label, no animation left.
      clockAt(fixture, bar.totalMs() + 100);
      expect(label(host)).toBeNull();
      expect(host.querySelector('.segment.is-active')).toBeNull();
      expect(host.querySelector('.bar-fill.is-animated')).toBeNull();
      expect(bar.revealOf(1)).toBe(1);
    });

    it('keeps a sliver of XP on screen long enough and shares the bar by proportion', () => {
      useFrames();
      const tiny: readonly XpBarSegment[] = [
        { ...sampleSegments[0], xp: 0.3, xpText: '0,3' },
        { ...sampleSegments[1], xp: 0.2, xpText: '0,2' },
      ];
      const fixture = render({
        segments: tiny,
        fillPercent: 4,
        animationActive: true,
        animationKey: 'attempt-tiny',
      });
      const host = fixture.nativeElement as HTMLElement;
      const bar = fixture.componentInstance;
      const [first, second] = bar.timeline();

      // Little XP does not make a flash: each label keeps the minimum time to be read.
      expect(first.grow).toBeGreaterThanOrEqual(500);
      expect(second.grow).toBeGreaterThanOrEqual(500);
      expect(second.start).toBeGreaterThanOrEqual(first.start + first.grow);

      // Shares of a thousand, whatever the size of the numbers: flex-grow values that add up to
      // less than one leave part of the bar empty, which is what a few XP did.
      const grows = Array.from(host.querySelectorAll<HTMLElement>('.segment')).map(node =>
        Number(node.style.flexGrow),
      );
      expect(grows.reduce((sum, value) => sum + value, 0)).toBeCloseTo(1000, 3);

      // The label follows the drawn part, scaled by how much of the bar the XP fills.
      clockAt(fixture, first.start + first.grow / 2);
      expect(bar.activeSegmentCenter()).toBeCloseTo(
        ((0.3 * bar.revealOf(0)) / 2 / 0.5) * 100 * 0.04,
        5,
      );
    });

    it('gives temporary priority to manual hover without cancelling the sequence, then resumes on mouseleave', () => {
      useFrames();
      const fixture = render({
        segments: threeSegments,
        animationActive: true,
        animationKey: 'attempt-1',
      });
      const host = fixture.nativeElement as HTMLElement;
      const bar = fixture.componentInstance;
      const buttons = host.querySelectorAll<HTMLButtonElement>('.segment');
      const [first, second, third] = bar.timeline();

      clockAt(fixture, first.start + first.grow / 2);
      expect(label(host)?.textContent).toContain('Correctitud');

      // Hovering segment 3 overrides the active label immediately.
      buttons[2].dispatchEvent(new MouseEvent('mouseenter'));
      fixture.detectChanges();
      expect(label(host)?.textContent).toContain('Racha');

      // Time keeps running under the hover.
      clockAt(fixture, second.start + 60);
      expect(label(host)?.textContent).toContain('Racha');

      // Leaving hover reveals the segment the clock is on and finishes.
      host.querySelector('.bar-interaction')?.dispatchEvent(new MouseEvent('mouseleave'));
      fixture.detectChanges();
      expect(label(host)?.textContent).toContain('Boost');

      clockAt(fixture, third.start + 60);
      expect(label(host)?.textContent).toContain('Racha');

      clockAt(fixture, bar.totalMs() + 100);
      expect(label(host)).toBeNull();
    });

    it('gives temporary priority to manual focus without cancelling the sequence, then resumes on blur', () => {
      useFrames();
      const fixture = render({
        segments: threeSegments,
        animationActive: true,
        animationKey: 'attempt-1',
      });
      const host = fixture.nativeElement as HTMLElement;
      const bar = fixture.componentInstance;
      const buttons = host.querySelectorAll<HTMLButtonElement>('.segment');
      const [, second] = bar.timeline();

      buttons[2].dispatchEvent(new FocusEvent('focus'));
      fixture.detectChanges();
      expect(label(host)?.textContent).toContain('Racha');

      clockAt(fixture, second.start + 60);
      expect(label(host)?.textContent).toContain('Racha');

      buttons[2].dispatchEvent(new FocusEvent('blur'));
      fixture.detectChanges();
      expect(label(host)?.textContent).toContain('Boost');

      clockAt(fixture, bar.totalMs() + 100);
      expect(label(host)).toBeNull();
    });

    it('draws the bar again every time the tab is entered', () => {
      useFrames();
      const fixture = render({
        segments: threeSegments,
        animationActive: true,
        animationKey: 'attempt-1',
      });
      const host = fixture.nativeElement as HTMLElement;
      const bar = fixture.componentInstance;
      expect(label(host)?.textContent).toContain('Correctitud');
      clockAt(fixture, bar.totalMs() + 100);
      expect(label(host)).toBeNull();

      // The same segments in a new array while the tab stays open do not start it again.
      fixture.componentRef.setInput('segments', [...threeSegments]);
      fixture.detectChanges();
      expect(bar.elapsedMs()).toBeNull();

      // Leave the tab and come back: it draws from the start, as many times as the tab is entered.
      for (let visit = 0; visit < 2; visit++) {
        fixture.componentRef.setInput('animationActive', false);
        fixture.detectChanges();
        expect(bar.elapsedMs()).toBeNull();
        fixture.componentRef.setInput('animationActive', true);
        fixture.detectChanges();
        expect(bar.elapsedMs()).toBe(0);
        expect(bar.revealOf(0)).toBe(0);
        expect(label(host)?.textContent).toContain('Correctitud');
        clockAt(fixture, bar.totalMs() + 100);
        expect(label(host)).toBeNull();
      }
    });

    it('keeps drawing when the parent hands it a new array of the same segments', () => {
      useFrames();
      const fixture = render({
        segments: threeSegments,
        animationActive: true,
        animationKey: 'attempt-1',
      });
      const bar = fixture.componentInstance;
      const [first] = bar.timeline();
      clockAt(fixture, first.start + first.grow / 2);
      const before = bar.elapsedMs();

      fixture.componentRef.setInput('segments', [...threeSegments]);
      fixture.detectChanges();
      clockAt(fixture, (before ?? 0) + 200);

      expect(bar.elapsedMs()).not.toBeNull();
      expect(bar.revealOf(0)).toBeGreaterThan(0.5);
    });

    it('skips timed sequence when prefers-reduced-motion is enabled', () => {
      vi.useFakeTimers();
      Object.defineProperty(window, 'matchMedia', {
        configurable: true,
        writable: true,
        value: vi.fn((query: string) => ({
          matches: query.includes('prefers-reduced-motion'),
          media: query,
          onchange: null,
          addListener: vi.fn(),
          removeListener: vi.fn(),
          addEventListener: vi.fn(),
          removeEventListener: vi.fn(),
          dispatchEvent: vi.fn(),
        })),
      });

      const fixture = render({
        segments: sampleSegments,
        animationActive: true,
        animationKey: 'attempt-1',
      });
      const host = fixture.nativeElement as HTMLElement;

      expect(host.querySelector('[data-testid="bar-active"]')).toBeNull();
      expect(host.querySelectorAll('.segment')).toHaveLength(2);
    });
  });

  it('does not inflate fillPercent with minimum segment widths or gaps when many segments are rendered', () => {
    const manySegments: XpBarSegment[] = Array.from({ length: 21 }, (_, index) => ({
      id: `seg-${index}`,
      name: `Criterio ${index + 1}`,
      xp: 1,
      xpText: '1',
      color: 'var(--accent-primary)',
      striped: index >= 15,
    }));

    const fixture = render({ segments: manySegments, fillPercent: 20 });
    const host = fixture.nativeElement as HTMLElement;
    const fill = host.querySelector<HTMLElement>('.bar-fill')!;
    const segment = host.querySelector<HTMLElement>('.segment')!;
    const fillStyle = getComputedStyle(fill);
    const segmentStyle = getComputedStyle(segment);

    expect(fill.style.width).toBe('20%');
    expect(fillStyle.minWidth).not.toBe('min-content');
    expect(fillStyle.gap === '0px' || fillStyle.gap === 'normal' || fillStyle.gap === '').toBe(
      true,
    );
    expect(segmentStyle.minWidth).toBe('0px');
    expect(host.querySelectorAll('.legend .chip')).toHaveLength(21);

    segment.dispatchEvent(new MouseEvent('mouseenter'));
    fixture.detectChanges();
    expect(host.querySelector('[data-testid="bar-active"]')?.textContent).toContain('Criterio 1');
  });

  it('draws the penalty as a last segment over the end of the bar and lists it in the legend', () => {
    const fixture = render({
      segments: sampleSegments,
      fillPercent: 100,
      penalty: { xp: 38, name: 'Penalizaciones', xpText: '−38' },
    });
    const host = fixture.nativeElement as HTMLElement;
    const penalty = host.querySelector<HTMLElement>('.segment.is-penalty');
    expect(penalty).not.toBeNull();
    expect(penalty?.tagName).toBe('BUTTON');
    expect(penalty?.style.width).toBe('20%');
    const chips = host.querySelectorAll('.legend .chip');
    expect(chips).toHaveLength(3);
    expect(chips[2].textContent).toContain('Penalizaciones');
    expect(chips[2].textContent).toContain('−38 XP');
    expect(chips[2].textContent).not.toContain('+');

    const emitted: unknown[] = [];
    fixture.componentInstance.segmentActivated.subscribe(target => emitted.push(target));
    penalty?.dispatchEvent(new MouseEvent('mouseenter'));
    fixture.detectChanges();
    expect(host.querySelector('[data-testid="bar-active"]')?.textContent).toContain('−38 XP');
    penalty?.click();
    expect(emitted).toEqual([{ id: '__penalty', kind: 'adjustments' }]);
  });

  it('ends the earned segments at the net total and leaves the removed part as a ghost', () => {
    const fixture = render({
      segments: sampleSegments,
      fillPercent: 100,
      penalty: { xp: 38, name: 'Penalizaciones', xpText: '−38' },
    });
    const host = fixture.nativeElement as HTMLElement;
    const fill = host.querySelector<HTMLElement>('.bar-fill');

    expect(host.querySelectorAll('.bar-earned .segment')).toHaveLength(2);
    expect(host.querySelector('.bar-earned .is-penalty')).toBeNull();
    expect(Number(fill?.style.getPropertyValue('--penalty-share'))).toBeCloseTo(0.2, 5);
    expect(Number(fill?.style.getPropertyValue('--penalty-reveal'))).toBe(1);
    expect(host.querySelector('.bar-fill > .segment.is-penalty')).not.toBeNull();
  });
});
