import { Component, input } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { Tone } from '../types';
import { GenericBadge } from './badge';

@Component({
  imports: [GenericBadge],
  template: `<generic-badge explanation="A short explanation">Mode</generic-badge>`,
})
class BadgeHost {}

@Component({
  imports: [GenericBadge],
  template: `<generic-badge [dot]="true" ariaLabel="Notificaciones sin leer"
    >Projected text</generic-badge
  >`,
})
class DotBadgeHost {}

@Component({
  imports: [GenericBadge],
  template: `<generic-badge appearance="state" [tone]="tone()">Activo</generic-badge>`,
})
class StateBadgeHost {
  readonly tone = input<Tone>('success');
}

describe('GenericBadge category', () => {
  function badge(inputs: Record<string, unknown>) {
    const fixture = TestBed.createComponent(GenericBadge);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement.querySelector('.tpi-badge') as HTMLElement;
  }

  it('tints the badge from the category token instead of the tone', () => {
    const el = badge({ category: 5, tone: 'gold' });
    expect(el.classList).toContain('tpi-badge-category');
    expect(el.classList).not.toContain('tpi-badge-gold');
    expect(el.style.getPropertyValue('--badge-category')).toBe('var(--category-5)');
  });

  it('keeps the tone without a category', () => {
    const el = badge({ tone: 'gold' });
    expect(el.classList).toContain('tpi-badge-gold');
    expect(el.classList).not.toContain('tpi-badge-category');
  });

  it('keeps the tone when category is undefined', () => {
    const el = badge({ category: undefined, tone: 'gold' });
    expect(el.classList).toContain('tpi-badge-gold');
    expect(el.classList).not.toContain('tpi-badge-category');
  });

  it.each([9, 0, 1.5, '5'])('falls back to the tone with the invalid category %s', category => {
    const el = badge({ category, tone: 'gold' });
    expect(el.classList).toContain('tpi-badge-gold');
    expect(el.classList).not.toContain('tpi-badge-category');
    expect(el.style.getPropertyValue('--badge-category')).toBe('');
  });

  it('draws the category dot border in the dot colour', () => {
    const el = badge({ category: 5, dot: true });
    // jsdom does not compute border colours through var(), so read the rules matching the element.
    const borders = [...document.styleSheets]
      .flatMap(sheet => [...sheet.cssRules])
      .filter((rule): rule is CSSStyleRule => 'selectorText' in rule)
      .filter(rule => el.matches(rule.selectorText))
      .map(rule => rule.style.getPropertyValue('border-color'))
      .filter(Boolean);
    expect(borders).toEqual(['var(--badge-category)']);
  });

  it('paints solid text from the category token', () => {
    const el = badge({ category: 5, appearance: 'solid' });
    expect(getComputedStyle(el).getPropertyValue('color')).toBe('var(--on-category)');
  });

  it('lets customColor win over the category', () => {
    const el = badge({ category: 5, customColor: '#123456' });
    expect(el.classList).toContain('tpi-badge-custom');
    expect(el.classList).not.toContain('tpi-badge-category');
    expect(el.style.getPropertyValue('--badge-category')).toBe('');
  });
});

describe('GenericBadge icon', () => {
  function render(inputs: Record<string, unknown>) {
    const fixture = TestBed.createComponent(GenericBadge);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders no icon by default', () => {
    expect(render({}).querySelector('generic-icon')).toBeNull();
  });

  it('renders a decorative leading icon', () => {
    const host = render({ icon: 'alert' });
    const icon = host.querySelector('generic-icon') as HTMLElement;
    expect(icon).not.toBeNull();
    expect(icon.querySelector('[aria-hidden="true"]')).not.toBeNull();
    expect(host.querySelector('.tpi-badge')!.getAttribute('role')).toBeNull();
  });

  it('names an icon-only badge through ariaLabel', () => {
    const badge = render({ icon: 'alert', ariaLabel: 'Overdue' }).querySelector('.tpi-badge')!;
    expect(badge.getAttribute('role')).toBe('img');
    expect(badge.getAttribute('aria-label')).toBe('Overdue');
  });

  it('uses a smaller icon in the sm size', () => {
    const box = (host: HTMLElement) =>
      (host.querySelector('generic-icon .icon') as HTMLElement).style;
    expect(box(render({ icon: 'alert' })).width).toContain('14px');
    expect(box(render({ icon: 'alert', size: 'sm' })).width).toContain('12px');
  });

  it('ignores the icon in dot mode', () => {
    expect(render({ icon: 'alert', dot: true }).querySelector('generic-icon')).toBeNull();
  });
});

