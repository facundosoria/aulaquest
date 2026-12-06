import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { provideSpanishI18n } from '../../i18n/i18n-testing';
import { BreadcrumbService, PageCrumb } from '../breadcrumb/breadcrumb.service';
import { ShellCrumbsComponent } from './shell-crumbs.component';

@Component({ template: '' })
class BlankPage {}

const COHORTS_URL = '/api/course/course-cohorts/me?page=0&size=100&status=ACTIVE';
const cohort = (id: string, courseBaseName: string): Record<string, string> => ({
  id,
  courseBaseName,
  status: 'ACTIVE',
  startDate: '2026-03-01',
  endDate: '2026-11-30',
});

describe('ShellCrumbsComponent', () => {
  const coursesTrail = [
    { label: 'Mis cursos', path: '/o/tup/courses' },
    { label: 'Base de Datos' },
  ];
  const trail = signal<PageCrumb[]>(coursesTrail);

  async function render(url: string): Promise<{
    fixture: ComponentFixture<ShellCrumbsComponent>;
    http: HttpTestingController;
  }> {
    TestBed.configureTestingModule({
      imports: [ShellCrumbsComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([{ path: '**', component: BlankPage }]),
        provideSpanishI18n(),
        { provide: BreadcrumbService, useValue: { trail } },
      ],
    });
    await TestBed.inject(Router).navigateByUrl(url);
    const fixture = TestBed.createComponent(ShellCrumbsComponent);
    fixture.componentRef.setInput('routePrefix', '/o/tup');
    fixture.detectChanges();
    TestBed.tick();
    return { fixture, http: TestBed.inject(HttpTestingController) };
  }

  beforeEach(() => trail.set(coursesTrail));

  it('does not ask for the courses outside a course', async () => {
    const { http } = await render('/o/tup/courses');

    http.expectNone(COHORTS_URL);
  });

  it('shows nothing on the home, whose trail is empty', async () => {
    trail.set([]);
    const { fixture } = await render('/o/tup/dashboard');

    expect((fixture.nativeElement as HTMLElement).querySelector('nav')).toBeNull();
  });

  it('starts at the first crumb, with no separator before it, when the home crumb is off', async () => {
    trail.set([{ label: 'Organizaciones', path: '/platform' }, { label: 'UTN' }]);
    const { fixture } = await render('/platform/organizations/utn');
    fixture.componentRef.setInput('showHome', false);
    fixture.detectChanges();

    const nav = (fixture.nativeElement as HTMLElement).querySelector('nav')!;
    expect(nav.firstElementChild?.textContent?.trim()).toBe('Organizaciones');
    expect(nav.querySelectorAll('.separator').length).toBe(1);
  });

  it('lists every course from the crumb, marking the current one and keeping the organization', async () => {
    const { fixture, http } = await render('/o/tup/courses/a/general');
    http
      .expectOne(COHORTS_URL)
      .flush({ content: [cohort('a', 'Base de Datos'), cohort('b', 'Programación')] });
    await fixture.whenStable();
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const trigger = host.querySelector<HTMLButtonElement>('generic-popover button')!;
    expect(trigger.getAttribute('aria-label')).toBe('Cambiar de curso');
    trigger.click();
    fixture.detectChanges();
    await fixture.whenStable();

    const links = Array.from(document.querySelectorAll<HTMLAnchorElement>('a.course-link'));
    expect(links.map(link => link.getAttribute('href'))).toEqual([
      '/o/tup/courses/a',
      '/o/tup/courses/b',
    ]);
    expect(links.map(link => link.getAttribute('aria-current'))).toEqual(['page', null]);
    expect(document.querySelector('a.all-courses')?.getAttribute('href')).toBe('/o/tup/courses');
  });

  it('keeps the query string of a crumb and navigates to that URL', async () => {
    const url = '/o/tup/courses/a/grades?studentId=student-1&challengeId=c1';
    trail.set([{ label: 'Calificaciones', path: url }, { label: 'Revisión' }]);
    const { fixture, http } = await render('/o/tup/courses/a/review');
    http.expectOne(COHORTS_URL).flush({ content: [] });
    await fixture.whenStable();
    fixture.detectChanges();

    const crumb = (fixture.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>(
      'a.crumb:not([href="/dashboard"])',
    )!;
    expect(crumb.getAttribute('href')).toBe(url);

    crumb.click();
    await fixture.whenStable();

    expect(TestBed.inject(Router).url).toBe(url);
  });

  it('shows the configured name of a course in the switcher', async () => {
    const { fixture, http } = await render('/o/tup/courses/a/general');
    http.expectOne(COHORTS_URL).flush({
      content: [{ ...cohort('a', 'Programming'), settings: { displayName: 'Evening group' } }],
    });
    await fixture.whenStable();
    fixture.detectChanges();

    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('generic-popover button')!
      .click();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(document.querySelector('a.course-link')?.textContent).toContain('Evening group');
  });

  it('keeps the trail when the courses fail to load', async () => {
    const { fixture, http } = await render('/o/tup/courses/a/general');
    http.expectOne(COHORTS_URL).flush('', { status: 500, statusText: 'Server Error' });
    await fixture.whenStable();
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('a[href="/o/tup/courses"]')).not.toBeNull();
    expect(host.querySelector('generic-popover')).toBeNull();
  });

  it('keeps the crumb a plain link on a route that is not one of the courses', async () => {
    const { fixture, http } = await render('/o/tup/courses/surveys');
    http.expectOne(COHORTS_URL).flush({ content: [cohort('a', 'Base de Datos')] });
    await fixture.whenStable();
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('a[href="/o/tup/courses"]')).not.toBeNull();
    expect(host.querySelector('generic-popover')).toBeNull();
  });
});
