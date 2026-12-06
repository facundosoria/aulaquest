import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideEnglishI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { InventoryLinkComponent, STUDENT_INVENTORY_PATH } from './inventory-link.component';

/** Stands in for the inventory page so the router has somewhere to land. */
@Component({ template: '' })
class InventoryStubPage {}

describe('InventoryLinkComponent', () => {
  let fixture: ComponentFixture<InventoryLinkComponent>;
  afterEach(() => vi.restoreAllMocks());

  async function setUp(language: 'es' | 'en' = 'es'): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [InventoryLinkComponent],
      providers: [
        language === 'es' ? provideSpanishI18n() : provideEnglishI18n(),
        provideRouter([{ path: STUDENT_INVENTORY_PATH.slice(1), component: InventoryStubPage }]),
      ],
    }).compileComponents();
  }

  function render(courseId: string): void {
    fixture = TestBed.createComponent(InventoryLinkComponent);
    fixture.componentRef.setInput('courseId', courseId);
    fixture.detectChanges();
  }

  function link(): HTMLAnchorElement | null {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>(
      'a.inventory-link',
    );
  }

  /** Path and query of the link, decoded. */
  function target(): { path: string; query: URLSearchParams } {
    const href = link()!.getAttribute('href')!;
    const at = href.indexOf('?');
    return { path: href.slice(0, at), query: new URLSearchParams(href.slice(at)) };
  }

  describe('with a course', () => {
    beforeEach(() => setUp());

    it('points to the Economy backpack carrying the course as the `course` query param', () => {
      render('cohort-7');

      expect(target().path).toBe('/accounting/inventory');
      expect(target().query.get('course')).toBe('cohort-7');
    });

    it('names the row of the challenge it opens from, so an item equipped there goes in (issue #2436)', () => {
      fixture = TestBed.createComponent(InventoryLinkComponent);
      fixture.componentRef.setInput('courseId', 'cohort-7');
      fixture.componentRef.setInput('row', 'THEORETICAL');
      fixture.detectChanges();

      expect(target().query.get('row')).toBe('THEORETICAL');
    });

    it('names no row when it is not opened from a challenge', () => {
      render('cohort-7');

      expect(target().query.has('row')).toBe(false);
    });

    it('keeps the active organization when entering the inventory', () => {
      vi.spyOn(TestBed.inject(Router), 'url', 'get').mockReturnValue(
        '/o/tup/roadmap/play/cohort-7',
      );
      render('cohort-7');

      expect(target().path).toBe('/o/tup/accounting/inventory');
    });

    it('carries the screen it was opened from, so the backpack can go back to the challenge', () => {
      vi.spyOn(TestBed.inject(Router), 'url', 'get').mockReturnValue(
        '/o/tup/roadmap/play/cohort-7?roadmap=r-2&group=g-1',
      );
      render('cohort-7');

      expect(target().query.get('returnTo')).toBe(
        '/o/tup/roadmap/play/cohort-7?roadmap=r-2&group=g-1',
      );
    });

    it('encodes a course id with reserved characters so the page reads it back intact', () => {
      render('2026 P4/1W1');

      const href = link()!.getAttribute('href')!;
      const query = new URLSearchParams(href.slice(href.indexOf('?')));

      expect(href.startsWith(`${STUDENT_INVENTORY_PATH}?`)).toBe(true);
      expect(query.get('course')).toBe('2026 P4/1W1');
    });

    it('follows the course when the consumer changes it', () => {
      render('cohort-7');
      fixture.componentRef.setInput('courseId', 'cohort-9');
      fixture.detectChanges();

      expect(target().query.get('course')).toBe('cohort-9');
    });

    it('navigates to the inventory of that course when activated', async () => {
      render('cohort-7');

      link()!.click();
      await fixture.whenStable();

      const url = TestBed.inject(Router).parseUrl(TestBed.inject(Router).url);
      expect(url.root.children['primary']?.segments.map(segment => segment.path)).toEqual([
        'accounting',
        'inventory',
      ]);
      expect(url.queryParams['course']).toBe('cohort-7');
    });
  });

  describe('accessibility', () => {
    it('is a real link reachable with the keyboard', async () => {
      await setUp();
      render('cohort-7');

      const anchor = link()!;
      anchor.focus();

      expect(anchor.tagName).toBe('A');
      expect(anchor.tabIndex).toBeGreaterThanOrEqual(0);
      expect(document.activeElement).toBe(anchor);
    });

    it('takes its accessible name from the visible translated label, not from the icon', async () => {
      await setUp();
      render('cohort-7');

      const icon = link()!.querySelector('generic-icon');

      expect(link()!.textContent?.trim()).toBe('Inventario');
      expect(link()!.hasAttribute('aria-label')).toBe(false);
      expect(icon?.querySelector('[role="img"]')).toBeNull();
    });

    it('shows the English label when the session is in English', async () => {
      await setUp('en');
      render('cohort-7');

      expect(link()!.textContent?.trim()).toBe('Inventory');
    });
  });

  describe('without a course', () => {
    beforeEach(() => setUp());

    it('renders nothing instead of opening the "pick a course" state of the inventory', () => {
      render('');

      expect(link()).toBeNull();
      expect((fixture.nativeElement as HTMLElement).querySelector('a')).toBeNull();
    });

    it('appears once the course id arrives', () => {
      render('');
      fixture.componentRef.setInput('courseId', 'cohort-7');
      fixture.detectChanges();

      expect(target().query.get('course')).toBe('cohort-7');
    });
  });
});