describe('GenericBadge explanation', () => {
  it('retains static badge semantics by default', () => {
    const fixture = TestBed.createComponent(GenericBadge);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('button')).toBeNull();
  });

  it('renders every solid tone without replacing the projected label', () => {
    for (const tone of ['primary', 'secondary', 'gold', 'success', 'danger', 'neutral']) {
      const fixture = TestBed.createComponent(GenericBadge);
      fixture.componentRef.setInput('appearance', 'solid');
      fixture.componentRef.setInput('tone', tone);
      fixture.detectChanges();
      const badge: HTMLElement = fixture.nativeElement.querySelector('.tpi-badge');
      expect(badge.classList.contains('tpi-badge-solid'), tone).toBe(true);
      expect(badge.tagName).toBe('SPAN');
    }
  });

  it('uses the custom colour only after normalising it and provides accessible style tokens', () => {
    const fixture = TestBed.createComponent(GenericBadge);
    fixture.componentRef.setInput('customColor', '#abc');
    fixture.detectChanges();
    const badge = fixture.nativeElement.querySelector('.tpi-badge') as HTMLElement;
    expect(badge.classList.contains('tpi-badge-custom')).toBe(true);
    expect(badge.style.getPropertyValue('--badge-custom-fill')).toBe('#aabbcc');
    expect(badge.style.getPropertyValue('--badge-custom-soft-on')).not.toBe('');
  });

  it('keeps custom outline text on the theme foreground for contrast', () => {
    const css = readFileSync('projects/tpi-ui/lib/badge/badge.css', 'utf8') as string;
    expect(css).toContain('.tpi-badge-custom.tpi-badge-outline');
    expect(css).toContain('color: var(--text-primary);');
  });

  it('provides a named focusable trigger, a focus tooltip and Escape dismissal', () => {
    const fixture = TestBed.createComponent(BadgeHost);
    fixture.detectChanges();
    const button: HTMLButtonElement = fixture.nativeElement.querySelector('button');
    expect(button.textContent).toContain('Mode');
    expect(button.type).toBe('button');
    button.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
    fixture.detectChanges();
    const tooltip = document.getElementById(button.getAttribute('aria-describedby')!)!;
    expect(tooltip.textContent).toContain('A short explanation');
    expect(button.getAttribute('aria-describedby')).toContain(tooltip.id);
    button.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(button.getAttribute('aria-describedby')).toBeNull();
  });

  describe('dot variant and corner positioning', () => {
    it('renders an empty dot without projected text in dot mode', () => {
      const fixture = TestBed.createComponent(DotBadgeHost);
      fixture.detectChanges();
      const badge: HTMLElement = fixture.nativeElement.querySelector('.tpi-badge');
      expect(badge.classList.contains('tpi-badge-dot')).toBe(true);
      expect(badge.textContent?.trim()).toBe('');
      expect(badge.getAttribute('role')).toBe('img');
      expect(badge.getAttribute('aria-label')).toBe('Notificaciones sin leer');
      expect(badge.getAttribute('aria-hidden')).toBeNull();
    });

    it('keeps the button role of an interactive dot', () => {
      const fixture = TestBed.createComponent(GenericBadge);
      fixture.componentRef.setInput('dot', true);
      fixture.componentRef.setInput('interactive', true);
      fixture.componentRef.setInput('ariaLabel', 'Ver avisos');
      fixture.detectChanges();
      const badge: HTMLElement = fixture.nativeElement.querySelector('button.tpi-badge');
      expect(badge.getAttribute('role')).toBeNull();
      expect(badge.getAttribute('aria-label')).toBe('Ver avisos');
    });

    it('marks an unlabelled dot as aria-hidden="true"', () => {
      const fixture = TestBed.createComponent(GenericBadge);
      fixture.componentRef.setInput('dot', true);
      fixture.detectChanges();
      const badge: HTMLElement = fixture.nativeElement.querySelector('.tpi-badge');
      expect(badge.classList.contains('tpi-badge-dot')).toBe(true);
      expect(badge.getAttribute('aria-hidden')).toBe('true');
      expect(badge.getAttribute('role')).toBeNull();
    });

    it('applies corner positioning classes to host and element', () => {
      const fixture = TestBed.createComponent(GenericBadge);
      fixture.componentRef.setInput('corner', true);
      fixture.detectChanges();
      expect(fixture.nativeElement.classList.contains('is-corner')).toBe(true);
      const badge: HTMLElement = fixture.nativeElement.querySelector('.tpi-badge');
      expect(badge.classList.contains('tpi-badge-corner')).toBe(true);
    });

    it('combines dot mode with corner positioning and tone', () => {
      const fixture = TestBed.createComponent(GenericBadge);
      fixture.componentRef.setInput('dot', true);
      fixture.componentRef.setInput('corner', true);
      fixture.componentRef.setInput('tone', 'danger');
      fixture.componentRef.setInput('ariaLabel', 'Sin leer');
      fixture.detectChanges();
      expect(fixture.nativeElement.classList.contains('is-corner')).toBe(true);
      expect(fixture.nativeElement.classList.contains('is-dot')).toBe(true);
      const badge: HTMLElement = fixture.nativeElement.querySelector('.tpi-badge');
      expect(badge.classList.contains('tpi-badge-dot')).toBe(true);
      expect(badge.classList.contains('tpi-badge-danger')).toBe(true);
      expect(badge.getAttribute('aria-label')).toBe('Sin leer');
    });
  });
});

