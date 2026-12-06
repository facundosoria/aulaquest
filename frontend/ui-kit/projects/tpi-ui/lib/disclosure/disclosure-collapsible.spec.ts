import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericDisclosure } from './disclosure';

describe('GenericDisclosure collapsible and initiallyOpen', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericDisclosure);
    fixture.componentRef.setInput('title', 'Unidad 1');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const root: HTMLElement = fixture.nativeElement.querySelector('.shell');
    const toggle = () => root.querySelector('.toggle') as HTMLButtonElement | null;
    const body = () => root.querySelector('.body') as HTMLElement;
    const set = (key: string, value: unknown) => {
      fixture.componentRef.setInput(key, value);
      fixture.detectChanges();
    };
    return { fixture, root, toggle, body, set };
  }

  describe('defaults', () => {
    it('keeps the current behaviour when both inputs are omitted: collapsible and closed', () => {
      const { fixture, toggle, body } = setup();
      expect(fixture.componentInstance.collapsible()).toBe(true);
      expect(toggle()?.getAttribute('aria-expanded')).toBe('false');
      expect(body().hasAttribute('hidden')).toBe(true);
    });
  });

  describe('initiallyOpen', () => {
    it('does not override an explicitly controlled closed state', () => {
      const fixture = TestBed.createComponent(GenericDisclosure);
      fixture.componentRef.setInput('title', 'Unidad 1');
      fixture.componentRef.setInput('initiallyOpen', true);
      fixture.componentRef.setInput('open', false);
      fixture.detectChanges();

      const toggle = fixture.nativeElement.querySelector('.toggle') as HTMLButtonElement;
      expect(fixture.componentInstance.open()).toBe(false);
      expect(toggle.getAttribute('aria-expanded')).toBe('false');
    });

    it('starts open when requested, and the person can still close it', () => {
      const { fixture, toggle, body } = setup({ initiallyOpen: true });
      expect(fixture.componentInstance.open()).toBe(true);
      expect(toggle()?.getAttribute('aria-expanded')).toBe('true');
      expect(body().hasAttribute('hidden')).toBe(false);

      toggle()?.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.open()).toBe(false);
      expect(toggle()?.getAttribute('aria-expanded')).toBe('false');
    });

    it('keeps the current state when initiallyOpen changes later', () => {
      const { fixture, toggle, set } = setup({ initiallyOpen: true });
      toggle()?.click();
      fixture.detectChanges();
      set('initiallyOpen', false);
      set('initiallyOpen', true);
      expect(fixture.componentInstance.open()).toBe(false);
    });

    it('starts closed when explicitly set to false', () => {
      const { fixture } = setup({ initiallyOpen: false });
      expect(fixture.componentInstance.open()).toBe(false);
    });
  });

  describe('collapsible false', () => {
    it('shows the content and exposes no control that announces an action', () => {
      const { root, toggle, body } = setup({ collapsible: false, summary: 'Tres ítems' });
      expect(toggle()).toBeNull();
      expect(root.querySelector('button')).toBeNull();
      expect(root.querySelector('[aria-expanded]')).toBeNull();
      expect(root.querySelector('[aria-controls]')).toBeNull();
      expect(root.querySelector('[aria-describedby]')).toBeNull();
      expect(root.querySelector('.chevron')).toBeNull();
      expect(root.querySelector('.tpi-disc-sum')).toBeNull();
      expect(body().hasAttribute('hidden')).toBe(false);
      expect(root.classList).toContain('is-open');
      expect(root.classList).toContain('is-static');
    });

    it('keeps the title as the text of the heading', () => {
      const { root } = setup({ collapsible: false });
      const heading = root.querySelector('h2') as HTMLElement;
      expect(heading.textContent).toContain('Unidad 1');
      expect(heading.querySelector('.static-title .title-text')).not.toBeNull();
    });

    it('shows the content regardless of initiallyOpen', () => {
      const { body } = setup({ collapsible: false, initiallyOpen: false });
      expect(body().hasAttribute('hidden')).toBe(false);
    });

    it('does not hide the content behind a preview toggle', () => {
      const { root } = setup({ collapsible: false, previewLines: 2 });
      expect(root.querySelector('.preview-toggle')).toBeNull();
      expect(root.querySelector('.clip')?.classList).not.toContain('is-clipped');
    });

    it('shows the content when collapsible goes to false while closed, and restores it after', () => {
      const { fixture, toggle, body, root, set } = setup();
      expect(body().hasAttribute('hidden')).toBe(true);

      set('collapsible', false);
      expect(body().hasAttribute('hidden')).toBe(false);
      expect(toggle()).toBeNull();
      expect(fixture.componentInstance.open()).toBe(false);

      set('collapsible', true);
      expect(toggle()?.getAttribute('aria-expanded')).toBe('false');
      expect(body().hasAttribute('hidden')).toBe(true);
      expect(root.classList).not.toContain('is-open');
    });

    it('keeps the accent and the density working', () => {
      const { root } = setup({ collapsible: false, accent: '#f97316', density: 'compact' });
      expect(root.classList).toContain('has-accent');
      expect(root.classList).toContain('is-compact');
      expect(root.querySelector('.static-title')).not.toBeNull();
    });
  });
});
