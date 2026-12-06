import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';

import { BehaviorSubject } from 'rxjs';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { HelpFeatureDetail, HelpFeatureIndex } from '../../data-access/help-manual.models';
import { HELP_FROM_MANUAL } from '../../data-access/help-source.config';
import { HelpCenterPageComponent } from './help-center-page.component';

const INDEX: HelpFeatureIndex = {
  manual: { audience: 'ADMIN', version: 3, activatedAt: '2026-11-08T14:02:11Z' },
  groups: [
    {
      number: 4,
      title: 'Desafíos teóricos',
      features: [{ number: '4.1', title: 'Cancelar un intento', purpose: 'Anula un intento.' }],
    },
    {
      number: 12,
      title: 'Monitoreo',
      features: [{ number: '12.3', title: 'Revisar las alertas', purpose: 'Lista las alertas.' }],
    },
  ],
};

const DETAIL: HelpFeatureDetail = {
  number: '12.3',
  title: 'Revisar las alertas',
  purpose: 'Lista las alertas.',
  group: { number: 12, title: 'Monitoreo' },
  manual: INDEX.manual!,
  location: ['Menú lateral', 'Monitoreo'],
  route: '/admin/alerts',
  blocks: [
    {
      type: 'LOGICA',
      label: '',
      page: 4,
      items: [{ label: 'Previas', text: 'Rol.', children: [] }],
    },
  ],
  references: [],
};

describe('HelpCenterPageComponent reading the manual', () => {
  let fixture: ComponentFixture<HelpCenterPageComponent>;
  let http: HttpTestingController;
  const params = new BehaviorSubject(convertToParamMap({}));
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const settle = async (): Promise<void> => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  };

  beforeEach(() => {
    params.next(convertToParamMap({}));
    TestBed.configureTestingModule({
      imports: [HelpCenterPageComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        { provide: HELP_FROM_MANUAL, useValue: true },
        {
          provide: ActivatedRoute,
          useValue: { queryParamMap: params, snapshot: { queryParamMap: params.value } },
        },
        { provide: PermissionsService, useValue: { can: (): boolean => false } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(HelpCenterPageComponent);
  });

  const loadIndex = async (): Promise<void> => {
    fixture.detectChanges();
    http.expectOne(request => request.url.endsWith('/help/features')).flush(INDEX);
    await settle();
  };

  it('lists the guides of the manual under the hero, without audience or version badges', async () => {
    await loadIndex();
    expect(host().querySelector('app-help-hero h1')?.textContent).toContain(
      '¿En qué te podemos ayudar?',
    );
    expect(host().querySelector('generic-badge')).toBeNull();
    expect(host().querySelector('generic-disclosure')).toBeNull();
    expect(host().querySelector('.list-title .count')?.textContent).toBe('2');
    expect(host().textContent).toContain('Revisar las alertas');
    expect(host().querySelector('generic-pagination')).not.toBeNull();
  });

  it('gives each guide its number, its chapter and the look of its chapter', async () => {
    await loadIndex();
    const items = fixture.componentInstance.items();
    expect(items.map(item => [item.number, item.chapter, item.scheme])).toEqual([
      ['4.1', 'Desafíos teóricos', 'category-challenges.svg'],
      ['12.3', 'Monitoreo', 'category-monitoring.svg'],
    ]);
  });

  it('narrows the list by search and by chapter, and goes back to the first page', async () => {
    await loadIndex();
    const page = fixture.componentInstance;
    page.page.set(1);
    page.query.set('alertas');
    expect(page.items().map(item => item.id)).toEqual(['12.3']);
    expect(page.page()).toBe(0);

    page.query.set('');
    page.page.set(1);
    page.filters.set({ category: ['4'] });
    expect(page.items().map(item => item.id)).toEqual(['4.1']);
    expect(page.page()).toBe(0);

    page.clearFilters();
    expect(page.items().length).toBe(2);
  });

  it('says there is no manual yet when the audience has none', async () => {
    fixture.detectChanges();
    http
      .expectOne(request => request.url.endsWith('/help/features'))
      .flush({ manual: null, groups: [] });
    await settle();
    expect(host().textContent).toContain('Todavía no hay un manual para tu rol');
  });

  it('opens a guide and offers its screen from the route the backend sent', async () => {
    params.next(convertToParamMap({ article: '12.3' }));
    fixture.detectChanges();
    http.expectOne(request => request.url.endsWith('/help/features')).flush(INDEX);
    http.expectOne(request => request.url.endsWith('/help/features/12.3')).flush(DETAIL);
    await settle();
    expect(host().querySelector('app-help-article')).not.toBeNull();
    // The hero of the guide: its number and chapter, its title and the art of its chapter
    const hero = host().querySelector('app-help-article app-help-hero')!;
    expect(hero.querySelector('.pill')?.textContent?.trim()).toBe('12.3 · Monitoreo');
    expect(hero.querySelector('h1')?.textContent).toContain('Revisar las alertas');
    expect(hero.querySelector('img')?.getAttribute('src')).toBe(
      'assets/help/schemes/category-monitoring.svg',
    );
    expect(host().textContent).toContain('Abrir la pantalla');
  });

  it('hides the screen button when the backend route is not a path of the app', async () => {
    params.next(convertToParamMap({ article: '12.3' }));
    fixture.detectChanges();
    http.expectOne(request => request.url.endsWith('/help/features')).flush(INDEX);
    http
      .expectOne(request => request.url.endsWith('/help/features/12.3'))
      .flush({ ...DETAIL, route: 'http://evil.example', number: '99.9' });
    await settle();
    expect(host().textContent).not.toContain('Abrir la pantalla');
  });

  it('tells a missing guide on screen', async () => {
    params.next(convertToParamMap({ article: '99.9' }));
    fixture.detectChanges();
    http.expectOne(request => request.url.endsWith('/help/features')).flush(INDEX);
    http
      .expectOne(request => request.url.endsWith('/help/features/99.9'))
      .flush({}, { status: 404, statusText: 'Not Found' });
    await settle();
    expect(host().textContent).toContain('No encontramos esa guía');
  });
});
