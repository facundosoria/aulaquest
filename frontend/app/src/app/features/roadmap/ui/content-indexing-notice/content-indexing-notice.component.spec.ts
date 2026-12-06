import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';

import {
  provideEnglishI18n,
  provideFakeI18n,
  providePortugueseI18n,
  provideSpanishI18n,
} from '../../../../core/i18n/i18n-testing';
import { MAX_CONTENT_FILE_MB } from '../../../courses/data-access/course-content.models';
import {
  teacherNoticeOf,
  type ContentIndexing,
  type IndexingResourceKind,
} from '../../../courses/data-access/course-content-indexing';
import {
  ContentIndexingNoticeComponent,
  type IndexingRepositoryLink,
} from './content-indexing-notice.component';

const FILE: IndexingResourceKind = { kind: 'FILE' };
const LINK: IndexingResourceKind = { kind: 'LINK' };
const VIDEO: IndexingResourceKind = { kind: 'VIDEO' };
const REPOSITORY: IndexingResourceKind = { kind: 'FILE', repository: true };

const LINK_TARGET: IndexingRepositoryLink = {
  commands: ['/courses', 'cohort-1', 'general', 'repository'],
  queryParams: { contentId: 'repo-1' },
};

describe('ContentIndexingNoticeComponent', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideFakeI18n(), provideRouter([])] });
  });

  function render(
    indexing: ContentIndexing,
    resource: IndexingResourceKind,
    repositoryLink: IndexingRepositoryLink | null = null,
  ): HTMLElement {
    const notice = teacherNoticeOf(indexing, resource);
    if (!notice) throw new Error('expected a notice');
    const fixture = TestBed.createComponent(ContentIndexingNoticeComponent);
    fixture.componentRef.setInput('notice', notice);
    fixture.componentRef.setInput('repositoryLink', repositoryLink);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const failed = (reason: string | null): ContentIndexing => ({ status: 'failed', reason });

  it('explains a broken file with its own fix', () => {
    const host = render(failed('INVALID_FILE'), FILE);
    expect(host.textContent).toContain('roadmapNodes.indexing.title');
    expect(host.textContent).toContain('roadmapNodes.indexing.reason.invalidFile');
    expect(host.textContent).not.toContain('roadmapNodes.indexing.action');
  });

  it('asks to change a failed link or video, without the file reason', () => {
    for (const resource of [LINK, VIDEO]) {
      const host = render(failed('INVALID_FILE'), resource);
      expect(host.textContent).toContain('roadmapNodes.indexing.action.changeLink');
      expect(host.textContent).not.toContain('roadmapNodes.indexing.reason');
    }
  });

  it('suggests trying another selection for a repository, with the link to edit it', () => {
    const host = render(failed('SIZE_LIMIT_EXCEEDED'), REPOSITORY, LINK_TARGET);
    expect(host.textContent).toContain('roadmapNodes.indexing.action.changeRepositorySelection');
    const link = host.querySelector('a');
    expect(link?.textContent).toContain('roadmapNodes.indexing.editSelection');
    expect(link?.getAttribute('href')).toBe(
      '/courses/cohort-1/general/repository?contentId=repo-1',
    );
  });

  it('sends a platform problem to support for any kind, never to re-upload', () => {
    for (const resource of [FILE, LINK, REPOSITORY]) {
      const host = render(failed('EMBEDDING_UNAVAILABLE'), resource, LINK_TARGET);
      // Only the platform reason and the support action: no file reason, which carries the
      // re-upload fix, and no other action. The test i18n renders each key as its own text.
      const text = host.textContent ?? '';
      expect(text.match(/roadmapNodes\.indexing\.reason\.\w+/g)).toEqual([
        'roadmapNodes.indexing.reason.embeddingUnavailable',
      ]);
      expect(text.match(/roadmapNodes\.indexing\.action\.\w+/g)).toEqual([
        'roadmapNodes.indexing.action.contactSupport',
      ]);
      expect(host.querySelector('a')).toBeNull();
    }
  });

  it('names the size limit of a file from its constant, in every language', () => {
    for (const provide of [provideSpanishI18n, provideEnglishI18n, providePortugueseI18n]) {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({ providers: [provide(), provideRouter([])] });

      const host = render(failed('SIZE_LIMIT_EXCEEDED'), FILE);

      expect(host.textContent).toContain(`${MAX_CONTENT_FILE_MB} MB`);
      expect(host.textContent).not.toContain('{{');
    }
  });

  it('falls back to the generic message for an unknown reason', () => {
    const host = render(failed('SOMETHING_NEW'), FILE);
    expect(host.textContent).toContain('roadmapNodes.indexing.reason.unknown');
    expect(host.textContent).toContain('roadmapNodes.indexing.action.generic');
  });
});
