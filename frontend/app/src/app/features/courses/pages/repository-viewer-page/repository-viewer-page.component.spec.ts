import { HttpErrorResponse, HttpResourceRef } from '@angular/common/http';
import { WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { Observable, of, throwError } from 'rxjs';
import { Mock, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';

import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseContent } from '../../data-access/course-content.models';
import { CourseContentService } from '../../data-access/course-content.service';
import { RepositoryFile, RepositoryFolder } from '../../data-access/repository-browser.models';
import { RepositoryViewerPageComponent } from './repository-viewer-page.component';

/** Texts of the toasts on screen. */
function toastMessages(): string {
  return TestBed.inject(ToastService)
    .toasts()
    .map(toast => toast.message)
    .join(' ');
}

const COMMIT = '0123456789abcdef0123456789abcdef01234567';

const REPOSITORY: CourseContent = {
  id: 'repo-1',
  courseCohortId: 'cohort-1',
  courseSectionId: 'section-1',
  type: 'GITHUB_REPO',
  title: 'TP final',
  externalUrl: `https://github.com/utn/tp/tree/${COMMIT}`,
  repository: {
    owner: 'utn',
    name: 'tp',
    ref: 'main',
    commitSha: COMMIT,
    description: null,
    treeTruncated: false,
  },
  fileName: null,
  contentType: null,
  size: null,
  status: 'READY',
  createdDatetime: '2026-10-10T12:00:00Z',
};

const ROOT: RepositoryFolder = {
  path: '',
  readmePath: 'README.md',
  repository: REPOSITORY.repository!,
  entries: [
    { name: 'src', path: 'src', type: 'DIRECTORY', size: null },
    { name: 'README.md', path: 'README.md', type: 'FILE', size: 12 },
  ],
};

const README: RepositoryFile = {
  path: 'README.md',
  size: 12,
  previewable: true,
  reason: null,
  content: '# TP final',
  htmlUrl: `https://github.com/utn/tp/blob/${COMMIT}/README.md`,
};

/** A resource whose value, error and reload the test drives. */
interface FakeResource<T> {
  value: WritableSignal<T | undefined>;
  isLoading: WritableSignal<boolean>;
  error: WritableSignal<unknown>;
  reload: Mock<() => void>;
}

function fakeResource<T>(value: T | undefined): FakeResource<T> {
  return {
    value: signal<T | undefined>(value),
    isLoading: signal(false),
    error: signal<unknown>(undefined),
    reload: vi.fn<() => void>(),
  };
}

class CourseContentServiceStub {
  readonly contents = fakeResource<CourseContent[]>([REPOSITORY]);
  readonly folder = fakeResource<RepositoryFolder>(ROOT);
  readonly file = fakeResource<RepositoryFile>(README);
  folderPath?: () => string;
  filePath?: () => string | null;

  readonly listContents = vi.fn(
    () => this.contents as unknown as HttpResourceRef<CourseContent[] | undefined>,
  );
  readonly repositoryFolder = vi.fn((_id: () => string | undefined, path: () => string) => {
    this.folderPath = path;
    return this.folder as unknown as HttpResourceRef<RepositoryFolder | undefined>;
  });
  readonly repositoryFile = vi.fn((_id: () => string | undefined, path: () => string | null) => {
    this.filePath = path;
    return this.file as unknown as HttpResourceRef<RepositoryFile | undefined>;
  });
  readonly refreshRepository = vi.fn<(id: string, token?: string) => Observable<CourseContent>>(
    () => of(REPOSITORY),
  );
}

describe('RepositoryViewerPageComponent', () => {
  let fixture: ComponentFixture<RepositoryViewerPageComponent>;
  let service: CourseContentServiceStub;
  const canWrite = signal(true);

  beforeEach(async () => {
    service = new CourseContentServiceStub();
    canWrite.set(true);
    await TestBed.configureTestingModule({
      imports: [RepositoryViewerPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: CourseContentService, useValue: service },
        {
          provide: CohortContextFacade,
          useValue: { cohort: signal({ id: 'cohort-1' }), canWriteContentRepository: canWrite },
        },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(RepositoryViewerPageComponent);
    fixture.componentRef.setInput('contentId', REPOSITORY.id);
  });

  afterEach(() => vi.restoreAllMocks());

  function host(): HTMLElement {
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the repository at its pinned commit and the README of the root', () => {
    const element = host();

    expect(element.querySelector('generic-title')?.textContent).toContain('TP final');
    expect(element.textContent).toContain('utn/tp · rama main · commit 0123456');
    expect(service.folderPath?.()).toBe('');
    expect(service.filePath?.()).toBe('README.md');
    // A README is Markdown: it is read rendered, like any file of the course, not as raw text.
    expect(element.querySelector('app-content-preview .markdown-html')?.textContent).toContain(
      'TP final',
    );
  });

  it('reads the open folder and file from the query', () => {
    fixture.componentRef.setInput('path', '/src/');
    fixture.componentRef.setInput('file', 'src/main.ts');
    host();

    expect(service.folderPath?.()).toBe('src');
    expect(service.filePath?.()).toBe('src/main.ts');
  });

  it('keeps the open file in the query, with the folder that holds it', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    host();

    fixture.componentInstance.openFileAt('src/app/main.ts');

    expect(navigate).toHaveBeenCalledWith(
      [],
      expect.objectContaining({
        queryParams: { path: 'src/app', file: 'src/app/main.ts' },
        queryParamsHandling: 'merge',
      }),
    );
  });

  it('offers the refresh only to whoever edits the course', () => {
    expect(host().textContent).toContain('Actualizar al último commit');

    canWrite.set(false);
    expect(host().textContent).not.toContain('Actualizar al último commit');
  });

  it('says when the repository was already at the latest commit', () => {
    host();

    fixture.componentInstance.refresh(REPOSITORY);

    expect(service.refreshRepository).toHaveBeenCalledWith('repo-1', undefined);
    expect(toastMessages()).toContain('ya estaba en el último commit');
    expect(service.contents.reload).not.toHaveBeenCalled();
  });

  it('says the indexing is retried when a failed repository comes back pending', () => {
    service.refreshRepository.mockReturnValue(of({ ...REPOSITORY, indexingStatus: 'PENDING' }));
    host();

    fixture.componentInstance.refresh({ ...REPOSITORY, indexingStatus: 'FAILED' });

    expect(toastMessages()).toContain('reintentando indexar el repositorio');
    expect(toastMessages()).not.toContain('ya estaba en el último commit');
    expect(service.contents.reload).toHaveBeenCalled();
  });

  it('says the indexing is retried when the list on screen was older than the answer', () => {
    service.refreshRepository.mockReturnValue(of({ ...REPOSITORY, indexingStatus: 'PENDING' }));
    host();

    fixture.componentInstance.refresh({ ...REPOSITORY, indexingStatus: 'INDEXED' });

    expect(toastMessages()).toContain('reintentando indexar el repositorio');
    expect(toastMessages()).not.toContain('ya estaba en el último commit');
    expect(service.contents.reload).toHaveBeenCalled();
  });

  it('reloads the list when the indexing state moved without becoming pending', () => {
    service.refreshRepository.mockReturnValue(of({ ...REPOSITORY, indexingStatus: 'FAILED' }));
    host();

    fixture.componentInstance.refresh({ ...REPOSITORY, indexingStatus: 'INDEXED' });

    expect(toastMessages()).not.toContain('reintentando');
    expect(service.contents.reload).toHaveBeenCalled();
  });

  it('keeps the list when the commit and the indexing state are the same', () => {
    service.refreshRepository.mockReturnValue(of({ ...REPOSITORY, indexingStatus: 'INDEXED' }));
    host();

    fixture.componentInstance.refresh({ ...REPOSITORY, indexingStatus: 'INDEXED' });

    expect(toastMessages()).toContain('ya estaba en el último commit');
    expect(service.contents.reload).not.toHaveBeenCalled();
  });

  it('goes back to the root after moving to a new commit', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    service.refreshRepository.mockReturnValue(
      of({ ...REPOSITORY, repository: { ...REPOSITORY.repository!, commitSha: 'fedcba9876543' } }),
    );
    host();

    fixture.componentInstance.refresh(REPOSITORY);

    expect(toastMessages()).toContain('commit fedcba9');
    expect(service.contents.reload).toHaveBeenCalled();
    expect(navigate).toHaveBeenCalledWith(
      [],
      expect.objectContaining({ queryParams: { path: null, file: null } }),
    );
  });

  it('explains a refresh inside the cooldown with the seconds to wait', () => {
    service.refreshRepository.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 429,
            error: {
              code: 'COURSE_REPOSITORY_REFRESH_TOO_SOON',
              params: { retryAfterSeconds: 40 },
            },
          }),
      ),
    );
    host();

    fixture.componentInstance.refresh(REPOSITORY);

    // The request skips the global toast, which stays silent on a 429: the page toasts it.
    expect(toastMessages()).toContain('Esperá 40 segundos');
  });

  describe('a private repository', () => {
    const PRIVATE: CourseContent = {
      ...REPOSITORY,
      repository: { ...REPOSITORY.repository!, visibility: 'PRIVATE' },
    };
    const TOKEN = 'github_pat_' + 'a'.repeat(40);

    beforeEach(() => service.contents.value.set([PRIVATE]));

    it('says its files were copied to the platform', () => {
      expect(host().textContent).toContain('Repositorio privado');
    });

    it('asks for a token before refreshing and sends it once', () => {
      host();

      fixture.componentInstance.requestRefresh(PRIVATE);
      expect(fixture.componentInstance.tokenPanelOpen()).toBe(true);
      expect(host().querySelector('generic-modal')).toBeNull();
      expect(host().querySelector('input[type="password"]')).not.toBeNull();
      expect(service.refreshRepository).not.toHaveBeenCalled();

      fixture.componentInstance.refreshToken.set(` ${TOKEN} `);
      fixture.componentInstance.confirmRefresh(PRIVATE);

      expect(service.refreshRepository).toHaveBeenCalledWith('repo-1', TOKEN);
      expect(fixture.componentInstance.tokenPanelOpen()).toBe(false);
      expect(fixture.componentInstance.refreshToken()).toBe('');
    });

    it('keeps the panel open on a value that is not a token', () => {
      host();
      fixture.componentInstance.requestRefresh(PRIVATE);

      fixture.componentInstance.refreshToken.set('mi-clave');
      fixture.componentInstance.confirmRefresh(PRIVATE);

      expect(service.refreshRepository).not.toHaveBeenCalled();
      expect(fixture.componentInstance.tokenPanelOpen()).toBe(true);
      expect(fixture.componentInstance.tokenError()).toContain('github_pat_');
    });

    it('forgets the token when the panel is closed', () => {
      host();
      fixture.componentInstance.requestRefresh(PRIVATE);
      fixture.componentInstance.refreshToken.set(TOKEN);

      fixture.componentInstance.closeTokenPanel();

      expect(fixture.componentInstance.refreshToken()).toBe('');
      expect(service.refreshRepository).not.toHaveBeenCalled();
    });
  });

  it('links whoever edits the course to the board that chooses what students see', () => {
    const link = host().querySelector<HTMLAnchorElement>('a[href*="/repository"]');

    expect(link?.textContent).toContain('Elegir qué ven los alumnos');
    expect(link?.getAttribute('href')).toContain(
      '/courses/cohort-1/general/sections/section-1/repository?contentId=repo-1',
    );

    canWrite.set(false);
    expect(host().querySelector('a[href*="/repository"]')).toBeNull();
  });

  it('says the repository is not there when the content is another kind', () => {
    service.contents.value.set([{ ...REPOSITORY, type: 'LINK' }]);

    expect(host().textContent).toContain('No encontramos este repositorio');
  });
});
