import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseContent } from '../../data-access/course-content.models';
import { CourseContentService } from '../../data-access/course-content.service';
import { RepositoryFile } from '../../data-access/repository-browser.models';
import { RepositoryFilePageComponent } from './repository-file-page.component';

const REPOSITORY: CourseContent = {
  id: 'repo-1',
  courseCohortId: 'cohort-1',
  courseSectionId: 'section-1',
  type: 'GITHUB_REPO',
  title: 'TP final',
  externalUrl: 'https://github.com/utn/tp/tree/abc',
  repository: {
    owner: 'utn',
    name: 'tp',
    ref: 'main',
    commitSha: 'abc',
    description: null,
    treeTruncated: false,
  },
  fileName: null,
  contentType: null,
  size: null,
  status: 'READY',
  createdDatetime: '2026-10-10T12:00:00Z',
};

const fileAt = (path: string, content: string | null): RepositoryFile => ({
  path,
  size: 30,
  previewable: content !== null,
  reason: content === null ? 'BINARY' : null,
  content,
  htmlUrl: `https://github.com/utn/tp/blob/abc/${path}`,
});

describe('RepositoryFilePageComponent', () => {
  let fixture: ComponentFixture<RepositoryFilePageComponent>;
  let served: RepositoryFile;
  let requestedSectionId: (() => string | undefined) | undefined;
  let requestedIncludeSections: (() => boolean) | undefined;

  beforeEach(async () => {
    served = fileAt('docs/README.md', '# Hola\n\nUn *TP*.');
    await TestBed.configureTestingModule({
      imports: [RepositoryFilePageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: CohortContextFacade, useValue: { cohort: signal({ id: 'cohort-1' }) } },
        {
          provide: CourseContentService,
          useValue: {
            listContents: (
              _cohortId: () => string | undefined,
              sectionId: () => string | undefined,
              includeSections: () => boolean,
            ): unknown => {
              requestedSectionId = sectionId;
              requestedIncludeSections = includeSections;
              return {
                error: () => undefined,
                isLoading: () => false,
                value: () => [REPOSITORY],
                reload: () => undefined,
              };
            },
            repositoryFile: (): unknown => ({
              error: () => undefined,
              isLoading: () => false,
              value: () => served,
              reload: () => undefined,
            }),
          },
        },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(RepositoryFilePageComponent);
    fixture.componentRef.setInput('contentId', 'repo-1');
    fixture.componentRef.setInput('sectionId', 'section-1');
    fixture.componentRef.setInput('returnUrl', '/courses/cohort-1/general?sectionId=section-1');
  });

  function host(path: string): HTMLElement {
    fixture.componentRef.setInput('path', path);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows a Markdown file rendered, like a material of the course', () => {
    const element = host('docs/README.md');

    expect(element.querySelector('generic-title')?.textContent).toContain('README.md');
    expect(element.textContent).toContain('utn/tp · docs/README.md');
    expect(element.querySelector('app-content-preview h2')?.textContent).toContain('Hola');
    expect(element.textContent).not.toContain('# Hola');
    expect(element.querySelector('a[href*="github.com"]')).toBeNull();
  });

  it('goes back to the page it came from, without its query', () => {
    const back = host('docs/README.md').querySelector('app-back-link a');

    expect(back?.getAttribute('href')).toBe('/courses/cohort-1/general');
  });

  it('queries course-level content without a section filter', () => {
    fixture.componentRef.setInput('sectionId', undefined);
    fixture.detectChanges();

    expect(requestedSectionId?.()).toBeUndefined();
    expect(requestedIncludeSections?.()).toBe(true);
  });

  it('shows code as text and says, like for a material, when it cannot show a file', () => {
    served = fileAt('src/Main.java', 'class Main {}');
    expect(host('src/Main.java').querySelector('generic-code-block')).not.toBeNull();

    served = fileAt('logo.png', null);
    const element = host('logo.png');
    expect(element.querySelector('app-content-preview generic-empty-state')).not.toBeNull();
  });
});