describe('gold tone in sober', () => {
  const kit = (readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string).replace(
    /\/\*[\s\S]*?\*\//g,
    '',
  );
  const rule = (selector: string) => {
    const start = kit.indexOf(`${selector} {`);
    expect(start, `${selector} in kit.css`).toBeGreaterThanOrEqual(0);
    return kit.slice(start, kit.indexOf('}', start));
  };

  it('draws the soft gold badge with the neutral look', () => {
    const body = rule(":root[data-appearance='sober'] .tpi-badge-gold");
    expect(body).toContain('background: var(--bg-surface-alt);');
    expect(body).toContain('color: var(--text-primary);');
    expect(body).toContain('border-color: var(--border-subtle);');
  });

  it('draws the solid gold badge like the neutral solid one', () => {
    expect(rule(":root[data-appearance='sober'] .tpi-badge-solid.tpi-badge-gold")).toContain(
      'background: var(--text-primary);',
    );
  });

  it('draws the gold dot neutral, overriding the encapsulated gold dot fill', () => {
    const body = rule(":root[data-appearance='sober'] .tpi-badge-dot.tpi-badge-gold");
    expect(body).toContain('background: var(--text-primary);');
    expect(body).toContain('border-color: var(--text-primary);');
  });

  it('draws the state gold badge and dot in the primary text colour', () => {
    const body = rule(
      ":root[data-appearance='sober'] .tpi-badge-state.tpi-badge-gold:not(.tpi-badge-dot)",
    );
    expect(body).toContain('background: transparent;');
    expect(body).toContain('color: var(--text-primary);');
    const dot = rule(
      ":root[data-appearance='sober'] .tpi-badge-state.tpi-badge-gold:not(.tpi-badge-dot)::before",
    );
    expect(dot).toContain('background: var(--text-primary);');
  });
});

