import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { describe, expect, it, vi } from 'vitest';
import { firstValueFrom, of } from 'rxjs';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import type { CourseContent } from '../../../courses/data-access/course-content.models';
import { CourseContentService } from '../../../courses/data-access/course-content.service';
import { CourseHtmlPageService } from '../../../courses/data-access/course-html-page.service';

describe('Roadmap discovery compatibility with HTML replacement', () => {
  it('preserves a successful HTML replacement through the existing primary fallback after list failure', async () => {
    const replacement: CourseContent = {
      id: 'new-page',
      courseCohortId: 'course',
      courseSectionId: 'unit',
      type: 'FILE',
      title: 'Page',
      externalUrl: null,
      fileName: 'page.html',
      contentType: 'text/html',
      size: 10,
      status: 'READY',
      createdDatetime: '2026-11-06T00:00:00Z',
    };
    const contents = {
      create: vi.fn(() =>
        of({
          content: { ...replacement, status: 'PENDING' },
          upload: { uploadUrl: '/signed-upload', contentType: 'text/html', expiresAt: '' },
        }),
      ),
      uploadBytes: vi.fn(() => of(undefined)),
      confirm: vi.fn(() => of(replacement)),
      deleteContent: vi.fn(() => of(undefined)),
    };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: CourseContentService, useValue: contents },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const html = TestBed.inject(CourseHtmlPageService);
    const pending = firstValueFrom(
      html.replace('course', 'unit', 'old-page', 'Page', '<p>Replacement</p>'),
    );
    // Observe rejection even when a regression makes the expected fallback request absent.
    const failure = vi.fn();
    void pending.catch(failure);
    http
      .expectOne('/api/roadmap/courses/course/roadmaps')
      .flush({}, { status: 503, statusText: 'Unavailable' });
    http.expectOne('/api/roadmap/courses/course').flush({
      data: { id: 'primary', course_id: 'course', archived: false, sections: [] },
      success: true,
    });

    expect(await pending).toEqual({
      content: replacement,
      relinkedNodes: 0,
      previousRemoved: true,
    });
    expect(failure).not.toHaveBeenCalled();
    expect(contents.create).toHaveBeenCalledTimes(1);
    expect(contents.uploadBytes).toHaveBeenCalledTimes(1);
    expect(contents.confirm).toHaveBeenCalledTimes(1);
    expect(contents.deleteContent).toHaveBeenCalledTimes(1);
    expect(contents.deleteContent).toHaveBeenCalledWith('old-page', { quiet: true });
    http.verify();
  });
});
