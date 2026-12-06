import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Observable, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import type { CourseContent } from '../../../courses/data-access/course-content.models';
import { CourseContentService } from '../../../courses/data-access/course-content.service';
import { CourseHtmlPageService } from '../../../courses/data-access/course-html-page.service';
import type { Activity, Section } from '../../data-access/roadmap/roadmap.models';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { ResourceWizardHostComponent } from './resource-wizard-host.component';
import type { BatchItemSubmission } from './resource-wizard.batch';
import { ResourceWizardComponent } from './resource-wizard.component';
import {
  draftOfTarget,
  type ResourceEditTarget,
  type ResourceEditSeed,
} from './resource-wizard.edit';
import { emptyAvailability, emptyRequirement, type ResourceDraft } from './resource-wizard.state';

const UNIT_ID = 'unit-1';
const CONTENT_ID = 'content-1';
const NODE_ID = 'node-1';

const node: Activity = {
  id: NODE_ID,
  name: 'Guía de SQL',
  type: 'theory',
  isMandatory: true,
  contentId: CONTENT_ID,
} as Activity;

const unit: Section = {
  id: UNIT_ID,
  name: 'Unidad 1',
  xpThreshold: 0,
  order: 1,
  activities: [node],
};

/** The resource as Courses holds it: its title, its description and its revision. */
function savedContent(overrides: Partial<CourseContent> = {}): CourseContent {
  return {
    id: CONTENT_ID,
    title: 'Guía de SQL',
    description: 'Para repasar',
    rowVersion: 3,
    ...overrides,
  } as CourseContent;
}

/** The unit list hands the wizard the resource as the row shows it, with its node. */
function target(overrides: Partial<ResourceEditTarget> = {}): ResourceEditTarget {
  return {
    rowKey: `node:${NODE_ID}`,
    contentId: CONTENT_ID,
    kind: 'link',
    title: 'Guía de SQL',
    description: '',
    url: 'https://example.com/sql',
    textFormat: 'markdown',
    node,
    availability: emptyAvailability(),
    requirement: { kind: 'order', picked: [] },
    ...overrides,
  };
}

/** The wizard hands over the one resource of an edit, with what the teacher left in the editor. */
function editedItem(draft: Partial<ResourceDraft>): BatchItemSubmission {
  return {
    id: 1,
    draft: {
      ...draftOfTarget(target(), ''),
      title: 'Guía de SQL',
      description: 'Para repasar',
      linkUrl: 'https://example.com/sql',
      ...draft,
    },
    availability: emptyAvailability(),
    requirement: emptyRequirement(),
    file: null,
  };
}

interface EditHandle {
  onSubmitted(items: readonly BatchItemSubmission[]): void;
  editSeed: () => ResourceEditSeed | null;
  errorMessage: () => string;
}

