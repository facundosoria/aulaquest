import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { GenericCard } from './card';

describe('GenericCard', () => {
  function render(inputs: Record<string, unknown> = {}): HTMLElement {
    const fixture = TestBed.createComponent(GenericCard);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement.querySelector('.tpi-card') as HTMLElement;
  }

  it('should default to no emphasis and no danger class', () => {
    const card = render();
    expect(card.classList.contains('is-danger')).toBe(false);
    expect(card.getAttribute('data-emphasis')).toBe('none');
  });

  it('should mark the card when the emphasis is danger', () => {
    const card = render({ emphasis: 'danger' });
    expect(card.classList.contains('is-danger')).toBe(true);
    expect(card.getAttribute('data-emphasis')).toBe('danger');
  });

  it('should keep the deprecated tone input without any visual effect', () => {
    const neutral = render();
    const toned = render({ tone: 'danger' });
    expect(toned.className).toBe(neutral.className);
    expect(toned.getAttribute('data-emphasis')).toBe('none');
  });

  it('should keep its content height unless fill is set', () => {
    const fixture = TestBed.createComponent(GenericCard);
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;
    expect(host.classList.contains('is-fill')).toBe(false);

    fixture.componentRef.setInput('fill', true);
    fixture.detectChanges();
    expect(host.classList.contains('is-fill')).toBe(true);
  });

  // A percentage height resolves to auto in a flex row with no set height and also beats the
  // stretch, so the card would keep its content height there; fill must rely on stretch alone.
  it('should stretch with fill in a grid or flex row instead of a percentage height', () => {
    const fixture = TestBed.createComponent(GenericCard);
    fixture.componentRef.setInput('fill', true);
    fixture.detectChanges();
    const style = getComputedStyle(fixture.nativeElement);
    expect(style.alignSelf).toBe('stretch');
    expect(style.display).toBe('flex');
    expect(style.height).not.toBe('100%');
  });

  it('should stack its content in a column only with stack', () => {
    const fixture = TestBed.createComponent(GenericCard);
    fixture.detectChanges();
    const card = fixture.nativeElement.querySelector('.tpi-card') as HTMLElement;
    expect(getComputedStyle(card).display).toBe('block');

    // fill alone stretches the card but leaves its content in normal flow.
    fixture.componentRef.setInput('fill', true);
    fixture.detectChanges();
    expect(getComputedStyle(card).display).toBe('block');
    expect(getComputedStyle(card).flexGrow).toBe('1');

    fixture.componentRef.setInput('stack', true);
    fixture.detectChanges();
    const style = getComputedStyle(card);
    expect(style.display).toBe('flex');
    expect(style.flexDirection).toBe('column');
  });

  it('should draw no outline or accent by default', () => {
    const card = render();
    expect(card.hasAttribute('data-outline')).toBe(false);
    expect(card.querySelector('.top-accent')).toBeNull();
  });

  it('should colour the border with a theme accent token', () => {
    const card = render({ outlineColor: 'success' });
    expect(card.getAttribute('data-outline')).toBe('success');
  });

  it('should draw a decorative top accent hidden from assistive technology', () => {
    const card = render({ topAccent: 'gold' });
    const accent = card.querySelector('.top-accent') as HTMLElement;
    expect(accent.getAttribute('aria-hidden')).toBe('true');
    expect(card.getAttribute('data-top-accent')).toBe('gold');
    expect(accent.textContent).toBe('');
  });

  it('should preserve raw CSS custom accent colours and render the strip without a tone', () => {
    const card = render({ customTopAccentColor: 'var(--course-accent)' });
    expect(card.classList.contains('has-custom-top-accent')).toBe(true);
    expect(card.style.getPropertyValue('--card-custom-top-accent')).toBe('var(--course-accent)');
    expect(card.querySelector('.top-accent')).not.toBeNull();
  });

  it('should let a custom accent colour win over a semantic tone', () => {
    // Same specificity, so the custom rule must be declared after every tone rule.
    const css = readFileSync('projects/tpi-ui/lib/card/card.css', 'utf8') as string;
    const custom = css.indexOf('.tpi-card.has-custom-top-accent > .top-accent');
    expect(custom).toBeGreaterThan(css.lastIndexOf("[data-top-accent='"));
  });

  it('should follow the card top radius while keeping a 4px visible strip', () => {
    const css = readFileSync('projects/tpi-ui/lib/card/card.css', 'utf8') as string;
    const rule = css.slice(
      css.indexOf('.top-accent {'),
      css.indexOf('}', css.indexOf('.top-accent {')),
    );
    expect(rule).toContain('height: max(4px, var(--radius-card))');
    expect(rule).toContain('clip-path: inset(0 0 calc(100% - 4px) 0)');
    expect(rule).toContain('border-radius: var(--radius-card) var(--radius-card) 0 0');
  });

  it('should trim custom accent colours', () => {
    const card = render({ customTopAccentColor: ' rgb(1, 2, 3) ' });
    expect(card.style.getPropertyValue('--card-custom-top-accent')).toBe('rgb(1, 2, 3)');
  });

  it('should keep projected content and not add roles for the decoration', () => {
    const card = render({ outlineColor: 'primary', topAccent: 'primary' });
    expect(card.hasAttribute('role')).toBe(false);
    expect(card.hasAttribute('aria-label')).toBe(false);
  });

  it('should let danger emphasis outrank the outline colour', () => {
    const card = render({ emphasis: 'danger', outlineColor: 'success' });
    expect(card.classList.contains('is-danger')).toBe(true);
    expect(card.getAttribute('data-outline')).toBe('success');
  });

  it('should not announce the danger emphasis to assistive technology', () => {
    const card = render({ emphasis: 'danger' });
    expect(card.hasAttribute('role')).toBe(false);
    expect(card.hasAttribute('aria-live')).toBe(false);
  });
});