describe('GenericBadge state appearance', () => {
  const kit = (readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string).replace(
    /\/\*[\s\S]*?\*\//g,
    '',
  );
  const rule = (selector: string) => {
    const start = kit.indexOf(`${selector} {`);
    expect(start, `${selector} in kit.css`).toBeGreaterThanOrEqual(0);
    return kit.slice(start, kit.indexOf('}', start));
  };

  function badge(inputs: Record<string, unknown>) {
    const fixture = TestBed.createComponent(GenericBadge);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement.querySelector('.tpi-badge') as HTMLElement;
  }

  it('renders tpi-badge-state with each tone, keeps the label and stays accessible', () => {
    for (const tone of ['success', 'danger', 'primary', 'secondary', 'gold'] as const) {
      const fixture = TestBed.createComponent(StateBadgeHost);
      fixture.componentRef.setInput('tone', tone);
      fixture.detectChanges();
      const el: HTMLElement = fixture.nativeElement.querySelector('.tpi-badge');
      expect(el.classList, tone).toContain('tpi-badge-state');
      expect(el.classList, tone).toContain(`tpi-badge-${tone}`);
      expect(el.textContent?.trim(), tone).toBe('Activo');
      expect(el.getAttribute('aria-hidden'), tone).toBeNull();
      expect(el.getAttribute('role'), tone).toBeNull();
    }

    const neutralFixture = TestBed.createComponent(StateBadgeHost);
    neutralFixture.componentRef.setInput('tone', 'neutral');
    neutralFixture.detectChanges();
    const neutralEl: HTMLElement = neutralFixture.nativeElement.querySelector('.tpi-badge');
    expect(neutralEl.classList).toContain('tpi-badge-state');
    expect(neutralEl.classList).not.toContain('tpi-badge-neutral');
    expect(neutralEl.textContent?.trim()).toBe('Activo');
    expect(neutralEl.getAttribute('aria-hidden')).toBeNull();
    expect(neutralEl.getAttribute('role')).toBeNull();

    const iconOnly = badge({ appearance: 'state', icon: 'alert', ariaLabel: 'En revisión' });
    expect(iconOnly.classList).toContain('tpi-badge-state');
    expect(iconOnly.getAttribute('role')).toBe('img');
    expect(iconOnly.getAttribute('aria-label')).toBe('En revisión');
    expect(iconOnly.getAttribute('aria-hidden')).toBeNull();
  });

  it('leaves dot badges filled: no state rule clears a dot background', () => {
    const badgeCss = (
      readFileSync('projects/tpi-ui/lib/badge/badge.css', 'utf8') as string
    ).replace(/\/\*[\s\S]*?\*\//g, '');
    for (const css of [kit, badgeCss]) {
      for (const [, selectors, body] of css.matchAll(/([^{}]+)\{([^}]*)\}/g)) {
        if (!/background:\s*transparent/.test(body)) continue;
        for (const selector of selectors.split(',').map(s => s.trim())) {
          if (!selector.includes('.tpi-badge-state') || selector.includes('::before')) continue;
          expect(selector, selector).toContain(':not(.tpi-badge-dot)');
        }
      }
    }
  });

  it('combines state appearance with category and customColor', () => {
    const categoryBadge = badge({ appearance: 'state', category: 3 });
    expect(categoryBadge.classList).toContain('tpi-badge-category');
    expect(categoryBadge.classList).toContain('tpi-badge-state');
    expect(categoryBadge.style.getPropertyValue('--badge-category')).toBe('var(--category-3)');

    const customBadge = badge({ appearance: 'state', customColor: '#123456' });
    expect(customBadge.classList).toContain('tpi-badge-custom');
    expect(customBadge.classList).toContain('tpi-badge-state');
    expect(customBadge.style.getPropertyValue('--badge-custom-fill')).not.toBe('');
  });

  it('renders an 8px dot (square in Arcade, round in Sobrio) with semantic tokens', () => {
    const base = rule('.tpi-badge.tpi-badge-state:not(.tpi-badge-dot)');
    expect(base).toContain('background: transparent;');
    expect(base).toContain('border-color: transparent;');
    expect(base).toContain('color: var(--text-muted);');

    const dot = rule('.tpi-badge-state:not(.tpi-badge-dot)::before');
    expect(dot).toContain('width: 8px;');
    expect(dot).toContain('height: 8px;');
    expect(dot).toContain('border-radius: 50%;');
    expect(dot).toContain('background: var(--text-muted);');

    expect(
      rule(":root:not([data-appearance='sober']) .tpi-badge-state:not(.tpi-badge-dot)::before"),
    ).toContain('border-radius: 1px;');

    const tones: [string, string, string][] = [
      ['success', 'var(--accent-success)', 'var(--accent-success-fill)'],
      ['danger', 'var(--urgent)', 'var(--accent-danger-fill)'],
      ['primary', 'var(--accent-primary-text)', 'var(--accent-primary-fill)'],
      ['secondary', 'var(--badge-secondary-text)', 'var(--accent-secondary-fill)'],
      ['gold', 'var(--accent-gold-semantic)', 'var(--accent-gold-semantic-fill)'],
    ];
    for (const [tone, labelColor, dotFill] of tones) {
      const labelRule = rule(`.tpi-badge-state.tpi-badge-${tone}`);
      const dotRule = rule(`.tpi-badge-state.tpi-badge-${tone}:not(.tpi-badge-dot)::before`);
      expect(labelRule, `${tone} label`).toContain(`color: ${labelColor};`);
      expect(dotRule, `${tone} dot`).toContain(`background: ${dotFill};`);
    }
  });
});
