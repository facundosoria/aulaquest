import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { RoadmapStore } from '../../../roadmap/data-access/roadmap/roadmap.store';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseContent } from '../../data-access/course-content.models';
import { CourseContentService } from '../../data-access/course-content.service';
import { CourseHtmlPageService } from '../../data-access/course-html-page.service';
import { renderHtmlPage } from '../../data-access/html-page';
import { CourseHtmlPageViewPageComponent } from './course-html-page-view-page.component';

const content = (overrides: Partial<CourseContent> = {}): CourseContent => ({
  id: 'k1',
  courseCohortId: 'c1',
  courseSectionId: 's1',
  type: 'FILE',
  title: 'Clase 1',
  externalUrl: null,
  fileName: 'clase-1.html',
  contentType: 'text/html',
  size: 10,
  status: 'READY',
  createdDatetime: '2026-01-01T00:00:00Z',
  ...overrides,
});

describe('CourseHtmlPageViewPageComponent', () => {
  let fixture: ComponentFixture<CourseHtmlPageViewPageComponent>;
  let items: CourseContent[];
  let render: () => Observable<string>;
  let listed: { section?: () => string | undefined; all?: () => boolean };
  const rendered: string[] = [];

  beforeEach(async () => {
    items = [
      content(),
      content({ id: 'k2', fileName: 'guia.pdf', contentType: 'application/pdf' }),
    ];
    render = () => of(renderHtmlPage('<h2>Bienvenidos</h2>', 'Clase 1'));
    rendered.length = 0;
    listed = {};
    await TestBed.configureTestingModule({
      imports: [CourseHtmlPageViewPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: PermissionsService, useValue: { can: () => false } },
        { provide: RoadmapStore, useValue: { sections: signal([]) } },
        { provide: CohortContextFacade, useValue: { cohort: signal({ id: 'c1' }) } },
        {
          provide: CourseContentService,
          useValue: {
            listContents: (
              _cohort: () => string | undefined,
              section: () => string | undefined,
              all: () => boolean,
            ) => {
              listed = { section, all };
              return {
                hasValue: () => true,
                value: () => items,
                status: () => 'resolved',
                reload: () => true,
              };
            },
          },
        },
        {
          provide: CourseHtmlPageService,
          useValue: {
            render: (id: string) => {
              rendered.push(id);
              return render();
            },
            renderInteractive: (id: string) => {
              rendered.push(id);
              return of('<p>Actividad</p>');
            },
          },
        },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(CourseHtmlPageViewPageComponent);
  });

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const open = async (id: string): Promise<void> => {
    fixture.componentRef.setInput('contentId', id);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  };

  it('shows the page as a web page with its title, and no way to its source', async () => {
    await open('k1');
    expect(rendered).toEqual(['k1']);
    expect(host().querySelector('h1')?.textContent?.trim()).toBe('Clase 1');
    const srcdoc = host().querySelector('app-html-page-frame iframe')?.getAttribute('srcdoc');
    expect(srcdoc).toContain('<h2>Bienvenidos</h2>');
    expect(host().querySelector('a[href*="_s3"], a[download]')).toBeNull();
    expect(host().querySelector('app-back-link a')?.getAttribute('href')).toBe(
      '/courses/c1/general',
    );
  });

  it('looks the page up in its own section when the link says it', async () => {
    fixture.componentRef.setInput('sectionId', 's1');
    await open('k1');
    expect(listed.section?.()).toBe('s1');
    expect(listed.all?.()).toBe(false);
    expect(host().querySelector('h1')?.textContent?.trim()).toBe('Clase 1');
  });

  it('looks the page up among every material of the course without a section', async () => {
    await open('k1');
    expect(listed.section?.()).toBeUndefined();
    expect(listed.all?.()).toBe(true);
  });

  it('does not show a material that is not an HTML page', async () => {
    await open('k2');
    expect(rendered).toEqual([]);
    expect(host().textContent).toContain('No pudimos mostrar la página');
  });

  it('says so when the page cannot be read', async () => {
    render = () => throwError(() => new Error('storage down'));
    await open('k1');
    expect(host().textContent).toContain('No pudimos mostrar la página');
  });

  it('reads a page in the 720 px column, with its frame drawn bare', async () => {
    await open('k1');

    expect(host().querySelector('section.page')?.classList.contains('reading')).toBe(true);
    expect(
      host().querySelector('app-html-page-frame iframe')?.classList.contains('frame-bare'),
    ).toBe(true);
  });

  it('gives an interactive page the whole width, not the reading column', async () => {
    items = [content({ id: 'k3', type: 'HTML_INTERACTIVE' })];
    await open('k3');

    expect(host().querySelector('app-interactive-html-frame')).not.toBeNull();
    expect(host().querySelector('app-html-page-frame')).toBeNull();
    expect(host().querySelector('section.page')?.classList.contains('reading')).toBe(false);
  });
});
