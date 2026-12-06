import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericBadgeShowcase } from './badge-showcase';
import { GenericAchievementBadge } from './badge-showcase.models';

describe('GenericBadgeShowcase', () => {
  function render(badges: GenericAchievementBadge[]) {
    const fixture = TestBed.createComponent(GenericBadgeShowcase);
    fixture.componentRef.setInput('badges', badges);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function renderWith(badges: GenericAchievementBadge[], inputs: Record<string, unknown>) {
    const fixture = TestBed.createComponent(GenericBadgeShowcase);
    fixture.componentRef.setInput('badges', badges);
    for (const [key, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(key, value);
    }
    fixture.detectChanges();
    return fixture;
  }

  const sample: GenericAchievementBadge[] = [
    { id: 'a', label: 'Pionero', art: 'trophy', earned: true, description: 'Primer login' },
    { id: 'b', label: 'Veterano', art: 'shield', earned: false },
  ];

  it('should render buttons with the default Spanish labels', () => {
    const el = render(sample);
    const buttons = el.querySelectorAll('button');
    expect(buttons.length).toBe(2);
    expect(buttons[0].getAttribute('aria-label')).toBe('Insignia: Pionero, obtenida');
    expect(buttons[1].getAttribute('aria-label')).toBe('Insignia: Veterano, bloqueada');
    expect(buttons[0].textContent).toContain('Obtenida');
    expect(buttons[1].textContent).toContain('Bloqueada');
  });

  it('should use custom labels for the chip and the accessible name', () => {
    const el = renderWith(sample, {
      earnedLabel: 'Earned',
      lockedLabel: 'Locked',
      badgeLabel: 'Badge',
    }).nativeElement as HTMLElement;
    const buttons = el.querySelectorAll('button');
    expect(buttons[0].getAttribute('aria-label')).toBe('Badge: Pionero, earned');
    expect(buttons[1].getAttribute('aria-label')).toBe('Badge: Veterano, locked');
    expect(buttons[1].textContent).toContain('Locked');
  });

  it('should point aria-describedby at the description only when there is one', () => {
    const el = render(sample);
    const [first, second] = Array.from(el.querySelectorAll('button'));
    const id = first.getAttribute('aria-describedby');
    expect(id).toBeTruthy();
    expect(el.querySelector(`#${id}`)?.textContent).toBe('Primer login');
    expect(second.hasAttribute('aria-describedby')).toBe(false);
  });

  it('should give distinct description ids to different instances', () => {
    const a = render(sample).querySelector('button')?.getAttribute('aria-describedby');
    const b = render(sample).querySelector('button')?.getAttribute('aria-describedby');
    expect(a).not.toBe(b);
  });

  it('should emit badgeClick from a button when interactive', () => {
    const fixture = renderWith(sample, {});
    const emitted: GenericAchievementBadge[] = [];
    fixture.componentInstance.badgeClick.subscribe(b => emitted.push(b));
    (fixture.nativeElement as HTMLElement).querySelector('button')?.click();
    expect(emitted).toEqual([sample[0]]);
  });

  it('should render a read-only list without tab stops when not interactive', () => {
    const fixture = renderWith(sample, { interactive: false });
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('button')).toBeNull();
    expect(el.querySelector('ul[role="list"]')).not.toBeNull();
    expect(el.querySelectorAll('li').length).toBe(2);
    expect(el.querySelector('[tabindex], [aria-label]')).toBeNull();
    expect(el.querySelector('li')?.textContent).toContain('Primer login');
  });

  it('should never emit badgeClick when not interactive', () => {
    const fixture = renderWith(sample, { interactive: false });
    let count = 0;
    fixture.componentInstance.badgeClick.subscribe(() => count++);
    (fixture.nativeElement as HTMLElement).querySelector('li')?.click();
    fixture.componentInstance.onClick(sample[0]);
    expect(count).toBe(0);
  });

  it('should treat the string "false" as read-only, like a static attribute', () => {
    const fixture = renderWith(sample, { interactive: 'false' });
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('button').length).toBe(0);
    expect(el.querySelector('ul[role="list"]')).not.toBeNull();
  });

  it('should omit the prefix and colon when badgeLabel is empty', () => {
    const fixture = renderWith(sample, { badgeLabel: '' });
    const button = (fixture.nativeElement as HTMLElement).querySelector('button');
    expect(button?.getAttribute('aria-label')).toBe('Pionero, obtenida');
  });

  it('should draw the pixel art when art is set', () => {
    const el = render([{ id: 'a', label: 'A', art: 'trophy', earned: true }]);
    expect(el.querySelector('generic-insignia-icon')).not.toBeNull();
    expect(el.querySelector('generic-icon')).toBeNull();
  });

  it('should fall back to the deprecated iconName when art is missing', () => {
    const el = render([{ id: 'a', label: 'A', iconName: 'star', earned: false }]);
    expect(el.querySelector('generic-icon')).not.toBeNull();
    expect(el.querySelector('generic-insignia-icon')).toBeNull();
  });
});

describe('GenericBadgeShowcase custom image art', () => {
  function render(badges: GenericAchievementBadge[], interactive = true): HTMLElement {
    const fixture = TestBed.createComponent(GenericBadgeShowcase);
    fixture.componentRef.setInput('badges', badges);
    fixture.componentRef.setInput('interactive', interactive);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders imageUrl instead of the pixel art, which stays the fallback', () => {
    const el = render([
      { id: 'a', label: 'Bronze', art: 'trophy', imageUrl: '/bronze.png', earned: true },
      { id: 'b', label: 'Silver', art: 'trophy', earned: true },
    ]);
    const tiles = el.querySelectorAll('.tpi-badge-tile');
    const img = tiles[0].querySelector('img.art') as HTMLImageElement;
    expect(img.getAttribute('src')).toBe('/bronze.png');
    expect(tiles[0].querySelector('generic-insignia-icon')).toBeNull();
    expect(tiles[1].querySelector('img')).toBeNull();
    expect(tiles[1].querySelector('generic-insignia-icon')).toBeTruthy();
  });

  it('keeps the image decorative unless imageAlt is set', () => {
    const el = render(
      [
        { id: 'a', label: 'Bronze', imageUrl: '/a.png', earned: true },
        { id: 'b', label: 'Gold', imageUrl: '/b.png', imageAlt: 'Gold medallion', earned: true },
      ],
      false,
    );
    const imgs = el.querySelectorAll('img');
    expect(imgs[0].getAttribute('alt')).toBe('');
    expect(imgs[1].getAttribute('alt')).toBe('Gold medallion');
  });

  it('keeps the accessible name, the status chip and the locked class with an image', () => {
    const el = render([{ id: 'a', label: 'Bronze', imageUrl: '/a.png', earned: false }]);
    const button = el.querySelector('button') as HTMLButtonElement;
    expect(button.getAttribute('aria-label')).toBe('Insignia: Bronze, bloqueada');
    expect(button.classList.contains('locked')).toBe(true);
    expect(button.textContent).toContain('Bloqueada');
    expect(button.querySelectorAll('button, a, [tabindex]').length).toBe(0);
  });
});
