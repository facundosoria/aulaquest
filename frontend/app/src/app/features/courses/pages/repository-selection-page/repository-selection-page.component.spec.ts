import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { Observable, Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ToastService } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseContent } from '../../data-access/course-content.models';
import { CourseContentService } from '../../data-access/course-content.service';
import {
  RepositoryPreview,
  RepositorySelectionRules,
} from '../../data-access/repository-selection.models';
import { SectionsService } from '../../data-access/sections.service';
import { RoadmapStore } from '../../../roadmap/data-access/roadmap/roadmap.store';
import { RepositorySelectionPageComponent } from './repository-selection-page.component';

const COMMIT = '0123456789abcdef0123456789abcdef01234567';
const TOKEN = 'github_pat_' + 'a'.repeat(40);
const section = { id: 's1', title: 'Unidad 1', courseCohortId: 'c1' };

const repository = (visibility: 'PUBLIC' | 'PRIVATE'): CourseContent['repository'] => ({
  owner: 'utn',
  name: 'tp',
  ref: 'main',
  commitSha: COMMIT,
  description: null,
  treeTruncated: false,
  visibility,
});

const PREVIEW: RepositoryPreview = {
  repository: repository('PUBLIC')!,
  entries: [
    { name: 'README.md', path: 'README.md', type: 'FILE', size: 100 },
    { name: 'soluciones', path: 'soluciones', type: 'DIRECTORY', size: null },
    { name: 'tp1.java', path: 'soluciones/tp1.java', type: 'FILE', size: 50 },
    { name: 'src', path: 'src', type: 'DIRECTORY', size: null },
    { name: 'Main.java', path: 'src/Main.java', type: 'FILE', size: 30 },
  ],
};

const published = (visibility: 'PUBLIC' | 'PRIVATE'): CourseContent => ({
  id: 'k1',
  courseCohortId: 'c1',
  courseSectionId: 's1',
  type: 'GITHUB_REPO',
  title: 'TP',
  externalUrl: `https://github.com/utn/tp/tree/${COMMIT}`,
  repository: repository(visibility),
  fileName: null,
  contentType: null,
  size: null,
  status: 'READY',
  createdDatetime: '2026-10-10T12:00:00Z',
});

class ContentServiceStub {
  contents: CourseContent[] = [];
  preview: () => Observable<RepositoryPreview> = () => of(PREVIEW);
  rules: RepositorySelectionRules = { includePaths: [], excludePaths: ['soluciones'] };
  readonly listContents = (): unknown => ({
    hasValue: () => true,
    value: () => this.contents,
    isLoading: () => false,
    error: () => undefined,
    reload: vi.fn(),
  });
  readonly previewRepository = vi.fn((_cohort: string, _url: string, _token?: string) =>
    this.preview(),
  );
  readonly repositorySelection = vi.fn(() => of(this.rules));
  readonly updateRepositorySelection = vi.fn(() => of(published('PUBLIC')));
  readonly publish = vi.fn(() => of(published('PUBLIC')));
}

const unitOf = { id: 'u1', courseSectionId: 's1' };

