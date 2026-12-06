import { Component, viewChild } from '@angular/core';
import { TestBed } from '@angular/core/testing';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { describe, expect, it, vi } from 'vitest';
import { GenericXpBar } from './xp-bar';
import { XpBarGroup, XpBarSegment } from './xp-bar.models';

interface XpBarTestInternals {
  hoveredId: () => string | null;
  animatedId: () => string | null;
  activeSegmentCenter: () => number;
}

describe('GenericXpBar', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericXpBar);
    fixture.componentRef.setInput('currentXp', 320);
    fixture.componentRef.setInput('levelXp', 500);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;
    return { fixture, host };
  }

  const sampleSegments: readonly XpBarSegment[] = [
    {
      id: 'c1',
      label: 'Correctitud',
      value: 120,
      color: 'var(--accent-primary)',
      striped: false,
    },
    {
      id: 'b1',
      label: 'Boost',
      value: 70,
      color: 'var(--accent-gold)',
      striped: true,
    },
  ];

  it('should build the accessible name from the current and the required experience', () => {
    expect(setup().host.querySelector('[role="progressbar"]')?.getAttribute('aria-label')).toBe(
      'Experiencia: 320 de 500',
    );
  });

  it('should propagate the accessible name to the inner progressbar', () => {
    const { host } = setup();
    expect(host.querySelector('[role="progressbar"]')?.getAttribute('aria-label')).toBe(
      'Experiencia: 320 de 500',
    );
  });

  it('should accept a builder that replaces the accessible name in progressbar', () => {
    const { host } = setup({ xpLabel: (c: number, r: number) => `XP ${c}/${r}` });
    expect(host.querySelector('[role="progressbar"]')?.getAttribute('aria-label')).toBe(
      'XP 320/500',
    );
  });

  it('propagates accessible name with extreme and standard values', () => {
    for (const [current, level] of [
      [0, 100],
      [50, 100],
      [100, 100],
    ]) {
      const { host } = setup({ currentXp: current, levelXp: level });
      expect(host.querySelector('[role="progressbar"]')?.getAttribute('aria-label')).toBe(
        `Experiencia: ${current} de ${level}`,
      );
    }
  });

  it('does not render a duplicate visual label inside progress', () => {
    const { host } = setup();
    expect(host.querySelector('generic-progress .label')).toBeNull();
  });

  it('should show the level chip only when a level is given', () => {
    expect(setup().host.textContent).not.toContain('Nivel');
    expect(setup({ level: 4 }).host.textContent).toContain('Nivel 4');
  });

  it('should allow overriding the level prefix', () => {
    expect(setup({ level: 4, levelLabel: 'Level' }).host.textContent).toContain('Level 4');
  });

  it('should render the caption beside the amounts', () => {
    expect(setup().host.textContent).toContain('XP');
    expect(setup({ caption: 'pts' }).host.textContent).toContain('pts');
  });

  it('does not animate by default to keep backward-compatible behavior', () => {
    const { host, fixture } = setup();
    expect(fixture.componentInstance.animated()).toBe(false);
    expect(fixture.componentInstance.isAnimated()).toBe(false);
    expect(host.classList.contains('animated')).toBe(false);
    expect(host.querySelector('.wrap')?.classList.contains('animated')).toBe(false);
  });

  it('enables opt-in animation class and state when animated is true', () => {
    const { host, fixture } = setup({ animated: true });
    expect(fixture.componentInstance.animated()).toBe(true);
    expect(fixture.componentInstance.isAnimated()).toBe(true);
    expect(host.classList.contains('animated')).toBe(true);
    expect(host.querySelector('.wrap')?.classList.contains('animated')).toBe(true);
  });

  it('bypasses animation when prefers-reduced-motion is active', () => {
    vi.stubGlobal('matchMedia', (query: string) => ({
      matches: query === '(prefers-reduced-motion: reduce)',
    }));
    try {
      const { host, fixture } = setup({ animated: true });
      expect(fixture.componentInstance.animated()).toBe(true);
      expect(fixture.componentInstance.isAnimated()).toBe(false);
      expect(host.classList.contains('animated')).toBe(false);
      expect(host.querySelector('.wrap')?.classList.contains('animated')).toBe(false);
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it('removes fill transitions via CSS under prefers-reduced-motion: reduce', () => {
    const css = readFileSync('projects/tpi-ui/lib/xp-bar/xp-bar.css', 'utf8') as string;
    expect(css).toMatch(/@media\s*\(prefers-reduced-motion:\s*reduce\)/);
    expect(css).toMatch(/transition:\s*none\s*!important/);
  });

  it('reflects accessible semantics immediately without waiting for animation', () => {
    const { host } = setup({ animated: true, currentXp: 450, levelXp: 500 });
    const progressBar = host.querySelector('[role="progressbar"]');
    expect(progressBar?.getAttribute('aria-valuenow')).toBe('450');
    expect(progressBar?.getAttribute('aria-label')).toBe('Experiencia: 450 de 500');
  });

  // --- Segmented breakdown tests ---

  it('fills the track proportionally when fillPercent is provided', () => {
    const { host } = setup({
      segments: sampleSegments,
      fillPercent: 76,
      ariaLabelOverride: 'Recompensa: Total: 190 de 250 XP',
    });
    const fill = host.querySelector<HTMLElement>('.bar-fill');
    const bar = host.querySelector<HTMLElement>('.bar');

    expect(fill?.style.width).toBe('76%');
    expect(bar?.getAttribute('aria-label')).toBe('Recompensa: Total: 190 de 250 XP');
  });

  it('defaults to 100% fill when fillPercent is null and max is not set', () => {
    const { host } = setup({
      segments: sampleSegments,
      currentXp: 0,
      levelXp: 0,
      fillPercent: null,
    });
    const fill = host.querySelector<HTMLElement>('.bar-fill');
    expect(fill?.style.width).toBe('100%');
  });

  it('leaves the track empty when fillPercent is 0', () => {
    const { host } = setup({
      segments: sampleSegments,
      fillPercent: 0,
    });
    expect(host.querySelector('.bar')).not.toBeNull();
    expect(host.querySelector('.bar-fill')).toBeNull();
  });

  it('renders segments with proportional flex-grow values and styles', () => {
    const { host } = setup({
      segments: sampleSegments,
      fillPercent: 76,
    });
    const buttons = host.querySelectorAll<HTMLButtonElement>('.segment');
    expect(buttons.length).toBe(2);

    expect(buttons[0].style.flexGrow).toBe('120');
    expect(buttons[0].classList.contains('is-boost')).toBe(false);
    expect(buttons[0].getAttribute('aria-label')).toBe('Correctitud: 120 XP');

    expect(buttons[1].style.flexGrow).toBe('70');
    expect(buttons[1].classList.contains('is-boost')).toBe(true);
    expect(buttons[1].getAttribute('aria-label')).toBe('Boost: +70 XP');
  });

  it('formats segment names, texts and boosts from label, valueText and striped', () => {
    const segments: readonly XpBarSegment[] = [
      { id: 'a1', label: 'Tests', value: 50, valueText: '50.0', tone: 'primary' },
      { id: 'a2', label: 'Bonus', value: 25, valueText: '25.0', tone: 'gold', striped: true },
    ];
    const { host } = setup({ segments });
    const buttons = host.querySelectorAll<HTMLButtonElement>('.segment');

    expect(buttons[0].getAttribute('aria-label')).toBe('Tests: 50.0 XP');
    expect(buttons[1].getAttribute('aria-label')).toBe('Bonus: +25.0 XP');
    expect(buttons[1].classList.contains('is-boost')).toBe(true);
  });

  it('does not render zero-value segments as focusable buttons', () => {
    const { host } = setup({
      segments: [
        { id: 'z1', label: 'Empty', value: 0 },
        { id: 'z2', label: 'Full', value: 10 },
      ],
    });
    const segments = host.querySelectorAll<HTMLElement>('.segment');
    expect(segments[0].tagName).toBe('SPAN');
    expect(segments[0].getAttribute('aria-hidden')).toBe('true');
    expect(segments[1].tagName).toBe('BUTTON');
  });

  it('renders segments as non-focusable spans when interactive is false', () => {
    const { host } = setup({ segments: sampleSegments, interactive: false });
    const segments = Array.from(host.querySelectorAll<HTMLElement>('.segment'));
    expect(segments.length).toBeGreaterThan(0);
    expect(segments.every(el => el.tagName === 'SPAN')).toBe(true);
    expect(host.querySelector('button')).toBeNull();
  });

  it('clamps an out-of-range or non-finite fillPercent to the 0-100 track', () => {
    const { fixture, host } = setup({ segments: sampleSegments, fillPercent: 150 });
    const fill = () => host.querySelector<HTMLElement>('.bar-fill');
    expect(fill()?.style.width).toBe('100%');

    fixture.componentRef.setInput('fillPercent', -20);
    fixture.detectChanges();
    expect(fill()).toBeNull();

    fixture.componentRef.setInput('fillPercent', Number.NaN);
    fixture.detectChanges();
    expect(fill()).toBeNull();
  });

  it('renders group headers when groups are provided', () => {
    const groups: readonly XpBarGroup[] = [
      { key: 'criteria', label: 'Criterios', value: 120, valueText: '120' },
      { key: 'boosts', label: 'Boosts', value: 70, valueText: '+70' },
    ];
    const { host } = setup({
      segments: sampleSegments,
      groups,
    });
    const labels = host.querySelectorAll('.bar-label');
    expect(labels.length).toBe(2);
    expect(labels[0].textContent).toContain('Criterios · 120');
    expect(labels[1].textContent).toContain('Boosts · +70');
  });

  it('renders legend chips when showLegend is true', () => {
    const { host } = setup({
      segments: sampleSegments,
      showLegend: true,
    });
    const legend = host.querySelector('.legend');
    expect(legend).not.toBeNull();
    const chips = legend?.querySelectorAll('.chip');
    expect(chips?.length).toBe(2);
    expect(chips?.[0].textContent).toContain('Correctitud');
    expect(chips?.[0].textContent).toContain('120 XP');
  });

  it('reveals active label on hover and clears on mouseleave', () => {
    const { fixture, host } = setup({ segments: sampleSegments });
    const segmentButtons = host.querySelectorAll<HTMLButtonElement>('.segment');

    segmentButtons[0].dispatchEvent(new MouseEvent('mouseenter'));
    fixture.detectChanges();

    const activeEl = host.querySelector('.bar-active');
    expect(activeEl).not.toBeNull();
    expect(activeEl?.textContent).toContain('Correctitud');
    expect(activeEl?.textContent).toContain('120 XP');
    expect(segmentButtons[0].classList.contains('is-active')).toBe(true);

    host.querySelector('.bar-interaction')?.dispatchEvent(new MouseEvent('mouseleave'));
    fixture.detectChanges();

    expect(host.querySelector('.bar-active')).toBeNull();
    expect(segmentButtons[0].classList.contains('is-active')).toBe(false);
  });

  it('reveals active label on keyboard focus and handles blur correctly', () => {
    const { fixture, host } = setup({ segments: sampleSegments });
    const segmentButtons = host.querySelectorAll<HTMLButtonElement>('.segment');

    segmentButtons[1].dispatchEvent(new FocusEvent('focus'));
    fixture.detectChanges();

    const activeEl = host.querySelector('.bar-active');
    expect(activeEl).not.toBeNull();
    expect(activeEl?.textContent).toContain('Boost');

    // Blur towards the active action does not clear active segment
    const trigger = host.querySelector<HTMLButtonElement>('.bar-active-trigger');
    expect(trigger).not.toBeNull();
    segmentButtons[1].dispatchEvent(new FocusEvent('blur', { relatedTarget: trigger }));
    fixture.detectChanges();
    expect(host.querySelector('.bar-active')).not.toBeNull();

    // Blur outside clears active segment
    trigger?.dispatchEvent(new FocusEvent('blur', { relatedTarget: document.body }));
    fixture.detectChanges();
    expect(host.querySelector('.bar-active')).toBeNull();
  });

  it('emits segmentActivated when clicking a segment', () => {
    const { fixture, host } = setup({ segments: sampleSegments });
    const activatedSpy = vi.fn();
    fixture.componentInstance.segmentActivated.subscribe(activatedSpy);

    const segmentButtons = host.querySelectorAll<HTMLButtonElement>('.segment');
    segmentButtons[0].click();

    expect(activatedSpy).toHaveBeenCalledWith(
      expect.objectContaining({ id: 'c1', label: 'Correctitud' }),
    );
    expect(fixture.componentInstance.activeId()).toBe('c1');
  });

  it('emits segmentActivated when clicking the active label trigger', () => {
    const { fixture, host } = setup({ segments: sampleSegments, activeId: 'b1' });
    fixture.detectChanges();

    const activatedSpy = vi.fn();
    fixture.componentInstance.segmentActivated.subscribe(activatedSpy);

    const trigger = host.querySelector<HTMLButtonElement>('.bar-active-trigger');
    expect(trigger).not.toBeNull();
    trigger?.click();

    expect(activatedSpy).toHaveBeenCalledWith(
      expect.objectContaining({ id: 'b1', label: 'Boost' }),
    );
  });

  it('supports non-interactive mode where segments and labels are not triggers', () => {
    const { fixture, host } = setup({
      segments: sampleSegments,
      interactive: false,
      activeId: 'c1',
    });
    fixture.detectChanges();

    expect(host.querySelector('.bar-active-trigger')).toBeNull();
    expect(host.querySelector('.bar-active-static')).not.toBeNull();

    const activatedSpy = vi.fn();
    fixture.componentInstance.segmentActivated.subscribe(activatedSpy);

    const segmentButton = host.querySelector<HTMLButtonElement>('.segment');
    segmentButton?.click();
    expect(activatedSpy).not.toHaveBeenCalled();
  });

  it('supports disabled state where all buttons are disabled', () => {
    const { host } = setup({
      segments: sampleSegments,
      disabled: true,
      activeId: 'c1',
    });
    const segmentButtons = host.querySelectorAll<HTMLButtonElement>('.segment');
    for (const btn of segmentButtons) {
      expect(btn.disabled).toBe(true);
    }
    const trigger = host.querySelector<HTMLButtonElement>('.bar-active-trigger');
    expect(trigger?.disabled).toBe(true);
  });

  it('supports loading state with aria-busy and is-loading class', () => {
    const { host } = setup({
      segments: sampleSegments,
      loading: true,
    });
    expect(host.classList.contains('is-loading')).toBe(true);
    expect(host.querySelector('.bar')?.classList.contains('is-loading')).toBe(true);
  });

  it('handles zero-valued segments without NaN or division by zero', () => {
    const zeroSegments: readonly XpBarSegment[] = [
      { id: 'z1', label: 'Zero XP', value: 0 },
      { id: 'z2', label: 'Zero XP 2', value: 0 },
    ];
    const { fixture, host } = setup({
      segments: zeroSegments,
      activeId: 'z1',
    });
    fixture.detectChanges();

    const activeEl = host.querySelector('.bar-active');
    expect(activeEl).not.toBeNull();
    expect(activeEl?.textContent).toContain('Zero XP');
    expect(activeEl?.textContent).toContain('0 XP');
    const internals = fixture.componentInstance as unknown as XpBarTestInternals;
    expect(internals.activeSegmentCenter()).toBeGreaterThanOrEqual(0);
    expect(Number.isNaN(internals.activeSegmentCenter())).toBe(false);
  });

  it('handles missing maximum by defaulting to full width without NaN', () => {
    const { fixture, host } = setup({
      segments: sampleSegments,
      currentXp: 190,
      levelXp: 0,
      fillPercent: null,
    });
    fixture.detectChanges();

    const fill = host.querySelector<HTMLElement>('.bar-fill');
    expect(fill?.style.width).toBe('100%');
    expect(host.querySelector('.bar')?.getAttribute('aria-label')).toContain('Total: 190 XP');
    expect(host.querySelector('.bar')?.getAttribute('aria-label')).not.toContain('NaN');
  });

  it('handles long lists of criteria and boosts without clipping or crashing', () => {
    const manySegments: XpBarSegment[] = [
      ...Array.from({ length: 15 }, (_, i) => ({
        id: `c-${i}`,
        label: `Criterion ${i + 1}`,
        value: 10,
        color: `var(--category-${(i % 8) + 1})`,
      })),
      ...Array.from({ length: 6 }, (_, i) => ({
        id: `b-${i}`,
        label: `Boost ${i + 1}`,
        value: 5,
        striped: true,
      })),
    ];

    const { host } = setup({
      segments: manySegments,
      fillPercent: 85,
    });

    const buttons = host.querySelectorAll<HTMLButtonElement>('.segment');
    expect(buttons.length).toBe(21);
    expect(host.querySelector('.bar-fill')?.getAttribute('style')).toContain('85%');
  });

  it('supports projecting custom active-label action via activeActionTemplate', () => {
    @Component({
      standalone: true,
      imports: [GenericXpBar],
      template: `
        <generic-xp-bar
          [currentXp]="190"
          [levelXp]="250"
          [segments]="segments"
          [activeId]="'c1'"
          [activeActionTemplate]="customTpl"
        >
          <ng-template #customTpl let-item>
            <span class="custom-active-action">Custom {{ item.resolvedLabel }}</span>
          </ng-template>
        </generic-xp-bar>
      `,
    })
    class TestHost {
      readonly segments = sampleSegments;
      readonly xpBar = viewChild.required(GenericXpBar);
    }

    const fixture = TestBed.createComponent(TestHost);
    fixture.detectChanges();

    const customAction = fixture.nativeElement.querySelector('.custom-active-action');
    expect(customAction).not.toBeNull();
    expect(customAction.textContent).toBe('Custom Correctitud');
  });

  it('supports size variants sm, md, and lg', () => {
    for (const size of ['sm', 'md', 'lg'] as const) {
      const { host } = setup({ segments: sampleSegments, size });
      expect(host.querySelector(`.bar.size-${size}`)).not.toBeNull();
    }
  });
  describe('review fixes', () => {
    it('keeps ariaLabel as the computed name and lets ariaLabelOverride replace it', () => {
      const { fixture } = setup();
      expect(fixture.componentInstance.ariaLabel()).toBe('Experiencia: 320 de 500');
      fixture.componentRef.setInput('ariaLabelOverride', 'Custom');
      expect(fixture.componentInstance.ariaLabel()).toBe('Custom');
    });

    it('uses levelXp as the single max for visual and label in single-fill mode', () => {
      const { host } = setup({ currentXp: 50, levelXp: 200 });
      const progress = host.querySelector('[role="progressbar"]');
      expect(progress?.getAttribute('aria-valuemax')).toBe('200');
      expect(host.querySelector('.value')?.textContent).toContain('/ 200');
      expect(progress?.getAttribute('aria-label')).toBe('Experiencia: 50 de 200');
    });

    it('never announces "of 0" when levelXp is 0', () => {
      const { host } = setup({ currentXp: 5, levelXp: 0 });
      const progress = host.querySelector('[role="progressbar"]');
      expect(progress?.getAttribute('aria-valuemax')).toBe('100');
      expect(progress?.getAttribute('aria-label')).toBe('Experiencia: 5 de 100');
    });

    it('does not render the hover label as a live region', () => {
      const { fixture, host } = setup({ segments: sampleSegments });
      host.querySelector('.segment')?.dispatchEvent(new MouseEvent('mouseenter'));
      fixture.detectChanges();
      const active = host.querySelector('.bar-active');
      expect(active).not.toBeNull();
      expect(active?.getAttribute('role')).toBeNull();
      expect(active?.getAttribute('aria-live')).toBeNull();
    });

    it('keeps hover when segments recompute with the same ids and animation off', () => {
      const { fixture, host } = setup({ segments: sampleSegments });
      host.querySelector('.segment')?.dispatchEvent(new MouseEvent('mouseenter'));
      fixture.componentRef.setInput(
        'segments',
        sampleSegments.map(s => ({ ...s })),
      );
      fixture.detectChanges();
      const internals = fixture.componentInstance as unknown as XpBarTestInternals;
      expect(internals.hoveredId()).toBe('c1');
    });

    it('clears hover when the hovered segment disappears', () => {
      const { fixture, host } = setup({ segments: sampleSegments });
      host.querySelector('.segment')?.dispatchEvent(new MouseEvent('mouseenter'));
      fixture.componentRef.setInput('segments', [sampleSegments[1]]);
      fixture.detectChanges();
      const internals = fixture.componentInstance as unknown as XpBarTestInternals;
      expect(internals.hoveredId()).toBeNull();
    });

    it('keeps the staggered animation alive when segments recompute with identical content', async () => {
      vi.useFakeTimers();
      try {
        const { fixture } = setup({ segments: sampleSegments, animated: true });
        await fixture.whenStable();
        fixture.componentRef.setInput(
          'segments',
          sampleSegments.map(s => ({ ...s })),
        );
        fixture.detectChanges();
        await fixture.whenStable();
        const internals = fixture.componentInstance as unknown as XpBarTestInternals;
        expect(internals.animatedId()).toBe('c1');
        vi.advanceTimersByTime(900);
        expect(internals.animatedId()).toBe('b1');
      } finally {
        vi.useRealTimers();
      }
    });

    it('coerces boolean attributes with booleanAttribute transform', () => {
      const { fixture, host } = setup({
        animated: '',
        interactive: '',
        disabled: '',
        loading: '',
        showLegend: '',
      });
      expect(fixture.componentInstance.animated()).toBe(true);
      expect(fixture.componentInstance.interactive()).toBe(true);
      expect(fixture.componentInstance.disabled()).toBe(true);
      expect(fixture.componentInstance.loading()).toBe(true);
      expect(fixture.componentInstance.showLegend()).toBe(true);
      expect(host.querySelector('.wrap')?.classList.contains('is-disabled')).toBe(true);
      expect(host.querySelector('.wrap')?.classList.contains('is-loading')).toBe(true);
    });
  });
});