describe('ResourceWizardHostComponent in edit mode', () => {
  let getContent: ReturnType<typeof vi.fn>;
  let updateContent: ReturnType<typeof vi.fn>;
  let replaceExternal: ReturnType<typeof vi.fn>;
  let saveNodeEdit: ReturnType<typeof vi.fn>;

  beforeEach(async () => {
    getContent = vi.fn((): Observable<CourseContent> => of(savedContent()));
    updateContent = vi.fn((): Observable<CourseContent> => of(savedContent({ rowVersion: 4 })));
    replaceExternal = vi.fn((): Observable<CourseContent> => of(savedContent()));
    // The store answers as the roadmap does: the node is saved and the callback runs at once.
    saveNodeEdit = vi.fn(
      (_sectionId: string, _current: unknown, _dto: unknown, _changes: unknown, ok: () => void) =>
        ok(),
    );

    const store = {
      sections: signal([unit]),
      sectionById: (id: string): Section | undefined => (id === UNIT_ID ? unit : undefined),
      courseCohortId: (): string => 'cohort-1',
      saveNodeEdit,
      failureMessage: (error: unknown, fallback: string): string =>
        error instanceof Error ? error.message : fallback,
    };

    await TestBed.configureTestingModule({
      imports: [ResourceWizardHostComponent],
      providers: [
        provideFakeI18n(),
        { provide: RoadmapStore, useValue: store },
        {
          provide: CourseContentService,
          useValue: { getContent, updateContent, replaceExternal, deleteContent: vi.fn() },
        },
        { provide: CourseHtmlPageService, useValue: { source: vi.fn(() => of('')) } },
        { provide: ToastService, useValue: { show: vi.fn() } },
      ],
    }).compileComponents();
  });

  afterEach(() => vi.restoreAllMocks());

  function create(editTarget: ResourceEditTarget): ComponentFixture<ResourceWizardHostComponent> {
    const fixture = TestBed.createComponent(ResourceWizardHostComponent);
    fixture.componentRef.setInput('unitId', UNIT_ID);
    fixture.componentRef.setInput('edit', editTarget);
    fixture.detectChanges();
    return fixture;
  }

  function handle(fixture: ComponentFixture<ResourceWizardHostComponent>): EditHandle {
    return fixture.componentInstance as unknown as EditHandle;
  }

  it('opens with the title and the description Courses holds, not the ones the list had', () => {
    const fixture = create(target({ title: 'Título viejo', description: '' }));

    expect(getContent).toHaveBeenCalledWith(CONTENT_ID);
    const seed = handle(fixture).editSeed();
    expect(seed?.originalTitle).toBe('Guía de SQL');
    expect(seed?.draft).toMatchObject({
      kind: 'link',
      title: 'Guía de SQL',
      description: 'Para repasar',
      linkUrl: 'https://example.com/sql',
    });
  });

  it('gives the content step the whole width when editing, as there is no list of resources', () => {
    const fixture = create(target());
    fixture.detectChanges();
    const grid = (fixture.nativeElement as HTMLElement).querySelector('.content-grid');
    expect(grid?.classList).toContain('single');
    expect((fixture.nativeElement as HTMLElement).querySelector('.resource-list')).toBeNull();
  });
  describe('material the AI tutor could not use', () => {
    const noticeOf = (fixture: ComponentFixture<ResourceWizardHostComponent>): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector('app-content-indexing-notice');

    it('says why above the fields, so the replacement fixes it', () => {
      const fixture = create({
        ...target(),
        indexingNotice: {
          reasonKey: 'roadmapNodes.indexing.reason.invalidFile',
          action: 'reupload',
        },
      });
      fixture.detectChanges();
      expect(noticeOf(fixture)).not.toBeNull();
    });

    it('says nothing when the material has no notice', () => {
      const fixture = create(target());
      fixture.detectChanges();
      expect(noticeOf(fixture)).toBeNull();
    });
  });

  it('sends only the title that changed, with the revision it read, and renames the node too', () => {
    const fixture = create(target());
    const finished = vi.fn();
    fixture.componentInstance.finished.subscribe(finished);

    handle(fixture).onSubmitted([editedItem({ title: 'Guía avanzada de SQL' })]);

    expect(updateContent).toHaveBeenCalledTimes(1);
    expect(updateContent).toHaveBeenCalledWith(CONTENT_ID, { title: 'Guía avanzada de SQL' }, 3);
    expect(replaceExternal).not.toHaveBeenCalled();
    expect(saveNodeEdit).toHaveBeenCalledWith(
      UNIT_ID,
      node,
      expect.objectContaining({ name: 'Guía avanzada de SQL' }),
      {},
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
    expect(finished).toHaveBeenCalledTimes(1);
  });

  it('saves nothing at all when the teacher changed nothing', () => {
    const fixture = create(target());
    const finished = vi.fn();
    fixture.componentInstance.finished.subscribe(finished);

    handle(fixture).onSubmitted([editedItem({})]);

    expect(updateContent).not.toHaveBeenCalled();
    expect(replaceExternal).not.toHaveBeenCalled();
    expect(saveNodeEdit).not.toHaveBeenCalled();
    expect(finished).toHaveBeenCalledTimes(1);
  });

  it('keeps the wizard open with the typed text when someone saved first (409)', () => {
    updateContent.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 409, statusText: 'Conflict' })),
    );
    const fixture = create(target());
    const finished = vi.fn();
    fixture.componentInstance.finished.subscribe(finished);

    handle(fixture).onSubmitted([editedItem({ title: 'Otro título' })]);

    expect(finished).not.toHaveBeenCalled();
    expect(handle(fixture).errorMessage()).not.toBe('');
    expect(saveNodeEdit).not.toHaveBeenCalled();
  });

  it('says the name is taken, not that someone saved first, when the roadmap refuses a repeated name', () => {
    saveNodeEdit.mockImplementationOnce(
      (
        _sectionId: string,
        _current: unknown,
        _dto: unknown,
        _changes: unknown,
        _ok: () => void,
        error: (cause: unknown) => void,
      ) =>
        error(
          Object.assign(new Error('Ya existe un elemento con ese nombre'), {
            status: 409,
            backendCode: 'ROADMAP_NODE_DUPLICATE_NAME',
          }),
        ),
    );
    const fixture = create(target());
    fixture.detectChanges();

    handle(fixture).onSubmitted([editedItem({ title: 'Guía repetida' })]);
    fixture.detectChanges();

    // Told once, under the title: the footer does not repeat it.
    expect(handle(fixture).errorMessage()).toBe('');
    const wizard = fixture.debugElement.query(By.directive(ResourceWizardComponent))
      .componentInstance as ResourceWizardComponent;
    expect(wizard.state.serverError()).toEqual({
      field: 'title',
      message: 'resourceWizard.errors.titleDuplicate',
    });
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text.split('resourceWizard.errors.titleDuplicate')).toHaveLength(2);

    // A new title clears it, so nothing is left saying the name is taken.
    wizard.state.patch({ title: 'Guía sin repetir' });
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
      'resourceWizard.errors.titleDuplicate',
    );
  });

  it('keeps the wizard open with the typed text when someone saved first (412)', () => {
    updateContent.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 412, statusText: 'Precondition Failed' })),
    );
    const fixture = create(target());
    const finished = vi.fn();
    fixture.componentInstance.finished.subscribe(finished);

    handle(fixture).onSubmitted([editedItem({ title: 'Otro título' })]);

    expect(finished).not.toHaveBeenCalled();
    expect(handle(fixture).errorMessage()).not.toBe('');
    expect(saveNodeEdit).not.toHaveBeenCalled();
  });

  it('asks the parent to delete the resource from the «Eliminar recurso» button', () => {
    const fixture = create(target());
    const deleted = vi.fn();
    fixture.componentInstance.deleteRequested.subscribe(deleted);
    fixture.detectChanges();

    const buttons = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('generic-button'),
    );
    const remove = buttons.find(button =>
      /Eliminar recurso|resourceWizard\.edit\.delete/.test(button.textContent ?? ''),
    );
    if (!remove) throw new Error('no delete button in edit mode');
    remove.click();

    expect(deleted).toHaveBeenCalledTimes(1);
  });
});