describe('RepositorySelectionPageComponent', () => {
  let sectionLoading = false;
  let fixture: ComponentFixture<RepositorySelectionPageComponent>;
  let page: RepositorySelectionPageComponent;
  let service: ContentServiceStub;
  const toast = vi.fn();
  const ensureOpen = vi.fn();
  const addActivityAfterPrevious = vi.fn();

  beforeEach(async () => {
    sectionLoading = false;
    service = new ContentServiceStub();
    toast.mockClear();
    ensureOpen.mockClear();
    addActivityAfterPrevious.mockReset();
    addActivityAfterPrevious.mockImplementation(
      (_unit: string, _node: unknown, onOk: () => void): void => onOk(),
    );
    await TestBed.configureTestingModule({
      imports: [RepositorySelectionPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: SectionsService,
          useValue: {
            getSectionById: (): unknown => ({
              hasValue: (): boolean => true,
              value: (): typeof section => section,
              isLoading: (): boolean => sectionLoading,
              error: (): undefined => undefined,
              reload: (): boolean => true,
            }),
          },
        },
        { provide: CourseContentService, useValue: service },
        {
          provide: CohortContextFacade,
          useValue: { cohort: signal(null), canWriteContentRepository: signal(true) },
        },
        { provide: ToastService, useValue: { show: toast, toasts: signal([]) } },
        {
          provide: RoadmapStore,
          useValue: { sections: signal([unitOf]), ensureOpen, addActivityAfterPrevious },
        },
      ],
    }).compileComponents();
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    fixture = TestBed.createComponent(RepositorySelectionPageComponent);
    page = fixture.componentInstance;
    fixture.componentRef.setInput('sectionId', 's1');
  });

  afterEach(() => vi.restoreAllMocks());

  function host(): HTMLElement {
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the source skeleton while the section loads', () => {
    sectionLoading = true;

    expect(host().querySelector('app-form-skeleton')).not.toBeNull();
  });

  describe('a new repository', () => {
    it('asks for a GitHub link before reading anything', () => {
      host();
      page.url.set('https://gitlab.com/utn/tp');

      page.loadPreview();

      expect(service.previewRepository).not.toHaveBeenCalled();
      expect(page.urlError()).not.toBe('');
    });

    it('shows the whole tree with everything chosen, and what students will see', () => {
      host();
      page.url.set('https://github.com/utn/tp');

      page.loadPreview();

      expect(service.previewRepository).toHaveBeenCalledWith(
        'c1',
        'https://github.com/utn/tp',
        undefined,
      );
      const element = host();
      expect(element.textContent).toContain('3 de 3 archivos elegidos');
      expect(element.textContent).toContain('Se publica el repositorio entero');
      expect(element.querySelector('generic-modal')).toBeNull();
    });

    it('publishes only the chosen folders and files', () => {
      host();
      page.title.set('TP final');
      page.url.set('https://github.com/utn/tp');
      page.loadPreview();
      page.selected.set(new Set(['README.md', 'src/Main.java']));

      page.save();

      expect(service.publish).toHaveBeenCalledWith(
        'c1',
        {
          type: 'GITHUB_REPO',
          title: 'TP final',
          url: 'https://github.com/utn/tp',
          includePaths: ['src', 'README.md'],
        },
        's1',
      );
      expect(toast).toHaveBeenCalled();
      expect(TestBed.inject(Router).navigateByUrl).toHaveBeenCalledWith('/courses/c1/general');
    });

    it('creates the reading node of the repository it publishes, so it is never loose', () => {
      host();
      page.title.set('TP final');
      page.url.set('https://github.com/utn/tp');
      page.loadPreview();

      page.save();

      expect(addActivityAfterPrevious).toHaveBeenCalledTimes(1);
      expect(addActivityAfterPrevious.mock.calls[0]?.[0]).toBe('u1');
      expect(addActivityAfterPrevious.mock.calls[0]?.[1]).toEqual({
        name: 'TP',
        type: 'theory',
        isMandatory: true,
        contentId: 'k1',
      });
      expect(TestBed.inject(Router).navigateByUrl).toHaveBeenCalledWith('/courses/c1/general');
    });

    it('says so when the node could not be created, and still leaves', () => {
      host();
      page.title.set('TP final');
      page.url.set('https://github.com/utn/tp');
      page.loadPreview();
      addActivityAfterPrevious.mockImplementation(
        (_unit: string, _node: unknown, _ok: () => void, onError: () => void): void => onError(),
      );

      page.save();

      expect(toast).toHaveBeenCalledWith(
        expect.stringContaining('no se pudo crear su nodo'),
        expect.objectContaining({ tone: 'danger' }),
      );
      expect(TestBed.inject(Router).navigateByUrl).toHaveBeenCalledWith('/courses/c1/general');
    });

    it('never sends a leftover token with a public repository', () => {
      host();
      page.title.set('Mock services');
      page.changeUrl('https://github.com/utn/privado');
      page.token.set('algo que no es un token');
      page.changeUrl('https://github.com/tomas-rago/mock-services');
      expect(page.token()).toBe('');

      page.token.set('autocompletado del navegador');
      page.loadPreview();
      page.save();

      expect(service.previewRepository).toHaveBeenLastCalledWith(
        'c1',
        'https://github.com/tomas-rago/mock-services',
        undefined,
      );
      expect(service.publish).toHaveBeenCalledWith(
        'c1',
        {
          type: 'GITHUB_REPO',
          title: 'Mock services',
          url: 'https://github.com/tomas-rago/mock-services',
          includePaths: [],
        },
        's1',
      );
    });

    it('sends the token of a private repository and never publishes without a title', () => {
      host();
      page.url.set('https://github.com/utn/tp');
      page.requiresToken.set(true);
      page.token.set(` ${TOKEN} `);
      page.loadPreview();
      expect(service.previewRepository).toHaveBeenCalledWith(
        'c1',
        'https://github.com/utn/tp',
        TOKEN,
      );

      page.save();

      expect(service.publish).not.toHaveBeenCalled();
      expect(page.titleError()).toContain('título');
    });

    it('cannot publish nothing', () => {
      host();
      page.url.set('https://github.com/utn/tp');
      page.loadPreview();

      page.selectNone();

      expect(page.canSave()).toBe(false);
      expect(host().textContent).toContain('Elegí al menos un archivo');
    });

    it('explains why the repository could not be read, with the backend code', () => {
      service.preview = (): Observable<RepositoryPreview> =>
        throwError(
          () =>
            new HttpErrorResponse({
              status: 422,
              error: { code: 'COURSE_REPOSITORY_TOKEN_REJECTED' },
            }),
        );
      host();
      page.url.set('https://github.com/utn/tp');

      page.loadPreview();

      expect(host().textContent).toContain('GitHub rechazó el token');
    });

    it('hides the token field until the repository turns out to be private', () => {
      host();
      expect(host().querySelector('input[type="password"]')).toBeNull();
      expect(host().querySelector('.token-link')).toBeNull();

      page.url.set('https://github.com/utn/tp');
      page.token.set('ignored');
      service.preview = (): Observable<RepositoryPreview> =>
        throwError(
          () =>
            new HttpErrorResponse({ status: 404, error: { code: 'COURSE_REPOSITORY_NOT_FOUND' } }),
        );
      page.loadPreview();
      expect(service.previewRepository).toHaveBeenLastCalledWith(
        'c1',
        'https://github.com/utn/tp',
        undefined,
      );

      expect(page.requiresToken()).toBe(true);
      expect(host().querySelector('input[type="password"]')).not.toBeNull();
      expect(host().querySelector('.token-link')).not.toBeNull();

      page.token.set(TOKEN);
      service.preview = (): Observable<RepositoryPreview> => of(PREVIEW);
      page.loadPreview();
      expect(service.previewRepository).toHaveBeenLastCalledWith(
        'c1',
        'https://github.com/utn/tp',
        TOKEN,
      );
    });

    it('drops the tree of a public repository when the link changes to a private one', () => {
      host();
      page.changeUrl('https://github.com/utn/publico');
      page.loadPreview();
      expect(host().textContent).toContain('3 de 3 archivos elegidos');

      page.changeUrl('https://github.com/utn/privado');

      expect(page.preview()).toBeNull();
      expect(page.selected().size).toBe(0);
      expect(page.canSave()).toBe(false);
      expect(host().textContent).not.toContain('3 de 3 archivos elegidos');

      service.preview = (): Observable<RepositoryPreview> =>
        throwError(
          () =>
            new HttpErrorResponse({ status: 404, error: { code: 'COURSE_REPOSITORY_NOT_FOUND' } }),
        );
      page.loadPreview();
      expect(page.preview()).toBeNull();
      expect(page.requiresToken()).toBe(true);
    });

    it('ignores the tree of a link the professor already changed', () => {
      const late = new Subject<RepositoryPreview>();
      service.preview = (): Observable<RepositoryPreview> => late;
      host();
      page.changeUrl('https://github.com/utn/publico');
      page.loadPreview();

      page.changeUrl('https://github.com/utn/privado');
      late.next(PREVIEW);
      late.complete();

      expect(page.preview()).toBeNull();
    });

    it('keeps the token field hidden for other failures', () => {
      service.preview = (): Observable<RepositoryPreview> =>
        throwError(
          () => new HttpErrorResponse({ status: 503, error: { code: 'SERVICE_UNAVAILABLE' } }),
        );
      host();
      page.url.set('https://github.com/utn/tp');
      page.loadPreview();

      expect(page.requiresToken()).toBe(false);
      expect(host().querySelector('input[type="password"]')).toBeNull();
    });

    it('blames the service, not the link, when the gateway gives up', () => {
      service.preview = (): Observable<RepositoryPreview> =>
        throwError(
          () =>
            new HttpErrorResponse({
              status: 503,
              error: { code: 'SERVICE_UNAVAILABLE', params: { retryAfterSeconds: 10 } },
            }),
        );
      host();
      page.url.set('https://github.com/utn/tp');

      page.loadPreview();

      expect(host().textContent).toContain('El servicio de cursos no respondió a tiempo');
      expect(host().textContent).not.toContain('Revisá el link');
    });

    it('asks before leaving with a chosen repository', () => {
      host();
      page.url.set('https://github.com/utn/tp');
      page.loadPreview();

      expect(page.canLeave('/courses/c1/general')).toBe(false);
      expect(page.leaveConfirmationOpen()).toBe(true);
    });
  });

  describe('a published repository', () => {
    beforeEach(() => fixture.componentRef.setInput('contentId', 'k1'));

    it('saves an inline selection and keeps the node editor open', () => {
      service.contents = [published('PUBLIC')];
      fixture.componentRef.setInput('inline', true);
      let saved = 0;
      page.saved.subscribe(() => saved++);
      const element = host();

      expect(element.querySelector('app-page')).toBeNull();
      expect(element.querySelector('footer.actions')).toBeNull();
      page.selectAll();
      page.save();

      expect(saved).toBe(1);
      expect(page.hasUnsavedChanges()).toBe(false);
      expect(TestBed.inject(Router).navigateByUrl).not.toHaveBeenCalled();
    });

    it('keeps a failed inline update dirty and shows its error', () => {
      service.contents = [published('PUBLIC')];
      service.updateRepositorySelection.mockReturnValue(
        throwError(() => new Error('Selection update failed')),
      );
      fixture.componentRef.setInput('inline', true);
      let saved = false;
      page.saved.subscribe(() => (saved = true));
      host();
      page.selectAll();

      page.save();

      expect(page.saving()).toBe(false);
      expect(page.hasUnsavedChanges()).toBe(true);
      expect(page.saveError()).not.toBe('');
      expect(saved).toBe(false);
      expect(TestBed.inject(Router).navigateByUrl).not.toHaveBeenCalled();
    });

    it('opens what it publishes at its pinned commit, and saves only a change', () => {
      service.contents = [published('PUBLIC')];

      const element = host();

      expect(service.previewRepository).toHaveBeenCalledWith(
        'c1',
        `https://github.com/utn/tp/tree/${COMMIT}`,
        undefined,
      );
      expect(element.textContent).toContain('2 de 3 archivos elegidos');
      expect(page.canSave()).toBe(false);

      page.selectAll();
      page.save();

      expect(service.updateRepositorySelection).toHaveBeenCalledWith(
        'k1',
        { includePaths: [], excludePaths: [] },
        undefined,
      );
    });

    it('asks for the token again before reading a private one', () => {
      service.contents = [published('PRIVATE')];
      host();
      expect(service.previewRepository).not.toHaveBeenCalled();

      page.loadPreview();
      expect(page.tokenError()).toContain('privado');
      expect(service.previewRepository).not.toHaveBeenCalled();

      page.token.set(TOKEN);
      page.loadPreview();
      expect(service.previewRepository).toHaveBeenCalledWith(
        'c1',
        `https://github.com/utn/tp/tree/${COMMIT}`,
        TOKEN,
      );
    });
  });
});
