import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Component, signal } from '@angular/core';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';

import { BehaviorSubject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { Role } from '../../../../core/models/auth.model';
import { Capability, PermissionsService } from '../../../../core/services/permissions.service';
import { HELP_FROM_MANUAL } from '../../data-access/help-source.config';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { HelpCenterPageComponent } from './help-center-page.component';

/** Lets the router settle on any URL, so a test can put the page inside an organization. */
@Component({ template: '' })
class AnyPageComponent {}

describe('HelpCenterPageComponent', () => {
  let fixture: ComponentFixture<HelpCenterPageComponent>;
  const userRoles = signal<Role[]>(['PROFESSOR']);
  const grants = signal<ReadonlySet<Capability>>(new Set());
  const params = new BehaviorSubject(convertToParamMap({}));
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const render = (): void => fixture.detectChanges();
  const button = (text: string): HTMLButtonElement => {
    const result = Array.from(host().querySelectorAll('button')).find(element =>
      element.textContent?.trim().includes(text),
    );
    if (!result) throw new Error(`Missing button: ${text}`);
    return result;
  };
  const cards = (): NodeListOf<Element> => host().querySelectorAll('ul.cards > li');

  // The page remembers the size of each layout, so one test must not leak its size into the next.
  afterEach(() => localStorage.clear());

  beforeEach(() => {
    userRoles.set(['PROFESSOR']);
    grants.set(new Set());
    params.next(convertToParamMap({}));
    TestBed.configureTestingModule({
      imports: [HelpCenterPageComponent],
      providers: [
        provideRouter([{ path: '**', component: AnyPageComponent }]),
        provideSpanishI18n(),
        { provide: HELP_FROM_MANUAL, useValue: false },
        {
          provide: ActivatedRoute,
          useValue: { queryParamMap: params, snapshot: { queryParamMap: params.value } },
        },
        {
          provide: PermissionsService,
          useValue: { can: (capability: Capability): boolean => grants().has(capability) },
        },
        {
          provide: TokenStoreService,
          useValue: { roles: userRoles },
        },
      ],
    });
    fixture = TestBed.createComponent(HelpCenterPageComponent);
  });

  it('hides guides until their capabilities are granted and reacts to changes', () => {
    render();
    expect(host().querySelector('app-help-guide-list')).toBeNull();
    expect(host().textContent).toContain('Todavía no hay guías para tus funciones');
    grants.set(new Set(['authorChallenges']));
    render();
    expect(host().querySelector('app-help-guide-list')?.textContent).toContain(
      'Cómo crear un desafío',
    );
    expect(host().querySelector('app-help-guide-list')?.textContent).not.toContain(
      'Cómo invitar un usuario',
    );
    grants.set(new Set());
    render();
    expect(host().querySelector('app-help-guide-list')).toBeNull();
  });

  it('searches the guides and clears the search from the empty state', () => {
    grants.set(
      new Set([
        'authorChallenges',
        'listOwnCohorts',
        'readCourseContent',
        'configureCohortParameters',
      ]),
    );
    render();
    const search = host().querySelector<HTMLInputElement>('input[type="search"]')!;
    search.value = 'REFACToRIZACION';
    search.dispatchEvent(new Event('input', { bubbles: true }));
    render();
    expect(cards()).toHaveLength(1);
    expect(host().querySelector('.count')?.textContent).toBe('1');
    search.value = 'zzzz';
    search.dispatchEvent(new Event('input', { bubbles: true }));
    render();
    expect(cards()).toHaveLength(0);
    expect(host().textContent).toContain('No encontramos una guía');
    button('Mostrar todas las guías').click();
    render();
    expect(search.value).toBe('');
    // A course, a student and a challenge guide, plus the four community ones of `readCourseContent`
    expect(cards()).toHaveLength(7);
  });

  it('hides teacher guides from students even if holding configureCohortParameters capability', () => {
    userRoles.set(['STUDENT']);
    grants.set(new Set(['listOwnCohorts', 'readCourseContent', 'configureCohortParameters']));
    render();
    expect(host().textContent).not.toContain('Cómo conocer tu curso');
    expect(host().textContent).not.toContain('Cómo invitar estudiantes');
    // Student community guides are still displayed
    expect(cards()).toHaveLength(4);
  });

  it('shows the hero, the count and the pager, with no chapters, filter or expand button', () => {
    // GIVEN: an account with guides of four categories
    grants.set(
      new Set([
        'authorChallenges',
        'listOwnCohorts',
        'readCourseContent',
        'configureCohortParameters',
      ]),
    );

    // WHEN
    render();

    // THEN: one flat list, in catalog order, under the hero
    expect(host().querySelector('app-help-hero h1')?.textContent).toContain(
      '¿En qué te podemos ayudar?',
    );
    expect(host().querySelector('.count')?.textContent).toBe('7');
    expect(host().querySelector('generic-pagination')).not.toBeNull();
    expect(host().querySelector('generic-disclosure')).toBeNull();
    expect(host().querySelector('generic-filter')).toBeNull();
    expect(host().querySelector('app-list-filter-bar')).toBeNull();
    expect(cards()[0].textContent).toContain('Cómo recorrer un curso');
  });

  it('starts with cards of 12 and switches to rows of 10 with the layout toggle', () => {
    grants.set(new Set(['readCourseContent']));
    render();
    const page = fixture.componentInstance;
    expect(page.layout()).toBe('cards');
    expect(page.pageSize()).toBe(12);
    page.layout.set('list');
    render();
    expect(page.pageSize()).toBe(10);
    expect(host().querySelectorAll('ul.rows > li')).toHaveLength(4);
  });

  it('pages the guides and goes back to the first page on a new search or page size', () => {
    // GIVEN: the four community guides, two per page
    grants.set(new Set(['readCourseContent']));
    render();
    const page = fixture.componentInstance;
    page.pageSize.set(2);
    render();
    expect(page.pagedGuides().map(guide => guide.id)).toEqual([
      'community-search-feed',
      'community-ask-question',
    ]);

    // WHEN: the person goes to the second page
    page.page.set(1);
    expect(page.pagedGuides().map(guide => guide.id)).toEqual([
      'community-interact-thread',
      'community-report-content',
    ]);

    // THEN: a new search and a new page size both go back to the first page
    page.query.set('pregunta');
    expect(page.page()).toBe(0);
    page.page.set(1);
    page.pageSize.set(1);
    expect(page.page()).toBe(0);
  });

  it('opens a guide with a hero with its category and art, and flat steps', () => {
    // GIVEN: a guide that has its own scheme
    grants.set(new Set(['readCourseContent']));
    params.next(convertToParamMap({ article: 'community-search-feed' }));

    // WHEN
    render();

    // THEN
    // The way back to the help center is the shell's back link, not one inside the page.
    expect(host().querySelector('.help-center > a')).toBeNull();
    const hero = host().querySelector('article.guide app-help-hero')!;
    expect(hero.querySelector('h1')?.textContent).toContain('Cómo buscar y recorrer publicaciones');
    expect(hero.querySelector('.pill')?.textContent?.trim()).toBe('Comunidad');
    expect(hero.querySelector('p')?.textContent).toContain('Qué vas a lograr:');
    expect(hero.querySelector('img')?.getAttribute('src')).toBe(
      'assets/help/schemes/community-search-feed.svg',
    );
    expect(host().querySelectorAll('ol.steps > li')).toHaveLength(5);
  });

  it('shows the scheme of its category in the hero of a guide without one of its own', () => {
    grants.set(new Set(['authorChallenges']));
    params.next(convertToParamMap({ article: 'create-challenge' }));
    render();
    const art = host().querySelector('article.guide app-help-hero app-help-guide-art')!;
    expect(art.querySelector('img')?.getAttribute('src')).toBe(
      'assets/help/schemes/category-challenges.svg',
    );
  });

  it('draws a scheme on every card of the list, not only on the community ones', () => {
    grants.set(new Set(['authorChallenges', 'listOwnCohorts', 'configureCohortParameters']));
    render();
    const images = host().querySelectorAll('ul.cards > li img');
    expect(images).toHaveLength(cards().length);
    expect(images[0].getAttribute('src')).toBe('assets/help/schemes/category-students.svg');
  });

  it('moves the focus to the top of the list when only the page changes', async () => {
    grants.set(new Set(['readCourseContent']));
    render();
    fixture.componentInstance.pageSize.set(2);
    render();
    fixture.componentInstance.goToPage(1);
    await Promise.resolve();
    render();
    expect(fixture.componentInstance.page()).toBe(1);
    expect(document.activeElement).toBe(host().querySelector('.list-top'));
  });

  it('leaves the focus where it was when the page size changes', async () => {
    // GIVEN: the person is on the second page, with the focus outside the list
    grants.set(new Set(['readCourseContent']));
    render();
    const page = fixture.componentInstance;
    page.pageSize.set(2);
    render();
    page.page.set(1);
    render();
    const outside = document.createElement('button');
    document.body.appendChild(outside);
    outside.focus();

    // WHEN: the pager goes back to page 0 and then applies the new size, in that order
    page.goToPage(0);
    page.pageSize.set(4);
    await Promise.resolve();
    render();

    // THEN
    expect(page.page()).toBe(0);
    expect(document.activeElement).toBe(outside);
    outside.remove();
  });

  it('never shows a page past the last one when the results shrink without a new search', () => {
    // GIVEN: the second page of the four community guides, two per page
    grants.set(new Set(['readCourseContent']));
    render();
    const page = fixture.componentInstance;
    page.pageSize.set(2);
    render();

    // WHEN: the page points past the results, as it does when they shrink under it
    page.page.set(5);
    render();

    // THEN: the list shows the last page that exists, the same one the pager marks
    expect(page.currentPage()).toBe(1);
    expect(page.pagedGuides().map(guide => guide.id)).toEqual([
      'community-interact-thread',
      'community-report-content',
    ]);
  });

  it('shows an unavailable state for an unknown or unauthorized article', () => {
    params.next(convertToParamMap({ article: 'unknown' }));
    render();
    expect(host().textContent).toContain('Esta guía no está disponible');
    expect(host().querySelector('article.guide')).toBeNull();
    params.next(convertToParamMap({ article: 'create-challenge' }));
    render();
    expect(host().textContent).toContain('Esta guía no está disponible');
  });

  it('explains a Backoffice screen: purpose, place, areas, what you can do and a link to it', () => {
    // GIVEN: an administrator who can open the alerts screen
    grants.set(new Set(['openBackoffice', 'manageAlertThresholds']));
    params.next(convertToParamMap({ article: 'alerts' }));

    // WHEN
    render();

    // THEN
    const guide = host().querySelector('article.guide')!;
    expect(guide.querySelector('h1')?.textContent).toContain('Alertas y umbrales');
    expect(guide.textContent).toContain('Para qué sirve:');
    expect(guide.textContent).toContain('Backoffice › Monitoreo › Alertas y umbrales');
    const headings = Array.from(guide.querySelectorAll('h2')).map(h => h.textContent?.trim());
    expect(headings).toEqual(['Qué vas a encontrar', 'Qué podés hacer']);
    expect(guide.querySelector('generic-data-list')?.textContent).toContain(
      'Umbrales configurados',
    );
    expect(guide.querySelectorAll('.steps > li h3')).toHaveLength(4);
    const open = guide.querySelector<HTMLAnchorElement>('.screen-location a');
    expect(open?.textContent).toContain('Abrir Alertas y umbrales');
    expect(open?.getAttribute('href')).toBe('/admin/alerts');
  });

  it('opens the screen inside the organization of the URL', async () => {
    // GIVEN: the help center reached as /o/tup/help
    await TestBed.inject(Router).navigateByUrl('/o/tup/help');
    grants.set(new Set(['openBackoffice', 'readParameters']));
    params.next(convertToParamMap({ article: 'parameters' }));

    // WHEN
    render();

    // THEN
    const open = host().querySelector<HTMLAnchorElement>('.screen-location a');
    expect(open?.getAttribute('href')).toBe('/o/tup/admin/parameters');
  });

  it('finds a screen guide by what its screen shows', () => {
    // GIVEN
    grants.set(new Set(['openBackoffice', 'manageAlertThresholds', 'readParameters']));
    render();
    const search = host().querySelector<HTMLInputElement>('input[type="search"]')!;

    // WHEN: a word that is only in an area of the parameters screen
    search.value = 'PAR-01';
    search.dispatchEvent(new Event('input', { bubbles: true }));
    render();

    // THEN
    expect(cards()).toHaveLength(1);
    expect(cards()[0].querySelector('h3')?.textContent?.trim()).toBe('Parámetros');
  });

  it('switches theoretical and practical instructions using the segmented control', () => {
    grants.set(new Set(['authorChallenges']));
    params.next(convertToParamMap({ article: 'create-challenge' }));
    render();
    expect(host().textContent).toContain('Abrí el editor del cuestionario');
    expect(host().textContent).not.toContain('Prepará el código inicial y los archivos');
    button('Práctico').click();
    render();
    expect(host().textContent).toContain('Prepará el código inicial y los archivos');
    expect(host().textContent).not.toContain('Abrí el editor del cuestionario');
  });
});
