import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericCourseCard } from './course-card';

describe('GenericCourseCard', () => {
  const create = (inputs: Record<string, unknown> = {}) => {
    const fixture = TestBed.createComponent(GenericCourseCard);
    for (const [name, value] of Object.entries({
      title: 'Programación IV',
      level: 5,
      progress: 0,
      ...inputs,
    }))
      fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
    return fixture;
  };
  const render = (inputs: Record<string, unknown> = {}) =>
    create(inputs).nativeElement as HTMLElement;

  it('shows the title as a heading, the dates and the level', () => {
    const root = render({ dates: '10 mar - 20 jul 2026' });
    expect(root.querySelector('[role="heading"]')?.textContent?.trim()).toBe('Programación IV');
    expect(root.querySelector('.dates')?.textContent).toContain('10 mar - 20 jul 2026');
    expect(root.querySelector('.level')?.textContent).toContain('Nivel');
    expect(root.querySelector('.level')?.textContent).toContain('5');
  });

  it('omits the dates line when empty', () => {
    expect(render().querySelector('.dates')).toBeNull();
  });

  it('sets the heading level, 3 by default', () => {
    const level = (root: HTMLElement) =>
      root.querySelector('[role="heading"]')?.getAttribute('aria-level');
    expect(level(render())).toBe('3');
    expect(level(render({ headingLevel: 2 }))).toBe('2');
  });

  it('clamps the progress to 0-100 and treats NaN as 0', () => {
    const percent = (progress: number) =>
      render({ progress }).querySelector('[role="progressbar"]')?.getAttribute('aria-valuenow');
    expect(percent(150)).toBe('100');
    expect(percent(-20)).toBe('0');
    expect(percent(Number.NaN)).toBe('0');
    expect(percent(45)).toBe('45');
  });

  it('fills one arcade segment per 10%, rounded to the nearest', () => {
    const filled = (progress: number) =>
      render({ progress }).querySelectorAll('.segments > span.on').length;
    expect(filled(0)).toBe(0);
    expect(filled(44)).toBe(4);
    expect(filled(45)).toBe(5);
    expect(filled(100)).toBe(10);
    expect(filled(300)).toBe(10);
  });

  it('draws ten segments and as many filled ones as the progress asks for', () => {
    const root = render({ progress: 45 });
    expect(root.querySelectorAll('.segments > span')).toHaveLength(10);
    expect(root.querySelectorAll('.segments > span.on')).toHaveLength(5);
  });

  it('draws the continuous fill as wide as the progress', () => {
    const fill = render({ progress: 45 }).querySelector<HTMLElement>('.fill');
    expect(fill?.style.width).toBe('45%');
  });

  it('exposes the progress as a progressbar with a name and a value text', () => {
    const bar = render({ progress: 45, progressLabel: '45% · Faltan 550 XP' }).querySelector(
      '[role="progressbar"]',
    );
    expect(bar?.getAttribute('aria-valuenow')).toBe('45');
    expect(bar?.getAttribute('aria-valuemin')).toBe('0');
    expect(bar?.getAttribute('aria-valuemax')).toBe('100');
    expect(bar?.getAttribute('aria-label')).toBe('Progreso');
    expect(bar?.getAttribute('aria-valuetext')).toBe('45% · Faltan 550 XP');
  });

  it('leaves the value text out and the caption hidden without a progress label', () => {
    const root = render();
    expect(root.querySelector('[role="progressbar"]')?.hasAttribute('aria-valuetext')).toBe(false);
    expect(root.querySelector('.caption')).toBeNull();
  });

  it('shows the caption when a progress label is given', () => {
    expect(render({ progressLabel: '45%' }).querySelector('.caption')?.textContent).toContain(
      '45%',
    );
  });

  it('hides the lives unless both lives and maxLives are set', () => {
    expect(render().querySelector('.lives')).toBeNull();
    expect(render({ lives: 3 }).querySelector('.lives')).toBeNull();
    expect(render({ maxLives: 3 }).querySelector('.lives')).toBeNull();
  });

  it('shows the lives as text with an accessible name and a decorative heart', () => {
    const lives = render({ lives: 2, maxLives: 3 }).querySelector('.lives');
    expect(lives?.textContent).toContain('2/3');
    expect(lives?.getAttribute('aria-label')).toBe('Vidas: 2/3');
    expect(lives?.querySelector('generic-icon')).toBeTruthy();
  });

  it('shows zero lives instead of hiding them', () => {
    expect(render({ lives: 0, maxLives: 3 }).querySelector('.lives')?.textContent).toContain('0/3');
  });

  it('has no link without href and makes the title the whole-card link with it', () => {
    expect(render().querySelector('a')).toBeNull();
    const link = render({ href: '/courses/12' }).querySelector('a');
    expect(link?.getAttribute('href')).toBe('/courses/12');
    expect(link?.textContent?.trim()).toBe('Programación IV');
  });

  it('emits opened with the click on the link', () => {
    const fixture = create({ href: '/courses/12' });
    const spy = vi.fn((e: MouseEvent) => e.preventDefault());
    fixture.componentInstance.opened.subscribe(spy);
    (fixture.nativeElement as HTMLElement).querySelector('a')!.click();
    expect(spy).toHaveBeenCalledOnce();
    expect(spy.mock.calls[0][0]).toBeInstanceOf(MouseEvent);
  });

  it('omits the level box when level is null', () => {
    expect(render({ level: null }).querySelector('.level')).toBeNull();
  });

  it('omits the level box and progressbar by default when only required title is provided', () => {
    const fixture = TestBed.createComponent(GenericCourseCard);
    fixture.componentRef.setInput('title', 'Docentes');
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.level')).toBeNull();
    expect(el.querySelector('[role="progressbar"]')).toBeNull();
    expect(el.querySelector('.caption')).toBeNull();
    expect(el.querySelector('[role="heading"]')?.textContent?.trim()).toBe('Docentes');
  });

  it('omits the progress bar and its caption when progress is null', () => {
    const root = render({ progress: null, progressLabel: '45%' });
    expect(root.querySelector('[role="progressbar"]')).toBeNull();
    expect(root.querySelector('.caption')).toBeNull();
  });

  it('renders only title, dates, and link when level, progress, and lives are null', () => {
    const root = render({ level: null, progress: null, dates: '10 mar', href: '/prof' });
    expect(root.querySelector('.level')).toBeNull();
    expect(root.querySelector('[role="progressbar"]')).toBeNull();
    expect(root.querySelector('.lives')).toBeNull();
    expect(root.querySelector('.dates')?.textContent).toContain('10 mar');
    expect(root.querySelector('a')?.getAttribute('href')).toBe('/prof');
  });

  it('shows level 0 and progress 0 without hiding them when numeric 0 is passed', () => {
    const root = render({ level: 0, progress: 0 });
    expect(root.querySelector('.level-number')?.textContent).toBe('0');
    expect(root.querySelector('[role="progressbar"]')?.getAttribute('aria-valuenow')).toBe('0');
  });

  it('uses display: grid on host so the card fills available height in a grid row', () => {
    const fixture = create();
    const host = fixture.nativeElement as HTMLElement;
    expect(getComputedStyle(host).display).toBe('grid');
    const card = host.querySelector('.card') as HTMLElement;
    expect(getComputedStyle(card).height).toBeTruthy();
  });

  it('hides the status badge by default', () => {
    expect(render().querySelector('generic-course-status-badge')).toBeNull();
  });

  it.each([
    ['draft', 'Borrador'],
    ['published', 'Publicado'],
    ['archived', 'Archivado'],
  ] as const)('shows the %s status as "%s"', (status, label) => {
    const badge = render({ status }).querySelector('generic-course-status-badge');
    expect(badge?.textContent?.trim()).toBe(label);
  });

  it('uses statusLabel as the visible text of the status badge', () => {
    const badge = render({ status: 'draft', statusLabel: 'Draft' }).querySelector(
      'generic-course-status-badge',
    );
    expect(badge?.textContent?.trim()).toBe('Draft');
  });

  it('keeps the default status text when statusLabel is blank', () => {
    const badge = render({ status: 'draft', statusLabel: '   ' }).querySelector(
      'generic-course-status-badge',
    );
    expect(badge?.textContent?.trim()).toBe('Borrador');
  });

  it('describes the link with the status badge and hides the badge from assistive technology', () => {
    const root = render({ status: 'draft', statusLabel: 'Draft', href: '/courses/12' });
    const link = root.querySelector('a');
    const badge = root.querySelector('generic-course-status-badge');
    const describedBy = link?.getAttribute('aria-describedby');
    expect(describedBy).toBeTruthy();
    expect(badge?.id).toBe(describedBy);
    expect(root.querySelector(`#${describedBy}`)?.textContent?.trim()).toBe('Draft');
    expect(badge?.getAttribute('aria-hidden')).toBe('true');
  });

  it('keeps the heading and the link text to the title alone', () => {
    const root = render({ status: 'draft', href: '/courses/12' });
    expect(root.querySelector('a')?.textContent?.trim()).toBe('Programación IV');
    expect(root.querySelector('[role="heading"]')?.textContent?.trim()).toBe('Programación IV');
  });

  it('gives each card its own status id', () => {
    const first = render({ status: 'draft', href: '/a' }).querySelector('a');
    const second = render({ status: 'draft', href: '/b' }).querySelector('a');
    expect(first?.getAttribute('aria-describedby')).not.toBe(
      second?.getAttribute('aria-describedby'),
    );
  });

  it('leaves the badge readable right after the title when the card has no link', () => {
    const root = render({ status: 'published' });
    const heading = root.querySelector('[role="heading"]');
    const badge = heading?.nextElementSibling;
    expect(badge?.tagName.toLowerCase()).toBe('generic-course-status-badge');
    expect(badge?.hasAttribute('aria-hidden')).toBe(false);
  });

  it('places lives in the top row beside the level badge without crowding the title', () => {
    const withLives = render({ lives: 2, maxLives: 3 });
    expect(withLives.querySelector('.top-row .lives')).toBeTruthy();
    expect(withLives.querySelector('[role="heading"]')?.getAttribute('title')).toBe(
      'Programación IV',
    );
    expect(render({}).querySelector('.top-row .lives')).toBeNull();
  });

  it('does not describe the link without a status', () => {
    const link = render({ href: '/courses/12' }).querySelector('a');
    expect(link?.hasAttribute('aria-describedby')).toBe(false);
  });

  it('renders dates under the title and anchors progress in the bottom footer', () => {
    const root = render({ dates: '10 mar', progress: 45, progressLabel: '45% · Faltan 175 XP' });
    expect(root.querySelector('.dates')?.textContent?.trim()).toBe('10 mar');
    const footer = root.querySelector('.footer');
    expect(footer?.querySelector('[role="progressbar"]')).toBeTruthy();
    expect(footer?.querySelector('.caption')?.textContent?.trim()).toBe('45% · Faltan 175 XP');
    expect(render({ progress: null }).querySelector('.footer')).toBeNull();
  });

  // jsdom has no layout engine: these check the CSS chain that keeps the bottom block down in a
  // stretched grid cell (card fills the host, column stretches, footer takes the free space).
  // The real alignment is shown in the showcase «Aprendizaje» staff grid.
  it('keeps the CSS chain that anchors the bottom block in a stretched card', () => {
    const root = render({ dates: '10 mar' });
    const card = root.querySelector('.card') as HTMLElement;
    const main = root.querySelector('.main') as HTMLElement;
    const footer = root.querySelector('.footer') as HTMLElement;
    expect(getComputedStyle(card).display).toBe('flex');
    // jsdom reports the declared '100%'; a real browser reports the stretched size in px.
    expect(getComputedStyle(card).height).not.toBe('auto');
    expect(getComputedStyle(main).display).toBe('flex');
    expect(getComputedStyle(main).flexDirection).toBe('column');
    expect(getComputedStyle(footer).marginTop).toBe('auto');
  });
});
