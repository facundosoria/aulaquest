import { signal } from '@angular/core';
import { ComponentFixture, ComponentFixtureAutoDetect, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { RoadmapDataPort } from '../../data-access/roadmap/roadmap-data.port';
import { ChallengesService } from '../../../challenges/data-access/challenges.service';
import { CoursesService } from '../../../courses/data-access/courses.service';
import { describe, expect, it, vi } from 'vitest';

import { GenericDateTimeField, GenericSegmented } from '@2026-p4-fe/ui';
import es from '../../../../../assets/i18n/es.json';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import type { CourseContent } from '../../../courses/data-access/course-content.models';
import { CourseContentService } from '../../../courses/data-access/course-content.service';
import { CourseHtmlPageService } from '../../../courses/data-access/course-html-page.service';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { SectionsService } from '../../../courses/data-access/sections.service';
import { RepositorySelectionPageComponent } from '../../../courses/pages/repository-selection-page/repository-selection-page.component';
import type {
  ChallengePoolCatalog,
  MotorChallengeDefaults,
} from '../../data-access/challenge-pool/challenge-pool.models';
import {
  AiCorrectorRubricService,
  type CorrectorRubricStatus,
} from '../../data-access/ai-corrector/ai-corrector-rubric.service';
import {
  ITEM_EFFECTS,
  type ItemEffect,
  type MaterialChoices,
} from '../../data-access/roadmap/roadmap.models';
import { AllowedItemsPickerComponent } from '../allowed-items-picker/allowed-items-picker.component';
import { dateTimeFieldValue } from './editor-mappers';
import {
  EntityEditorDialogComponent,
  type EditorResult,
  type NodeEditorTab,
} from './entity-editor-dialog.component';

const READY: MaterialChoices = {
  status: 'ready',
  materials: [
    { contentId: 'mat-1', title: 'Guía de lectura' },
    { contentId: 'mat-2', title: 'Apunte teórico' },
  ],
};

/** Rubric status the dialog reads; each test sets what its linked challenge answers. */
let rubricStatus: CorrectorRubricStatus = 'ready';
const rubricService = { hasRubric: vi.fn(() => of(rubricStatus)) };
const RUBRIC_PROVIDER = { provide: AiCorrectorRubricService, useValue: rubricService };

beforeEach(() => {
  rubricStatus = 'ready';
  rubricService.hasRubric.mockClear();
});

const CHALLENGE_POOL: ChallengePoolCatalog = {
  PRACTICAL: {
    status: 'ready',
    challenges: [
      {
        challengeId: '11111111-1111-1111-1111-111111111111',
        type: 'PRACTICAL',
        title: 'Práctica de punteros',
        difficulty: 'MEDIUM',
        authorId: 'author-1',
      },
    ],
  },
  THEORETICAL: {
    status: 'ready',
    challenges: [
      {
        challengeId: '22222222-2222-2222-2222-222222222222',
        type: 'THEORETICAL',
        title: 'Quiz de memoria',
        difficulty: 'BASIC',
        authorId: 'author-1',
      },
    ],
  },
};

const PUBLISHED_CONTENT = { id: 'content-1', title: 'Lectura propia' } as CourseContent;
const publishContent = vi.fn(() => of(PUBLISHED_CONTENT));
const publishHtml = vi.fn(() => of(PUBLISHED_CONTENT));
const replaceHtml = vi.fn(() =>
  of({ content: PUBLISHED_CONTENT, relinkedNodes: 1, previousRemoved: true }),
);
const replaceFile = vi.fn(() => of(PUBLISHED_CONTENT));
const PUBLISHED_EXTERNAL_CONTENT = {
  id: 'replacement-link-1',
  title: 'Enlace actualizado',
  type: 'LINK',
  externalUrl: 'https://example.com/guide-v2',
} as CourseContent;
const replaceExternal = vi.fn(() => of(PUBLISHED_EXTERNAL_CONTENT));
const sourceHtml = vi.fn(() => of('<p>Contenido existente</p>'));
const deleteContent = vi.fn(() => of(undefined));

describe('EntityEditorDialogComponent — material of a reading node (T-04.3)', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  /** Renders the dialog for a reading node and waits for the initial values to be applied. */
  async function open(materials: MaterialChoices, initialContentId?: string): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('initialTitle', 'Lectura 1');
    fixture.componentRef.setInput('initialNodeType', 'theory');
    fixture.componentRef.setInput('materials', materials);
    fixture.componentRef.setInput('initialContentId', initialContentId);
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function saved(): EditorResult {
    let result: EditorResult | undefined;
    component.saveResult.subscribe(r => (result = r));
    component.save();
    if (!result) throw new Error('The dialog did not emit a result');
    return result;
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  beforeEach(() => {
    publishContent.mockClear();
    publishHtml.mockClear();
    replaceHtml.mockClear();
    replaceFile.mockClear();
    sourceHtml.mockClear();
    deleteContent.mockClear();
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [
        provideSpanishI18n(),
        RUBRIC_PROVIDER,
        {
          provide: CourseContentService,
          useValue: { publish: publishContent, replaceFile, deleteContent },
        },
        {
          provide: CourseHtmlPageService,
          useValue: { publish: publishHtml, replace: replaceHtml, source: sourceHtml },
        },
      ],
    });
  });

  it('publishes Markdown from an OWN unit without a Courses section', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    fixture.componentRef.setInput('courseSectionId', '');
    fixture.componentRef.setInput('initialNodeType', 'theory');
    await fixture.whenStable();

    component.title.set('Lectura propia');
    component.setMaterialSource('html');
    component.setRichContentFormat('markdown');
    component.setRichContentSource('# Contenido propio');
    fixture.detectChanges();

    expect(component.htmlCanSave()).toBe(true);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-button[disabled]'),
    ).toBeNull();
    component.saveHtmlEditor();

    // Nothing is published yet: the page waits for the node.
    expect(publishContent).not.toHaveBeenCalled();
    expect(component.pendingResource()).not.toBeNull();
    component.commitPendingResource().subscribe();

    expect(publishContent).toHaveBeenCalledWith(
      'cohort-1',
      expect.objectContaining({ type: 'FILE', title: 'Lectura propia' }),
      undefined,
    );
  });

  it('publishes HTML from an OWN unit without a Courses section', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    fixture.componentRef.setInput('courseSectionId', '');
    fixture.componentRef.setInput('initialNodeType', 'theory');
    await fixture.whenStable();

    component.title.set('Lectura propia');
    component.setMaterialSource('html');
    component.setRichContentSource('<p>Contenido propio</p>');
    fixture.detectChanges();

    expect(component.htmlCanSave()).toBe(true);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-button[disabled]'),
    ).toBeNull();
    component.saveHtmlEditor();

    expect(publishHtml).not.toHaveBeenCalled();
    component.commitPendingResource().subscribe();

    expect(publishHtml).toHaveBeenCalledWith(
      'cohort-1',
      undefined,
      'Lectura propia',
      '<p>Contenido propio</p>',
    );
  });

  it('replaces an existing material with a new HTML page without attempting to load the old material as rich content', async () => {
    await open(READY, 'mat-1');
    fixture.componentRef.setInput('canAddResource', true);

    component.setMaterialSource('html');
    fixture.detectChanges();

    expect(component.htmlEditorOpen()).toBe(true);
    expect(sourceHtml).not.toHaveBeenCalled();
    expect(component.htmlSaveError()).toBe('');

    component.setRichContentSource('<p>Nueva página</p>');
    fixture.detectChanges();

    component.saveHtmlEditor();

    // The old page stays until the node is saved with the new one.
    expect(publishHtml).not.toHaveBeenCalled();
    expect(deleteContent).not.toHaveBeenCalled();
    expect(component.htmlEditorOpen()).toBe(false);
    expect(component.contentId()).toBe('mat-1');
    component.commitPendingResource().subscribe();

    expect(publishHtml).toHaveBeenCalledWith(
      'cohort-1',
      undefined,
      'Lectura 1',
      '<p>Nueva página</p>',
    );
    expect(replaceHtml).not.toHaveBeenCalled();
    expect(deleteContent).toHaveBeenCalledWith('mat-1', { quiet: true });
    expect(component.contentId()).toBe('content-1');
  });

  it('edits an existing rich content page in place without deleting anything', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('initialTitle', 'Lectura rica');
    fixture.componentRef.setInput('initialNodeType', 'theory');
    fixture.componentRef.setInput('materials', READY);
    fixture.componentRef.setInput('initialContentId', 'rich-1');
    fixture.componentRef.setInput('openRichContentFormat', 'html');
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    await fixture.whenStable();
    fixture.detectChanges();

    expect(component.htmlEditorOpen()).toBe(true);
    expect(sourceHtml).toHaveBeenCalledWith('rich-1');

    component.setRichContentSource('<p>Contenido modificado</p>');
    fixture.detectChanges();

    component.saveHtmlEditor();

    expect(replaceHtml).toHaveBeenCalledWith(
      'cohort-1',
      undefined,
      'rich-1',
      'Lectura rica',
      '<p>Contenido modificado</p>',
    );
    expect(publishHtml).not.toHaveBeenCalled();
    expect(deleteContent).not.toHaveBeenCalled();
    expect(component.htmlEditorOpen()).toBe(false);
  });

  it('keeps reading names editable with node-name help', async () => {
    await open(READY);
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('app-help-hint')).not.toBeNull();
    const titleInput = host.querySelector<HTMLInputElement>('generic-input input');
    expect(titleInput?.disabled).toBe(false);
  });

  it('keeps an existing material linked without rendering the removed picker', async () => {
    await open(READY, 'mat-2');

    expect(component.materialOptions().map(option => option.label)).toEqual([
      'Guía de lectura',
      'Apunte teórico',
    ]);
    expect(component.contentId()).toBe('mat-2');
    expect(text()).not.toContain('Material de la unidad');
  });

  it('shows the one resource of a node without the source cards, with a replace action', async () => {
    await open(READY, 'mat-1');
    fixture.componentRef.setInput('canAddResource', true);
    component.publishedResources.set([{ id: 'mat-1', title: 'Guía de lectura' }]);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('generic-option-cards')).toBeNull();
    expect(root.textContent).toContain(es.entityEditor.resourceOfNodeTitle);
    expect(root.textContent).toContain(es.entityEditor.replaceResource);
  });

  it('asks before replacing the resource and shows the source cards only after the teacher confirms', async () => {
    await open(READY, 'mat-1');
    fixture.componentRef.setInput('canAddResource', true);
    component.publishedResources.set([{ id: 'mat-1', title: 'Guía de lectura' }]);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const replaceButton = Array.from(root.querySelectorAll<HTMLElement>('generic-button')).find(
      button => button.textContent?.includes(es.entityEditor.replaceResource),
    );
    if (!replaceButton) throw new Error('The replace action was not rendered');
    replaceButton.click();
    fixture.detectChanges();

    expect(component.replaceConfirmOpen()).toBe(true);
    expect(root.querySelector('generic-option-cards')).toBeNull();

    component.confirmReplaceResource();
    fixture.detectChanges();

    expect(root.querySelector('generic-option-cards')).not.toBeNull();
    expect(root.textContent).toContain(es.entityEditor.replaceChoiceHint);
  });

  it('shows the source cards without a replace action when the node has no resource yet', async () => {
    await open(READY);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('generic-option-cards')).not.toBeNull();
    expect(root.textContent).toContain(es.entityEditor.chooseNodeResourceTitle);
    expect(root.textContent).not.toContain(es.entityEditor.replaceResource);
  });

  it('has no AI switch on an activity or resource: it is only for challenges', async () => {
    await open(READY, 'mat-1');
    component.activeTab.set('availability');
    fixture.detectChanges();

    expect(text()).not.toContain(es.entityEditor.usesAi);
  });

  it('saves the chosen material', async () => {
    await open(READY);

    component.contentId.set('mat-1');

    expect(saved().contentId).toBe('mat-1');
  });

  it('does not save a reading left without material', async () => {
    await open(READY, 'mat-1');

    component.contentId.set('');
    fixture.detectChanges();

    expect(component.canSave()).toBe(false);
    expect(text()).not.toContain(es.entityEditor.materialRequired);
  });

  it('does not create a new reading while the unit files cannot be listed', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('initialTitle', 'Lectura nueva');
    fixture.componentRef.setInput('initialNodeType', 'theory');
    fixture.componentRef.setInput('materials', { status: 'unmatched', materials: [] });
    await fixture.whenStable();

    expect(component.canSave()).toBe(false);
  });

  it('keeps the resource source cards available when a new subsection has no material cache yet', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('initialNodeType', 'theory');
    fixture.componentRef.setInput('materials', { status: 'unmatched', materials: [] });
    await fixture.whenStable();
    fixture.detectChanges();

    expect(component.offerResourceChoice()).toBe(true);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Archivo');
  });

  it('accepts a new reading of a course link, which travels as its URL', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('initialTitle', 'Video del tema');
    fixture.componentRef.setInput('initialNodeType', 'theory');
    fixture.componentRef.setInput('initialUrl', 'https://example.com/video');
    fixture.componentRef.setInput('materials', READY);
    await fixture.whenStable();

    expect(component.canSave()).toBe(true);
  });

  it('keeps a linked material Courses no longer lists, flagged as unavailable', async () => {
    await open(READY, 'mat-gone');

    expect(component.materialOptions().at(-1)).toEqual({
      value: 'mat-gone',
      label: 'Material no disponible en Materias',
    });
    expect(saved().contentId).toBe('mat-gone');
  });

  it('explains that the unit has no files when Courses lists none', async () => {
    await open({ status: 'ready', materials: [] });

    expect(component.materialHint()).toContain('no tiene archivos en Materias');
  });

  it('keeps the linked material when the list could not be loaded', async () => {
    await open({ status: 'error', materials: [] }, 'mat-1');

    expect(text()).not.toContain('No se pudieron cargar los materiales');
    expect(saved().contentId).toBe('mat-1');
  });

  it('tells the teacher when the unit has no section in Courses', async () => {
    await open({ status: 'unmatched', materials: [] });

    expect(text()).not.toContain('Unidad sin sección en Materias');
    expect(saved().contentId).toBeUndefined();
  });

  it('still offers creating a cohort material when the OWN unit has no Courses section', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('allowHtmlPage', false);
    fixture.componentRef.setInput('initialNodeType', 'theory');
    fixture.componentRef.setInput('materials', { status: 'unmatched', materials: [] });
    await fixture.whenStable();
    fixture.detectChanges();

    expect(component.offerResourceChoice()).toBe(true);
    expect(component.materialSourceOptions().map(option => option.value)).toEqual([
      'new',
      'link',
      'video',
    ]);
  });

  it('does not offer a material for a challenge node', async () => {
    await open(READY);

    component.nodeType.set('practical-challenge');
    fixture.detectChanges();

    expect(text()).not.toContain('Material de la unidad');
  });

  it('offers writing HTML code for a new reading, and leaves carrying what was typed', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('initialTitle', 'Lectura nueva');
    fixture.componentRef.setInput('initialNodeType', 'theory');
    fixture.componentRef.setInput('materials', READY);
    await fixture.whenStable();
    fixture.detectChanges();

    expect(component.materialSourceOptions().map(option => option.title)).toEqual([
      'Archivo',
      'Enlace',
      'Video externo',
      'Texto o Markdown',
    ]);
    const linkOption = component.materialSourceOptions().find(option => option.value === 'link');
    const videoOption = component.materialSourceOptions().find(option => option.value === 'video');
    expect(linkOption?.description).toContain('que no sea de YouTube');
    expect(videoOption?.description).toContain('Enlace de YouTube');
    const picker = (fixture.nativeElement as HTMLElement).querySelector('generic-option-cards');
    expect(picker?.textContent).toContain('Archivo');
    expect(picker?.textContent).toContain('Texto o Markdown');
    expect(picker?.textContent).toContain(
      'PDF, presentación, documento o imagen que se sube al curso.',
    );
    const helpActions = (fixture.nativeElement as HTMLElement).querySelectorAll('generic-popover');
    expect(helpActions.length).toBe(1);
    component.title.set('Lectura de prueba');
    component.setMaterialSource('html');

    expect(component.htmlEditorOpen()).toBe(true);
    expect(component.richContentFormat()).toBe('html');
  });

  it('disables every content source until the reading has a title', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('initialNodeType', 'theory');
    await fixture.whenStable();
    fixture.detectChanges();

    expect(component.materialSourceOptions().every(option => option.disabled)).toBe(true);
    expect(component.materialSourceOptions()[0]?.disabledReason).toBeUndefined();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Escribí un título antes de cargar o crear el contenido.',
    );

    component.title.set('Lectura de prueba');
    fixture.detectChanges();

    expect(component.materialSourceOptions().every(option => !option.disabled)).toBe(true);
  });

  it('lets the teacher choose Markdown for pasted rich content', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('initialNodeType', 'theory');
    await fixture.whenStable();

    component.title.set('Lectura de prueba');
    component.setMaterialSource('html');
    component.setRichContentFormat('markdown');
    fixture.detectChanges();

    expect(component.richContentFormat()).toBe('markdown');
    expect(component.richContentFormatOptions().map(option => option.value)).toEqual([
      'html',
      'markdown',
    ]);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-segmented'),
    ).not.toBeNull();
  });

  it('renders the current HTML or Markdown source in the preview tab before publishing', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('initialNodeType', 'theory');
    await fixture.whenStable();

    component.title.set('Lectura de prueba');
    component.setMaterialSource('html');
    component.setRichContentSource('<h2>HTML de prueba</h2>');
    component.richContentEditorTab.set('preview');
    fixture.detectChanges();

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-html-page-frame'),
    ).not.toBeNull();
    expect(component.htmlPreviewDocument()).toContain('<h2>HTML de prueba</h2>');

    component.setRichContentFormat('markdown');
    component.confirmFormatSwitch();
    component.setRichContentSource('# Markdown de prueba');
    fixture.detectChanges();

    expect(
      (fixture.nativeElement as HTMLElement).querySelector(
        'app-content-preview .viewer-markdown h2',
      ),
    ).not.toBeNull();
  });

  it('keeps HTML and Markdown drafts separate when the selected format changes', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('initialNodeType', 'theory');
    await fixture.whenStable();

    component.title.set('Lectura de prueba');
    component.setMaterialSource('html');
    component.setRichContentSource('<h2>Solo HTML</h2>');
    component.setRichContentFormat('markdown');
    component.confirmFormatSwitch();

    expect(component.richContentSource()).toBe('');
    component.setRichContentSource('# Solo Markdown');
    component.setRichContentFormat('html');

    expect(component.richContentSource()).toBe('<h2>Solo HTML</h2>');
    expect(component.richContentSources()).toEqual({
      html: '<h2>Solo HTML</h2>',
      markdown: '# Solo Markdown',
    });
  });

  it('asks before going back or cancelling after the teacher writes code', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('initialNodeType', 'theory');
    await fixture.whenStable();

    component.title.set('Lectura de prueba');
    component.setMaterialSource('html');
    component.setRichContentSource('<h2>Cambio sin guardar</h2>');
    let cancelled = false;
    component.cancelled.subscribe(() => (cancelled = true));

    component.requestCloseHtmlEditor();

    expect(component.htmlEditorOpen()).toBe(true);
    expect(component.richContentLeaveConfirmationOpen()).toBe(true);

    component.keepEditingRichContent();
    component.requestCancel();

    expect(cancelled).toBe(false);
    expect(component.htmlEditorOpen()).toBe(true);
    expect(component.richContentLeaveConfirmationOpen()).toBe(true);

    component.confirmDiscardRichContent();

    expect(cancelled).toBe(true);
    expect(component.richContentSource()).toBe('');
  });

  it('goes back without confirmation when the rich content was not changed', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('initialNodeType', 'theory');
    await fixture.whenStable();

    component.title.set('Lectura de prueba');
    component.setMaterialSource('html');
    component.requestCloseHtmlEditor();

    expect(component.htmlEditorOpen()).toBe(false);
    expect(component.richContentLeaveConfirmationOpen()).toBe(false);
  });

  it('does not offer the removed unit material source', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('initialNodeType', 'theory');
    fixture.componentRef.setInput('materials', READY);
    await fixture.whenStable();
    fixture.detectChanges();

    expect(component.materialSourceOptions().map(option => option.value)).toEqual([
      'new',
      'link',
      'video',
      'html',
    ]);
    expect(text()).not.toContain(es.entityEditor.materialPlaceholder);
    expect(text()).not.toContain(es.entityEditor.missingResourceTitle);
  });

  it('opens the inline upload modal without leaving the drawer', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('initialNodeType', 'theory');
    await fixture.whenStable();

    component.title.set('Lectura de prueba');
    component.setMaterialSource('new');
    fixture.detectChanges();

    expect(component.uploadModalOpen()).toBe(true);
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-modal')).not.toBeNull();
  });

  it('allows choosing a material type when editing an existing node with content', async () => {
    await open(READY);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('initialNodeType', 'theory');
    component.contentId.set('uploaded-content');

    component.title.set('Lectura de prueba');
    expect(component.offerResourceChoice()).toBe(true);
    expect(component.materialSourceOptions().every(option => !option.disabled)).toBe(true);

    component.setMaterialSource('new');
    fixture.detectChanges();

    expect(component.uploadModalOpen()).toBe(true);
    expect(component.materialSource()).toBe('new');
  });

  it('clears the upload-card selection when its modal closes so it can be opened again', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('initialNodeType', 'theory');
    await fixture.whenStable();

    component.title.set('Lectura de prueba');
    component.setMaterialSource('new');
    component.closeUploadModal();

    expect(component.materialSource()).toBeUndefined();
    component.setMaterialSource('new');
    expect(component.uploadModalOpen()).toBe(true);
  });

  it('clears the upload card after cancelling so the same card can open the modal again', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('initialNodeType', 'theory');
    await fixture.whenStable();

    component.title.set('Lectura de prueba');
    fixture.detectChanges();
    const uploadCard = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'generic-option-cards input[value="new"]',
    );
    if (!uploadCard) throw new Error('The upload source card was not rendered');

    uploadCard.checked = true;
    uploadCard.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    expect(component.uploadModalOpen()).toBe(true);
    expect(component.materialSource()).toBe('new');

    component.closeUploadModal();
    fixture.detectChanges();

    expect(component.materialSource()).toBeUndefined();
    expect(uploadCard.checked).toBe(false);

    uploadCard.checked = true;
    uploadCard.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    expect(component.uploadModalOpen()).toBe(true);
  });

  it('keeps a typed title or derives one from the selected file', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    await fixture.whenStable();

    component.selectUploadFiles([new File(['pdf'], 'guia.pdf', { type: 'application/pdf' })]);
    expect(component.title()).toBe('guia.pdf');

    component.title.set('Guía de la unidad');
    component.selectUploadFiles([new File(['md'], 'notas.md', { type: 'text/markdown' })]);
    expect(component.title()).toBe('Guía de la unidad');
  });

  it('allows dropping a file into the upload modal dropzone', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    await fixture.whenStable();

    component.openUploadModal();
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const dropzone = host.querySelector('.dropzone');
    expect(dropzone).not.toBeNull();

    const file = new File(['content'], 'archivo.pdf', { type: 'application/pdf' });
    const dropEvent = {
      preventDefault: vi.fn(),
      stopPropagation: vi.fn(),
      dataTransfer: { files: [file] },
    } as unknown as DragEvent;
    component.onUploadDrop(dropEvent);
    fixture.detectChanges();

    expect(component.selectedUploadFiles()).toEqual([file]);
  });

  it('rejects invalid dropped file and sets upload error in entity editor', () => {
    const invalidFile = new File(['binary'], 'virus.exe', { type: 'application/x-msdownload' });
    const dropEvent = {
      preventDefault: vi.fn(),
      stopPropagation: vi.fn(),
      dataTransfer: { files: [invalidFile] },
    } as unknown as DragEvent;
    component.onUploadDrop(dropEvent);
    fixture.detectChanges();

    expect(component.selectedUploadFiles()).toEqual([]);
    expect(component.uploadError()).toBeTruthy();
  });

  it('clears upload error when closing upload modal', () => {
    component.uploadError.set('Error de archivo');
    component.closeUploadModal();
    expect(component.uploadError()).toBe('');
  });

  it('opens the external resource modal for links and videos', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('initialNodeType', 'theory');
    await fixture.whenStable();

    component.title.set('Lectura de prueba');
    component.setMaterialSource('video');
    fixture.detectChanges();

    expect(component.externalModalOpen()).toBe(true);
    expect(component.externalResourceType()).toBe('VIDEO_EXTERNAL');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Video externo');
  });

  it('keeps only the published resource id when saving an external video node', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    fixture.componentRef.setInput('initialNodeType', 'theory');
    await fixture.whenStable();

    component.title.set('Video de la clase');
    component.setMaterialSource('video');
    component.externalUrl.set('https://www.youtube.com/watch?v=abc12345678');
    component.submitExternalResource();

    const result = saved();
    expect(result.contentId).toBe(PUBLISHED_CONTENT.id);
    expect(result.url).toBe('');
  });

  it('does not offer HTML pages when creating a cohort-level material without a Courses section', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('allowHtmlPage', false);
    fixture.componentRef.setInput('initialNodeType', 'theory');
    fixture.componentRef.setInput('materials', READY);
    await fixture.whenStable();
    fixture.detectChanges();

    expect(component.materialSourceOptions().map(option => option.value)).toEqual([
      'new',
      'link',
      'video',
    ]);
  });

  it('marks the material as missing after a first attempt, even if its field was never left', async () => {
    await open(READY);
    component.contentId.set('');
    expect(component.materialError()).toBe('');

    component.save();

    expect(component.canSave()).toBe(false);
    expect(component.materialError()).toBe(es.entityEditor.materialRequired);
  });
});

describe('EntityEditorDialogComponent — zombie biome of a section', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  async function openSection(initialBiome?: 'zombie'): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'section');
    fixture.componentRef.setInput('initialTitle', 'Unidad 1');
    if (initialBiome) fixture.componentRef.setInput('initialBiome', initialBiome);
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function saved(): EditorResult {
    let result: EditorResult | undefined;
    component.saveResult.subscribe(r => (result = r));
    component.save();
    if (!result) throw new Error('The dialog did not emit a result');
    return result;
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
  });

  it('offers the zombie biome next to the others', async () => {
    await openSection();

    const zombie = component.biomeOptions().find(o => o.value === 'zombie');
    expect(zombie).toBeDefined();
    expect(zombie?.label).toContain('Zombie');
  });

  it('selects the zombie biome when the section already has it', async () => {
    await openSection('zombie');

    expect(component.biome()).toBe('zombie');
  });

  it('picks the zombie biome from the selector and saves it', async () => {
    await openSection();

    component.biomeValue = 'zombie';
    fixture.detectChanges();

    expect(component.biome()).toBe('zombie');
    expect(saved().biome).toBe('zombie');
  });

  it('falls back to meadow for an unknown value', async () => {
    await openSection();

    component.biomeValue = 'atlantis';

    expect(component.biome()).toBe('meadow');
  });
});

describe('EntityEditorDialogComponent — Motor challenge pool (HU-47)', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  /** Renders the dialog for a challenge node and waits for the initial values to be applied. */
  async function openChallenge(
    pool: ChallengePoolCatalog,
    nodeType: 'practical-challenge' | 'theoretical-challenge' = 'theoretical-challenge',
    initialChallengeId = '',
  ): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('initialTitle', 'Desafío 1');
    fixture.componentRef.setInput('initialNodeType', nodeType);
    fixture.componentRef.setInput('initialChallengeId', initialChallengeId);
    fixture.componentRef.setInput('challengePool', pool);
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function saved(): EditorResult {
    let result: EditorResult | undefined;
    component.saveResult.subscribe(r => (result = r));
    component.save();
    if (!result) throw new Error('The dialog did not emit a result');
    return result;
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  it('preloads the challenge title when chosen, keeps the name input enabled, and shows the hint', async () => {
    await openChallenge(CHALLENGE_POOL);
    const help = (fixture.nativeElement as HTMLElement).querySelector('app-help-hint');
    expect(help?.querySelector('button')?.getAttribute('aria-label')).toBe(
      'Ayuda: Nombre del nodo',
    );
    component.selectChallenge(CHALLENGE_POOL.THEORETICAL.challenges[0]);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(component.title()).toBe('Quiz de memoria');
    const input = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      '.name-help-row generic-input input',
    );
    expect(input?.disabled).toBe(false);
    expect(text()).toContain(es.entityEditor.linkedChallengeNameHint);
  });

  it('links the chosen challenge to its read-only page', () => {
    component = TestBed.createComponent(EntityEditorDialogComponent).componentInstance;
    component.challengeId.set('chal 1');

    expect(component.challengeViewHref()).toBe('/challenges/chal%201/view');
  });

  it('preserves the user edited name after choosing a challenge', async () => {
    await openChallenge(CHALLENGE_POOL);
    component.selectChallenge(CHALLENGE_POOL.THEORETICAL.challenges[0]);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(component.title()).toBe('Quiz de memoria');

    component.title.set('Mi nombre editado');
    fixture.detectChanges();
    await fixture.whenStable();

    expect(component.title()).toBe('Mi nombre editado');
    expect(component.canSave()).toBe(true);
  });

  it('preloads again when a different challenge is chosen', async () => {
    await openChallenge(CHALLENGE_POOL);
    component.selectChallenge(CHALLENGE_POOL.THEORETICAL.challenges[0]);
    fixture.detectChanges();
    await fixture.whenStable();

    component.title.set('Mi nombre editado');
    fixture.detectChanges();
    await fixture.whenStable();
    expect(component.title()).toBe('Mi nombre editado');

    component.selectChallenge(CHALLENGE_POOL.PRACTICAL.challenges[0]);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(component.title()).toBe('Práctica de punteros');
  });

  it('preserves a saved node name even if it differs from the challenge title', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', false);
    fixture.componentRef.setInput('initialNodeType', 'theoretical-challenge');
    fixture.componentRef.setInput('initialTitle', 'Nombre guardado personalizado');
    fixture.componentRef.setInput(
      'initialChallengeId',
      CHALLENGE_POOL.THEORETICAL.challenges[0].challengeId,
    );
    fixture.componentRef.setInput('challengePool', CHALLENGE_POOL);
    await fixture.whenStable();
    fixture.detectChanges();

    expect(component.title()).toBe('Nombre guardado personalizado');
  });

  it('preserves a customized node name when its challenge title changes in the catalog', async () => {
    await openChallenge(CHALLENGE_POOL);
    component.selectChallenge(CHALLENGE_POOL.THEORETICAL.challenges[0]);
    fixture.detectChanges();
    await fixture.whenStable();
    component.title.set('Mi nombre editado');
    fixture.componentRef.setInput('challengePool', {
      ...CHALLENGE_POOL,
      THEORETICAL: {
        ...CHALLENGE_POOL.THEORETICAL,
        challenges: [{ ...CHALLENGE_POOL.THEORETICAL.challenges[0], title: 'Título actualizado' }],
      },
    });
    fixture.detectChanges();
    await fixture.whenStable();
    expect(component.title()).toBe('Mi nombre editado');
  });

  it('preserves a custom typed name when the challenge catalog arrives after the user edited the title', async () => {
    await openChallenge({
      ...CHALLENGE_POOL,
      THEORETICAL: { status: 'loading', challenges: [] },
    });
    component.challengeId.set(CHALLENGE_POOL.THEORETICAL.challenges[0].challengeId);
    component.onTitleInput('Nombre escrito a mano');
    fixture.detectChanges();
    await fixture.whenStable();

    fixture.componentRef.setInput('challengePool', CHALLENGE_POOL);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(component.title()).toBe('Nombre escrito a mano');
  });

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
  });

  it('never shows the id of a challenge without title: the list, the selector and the hint use a neutral text', async () => {
    const id = '33333333-3333-3333-3333-333333333333';
    await openChallenge(
      {
        ...CHALLENGE_POOL,
        THEORETICAL: {
          status: 'ready',
          challenges: [{ ...CHALLENGE_POOL.THEORETICAL.challenges[0], challengeId: id, title: '' }],
        },
      },
      'theoretical-challenge',
      id,
    );

    expect(component.challengeOptions().map(option => option.label)).not.toContain(id);
    expect(component.selectedChallengeLabel()).toBe(es.challengePool.untitled);
    expect(text()).toContain(es.challengePool.untitled);
    expect(text()).not.toContain(id);
  });

  it('never shows the id of the linked challenge when the catalog does not have it', async () => {
    const id = '44444444-4444-4444-4444-444444444444';
    await openChallenge(CHALLENGE_POOL, 'theoretical-challenge', id);

    expect(component.selectedChallengeLabel()).toBe(es.challengePool.currentMissing);
    expect(text()).not.toContain(id);
  });

  it('lists the challenges of both types, ordered by type, with their type', async () => {
    await openChallenge(CHALLENGE_POOL);
    component.openChallengeSelection();
    fixture.detectChanges();

    expect(component.filteredChallenges().map(c => c.title)).toEqual([
      'Práctica de punteros',
      'Quiz de memoria',
    ]);
    expect(text()).toContain('Teórico');
    expect(text()).toContain('Práctico');
    expect(text()).not.toContain('Estado');
  });

  it('names an untitled challenge with a fixed label, never with its id', async () => {
    const id = '44444444-4444-4444-4444-444444444444';
    await openChallenge(
      {
        ...CHALLENGE_POOL,
        PRACTICAL: {
          status: 'ready',
          challenges: [
            { challengeId: id, type: 'PRACTICAL', title: '', difficulty: 'MEDIUM', authorId: 'a' },
          ],
        },
      },
      'practical-challenge',
      id,
    );

    expect(text()).toContain('Desafío sin título');
    expect(text()).not.toContain(id);
  });

  it('filters the list by type', async () => {
    await openChallenge(CHALLENGE_POOL);

    component.setChallengeTypeFilter('PRACTICAL');
    expect(component.filteredChallenges().map(c => c.title)).toEqual(['Práctica de punteros']);
    component.setChallengeTypeFilter('THEORETICAL');
    expect(component.filteredChallenges().map(c => c.title)).toEqual(['Quiz de memoria']);
  });

  it('filters the list by difficulty from the column titles', async () => {
    await openChallenge(CHALLENGE_POOL);

    component.setChallengeDifficultyFilter('BASIC');
    expect(component.filteredChallenges().map(c => c.title)).toEqual(['Quiz de memoria']);
    component.setChallengeDifficultyFilter('ALL');
    expect(component.filteredChallenges().length).toBe(2);
    component.openChallengeSelection();
    fixture.detectChanges();
    const filters = (fixture.nativeElement as HTMLElement).querySelector('.picker-panel');
    // Type and difficulty are their own selects, each named by its label.
    expect(filters?.querySelectorAll('generic-select').length).toBe(2);
    expect(filters?.textContent).toContain('Tipo de desafío');
    expect(filters?.textContent).toContain('Dificultad');
  });

  it('walks the listbox with the arrow keys and keeps a single tab stop', async () => {
    await openChallenge(CHALLENGE_POOL);
    component.openChallengeSelection();
    fixture.detectChanges();

    const options = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('[role="option"]'),
    ];
    expect(options.length).toBe(2);
    // APG: the list is one Tab away, not one stop per challenge.
    expect(options.filter(option => option.getAttribute('tabindex') === '0').length).toBe(1);

    options[0]?.focus();
    options[0]?.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    fixture.detectChanges();

    expect(document.activeElement).toBe(options[1]);
    expect(options[1]?.getAttribute('tabindex')).toBe('0');
    expect(options[0]?.getAttribute('tabindex')).toBe('-1');
  });

  it('keeps a tab stop when a filter hides the focused option', async () => {
    await openChallenge(CHALLENGE_POOL);
    component.openChallengeSelection();
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const first = root.querySelectorAll<HTMLElement>('[role="option"]')[0];
    first?.focus();
    fixture.detectChanges();
    expect(first?.getAttribute('tabindex')).toBe('0');

    // The focused challenge is not of this difficulty: it leaves the list.
    component.setChallengeDifficultyFilter('BASIC');
    fixture.detectChanges();

    const options = [...root.querySelectorAll<HTMLElement>('[role="option"]')];
    expect(options.length).toBe(1);
    expect(options[0]?.getAttribute('tabindex')).toBe('0');
  });

  it('keeps a tab stop when the search hides the focused option', async () => {
    await openChallenge(CHALLENGE_POOL);
    component.openChallengeSelection();
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    root.querySelectorAll<HTMLElement>('[role="option"]')[0]?.focus();
    fixture.detectChanges();

    component.challengeSearch.set('memoria');
    fixture.detectChanges();

    const options = [...root.querySelectorAll<HTMLElement>('[role="option"]')];
    expect(options.length).toBe(1);
    expect(options[0]?.getAttribute('tabindex')).toBe('0');
  });

  it('starts the picker again from its first result', async () => {
    await openChallenge(CHALLENGE_POOL);
    component.openChallengeSelection();
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    root.querySelectorAll<HTMLElement>('[role="option"]')[1]?.focus();
    fixture.detectChanges();

    component.cancelChallengeSelection();
    fixture.detectChanges();
    component.openChallengeSelection();
    fixture.detectChanges();

    const options = [...root.querySelectorAll<HTMLElement>('[role="option"]')];
    expect(options[0]?.getAttribute('tabindex')).toBe('0');
    expect(options[1]?.getAttribute('tabindex')).toBe('-1');
  });

  it('filters by a custom PAR-01 difficulty the cohort offers', async () => {
    await openChallenge({
      PRACTICAL: {
        status: 'ready',
        challenges: [
          {
            challengeId: 'c-1',
            type: 'PRACTICAL',
            title: 'Experta',
            difficulty: 'expert',
            authorId: 'a',
          },
          {
            challengeId: 'c-2',
            type: 'PRACTICAL',
            title: 'Media',
            difficulty: 'MEDIUM',
            authorId: 'a',
          },
        ],
      },
      THEORETICAL: { status: 'ready', challenges: [] },
    });
    fixture.componentRef.setInput('difficultyOptionsInput', [{ key: 'expert', xp: 900 }]);
    await fixture.whenStable();

    component.setChallengeDifficultyFilter('EXPERT');

    // The custom option is offered by the select and the filter really applies it.
    expect(component.challengeDifficultyFilter()).toBe('EXPERT');
    expect(component.filteredChallenges().map(c => c.title)).toEqual(['Experta']);
  });

  it('names the column while its filter is off and shows only the chosen option once it is on', async () => {
    await openChallenge(CHALLENGE_POOL);
    expect(component.typeColumnLabel()).toBe('Tipo');
    expect(component.difficultyColumnLabel()).toBe('Dificultad');

    component.openChallengeSelection();
    component.setChallengeTypeFilter('PRACTICAL');
    component.setChallengeDifficultyFilter('BASIC');
    fixture.detectChanges();

    expect(component.typeColumnLabel()).toBe('Práctico');
    expect(component.difficultyColumnLabel()).toBe('Fácil');
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.picker-panel generic-select')
        .length,
    ).toBe(2);
  });

  it('keeps the column filters when none matches, so the teacher can clear them', async () => {
    await openChallenge(CHALLENGE_POOL);

    component.openChallengeSelection();
    component.challengeSearch.set('no existe ningún desafío así');
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(component.filteredChallenges().length).toBe(0);
    expect(root.querySelector('.picker-panel generic-select')).not.toBeNull();
    expect(root.querySelector('.list-empty')).not.toBeNull();
  });

  it('keeps every match in one scrollable list, without a pager', async () => {
    const practical = Array.from({ length: 8 }, (_, index) => ({
      challengeId: `aaaaaaaa-0000-0000-0000-00000000000${index}`,
      type: 'PRACTICAL' as const,
      title: `Práctica ${index}`,
      difficulty: 'MEDIUM' as const,
      authorId: 'author-1',
    }));
    await openChallenge({
      ...CHALLENGE_POOL,
      PRACTICAL: { status: 'ready', challenges: practical },
    });

    component.openChallengeSelection();
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(component.filteredChallenges().length).toBe(9);
    expect(root.querySelectorAll('.challenge-option').length).toBe(9);
    expect(root.querySelector('generic-pagination')).toBeNull();
  });

  it('offers saving from the start and says what is missing only after a first attempt', async () => {
    await openChallenge(CHALLENGE_POOL);
    expect(component.submitted()).toBe(false);
    expect(text()).not.toContain(es.challengePool.required);

    let emitted = false;
    component.saveResult.subscribe(() => (emitted = true));
    component.save();
    fixture.detectChanges();

    expect(emitted).toBe(false);
    expect(component.submitted()).toBe(true);
    expect(text()).toContain(es.challengePool.required);
  });

  it('says the title is missing when saving without one, next to the field and in the footer', async () => {
    await openChallenge(CHALLENGE_POOL);
    component.title.set('');
    fixture.detectChanges();
    expect(text()).not.toContain(es.entityEditor.titleRequired);

    let emitted = false;
    component.saveResult.subscribe(() => (emitted = true));
    component.save();
    fixture.detectChanges();

    expect(emitted).toBe(false);
    expect(component.titleFieldError()).toBe(es.entityEditor.titleRequired);
    expect(component.blockingError()).toBe(es.entityEditor.titleRequired);
    expect(text()).toContain(es.entityEditor.titleRequired);
  });

  describe('rules tab of a new node', () => {
    const OPTIONS = {
      sections: [],
      elements: [
        { id: 'n-1', kind: 'node' as const, name: 'Nodo 1', path: '', blocked: false },
        { id: 'n-2', kind: 'node' as const, name: 'Nodo 2', path: '', blocked: false },
      ],
    };

    async function openNew(
      withOptions: boolean,
      livesPolicy: 'STANDARD' | 'RECOVERY' = 'STANDARD',
      savedRuleIds: string[] = [],
    ): Promise<void> {
      fixture = TestBed.createComponent(EntityEditorDialogComponent);
      component = fixture.componentInstance;
      fixture.componentRef.setInput('kind', 'node');
      fixture.componentRef.setInput('isNew', savedRuleIds.length === 0);
      fixture.componentRef.setInput('initialTitle', 'Desafío nuevo');
      fixture.componentRef.setInput('initialNodeType', 'theoretical-challenge');
      fixture.componentRef.setInput('initialChallengeId', '22222222-2222-2222-2222-222222222222');
      fixture.componentRef.setInput('initialLivesPolicy', livesPolicy);
      fixture.componentRef.setInput('challengePool', CHALLENGE_POOL);
      if (withOptions) fixture.componentRef.setInput('ruleOptions', OPTIONS);
      if (savedRuleIds.length > 0) {
        fixture.componentRef.setInput('initialRuleIds', savedRuleIds);
        fixture.componentRef.setInput('initialRule', {
          op: 'AND',
          operands: savedRuleIds.map(elementId => ({ elementId })),
        });
      }
      await fixture.whenStable();
      fixture.detectChanges();
    }

    it('shows the rules tab once the host offers something to require', async () => {
      await openNew(true);

      expect(component.showRules()).toBe(true);
      expect(component.tabs().map(tab => tab.id)).toEqual(['identity', 'availability', 'rules']);
    });

    it('has no rules tab when there is nothing to require', async () => {
      await openNew(false);

      expect(component.showRules()).toBe(false);
      expect(component.tabs().map(tab => tab.id)).toEqual(['identity', 'availability']);
    });

    it('never shows the rules tab on a recovery node, even with something to require', async () => {
      await openNew(true, 'RECOVERY');
      component.ruleIds.set(['n-1']);

      expect(component.showRules()).toBe(false);
      expect(component.tabs().map(tab => tab.id)).toEqual(['identity', 'availability']);
      // The host clears any saved rule and skips the unit-order default.
      const result = saved();
      expect(result.ruleIds).toEqual([]);
      expect(result.ruleMode).toBe('AND');
      expect(result.rule).toBeUndefined();
    });

    it('clears the saved rule when an existing node is a recovery one', async () => {
      await openNew(true, 'RECOVERY', ['n-1']);

      expect(component.showRules()).toBe(false);
      const result = saved();
      expect(result.ruleIds).toEqual([]);
      expect(result.rule).toBeUndefined();
    });

    it('hides the rules tab when the node becomes a recovery one and leaves that step', async () => {
      await openNew(true);
      component.activeTab.set('rules');

      component.setLivesPolicy('RECOVERY');
      fixture.detectChanges();
      await fixture.whenStable();

      expect(component.showRules()).toBe(false);
      expect(component.tabs().map(tab => tab.id)).toEqual(['identity', 'availability']);
      expect(component.activeTab()).toBe('identity');
    });

    it('sends no rule while the teacher leaves the tab alone, so the default stays', async () => {
      await openNew(true);

      const result = saved();

      expect(result.ruleIds).toBeUndefined();
      expect(result.rule).toBeUndefined();
    });
  });

  describe('back from creating the challenge in the Motor', () => {
    async function openCreated(): Promise<void> {
      fixture = TestBed.createComponent(EntityEditorDialogComponent);
      component = fixture.componentInstance;
      fixture.componentRef.setInput('kind', 'node');
      fixture.componentRef.setInput('isNew', true);
      fixture.componentRef.setInput('initialTitle', 'Desafío 1');
      fixture.componentRef.setInput('initialNodeType', 'practical-challenge');
      fixture.componentRef.setInput('initialChallengeId', '99999999-9999-9999-9999-999999999999');
      fixture.componentRef.setInput('initialChallengeTitle', 'Recién creado');
      fixture.componentRef.setInput('initialDifficulty', 'MEDIUM');
      fixture.componentRef.setInput('challengePool', CHALLENGE_POOL);
      await fixture.whenStable();
      fixture.detectChanges();
    }

    it('shows the challenge just created as a summary, not the whole list', async () => {
      await openCreated();
      const root = fixture.nativeElement as HTMLElement;

      expect(component.showChallengeSummary()).toBe(true);
      expect(text()).toContain('Recién creado');
      expect(text()).toContain(es.entityEditor.challengePicker.change);
      expect(root.querySelector('.challenge-card')).not.toBeNull();
      expect(root.querySelector('.challenge-list')).toBeNull();
    });

    it('names the type and the difficulty, as the cards of the list do not', async () => {
      await openCreated();

      expect(text()).toContain('Práctico');
      expect(text()).toContain('Dificultad: Medio');
      expect(text()).toContain('250 XP');
    });

    it('shows the challenge a saved node already has as chosen, not the whole list', async () => {
      fixture = TestBed.createComponent(EntityEditorDialogComponent);
      component = fixture.componentInstance;
      fixture.componentRef.setInput('kind', 'node');
      fixture.componentRef.setInput('isNew', false);
      fixture.componentRef.setInput('initialTitle', 'Desafío guardado');
      fixture.componentRef.setInput('initialNodeType', 'theoretical-challenge');
      fixture.componentRef.setInput('initialChallengeId', '22222222-2222-2222-2222-222222222222');
      fixture.componentRef.setInput('challengePool', CHALLENGE_POOL);
      await fixture.whenStable();
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;

      expect(component.showChallengeSummary()).toBe(true);
      expect(text()).toContain('Quiz de memoria');
      expect(root.querySelector('.challenge-card')).not.toBeNull();
      expect(root.querySelector('.challenge-list')).toBeNull();

      // The picker takes over the panel when the teacher wants another one.
      component.openChallengeSelection();
      fixture.detectChanges();
      expect(root.querySelector('.challenge-list')).not.toBeNull();
    });

    it('brings the list back when the teacher wants another challenge', async () => {
      await openCreated();

      component.openChallengeSelection();
      fixture.detectChanges();

      expect(component.showChallengeSummary()).toBe(false);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('.challenge-list'),
      ).not.toBeNull();
    });

    it('keeps the pick on screen until the teacher confirms it', async () => {
      await openChallenge(CHALLENGE_POOL);
      const root = fixture.nativeElement as HTMLElement;

      component.openChallengeSelection();
      fixture.detectChanges();
      expect(root.querySelector('.challenge-list')).not.toBeNull();

      // A click only stages the challenge: the node keeps the one it had.
      const row = root.querySelectorAll<HTMLElement>('.challenge-option')[0];
      row.click();
      fixture.detectChanges();
      expect(component.challengeId()).toBe('');
      expect(component.isPendingChallenge(CHALLENGE_POOL.PRACTICAL.challenges[0].challengeId)).toBe(
        true,
      );
      expect(text()).toContain(es.entityEditor.challengePicker.pendingTag);

      // Confirming applies it and closes the picker, back to the card.
      const confirm = Array.from(root.querySelectorAll<HTMLElement>('generic-button')).find(
        button => button.textContent?.includes(es.entityEditor.challengePicker.confirmSelection),
      );
      confirm?.click();
      fixture.detectChanges();

      expect(component.challengeSelectionOpen()).toBe(false);
      expect(component.challengeId()).toBe(CHALLENGE_POOL.PRACTICAL.challenges[0].challengeId);
      expect(root.querySelector('.challenge-list')).toBeNull();
      expect(root.querySelector('.challenge-card')).not.toBeNull();
      expect(text()).toContain('Práctica de punteros');
    });
  });

  it('turns the node into the type of the challenge picked from the list', async () => {
    await openChallenge(CHALLENGE_POOL);

    component.selectChallenge(CHALLENGE_POOL.PRACTICAL.challenges[0]);

    expect(component.nodeType()).toBe('practical-challenge');
    expect(component.challengeId()).toBe('11111111-1111-1111-1111-111111111111');
  });

  it('starts with the challenge difficulty, then lets the node override it', async () => {
    await openChallenge(CHALLENGE_POOL, 'practical-challenge');
    component.activeTab.set('availability');
    fixture.detectChanges();

    // A challenge node is only saved with its challenge (canSave).
    component.selectChallenge(CHALLENGE_POOL.PRACTICAL.challenges[0]);
    component.activeTab.set('availability');
    fixture.detectChanges();

    // The challenge brings its own difficulty, which the node shows while it inherits it.
    expect(text()).toContain('250 XP');
    expect(component.difficultyXp()).toBe(250);
    expect(component.difficultyOrigin()).toBe('inherit');
    // Inherited travels as «no value»: the Motor applies the challenge's own.
    expect(saved().difficulty).toBeUndefined();

    component.setDifficultyOrigin('own');
    component.difficultyValue = 'hard';
    fixture.detectChanges();
    expect(saved().difficulty).toBe('hard');

    // Giving it back asks for the full write, which is the only one able to clear it.
    component.setDifficultyOrigin('inherit');
    expect(saved().difficulty).toBeUndefined();
    // Only what the backend stores leaves the dialog: no XP, coins, items, dates nor retries.
    for (const key of ['baseXp', 'rewardCoins', 'allowedItems', 'startDate', 'endDate', 'isExam']) {
      expect(key in saved()).toBe(false);
    }
  });

  it('offers making a challenge optional, mandatory by default', async () => {
    await openChallenge(CHALLENGE_POOL, 'practical-challenge');
    component.challengeId.set('11111111-1111-1111-1111-111111111111');
    component.nodeOptionsOpen.set(true);
    fixture.detectChanges();

    expect(text()).toContain('Desafío obligatorio');
    expect(text()).toContain(es.entityEditor.challengeMandatoryHint);
    expect(component.isMandatory()).toBe(true);

    component.isMandatory.set(false);
    expect(saved().isMandatory).toBe(false);
  });

  it('filters the challenge list as the teacher types in the kit search field', async () => {
    await openChallenge(CHALLENGE_POOL);
    component.openChallengeSelection();

    component.challengeSearch.set('memoria');
    fixture.detectChanges();

    expect(component.filteredChallenges().map(c => c.title)).toEqual(['Quiz de memoria']);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-search-field'),
    ).not.toBeNull();
  });

  it('saves the chosen challenge', async () => {
    await openChallenge(CHALLENGE_POOL);

    component.challengeId.set('22222222-2222-2222-2222-222222222222');

    expect(saved().challengeId).toBe('22222222-2222-2222-2222-222222222222');
  });

  it('keeps a linked challenge the catalog no longer lists', async () => {
    await openChallenge(CHALLENGE_POOL, 'theoretical-challenge', 'challenge-gone');

    expect(component.challengeOptions()[0]).toEqual({
      value: 'challenge-gone',
      label: 'Desafío actual (no está en el catálogo)',
    });
    expect(saved().challengeId).toBe('challenge-gone');
  });

  it('drops the challenge when the node changes modality, and restores it when it goes back', async () => {
    await openChallenge(CHALLENGE_POOL, 'theoretical-challenge', 'challenge-gone');

    component.changeNodeType('practical-challenge');

    expect(component.challengeId()).toBe('');
    expect(component.challengeOptions().map(option => option.value)).toEqual([
      '11111111-1111-1111-1111-111111111111',
    ]);

    component.changeNodeType('theoretical-challenge');

    expect(component.challengeId()).toBe('challenge-gone');
  });

  it('never offers a challenge picked for the other modality as the current one', async () => {
    await openChallenge(CHALLENGE_POOL, 'practical-challenge');
    component.challengeId.set('11111111-1111-1111-1111-111111111111');

    component.changeNodeType('theoretical-challenge');

    expect(component.challengeOptions().map(option => option.value)).toEqual([
      '22222222-2222-2222-2222-222222222222',
    ]);
    // The other modality's challenge is dropped, so the node cannot be saved until one is picked.
    expect(component.challengeId()).toBe('');
    expect(component.canSave()).toBe(false);
  });

  it('announces the loading, empty and error states with aria-live', async () => {
    await openChallenge({
      PRACTICAL: { status: 'loading', challenges: [] },
      THEORETICAL: { status: 'loading', challenges: [] },
    });
    component.openChallengeSelection();
    fixture.detectChanges();

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[aria-live="polite"]'),
    ).toBeTruthy();

    // The live line exists before the notice, so the notice is read when it appears.
    const live = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
      'p.tpi-sr-only[aria-live="polite"]',
    );
    expect(live?.textContent?.trim()).toBe('');

    fixture.componentRef.setInput('challengePool', {
      PRACTICAL: { status: 'empty', challenges: [] },
      THEORETICAL: { status: 'empty', challenges: [] },
    });
    fixture.detectChanges();
    expect(text()).toContain('Sin desafíos disponibles');
    expect(live?.textContent).toContain('Sin desafíos disponibles');

    fixture.componentRef.setInput('challengePool', {
      PRACTICAL: { status: 'empty', challenges: [] },
      THEORETICAL: { status: 'error', challenges: [] },
    });
    fixture.detectChanges();
    expect(text()).toContain('No se pudieron cargar los desafíos');
    expect(text()).toContain('No pudimos cargar los desafíos');
    expect(text()).not.toContain('El Motor no respondió');
    expect(live?.textContent).toContain('No se pudieron cargar los desafíos');
    // The callout is not a second live region inside it.
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-callout [role]'),
    ).toBeNull();
  });

  it('asks to read the challenge pool again from the error message', async () => {
    await openChallenge({
      PRACTICAL: { status: 'empty', challenges: [] },
      THEORETICAL: { status: 'error', challenges: [] },
    });
    component.openChallengeSelection();
    fixture.detectChanges();
    let retries = 0;
    component.retryChallengePool.subscribe(() => retries++);

    const retry = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('button'),
    ).find(button => button.textContent?.includes('Reintentar'));
    retry?.click();

    expect(retries).toBe(1);
  });
});

describe('EntityEditorDialogComponent — challenge archived by the Motor (HU-01 CA8, T-32.2)', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  /** Renders the editor of a saved practical node whose challenge the Motor archived. */
  async function openArchived(challengeUnavailable = true): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('initialTitle', 'Desafío de Funciones');
    fixture.componentRef.setInput('initialNodeType', 'practical-challenge');
    fixture.componentRef.setInput('initialChallengeId', 'challenge-archived');
    fixture.componentRef.setInput('initialAvailable', false);
    fixture.componentRef.setInput('challengeUnavailable', challengeUnavailable);
    fixture.componentRef.setInput('challengePool', CHALLENGE_POOL);
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
  });

  it('says the challenge was archived, without naming the Motor, and how to fix the node', async () => {
    await openArchived();

    expect(text()).toContain('Este desafío fue dado de baja y ya no está disponible');
    expect(text()).not.toContain('Motor');
    expect(text()).toContain('Elegí otro desafío y marcá «Disponible»');
    expect(component.challengeOptions()[0]).toEqual({
      value: 'challenge-archived',
      label: 'Desafío dado de baja en el catálogo',
    });
  });

  it('does not offer the challenge the node lost in the list to pick from', async () => {
    await openArchived();
    fixture.componentRef.setInput('challengePool', {
      ...CHALLENGE_POOL,
      PRACTICAL: {
        status: 'ready',
        challenges: [
          ...CHALLENGE_POOL.PRACTICAL.challenges,
          {
            challengeId: 'challenge-archived',
            type: 'PRACTICAL',
            title: 'Desafío de Funciones',
            difficulty: 'MEDIUM',
            authorId: 'author-1',
          },
        ],
      },
    });
    fixture.detectChanges();

    const offered = component.filteredChallenges().map(challenge => challenge.challengeId);
    expect(offered).not.toContain('challenge-archived');
    expect(offered).toContain('11111111-1111-1111-1111-111111111111');
  });

  it('drops the notice once another challenge is picked and reminds to turn the node on', async () => {
    await openArchived();
    component.nodeOptionsOpen.set(true);

    component.challengeId.set('11111111-1111-1111-1111-111111111111');
    fixture.detectChanges();

    expect(text()).not.toContain('El Motor dio de baja este desafío');
    expect(text()).toContain('Marcá «Disponible» para que los alumnos vuelvan a ver el nodo');

    component.available.set(true);
    fixture.detectChanges();

    expect(text()).not.toContain('Marcá «Disponible» para que los alumnos vuelvan a ver el nodo');
  });

  it('keeps the usual wording for a challenge that is only missing from the catalog', async () => {
    await openArchived(false);

    expect(text()).not.toContain('El Motor dio de baja este desafío');
    expect(component.challengeOptions()[0].label).toBe('Desafío actual (no está en el catálogo)');
  });
});

describe('EntityEditorDialogComponent — challenge handed back by the authoring flow', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  /** The node dialog as the course reopens it with a challenge just authored (still a draft). */
  async function openWithDraft(pool: ChallengePoolCatalog): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('initialTitle', 'Nodo de práctica');
    fixture.componentRef.setInput('initialNodeType', 'practical-challenge');
    fixture.componentRef.setInput('initialChallengeId', 'draft-1');
    fixture.componentRef.setInput('initialChallengeTitle', 'Práctica recién creada');
    fixture.componentRef.setInput('initialDifficulty', 'BASIC');
    fixture.componentRef.setInput('initialAvailable', false);
    fixture.componentRef.setInput('challengePool', pool);
    await fixture.whenStable();
    // The list lives in the picker: open it so the draft can be read as the chosen row.
    component.openChallengeSelection();
    fixture.detectChanges();
  }

  function selectedOption(): HTMLElement | null {
    return (fixture.nativeElement as HTMLElement).querySelector('.confirmed-strip strong');
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
  });

  it('lists the draft as the chosen challenge although the pool only holds published ones', async () => {
    await openWithDraft({
      PRACTICAL: { status: 'empty', challenges: [] },
      THEORETICAL: { status: 'empty', challenges: [] },
    });

    expect(component.challengeCatalog().status).toBe('ready');
    expect(selectedOption()?.textContent).toContain('Práctica recién creada');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[role="option"][aria-current="true"]')
        ?.textContent,
    ).toContain('Práctica recién creada');
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
      es.challengePool.emptyTitle,
    );
  });

  it('keeps the published challenges of the pool next to the draft', async () => {
    await openWithDraft(CHALLENGE_POOL);

    const ids = component.challengeCatalog().challenges.map(c => c.challengeId);
    expect(ids[0]).toBe('draft-1');
    expect(ids.length).toBe(
      CHALLENGE_POOL.PRACTICAL.challenges.length + CHALLENGE_POOL.THEORETICAL.challenges.length + 1,
    );
    expect(selectedOption()?.textContent).toContain('Práctica recién creada');
  });
});

describe('EntityEditorDialogComponent — cemetery biome of a section', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  async function openSection(initialBiome?: 'cemetery'): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'section');
    fixture.componentRef.setInput('initialTitle', 'Unidad 1');
    if (initialBiome) fixture.componentRef.setInput('initialBiome', initialBiome);
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function saved(): EditorResult {
    let result: EditorResult | undefined;
    component.saveResult.subscribe(r => (result = r));
    component.save();
    if (!result) throw new Error('The dialog did not emit a result');
    return result;
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
  });

  it('offers the cemetery biome next to the others', async () => {
    await openSection();

    const cemetery = component.biomeOptions().find(o => o.value === 'cemetery');
    expect(cemetery).toBeDefined();
    expect(cemetery?.label).toContain('Cementerio');
  });

  it('selects the cemetery biome when the section already has it', async () => {
    await openSection('cemetery');

    expect(component.biome()).toBe('cemetery');
  });

  it('picks the cemetery biome from the selector and saves it', async () => {
    await openSection();

    component.biomeValue = 'cemetery';
    fixture.detectChanges();

    expect(component.biome()).toBe('cemetery');
    expect(saved().biome).toBe('cemetery');
  });
});

describe('EntityEditorDialogComponent — pirate biome of a section', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  async function openSection(initialBiome?: 'pirate'): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'section');
    fixture.componentRef.setInput('initialTitle', 'Unidad 1');
    if (initialBiome) fixture.componentRef.setInput('initialBiome', initialBiome);
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function saved(): EditorResult {
    let result: EditorResult | undefined;
    component.saveResult.subscribe(r => (result = r));
    component.save();
    if (!result) throw new Error('The dialog did not emit a result');
    return result;
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
  });

  it('offers the pirate biome next to the others', async () => {
    await openSection();

    const pirate = component.biomeOptions().find(o => o.value === 'pirate');
    expect(pirate).toBeDefined();
    expect(pirate?.label).toContain('Isla pirata');
  });

  it('selects the pirate biome when the section already has it', async () => {
    await openSection('pirate');

    expect(component.biome()).toBe('pirate');
  });

  it('picks the pirate biome from the selector and saves it', async () => {
    await openSection();

    component.biomeValue = 'pirate';
    fixture.detectChanges();

    expect(component.biome()).toBe('pirate');
    expect(saved().biome).toBe('pirate');
  });
});

describe('EntityEditorDialogComponent — node whose rule has groups (HU-59)', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
  });

  async function openNode(rulesCombined: boolean): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('initialTitle', 'Final');
    fixture.componentRef.setInput('initialNodeType', 'boss');
    fixture.componentRef.setInput('initialChallengeId', '22222222-2222-2222-2222-222222222222');
    fixture.componentRef.setInput('initialTimeLimitMinutes', 30);
    fixture.componentRef.setInput('isNew', false);
    fixture.componentRef.setInput('ruleCandidates', [
      { id: 'a', name: 'Nodo a', blocked: false },
      { id: 'b', name: 'Nodo b', blocked: false },
    ]);
    fixture.componentRef.setInput('initialRuleIds', ['a', 'b']);
    fixture.componentRef.setInput('rulesCombined', rulesCombined);
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function saved(): EditorResult {
    let result: EditorResult | undefined;
    component.saveResult.subscribe(r => (result = r));
    component.save();
    if (!result) throw new Error('The dialog did not emit a result');
    return result;
  }

  it('lists the prerequisites to tick when the rule is flat', async () => {
    await openNode(false);
    component.activeTab.set('rules');
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('app-prerequisite-picker')).not.toBeNull();
    expect(root.querySelector('app-requirements-rule-panel')).not.toBeNull();
    expect(saved().ruleIds).toEqual(['a', 'b']);
  });

  it('keeps the prerequisite sections the teacher opened through a search that matches nothing', async () => {
    await openNode(false);
    component.activeTab.set('rules');
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const firstFold = (): HTMLElement =>
      root.querySelector<HTMLElement>('app-prerequisite-picker [data-prerequisite-fold]')!;
    const opened = firstFold().getAttribute('data-prerequisite-id');
    const foldOf = (): HTMLElement =>
      root.querySelector<HTMLElement>(
        `app-prerequisite-picker [data-prerequisite-fold][data-prerequisite-id="${opened}"]`,
      )!;
    foldOf().click();
    fixture.detectChanges();
    expect(foldOf().getAttribute('aria-expanded')).toBe('true');

    component.prerequisiteSearch.set('ninguna sección se llama así');
    fixture.detectChanges();
    expect(root.querySelector('.list-empty')).not.toBeNull();
    expect(root.querySelector('app-prerequisite-picker')).not.toBeNull();
    expect(root.querySelector<HTMLElement>('app-prerequisite-picker')!.parentElement!.hidden).toBe(
      true,
    );

    component.clearPrerequisiteFilters();
    fixture.detectChanges();

    expect(root.querySelector('.list-empty')).toBeNull();
    expect(foldOf().getAttribute('aria-expanded')).toBe('true');
  });

  it('leaves the rule alone and points to the rules editor when it has groups', async () => {
    await openNode(true);
    component.activeTab.set('rules');
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelectorAll('.rule-options generic-checkbox').length).toBe(0);
    expect(root.textContent).toContain('Este nodo tiene reglas combinadas');
    const result = saved();
    expect(result.ruleIds).toBeUndefined();
    expect(result.ruleMode).toBeUndefined();
  });
});
describe('EntityEditorDialogComponent — a challenge node needs a challenge to be saved', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  const EMPTY_POOL: ChallengePoolCatalog = {
    PRACTICAL: { status: 'empty', challenges: [] },
    THEORETICAL: { status: 'empty', challenges: [] },
  };

  async function openNode(pool: ChallengePoolCatalog, initialChallengeId = ''): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('initialTitle', 'CI/CD');
    fixture.componentRef.setInput('initialNodeType', 'theoretical-challenge');
    fixture.componentRef.setInput('initialChallengeId', initialChallengeId);
    fixture.componentRef.setInput('challengePool', pool);
    fixture.componentRef.setInput('canCreateChallenge', true);
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function emitted(): EditorResult | undefined {
    let result: EditorResult | undefined;
    component.saveResult.subscribe(r => (result = r));
    component.save();
    return result;
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
  });

  it('uses the returned challenge title even when the published catalog is empty', async () => {
    await openNode(EMPTY_POOL, 'returned-draft');
    fixture.componentRef.setInput('initialChallengeTitle', 'Desafío independiente');
    fixture.componentRef.setInput('initialAvailable', false);
    await fixture.whenStable();
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Desafío independiente');
    expect(text).toContain(es.entityEditor.challengeList.emptyBody);
    expect(component.title()).toBe('Desafío independiente');
    expect(component.challengeId()).toBe('returned-draft');
    expect(component.available()).toBe(false);
    const result = emitted();
    expect(result?.title).toBe('Desafío independiente');
    expect(result?.challengeId).toBe('returned-draft');
    expect(result?.available).toBe(false);
  });

  it('keeps the reading source selector separate from the challenge source and preserves rich drafts', async () => {
    await openNode(EMPTY_POOL);
    fixture.componentRef.setInput('canAddResource', true);
    component.title.set('Nodo independiente');
    component.richContentSources.set({ html: '<p>Contenido HTML</p>', markdown: '# Contenido MD' });
    component.nodeType.set('theory');
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-option-cards.material-source'),
    ).not.toBeNull();
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
      es.entityEditor.challengeSource,
    );
    component.nodeType.set('practical-challenge');
    component.openChallengeSelection();
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-option-cards.material-source'),
    ).toBeNull();
    const root = fixture.nativeElement as HTMLElement;
    // Only the action is shown; the explanation lives in the tooltip next to it.
    expect(root.querySelector('.picker-panel')).not.toBeNull();
    expect(root.querySelector('generic-callout[tone="info"]')).toBeNull();
    expect(component.title()).toBe('Nodo independiente');
    expect(component.richContentSources()).toEqual({
      html: '<p>Contenido HTML</p>',
      markdown: '# Contenido MD',
    });
  });

  it('blocks save during either a resource upload or challenge authoring', async () => {
    await openNode(CHALLENGE_POOL, '22222222-2222-2222-2222-222222222222');
    component.uploadingResource.set(true);
    expect(component.canSave()).toBe(false);
    component.uploadingResource.set(false);
    expect(component.canSave()).toBe(true);
    fixture.componentRef.setInput('challengeAuthoring', true);
    fixture.detectChanges();
    expect(component.canSave()).toBe(false);
  });

  it('does not offer saving when the Motor has no challenge of that type', async () => {
    await openNode(EMPTY_POOL);

    expect(component.canSave()).toBe(false);
    expect(emitted()).toBeUndefined();
  });

  it('does not offer saving until a challenge is picked from the catalog', async () => {
    await openNode(CHALLENGE_POOL);

    expect(component.canSave()).toBe(false);
    expect(emitted()).toBeUndefined();
  });

  it('saves once a challenge is chosen', async () => {
    await openNode(CHALLENGE_POOL);
    component.challengeId.set('22222222-2222-2222-2222-222222222222');

    expect(component.canSave()).toBe(true);
    expect(emitted()?.challengeId).toBe('22222222-2222-2222-2222-222222222222');
  });

  it('keeps saving a node that already has its challenge, even if the catalog is empty now', async () => {
    await openNode(EMPTY_POOL, '22222222-2222-2222-2222-222222222222');

    expect(component.canSave()).toBe(true);
  });

  it('saves a section with just its title: the challenge rule is only for nodes', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'section');
    fixture.componentRef.setInput('initialTitle', 'Unidad 1');
    fixture.componentRef.setInput('initialNodeType', 'theoretical-challenge');
    await fixture.whenStable();
    fixture.detectChanges();

    expect(component.canSave()).toBe(true);
  });
});
describe('EntityEditorDialogComponent — name length the backend accepts', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  async function open(kind: 'section' | 'node', title: string): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', kind);
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('initialTitle', title);
    fixture.componentRef.setInput('initialNodeType', 'theory');
    // A reading with its material, so only the name decides whether it can be saved
    fixture.componentRef.setInput('materials', READY);
    fixture.componentRef.setInput('initialContentId', 'mat-1');
    await fixture.whenStable();
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
  });

  it('warns about a 1-letter node name and does not offer saving it', async () => {
    await open('node', 'C');

    expect(component.titleError()).toBe('El nombre tiene que tener entre 2 y 80 caracteres.');
    expect(component.canSave()).toBe(false);
    // The reason shows after the first attempt to save.
    component.save();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'El nombre tiene que tener entre 2 y 80 caracteres.',
    );
  });

  it('accepts a 2-letter node name, but not for a unit', async () => {
    await open('node', 'Ci');
    expect(component.titleError()).toBe('');
    expect(component.canSave()).toBe(true);

    await open('section', 'Ci');
    expect(component.titleError()).toBe('El nombre tiene que tener entre 3 y 80 caracteres.');
    expect(component.canSave()).toBe(false);
  });

  it('accepts a 3-letter name and rejects one longer than 80, also for a unit', async () => {
    await open('section', 'C++');
    expect(component.titleError()).toBe('');
    expect(component.canSave()).toBe(true);

    component.title.set('x'.repeat(81));
    expect(component.canSave()).toBe(false);
  });
});

describe('EntityEditorDialogComponent — node type hidden when the challenge sets it', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
  });

  async function openNewChallengeNode(): Promise<ComponentFixture<EntityEditorDialogComponent>> {
    const fixture = TestBed.createComponent(EntityEditorDialogComponent);
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('initialTitle', 'Bucles');
    fixture.componentRef.setInput('initialNodeType', 'practical-challenge');
    fixture.componentRef.setInput('challengePool', CHALLENGE_POOL);
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  it('never offers the node type: the menu that creates the node already chose it', async () => {
    const fixture = await openNewChallengeNode();
    const labels = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

    // The header carries the type as a badge; a select would let the teacher change it from here
    // and lose the chosen challenge on the way, which no screen offers any more.
    expect(labels()).not.toContain('Tipo de nodo');
  });
});

describe('EntityEditorDialogComponent — configuration of a resource node', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;

  async function openResource(): Promise<HTMLElement> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('initialTitle', 'Lectura 1');
    fixture.componentRef.setInput('initialNodeType', 'theory');
    await fixture.whenStable();
    fixture.componentInstance.activeTab.set('availability');
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
  });

  it('only offers the availability window: a reading has no attempt to configure', async () => {
    const root = await openResource();

    // The tab and the group speak of availability, and the dates are there.
    expect(root.textContent).toContain(es.entityEditor.tabs.availabilityResource);
    expect(root.textContent).toContain(es.entityEditor.availableFrom);
    expect(root.textContent).toContain(es.entityEditor.availableUntil);

    // Nothing of a challenge: no profiles, no time limit and no attempts.
    expect(root.textContent).not.toContain(es.entityEditor.profiles.heading);
    expect(root.textContent).not.toContain(es.entityEditor.overrides.groups.timeLimit);
    expect(root.textContent).not.toContain(es.entityEditor.allowedRetries);
  });
});

describe('EntityEditorDialogComponent — lives, AI and retries of a challenge node', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  async function openChallenge(
    options: {
      aiEnabled?: boolean;
      initialUsesAi?: boolean | null;
      initialAiMode?: 'TUTOR' | 'AGENT' | null;
      initialAgentLevel?: 'ASSISTED' | 'AGENTIC' | null;
      initialAiLocked?: boolean;
      initialAiRoles?: readonly ('TUTOR' | 'CORRECTOR')[];
      retriesFromMotor?: number | null;
      nodeType?: 'practical-challenge' | 'theoretical-challenge';
      challengeId?: string;
    } = {},
  ): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('initialTitle', 'Parcial');
    fixture.componentRef.setInput('initialNodeType', options.nodeType ?? 'practical-challenge');
    fixture.componentRef.setInput(
      'initialChallengeId',
      options.challengeId ?? '11111111-1111-1111-1111-111111111111',
    );
    fixture.componentRef.setInput('challengePool', CHALLENGE_POOL);
    fixture.componentRef.setInput('canCreateChallenge', true);
    fixture.componentRef.setInput('aiEnabled', options.aiEnabled ?? true);
    fixture.componentRef.setInput('initialUsesAi', options.initialUsesAi ?? null);
    fixture.componentRef.setInput('initialAiMode', options.initialAiMode ?? null);
    fixture.componentRef.setInput('initialAgentLevel', options.initialAgentLevel ?? null);
    fixture.componentRef.setInput('initialAiLocked', options.initialAiLocked ?? false);
    if (options.initialAiRoles) {
      fixture.componentRef.setInput('initialAiRoles', options.initialAiRoles);
    }
    fixture.componentRef.setInput('retriesFromMotor', options.retriesFromMotor ?? null);
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function saved(): EditorResult {
    let result: EditorResult | undefined;
    component.saveResult.subscribe(r => (result = r));
    component.save();
    if (!result) throw new Error('The dialog did not emit a result');
    return result;
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
  });

  it('labels the difficulty with the dictionary, never with the key', async () => {
    await openChallenge();

    expect(text()).toContain(es.entityEditor.difficulty);
    expect(text()).not.toContain('entityEditor.difficulty');
    expect(component.difficultyOptions().map(option => option.label)).toEqual([
      'Fácil',
      'Medio',
      'Difícil',
    ]);
  });

  it('names a custom PAR-01 difficulty everywhere, never with its raw key', async () => {
    await openChallenge();
    fixture.componentRef.setInput('difficultyOptionsInput', [
      { key: 'expert', xp: 900 },
      { key: 'medium', xp: 250 },
    ]);
    await fixture.whenStable();

    component.setDifficultyOrigin('own');
    fixture.detectChanges();
    component.difficultyValue = 'expert';
    component.activeTab.set('availability');
    fixture.detectChanges();

    // The card, the group header and the summary all read the humanised name.
    expect(component.difficultyLabel('expert')).toBe('Expert');
    expect(component.summaryOf('difficulty')).toContain('Expert');
    expect(text()).toContain('Expert');
    expect(text()).not.toContain('entityEditor.difficulties.expert');

    // The picker filter lists the cohort's key too, without dropping the base ones.
    const filter = component.challengeDifficultyOptions().map(option => option.value);
    expect(filter).toEqual(
      expect.arrayContaining(['ALL', 'BASIC', 'MEDIUM', 'ADVANCED', 'EXPERT']),
    );
    // No duplicated option when a cohort key repeats a base one.
    expect(new Set(filter).size).toBe(filter.length);
  });

  it('offers only consuming or recovering a life, never the LLM', async () => {
    await openChallenge();

    expect(component.livesOptions().map(option => option.label)).toEqual([
      'Consume vida',
      'Recuperación de vida',
    ]);
    expect(text()).not.toContain('LLM');

    component.setLivesPolicy('RECOVERY');

    expect(saved().livesPolicy).toBe('RECOVERY');
  });

  it('fixes the recovery profile when the node being created is the recovery one', async () => {
    await openChallenge({ aiEnabled: true });
    component.setLivesPolicy('RECOVERY');
    fixture.componentRef.setInput('recoveryOnly', true);
    fixture.detectChanges();

    expect(
      component
        .challengeProfileOptions()
        .filter(option => !option.disabled)
        .map(option => option.value),
    ).toEqual(['recovery']);

    component.setChallengeProfile('consume');
    expect(component.challengeProfile()).toBe('recovery');

    component.setChallengeProfile('exam');
    expect(component.challengeProfile()).toBe('recovery');
  });

  it('fixes the heart as the icon of the recovery node and never lets it be chosen', async () => {
    await openChallenge({ aiEnabled: true });
    component.setLivesPolicy('RECOVERY');
    fixture.detectChanges();

    expect(component.iconLocked()).toBe(true);
    expect(component.effectiveIconKey()).toBe('recovery-heart');
    expect(text()).toContain('siempre el corazón');

    component.setIconKey('generic_skull');
    expect(component.iconKey()).toBeUndefined();
    expect(component.effectiveIconKey()).toBe('recovery-heart');

    // The picker stays visible but disabled: a disabled control without a reason is a dead end.
    const select = (fixture.nativeElement as HTMLElement).querySelector('.icon-select');
    expect(select).not.toBeNull();
  });

  it('keeps the icon choosable on a node that does not give a life back', async () => {
    await openChallenge({ aiEnabled: true });

    expect(component.iconLocked()).toBe(false);
    component.setIconKey('generic_skull');
    expect(component.effectiveIconKey()).toBe('generic_skull');
  });

  it('leaves the node ready to be taken when the exam profile is chosen', async () => {
    await openChallenge({ aiEnabled: true });
    component.setChallengeProfile('exam');

    expect(component.nodeType()).toBe('boss');
    expect(component.challengeProfile()).toBe('exam');
    // The preset: 90 minutes, a 3-hour window from now, no attempts, the highest difficulty,
    // no AI and no items. Everything stays editable.
    expect(component.timeLimitField()).toBe('90');
    expect(component.timeLimitOrigin()).toBe('own');
    expect(component.availableFromField()).toBe(dateTimeFieldValue(new Date()));
    expect(component.allowedRetriesField()).toBe('0');
    expect(component.retriesOrigin()).toBe('own');
    expect(component.difficulty()).toBe('hard');
    expect(component.difficultyOrigin()).toBe('own');
    expect(component.usesAi()).toBe(false);
    expect(component.aiRoles()).toEqual([]);
    expect(component.itemEffects()).toEqual([]);
  });

  it('keeps what the teacher changed when leaving the exam profile', async () => {
    await openChallenge({ aiEnabled: true });
    component.setChallengeProfile('exam');
    component.timeLimitField.set('45');

    component.setChallengeProfile('consume');

    expect(component.nodeType()).toBe('practical-challenge');
    expect(component.livesPolicy()).toBe('STANDARD');
    // Going back does not undo the edits: only the profile itself changes.
    expect(component.timeLimitField()).toBe('45');
    expect(component.allowedRetriesField()).toBe('0');
  });

  it('turns the AI off and locks the switch when the course has it disabled', async () => {
    await openChallenge({ aiEnabled: false, initialUsesAi: true });
    component.activeTab.set('availability');
    fixture.detectChanges();

    expect(component.aiAllowed()).toBe(false);
    expect(component.usesAi()).toBe(false);
    // Nothing is sent: a course that turns the AI off must not pin the node off for good.
    expect(saved().usesAi).toBeUndefined();
    // The explanation lives in the group tooltip now, not as a hint under the switch.
    expect(component.usesAiHint()).toBe(es.entityEditor.usesAiDisabledHint);
  });

  it('saves the AI of the node when the course allows it', async () => {
    await openChallenge({ aiEnabled: true });

    component.setAiOrigin('own');
    component.usesAi.set(true);

    expect(saved().usesAi).toBe(true);
  });

  describe('how the AI helps', () => {
    /** The tutor type pill, found by the name the rules card gives it. */
    const pill = (): HTMLElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector(
        `generic-segmented [role="group"][aria-label="${es.challengeCreate.rules.tutorLabel}"]`,
      );

    it.each([
      ['SOCRATIC_TUTOR', { aiMode: 'TUTOR', agentLevel: null }],
      ['ASSISTED', { aiMode: 'AGENT', agentLevel: 'ASSISTED' }],
      ['AGENT', { aiMode: 'AGENT', agentLevel: 'AGENTIC' }],
    ] as const)(
      'writes the %s tutor type of the pill as the node fields %j',
      async (level, fields) => {
        await openChallenge({ aiEnabled: true });
        component.setAiOrigin('own');
        component.usesAi.set(true);

        component.pickAiTutor(level);

        expect(component.canSave()).toBe(true);
        expect(saved()).toMatchObject({ usesAi: true, ...fields });
      },
    );

    it('starts on the Socratic tutor, so the save is never held for a missing choice', async () => {
      await openChallenge({ aiEnabled: true });
      component.setAiOrigin('own');
      component.usesAi.set(true);

      expect(component.aiTutorChoice()).toBe('SOCRATIC_TUTOR');
      expect(component.canSave()).toBe(true);
      expect(saved()).toMatchObject({ usesAi: true, aiMode: 'TUTOR', agentLevel: null });
    });

    it('offers one pill with «inherit» and the three tutor types of the rules card, and no option cards', async () => {
      await openChallenge({ aiEnabled: true });
      component.setAiOrigin('own');
      component.usesAi.set(true);
      component.activeTab.set('availability');
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;

      expect(component.aiTutorOptions().map(option => option.value)).toEqual([
        'INHERIT',
        'SOCRATIC_TUTOR',
        'ASSISTED',
        'AGENT',
      ]);
      // The dialog may not know the challenge's tutor, so «inherit» does not name it.
      expect(component.aiTutorOptions().map(option => option.label)).toEqual([
        es.challengeCreate.rules.tutorInherit,
        es.challengeCreate.rules.tutorMode.SOCRATIC_TUTOR,
        es.challengeCreate.rules.tutorMode.ASSISTED,
        es.challengeCreate.rules.tutorMode.AGENT,
      ]);
      expect(pill()).not.toBeNull();
      expect(root.querySelector('generic-option-cards[name="node-ai-mode"]')).toBeNull();
      expect(root.querySelector('generic-option-cards[name="node-agent-level"]')).toBeNull();
    });

    it('does not show the pill while the node does not use the AI', async () => {
      await openChallenge({ aiEnabled: true });
      component.setAiOrigin('own');
      component.usesAi.set(false);
      component.activeTab.set('availability');
      fixture.detectChanges();

      expect(component.asksAiTutor()).toBe(false);
      expect(pill()).toBeNull();
    });

    it('shows the pill on «inherit» while the node takes the challenge tutor', async () => {
      await openChallenge({ aiEnabled: true });
      component.activeTab.set('availability');
      fixture.detectChanges();

      expect(component.aiOrigin()).toBe('inherit');
      expect(component.asksAiTutor()).toBe(true);
      expect(component.aiTutorValue()).toBe('INHERIT');
      expect(pill()).not.toBeNull();
      expect(saved().usesAi).toBeNull();
      expect(saved().aiMode).toBeUndefined();
    });

    it('picking a tutor type leaves «inherit» and turns the node tutor on', async () => {
      await openChallenge({ aiEnabled: true });

      component.pickAiTutor('AGENT');

      expect(component.aiOrigin()).toBe('own');
      expect(component.aiTutorValue()).toBe('AGENT');
      expect(saved()).toMatchObject({ usesAi: true, aiMode: 'AGENT', agentLevel: 'AGENTIC' });
    });

    it('picking «inherit» gives the tutor back to the challenge, sending no mode', async () => {
      await openChallenge({ aiEnabled: true });
      component.pickAiTutor('ASSISTED');

      component.pickAiTutor('INHERIT');

      expect(component.aiTutorValue()).toBe('INHERIT');
      expect(saved().usesAi).toBeNull();
      expect(saved().aiMode).toBeUndefined();
    });

    it('turns the AI off for the node with the switch, whatever tutor the challenge uses', async () => {
      await openChallenge({ aiEnabled: true });
      component.pickAiTutor('ASSISTED');

      component.usesAi.set(false);

      expect(component.asksAiTutor()).toBe(false);
      expect(saved()).toMatchObject({ usesAi: false, aiMode: null, agentLevel: null });
    });

    it('ignores a value that is not «inherit» or one of the three tutor types', async () => {
      await openChallenge({ aiEnabled: true });
      component.setAiOrigin('own');
      component.usesAi.set(true);

      component.pickAiTutor('NONE');
      component.pickAiTutor(undefined);

      expect(component.aiTutorChoice()).toBe('SOCRATIC_TUTOR');
      expect(component.aiOrigin()).toBe('own');
    });

    it('shows a saved node that uses the AI without a mode as the Socratic tutor', async () => {
      await openChallenge({ aiEnabled: true, initialUsesAi: true });

      expect(component.aiTutorChoice()).toBe('SOCRATIC_TUTOR');
      expect(component.canSave()).toBe(true);
    });

    it.each([
      ['an agent without a level', { initialAiMode: 'AGENT' as const }],
      ['an agent that reached the dialog with no mode', {}],
    ])('falls back to the default tutor type for %s', async (_name, saved) => {
      await openChallenge({ aiEnabled: true, initialUsesAi: true, ...saved });

      expect(component.aiTutorChoice()).toBe('SOCRATIC_TUTOR');
    });

    it('restores the saved agent level', async () => {
      await openChallenge({
        aiEnabled: true,
        initialUsesAi: true,
        initialAiMode: 'AGENT',
        initialAgentLevel: 'ASSISTED',
      });

      expect(component.aiTutorChoice()).toBe('ASSISTED');
      expect(saved()).toMatchObject({ aiMode: 'AGENT', agentLevel: 'ASSISTED' });
    });

    it('sends no mode while the node does not use the AI', async () => {
      await openChallenge({ aiEnabled: true });
      component.setAiOrigin('own');
      component.usesAi.set(false);

      expect(saved()).toMatchObject({ usesAi: false, aiMode: null, agentLevel: null });
    });

    it('locks the switch and the pill, and says why, once a student started an attempt', async () => {
      await openChallenge({
        aiEnabled: true,
        initialUsesAi: true,
        initialAiMode: 'AGENT',
        initialAgentLevel: 'ASSISTED',
        initialAiLocked: true,
      });
      component.activeTab.set('availability');
      fixture.detectChanges();

      expect(component.aiTutorOptions().every(option => option.disabled)).toBe(true);
      component.pickAiTutor('AGENT');
      component.pickAiTutor('INHERIT');
      expect(component.aiTutorChoice()).toBe('ASSISTED');
      expect(component.aiOrigin()).toBe('own');
      expect(text()).toContain(es.challengeCreate.rules.aiEditLocked);
    });

    describe('on a locked node', () => {
      const lockedAgent = {
        aiEnabled: true,
        initialUsesAi: true,
        initialAiMode: 'AGENT' as const,
        initialAgentLevel: 'ASSISTED' as const,
        initialAiRoles: ['TUTOR'] as const,
        initialAiLocked: true,
      };

      it('ignores every action that would change the AI options', async () => {
        await openChallenge(lockedAgent);

        component.toggleAiRole('CORRECTOR');
        component.setAiOrigin('inherit');
        component.resetGroup('ai');
        component.inheritEverything();
        component.markOwn('ai');

        expect(component.aiOrigin()).toBe('own');
        expect(component.usesAi()).toBe(true);
        expect(component.aiRoles()).toEqual(['TUTOR']);
        expect(component.aiTutorChoice()).toBe('ASSISTED');
      });

      it('disables the assistants and offers no reset of the AI group', async () => {
        await openChallenge(lockedAgent);
        component.activeTab.set('availability');
        fixture.detectChanges();
        const root = fixture.nativeElement as HTMLElement;

        const boxes = Array.from(root.querySelectorAll<HTMLInputElement>('.ai-roles input'));
        expect(boxes.length).toBeGreaterThan(0);
        expect(boxes.every(box => box.disabled)).toBe(true);
        expect(root.querySelector('.ai-roles ~ .group-reset')).toBeNull();
        expect(root.querySelector('.group-reset')).toBeNull();
      });

      it('sends no AI field when something unrelated to the AI is saved', async () => {
        await openChallenge(lockedAgent);

        component.title.set('Parcial renombrado');
        const result = saved();

        expect(result.title).toBe('Parcial renombrado');
        expect(result.usesAi).toBeUndefined();
        expect(result.aiMode).toBeUndefined();
        expect(result.agentLevel).toBeUndefined();
        expect(result.aiRoles).toBeUndefined();
      });
    });

    it('leaves the pill editable when the backend sends no lock', async () => {
      await openChallenge({ aiEnabled: true, initialUsesAi: true });

      expect(component.aiTutorOptions().some(option => option.disabled)).toBe(false);
    });
  });

  it('gives the AI decision back to the challenge when the node stops setting it', async () => {
    await openChallenge({ aiEnabled: true });
    component.setAiOrigin('own');
    component.usesAi.set(true);

    component.setAiOrigin('inherit');

    // `null` is «no override», not «off»: the challenge and the cohort decide again.
    expect(saved().usesAi).toBeNull();
    // The assistants go back with it: `null` is what the backend reads as «the challenge's own».
    expect(saved().aiRoles).toBeNull();
  });

  it('sends an empty list when the node asks for no assistant', async () => {
    await openChallenge({ aiEnabled: true });
    component.setAiOrigin('own');
    component.usesAi.set(true);

    // An explicit «none» is not the same as inheriting: the backend reads an empty list as none.
    expect(saved().aiRoles).toEqual([]);
  });

  it('saves the assistants the node asks for', async () => {
    await openChallenge({ aiEnabled: true });
    component.setAiOrigin('own');
    component.usesAi.set(true);

    component.toggleAiRole('TUTOR');
    component.toggleAiRole('CORRECTOR');

    expect(saved().aiRoles).toEqual(['TUTOR', 'CORRECTOR']);

    component.toggleAiRole('TUTOR');

    expect(saved().aiRoles).toEqual(['CORRECTOR']);
  });

  it('reads the assistants the saved node already asks for', async () => {
    await openChallenge({ aiEnabled: true, initialUsesAi: true, initialAiRoles: ['CORRECTOR'] });

    expect(component.aiOrigin()).toBe('own');
    expect(component.hasAiRole('CORRECTOR')).toBe(true);
    expect(saved().aiRoles).toEqual(['CORRECTOR']);
  });

  it('keeps the assistants of a node whose AI flag still inherits', async () => {
    await openChallenge({ aiEnabled: true, initialUsesAi: null, initialAiRoles: ['TUTOR'] });

    // `null` flag plus a roles override is a valid saved state: opening and saving untouched
    // gives the flag back to the challenge without erasing the assistants.
    expect(component.aiOrigin()).toBe('inherit');
    expect(component.aiRolesOrigin()).toBe('own');
    expect(component.isGroupOwn('ai')).toBe(true);
    expect(saved().usesAi).toBeNull();
    expect(saved().aiRoles).toEqual(['TUTOR']);
  });

  it('keeps an empty assistant override distinct from inheriting them', async () => {
    await openChallenge({ aiEnabled: true, initialUsesAi: null, initialAiRoles: [] });

    expect(component.aiRolesOrigin()).toBe('own');
    expect(saved().aiRoles).toEqual([]);
  });

  it('explains a corrector without a rubric and keeps the role when the teacher keeps editing', async () => {
    rubricStatus = 'missing';
    await openChallenge({ aiEnabled: true });
    component.activeTab.set('availability');
    component.setAiOrigin('own');
    component.usesAi.set(true);

    component.toggleAiRole('CORRECTOR');
    fixture.detectChanges();

    expect(component.correctorRubric()).toBe('missing');
    expect(component.correctorPopoverOpen()).toBe(true);
    expect(text()).toContain(es.entityEditor.ai.correctorRubric.missingShort);

    component.keepEditingCorrector();
    fixture.detectChanges();

    expect(component.correctorPopoverOpen()).toBe(false);
    expect(component.correctorRubricMissing()).toBe(true);
    // The teacher is not blocked: the role stays and the attempt opens with the internal grader.
    expect(saved().aiRoles).toEqual(['CORRECTOR']);
  });

  it('does not warn when the challenge already has a rubric', async () => {
    await openChallenge({ aiEnabled: true });
    component.setAiOrigin('own');
    component.usesAi.set(true);

    component.toggleAiRole('CORRECTOR');
    fixture.detectChanges();

    expect(component.correctorRubric()).toBe('ready');
    expect(component.correctorPopoverOpen()).toBe(false);
  });

  it('opens the rubric of the linked challenge in a new tab', async () => {
    rubricStatus = 'missing';
    const open = vi.spyOn(window, 'open').mockReturnValue(null);
    await openChallenge({ aiEnabled: true });
    component.setAiOrigin('own');
    component.usesAi.set(true);
    component.toggleAiRole('CORRECTOR');

    component.openCorrectorRubric();

    expect(open).toHaveBeenCalledWith(
      expect.stringContaining('/challenges/practical/edit/11111111-1111-1111-1111-111111111111'),
      '_blank',
      'noopener',
    );
    expect(open.mock.calls[0][0]).not.toContain('/setup/');
    expect(open.mock.calls[0][0]).toContain('tab=rubric');
    open.mockRestore();
  });

  it('hides the AI configuration and omits it from the payload on a theoretical challenge', async () => {
    await openChallenge({
      nodeType: 'theoretical-challenge',
      challengeId: '22222222-2222-2222-2222-222222222222',
      initialUsesAi: true,
      initialAiRoles: ['TUTOR', 'CORRECTOR'],
    });

    expect(text()).not.toContain(es.entityEditor.overrides.groups.ai);
    expect(text()).not.toContain(es.entityEditor.ai.rolesLabel);
    expect(component.supportsAiConfig()).toBe(false);
    expect(component.ownGroups()).not.toContain('ai');
    expect(component.inheritedGroups()).not.toContain('ai');

    const result = saved();
    expect(result.usesAi).toBeUndefined();
    expect(result.aiRoles).toBeUndefined();
  });

  it('explains the retries the chosen challenge brings, and hides it without a challenge', async () => {
    await openChallenge({ retriesFromMotor: 2 });

    expect(component.retriesHint()).toBe(
      'Vacío = usa los del desafío (2 intentos que no consumen vidas).',
    );

    component.challengeId.set('');

    expect(component.retriesHint()).toBe('');
  });
});

describe('EntityEditorDialogComponent — portal input binding', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), { provide: ComponentFixtureAutoDetect, useValue: false }],
    });
  });

  it('restores general information when portal inputs bind late', async () => {
    const fixture = TestBed.createComponent(EntityEditorDialogComponent);
    // CDK can construct the view before the parent has bound the restored node inputs.
    await Promise.resolve();
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('initialNodeType', 'practical-challenge');
    fixture.componentRef.setInput('initialTitle', 'Nodo de prueba');
    fixture.componentRef.setInput('initialDescription', 'Descripción del nodo');
    fixture.componentRef.setInput('initialChallengeId', 'created-draft');
    fixture.componentRef.setInput('initialChallengeTitle', 'Otro nombre del desafío');
    fixture.componentRef.setInput('initialAvailable', false);
    fixture.detectChanges();
    expect(fixture.componentInstance.title()).toBe('Nodo de prueba');
    expect(fixture.componentInstance.description()).toBe('Descripción del nodo');
    expect(fixture.componentInstance.challengeId()).toBe('created-draft');
    const titleInput = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'generic-input input',
    );
    expect(titleInput?.value).toBe('Nodo de prueba');
    expect(titleInput?.disabled).toBe(false);
  });

  it('keeps a late-bound reading name editable', async () => {
    const fixture = TestBed.createComponent(EntityEditorDialogComponent);
    await Promise.resolve();
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('initialNodeType', 'theory');
    fixture.componentRef.setInput('initialTitle', 'Lectura de prueba');
    fixture.detectChanges();
    expect(fixture.componentInstance.title()).toBe('Lectura de prueba');
    const titleInput = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'generic-input input',
    );
    expect(titleInput?.disabled).toBe(false);
    fixture.componentInstance.title.set('Edición posterior');
    fixture.detectChanges();
    expect(fixture.componentInstance.title()).toBe('Edición posterior');
  });
});

describe('EntityEditorDialogComponent — quiz questions of the chosen theoretical challenge (el equipo del módulo)', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  /** Renders a saved node with its challenge chosen, seen by the given professor. */
  async function openSaved(options: {
    nodeType: 'practical-challenge' | 'theoretical-challenge';
    challengeId: string;
    currentUserId: string | null;
    isAdmin?: boolean;
  }): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', false);
    fixture.componentRef.setInput('initialTitle', 'Desafío 1');
    fixture.componentRef.setInput('initialNodeType', options.nodeType);
    fixture.componentRef.setInput('initialChallengeId', options.challengeId);
    fixture.componentRef.setInput('challengePool', CHALLENGE_POOL);
    fixture.componentRef.setInput('canCreateChallenge', true);
    fixture.componentRef.setInput('currentUserId', options.currentUserId);
    fixture.componentRef.setInput('isAdmin', options.isAdmin ?? false);
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function actions(): string {
    const element = (fixture.nativeElement as HTMLElement).querySelector('.challenge-card-actions');
    return element?.textContent ?? '';
  }

  const THEORETICAL_ID = '22222222-2222-2222-2222-222222222222';

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
  });

  it('offers an administrator the questions of a challenge someone else authored', async () => {
    await openSaved({
      nodeType: 'theoretical-challenge',
      challengeId: THEORETICAL_ID,
      currentUserId: 'admin-1',
      isAdmin: true,
    });

    expect(component.chosenQuizEdit()).toBe('available');
  });

  it('offers no edit of a theoretical challenge another professor authored', async () => {
    await openSaved({
      nodeType: 'theoretical-challenge',
      challengeId: THEORETICAL_ID,
      currentUserId: 'author-2',
    });

    expect(component.chosenQuizEdit()).toBeNull();
    expect(actions()).not.toContain(es.entityEditor.challengeSummary.edit);
    expect(actions()).toContain(es.entityEditor.challengeSummary.change);
    // La acción no desaparece sin motivo: el motivo se lee en su lugar.
    expect(actions()).toContain(es.entityEditor.challengePicker.editQuestionsNotAuthor);
  });

  it('opens the questions again once the author replaces an archived challenge with a published one', async () => {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', false);
    fixture.componentRef.setInput('initialTitle', 'Desafío 1');
    fixture.componentRef.setInput('initialNodeType', 'theoretical-challenge');
    fixture.componentRef.setInput('initialChallengeId', 'challenge-archived');
    fixture.componentRef.setInput('challengeUnavailable', true);
    fixture.componentRef.setInput('challengePool', CHALLENGE_POOL);
    fixture.componentRef.setInput('canCreateChallenge', true);
    fixture.componentRef.setInput('currentUserId', 'author-1');
    await fixture.whenStable();
    fixture.detectChanges();

    component.selectChallenge(CHALLENGE_POOL.THEORETICAL.challenges[0]);
    fixture.detectChanges();

    expect(component.archivedChallengeChosen()).toBe(false);
    expect(component.chosenQuizEdit()).toBe('available');
  });
});

describe('EntityEditorDialogComponent — exam time limit', () => {
  async function open(
    initialNodeType: 'boss' | 'practical-challenge',
    initialTimeLimitMinutes?: number,
  ): Promise<ComponentFixture<EntityEditorDialogComponent>> {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
    const fixture = TestBed.createComponent(EntityEditorDialogComponent);
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('initialTitle', 'Examen 1');
    fixture.componentRef.setInput('initialNodeType', initialNodeType);
    if (initialTimeLimitMinutes !== undefined) {
      fixture.componentRef.setInput('initialTimeLimitMinutes', initialTimeLimitMinutes);
    }
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  it('requires a positive time limit for an exam', async () => {
    const fixture = await open('boss');
    const component = fixture.componentInstance;

    component.timeLimitField.set('');
    expect(component.timeLimitError()).toBe(es.entityEditor.examTimeRequired);

    component.timeLimitField.set('0');
    expect(component.timeLimitError()).toBe(es.entityEditor.examTimeRequired);

    component.timeLimitField.set('1');
    expect(component.timeLimitError()).toBe('');
  });

  it('keeps zero allowed for a non-exam challenge', async () => {
    const fixture = await open('practical-challenge');

    fixture.componentInstance.timeLimitField.set('0');

    expect(fixture.componentInstance.timeLimitError()).toBe('');
  });
});

describe('EntityEditorDialogComponent — settings the node inherits from its challenge', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  const DEFAULTS: MotorChallengeDefaults = {
    retries: 2,
    timeLimitMinutes: 45,
    allowedItemEffects: ['ABSORB_FAILURE'],
    usesAi: true,
    difficulty: 'hard',
  };

  async function open(
    options: {
      initialTimeLimitMinutes?: number;
      initialAllowedRetries?: number;
      initialDifficulty?: string;
      initialNodeType?: 'practical-challenge' | 'theory';
    } = {},
  ): Promise<void> {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', false);
    fixture.componentRef.setInput('initialTitle', 'Nodo 1');
    fixture.componentRef.setInput(
      'initialNodeType',
      options.initialNodeType ?? 'practical-challenge',
    );
    fixture.componentRef.setInput('initialChallengeId', '11111111-1111-1111-1111-111111111111');
    fixture.componentRef.setInput('challengeDefaults', DEFAULTS);
    if (options.initialTimeLimitMinutes !== undefined) {
      fixture.componentRef.setInput('initialTimeLimitMinutes', options.initialTimeLimitMinutes);
    }
    if (options.initialAllowedRetries !== undefined) {
      fixture.componentRef.setInput('initialAllowedRetries', options.initialAllowedRetries);
    }
    if (options.initialDifficulty !== undefined) {
      fixture.componentRef.setInput('initialDifficulty', options.initialDifficulty);
    }
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function saved(): EditorResult {
    let result: EditorResult | undefined;
    component.saveResult.subscribe(r => (result = r));
    component.save();
    if (!result) throw new Error('The dialog did not emit a result');
    return result;
  }

  it('inherits the time limit from the challenge until the node sets one', async () => {
    await open();

    expect(component.timeLimitOrigin()).toBe('inherit');
    expect(component.inherited().timeLimitMinutes).toBe(45);
    expect(saved().timeLimitMinutes).toBeUndefined();

    component.setTimeLimitOrigin('own');
    component.timeLimitField.set('20');
    expect(saved().timeLimitMinutes).toBe(20);

    // Giving it back empties the field, so the Motor decides again.
    component.setTimeLimitOrigin('inherit');
    expect(component.timeLimitField()).toBe('');
    expect(saved().timeLimitMinutes).toBeUndefined();
  });

  it('inherits the attempts from the challenge until the node sets them', async () => {
    await open();

    expect(component.retriesOrigin()).toBe('inherit');
    expect(component.inherited().retries).toBe(2);
    expect(saved().allowedRetries).toBeUndefined();

    component.setRetriesOrigin('own');
    component.allowedRetriesField.set('5');
    expect(saved().allowedRetries).toBe(5);

    component.setRetriesOrigin('inherit');
    expect(component.allowedRetriesField()).toBe('');
    expect(saved().allowedRetries).toBeUndefined();
  });

  it('gives back every group at once', async () => {
    await open();
    component.setTimeLimitOrigin('own');
    component.timeLimitField.set('20');
    component.setRetriesOrigin('own');
    component.allowedRetriesField.set('5');
    component.setDifficultyOrigin('own');
    component.itemEffects.set(['ABSORB_FAILURE']);

    expect(component.ownGroups()).toEqual(['timeLimit', 'retries', 'difficulty', 'items']);

    component.inheritEverything();

    expect(component.ownGroups()).toEqual([]);
    expect(component.inheritedGroups()).toEqual([
      'timeLimit',
      'retries',
      'difficulty',
      'ai',
      'items',
    ]);
  });

  it('counts the groups a saved node already overrides', async () => {
    await open({
      initialTimeLimitMinutes: 20,
      initialAllowedRetries: 5,
      initialDifficulty: 'easy',
    });

    expect(component.timeLimitOrigin()).toBe('own');
    expect(component.retriesOrigin()).toBe('own');
    expect(component.difficultyOrigin()).toBe('own');
    expect(component.ownGroups()).toEqual(['timeLimit', 'retries', 'difficulty']);
  });

  it('keeps the challenge difficulty while the node inherits it', async () => {
    await open({ initialDifficulty: 'easy' });

    expect(component.difficulty()).toBe('easy');
    expect(saved().difficulty).toBe('easy');

    // Back to the challenge's own difficulty. The node had one saved, so giving it back is a clear.
    component.setDifficultyOrigin('inherit');
    expect(component.difficulty()).toBe('hard');
    expect(saved().difficulty).toBeNull();
  });

  it('does not offer the AI of a reading, which has nothing for it to do', async () => {
    await open({ initialNodeType: 'theory' });

    expect(component.ownGroups()).toEqual([]);
  });
});

describe('EntityEditorDialogComponent — unsaved changes badge', () => {
  it('is clean until a field moves away from what the node had', async () => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
    const fixture = TestBed.createComponent(EntityEditorDialogComponent);
    const component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', false);
    fixture.componentRef.setInput('initialTitle', 'Nodo 1');
    fixture.componentRef.setInput('initialNodeType', 'practical-challenge');
    fixture.componentRef.setInput('initialChallengeId', '11111111-1111-1111-1111-111111111111');
    await fixture.whenStable();

    expect(component.dirty()).toBe(false);

    component.title.set('Nodo 2');
    expect(component.dirty()).toBe(true);

    component.title.set('Nodo 1');
    expect(component.dirty()).toBe(false);
  });
});

describe('EntityEditorDialogComponent — a saved node opens as it was saved', () => {
  async function openSaved(
    inputs: Record<string, unknown>,
  ): Promise<ComponentFixture<EntityEditorDialogComponent>> {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
    const fixture = TestBed.createComponent(EntityEditorDialogComponent);
    const base: Record<string, unknown> = {
      kind: 'node',
      isNew: false,
      initialTitle: 'Nodo 1',
      initialNodeType: 'theoretical-challenge',
      initialChallengeId: '11111111-1111-1111-1111-111111111111',
      ...inputs,
    };
    for (const [key, value] of Object.entries(base)) fixture.componentRef.setInput(key, value);
    await fixture.whenStable();
    return fixture;
  }

  it('is clean with dates saved as the backend sends them, with seconds', async () => {
    const fixture = await openSaved({
      initialAvailableFrom: '2026-11-03T12:00:00Z',
      initialAvailableUntil: '2026-11-10T12:00:00Z',
    });

    expect(fixture.componentInstance.dirty()).toBe(false);
  });

  it('is clean with the difficulty saved as the backend sends it, in capitals', async () => {
    const fixture = await openSaved({ initialDifficulty: 'MEDIUM' });

    expect(fixture.componentInstance.dirty()).toBe(false);
  });

  it('keeps a node that takes no life as it was saved, and offers it as a profile', async () => {
    const fixture = await openSaved({ initialLivesPolicy: 'LLM' });
    const component = fixture.componentInstance;

    expect(component.livesPolicy()).toBe('LLM');
    expect(component.challengeProfile()).toBe('free');
    expect(component.dirty()).toBe(false);
    expect(component.challengeProfileOptions().map(option => option.value)).toEqual([
      'consume',
      'free',
      'recovery',
      'exam',
    ]);

    component.setChallengeProfile('consume');
    expect(component.livesPolicy()).toBe('STANDARD');
    expect(component.dirty()).toBe(true);

    component.setChallengeProfile('free');
    expect(component.livesPolicy()).toBe('LLM');
    expect(component.dirty()).toBe(false);
  });

  it('hides the retry budget on a profile that does not number attempts', async () => {
    const fixture = await openSaved({ initialLivesPolicy: 'STANDARD', initialAllowedRetries: 3 });
    const component = fixture.componentInstance;

    expect(component.retriesEditable()).toBe(true);
    expect(component.retriesOrigin()).toBe('own');

    component.setChallengeProfile('free');
    fixture.detectChanges();
    expect(component.retriesEditable()).toBe(false);
    // The hidden field cannot leave an override behind: the request sends none for this profile.
    expect(component.retriesOrigin()).toBe('inherit');
    expect(component.allowedRetriesField()).toBe('');

    component.setChallengeProfile('recovery');
    fixture.detectChanges();
    expect(component.retriesEditable()).toBe(false);
    expect(component.retriesOrigin()).toBe('inherit');
  });
});

describe('EntityEditorDialogComponent — the challenge pick is staged', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', false);
    fixture.componentRef.setInput('initialTitle', 'Nodo 1');
    fixture.componentRef.setInput('initialNodeType', 'practical-challenge');
    fixture.componentRef.setInput(
      'initialChallengeId',
      CHALLENGE_POOL.PRACTICAL.challenges[0].challengeId,
    );
    fixture.componentRef.setInput('challengePool', CHALLENGE_POOL);
    await fixture.whenStable();
    fixture.detectChanges();
  });

  it('opens the picker with the current challenge already staged', () => {
    component.openChallengeSelection();

    expect(component.challengeSelectionOpen()).toBe(true);
    expect(component.isPendingChallenge(CHALLENGE_POOL.PRACTICAL.challenges[0].challengeId)).toBe(
      true,
    );
  });

  it('does not touch the node while a pick is only staged', () => {
    const chosen: string[] = [];
    component.challengeSelected.subscribe(id => chosen.push(id));

    component.openChallengeSelection();
    component.stageChallenge(CHALLENGE_POOL.THEORETICAL.challenges[0]);

    expect(component.challengeId()).toBe(CHALLENGE_POOL.PRACTICAL.challenges[0].challengeId);
    expect(chosen).toEqual([]);
  });

  it('drops the staged pick when the teacher leaves without confirming', () => {
    const first = CHALLENGE_POOL.PRACTICAL.challenges[0].challengeId;
    component.openChallengeSelection();
    component.stageChallenge(CHALLENGE_POOL.THEORETICAL.challenges[0]);

    component.cancelChallengeSelection();

    expect(component.challengeSelectionOpen()).toBe(false);
    expect(component.challengeId()).toBe(first);
    expect(component.pendingChallengeId()).toBe('');
  });

  it('applies the pick and its modality only when the teacher confirms', () => {
    const chosen: string[] = [];
    component.challengeSelected.subscribe(id => chosen.push(id));
    const second = CHALLENGE_POOL.THEORETICAL.challenges[0];

    component.openChallengeSelection();
    component.stageChallenge(second);
    component.confirmChallengeSelection();

    expect(component.challengeId()).toBe(second.challengeId);
    expect(component.nodeType()).toBe('theoretical-challenge');
    expect(component.challengeSelectionOpen()).toBe(false);
    expect(chosen).toEqual([second.challengeId]);
  });

  it('offers nothing to confirm while the staged pick is the current one', () => {
    component.openChallengeSelection();

    expect(component.canConfirmChallenge()).toBe(false);
  });
});

describe('EntityEditorDialogComponent — exam inside the node options', () => {
  it('turns the node into an exam without dropping its challenge', async () => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
    const fixture = TestBed.createComponent(EntityEditorDialogComponent);
    const component = fixture.componentInstance;
    const challengeId = CHALLENGE_POOL.PRACTICAL.challenges[0].challengeId;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', false);
    fixture.componentRef.setInput('initialTitle', 'Nodo 1');
    fixture.componentRef.setInput('initialNodeType', 'practical-challenge');
    fixture.componentRef.setInput('initialChallengeId', challengeId);
    fixture.componentRef.setInput('challengePool', CHALLENGE_POOL);
    await fixture.whenStable();

    expect(component.showsExamOption()).toBe(true);

    component.setExam(true);

    expect(component.nodeType()).toBe('boss');
    expect(component.isExam()).toBe(true);
    expect(component.challengeId()).toBe(challengeId);

    component.setExam(false);

    expect(component.nodeType()).toBe('practical-challenge');
    expect(component.challengeId()).toBe(challengeId);
  });

  it('makes an exam mandatory and keeps items out of it', async () => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
    const fixture = TestBed.createComponent(EntityEditorDialogComponent);
    const component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', false);
    fixture.componentRef.setInput('initialTitle', 'Nodo 1');
    fixture.componentRef.setInput('initialNodeType', 'practical-challenge');
    fixture.componentRef.setInput('initialIsMandatory', false);
    fixture.componentRef.setInput(
      'initialChallengeId',
      CHALLENGE_POOL.PRACTICAL.challenges[0].challengeId,
    );
    fixture.componentRef.setInput('challengePool', CHALLENGE_POOL);
    await fixture.whenStable();
    expect(component.isMandatory()).toBe(false);

    component.setExam(true);
    expect(component.isMandatory()).toBe(false);
    expect(component.nodeOptionsSummary()).toContain('Obligatorio');

    component.setExam(false);
    expect(component.isMandatory()).toBe(false);
    expect(component.dirty()).toBe(false);

    // The node inherits the whole catalogue: turning the exam on must empty it, not just hide the picker.
    expect(component.itemEffectsInherited()).toBe(true);
    component.setExam(true);
    expect(component.itemEffects()).toEqual([]);
    expect(component.snapshot().allowedItemEffects).toEqual([]);

    component.setItemEffects(['XP_MULTIPLIER']);
    expect(component.itemEffects()).toEqual([]);

    // Back to a plain challenge, the items the node had come back.
    component.setExam(false);
    expect(component.itemEffectsInherited()).toBe(true);
    expect(component.snapshot().allowedItemEffects).toBeUndefined();
  });

  it('empties the items of a node that opens as an exam, or becomes one through the type selector', async () => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
    const fixture = TestBed.createComponent(EntityEditorDialogComponent);
    const component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', false);
    fixture.componentRef.setInput('initialTitle', 'Examen');
    fixture.componentRef.setInput('initialNodeType', 'boss');
    fixture.componentRef.setInput(
      'initialChallengeId',
      CHALLENGE_POOL.PRACTICAL.challenges[0].challengeId,
    );
    fixture.componentRef.setInput('challengePool', CHALLENGE_POOL);
    await fixture.whenStable();

    // Saved without an item list: it must not open (and save) with the whole catalogue.
    expect(component.isExam()).toBe(true);
    expect(component.itemEffects()).toEqual([]);
    // The empty list is the one thing an exam accepts.
    component.setItemEffects([]);
    expect(component.itemEffects()).toEqual([]);

    // Leaving the exam through the type selector gives the earlier items back, once.
    component.changeNodeType('practical-challenge');
    expect(component.itemEffects().length).toBeGreaterThan(0);
    component.changeNodeType('boss');
    expect(component.itemEffects()).toEqual([]);
    component.changeNodeType('practical-challenge');
    expect(component.itemEffects().length).toBeGreaterThan(0);
  });

  it('keeps exam items empty through item reset actions and makes the picker inert', async () => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
    const fixture = TestBed.createComponent(EntityEditorDialogComponent);
    const component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', false);
    fixture.componentRef.setInput('initialTitle', 'Nodo 1');
    fixture.componentRef.setInput('initialNodeType', 'practical-challenge');
    fixture.componentRef.setInput(
      'initialChallengeId',
      CHALLENGE_POOL.PRACTICAL.challenges[0].challengeId,
    );
    fixture.componentRef.setInput('challengePool', CHALLENGE_POOL);
    await fixture.whenStable();

    component.setExam(true);
    component.resetGroup('items');
    component.inheritEverything();

    expect(component.itemEffects()).toEqual([]);
    expect(component.snapshot().allowedItemEffects).toEqual([]);
    expect(component.ownGroups()).not.toContain('items');

    component.activeTab.set('availability');
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const picker = root.querySelector('app-allowed-items-picker');
    expect(picker?.hasAttribute('inert')).toBe(true);
    expect(picker?.classList.contains('is-off')).toBe(true);
    expect(root.querySelector('.group-reset')).toBeNull();
  });
});

describe('EntityEditorDialogComponent — icon of the node', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  async function open(initialIconKey?: string): Promise<void> {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('initialTitle', 'Nodo 1');
    fixture.componentRef.setInput('initialNodeType', 'practical-challenge');
    if (initialIconKey !== undefined) {
      fixture.componentRef.setInput('initialIconKey', initialIconKey);
    }
    await fixture.whenStable();
    fixture.detectChanges();
  }

  it('walks the tabs with next and back, and saves only at the end', async () => {
    await open();

    // This node has no prerequisites, so configuration is the last step.
    expect(component.activeTab()).toBe('identity');
    expect(component.isFirstStep()).toBe(true);
    expect(component.isLastStep()).toBe(false);

    component.nextStep();
    expect(component.activeTab()).toBe('availability');
    expect(component.isLastStep()).toBe(true);

    fixture.detectChanges();
    const lastStep = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(lastStep).toContain(es.entityEditor.save);

    component.previousStep();
    expect(component.activeTab()).toBe('identity');

    fixture.detectChanges();
    const firstStep = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(firstStep).toContain(es.entityEditor.wizard.next);
    expect(firstStep).not.toContain(es.entityEditor.wizard.previous);
  });

  it('in batch mode asks the page for the step instead of changing the tab', async () => {
    await open();
    fixture.componentRef.setInput('batchMode', true);
    const requested: string[] = [];
    component.stepRequested.subscribe(id => requested.push(id));

    component.nextStep();
    expect(requested).toEqual(['availability']);
    expect(component.activeTab()).toBe('identity');

    component.onTabChange('availability');
    expect(requested).toEqual(['availability', 'availability']);
    expect(component.activeTab()).toBe('identity');

    component.activeTab.set('availability');
    component.previousStep();
    expect(requested[2]).toBe('identity');
    expect(component.activeTab()).toBe('availability');
  });

  it('outside batch mode changes the tab and never emits stepRequested', async () => {
    await open();
    let emitted = false;
    component.stepRequested.subscribe(() => (emitted = true));

    component.onTabChange('availability');
    expect(component.activeTab()).toBe('availability');
    component.previousStep();

    expect(component.activeTab()).toBe('identity');
    expect(emitted).toBe(false);
  });

  it('shows the label override on the save button instead of the usual one', async () => {
    await open();
    component.nextStep();
    fixture.componentRef.setInput('saveLabelOverride', 'Crear 3 nodos');
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Crear 3 nodos');
    expect(text).not.toContain(es.entityEditor.save);
  });

  it('exposes the same result that saving emits', async () => {
    await open();
    component.challengeId.set('c1');
    component.nextStep();
    let saved: unknown;
    component.saveResult.subscribe(result => (saved = result));

    component.save();

    expect(saved).toEqual(component.snapshot());
  });

  it('does not move forward while the node has no title', async () => {
    await open();
    component.title.set('');

    component.nextStep();

    // Information is the step that gates the way forward; the form says what is missing.
    expect(component.activeTab()).toBe('identity');
    expect(component.titleFieldError()).not.toBe('');
  });

  it('offers the catalogue as a compact select, one choice per icon', async () => {
    await open();
    const select = (fixture.nativeElement as HTMLElement).querySelector('generic-select');

    expect(select).not.toBeNull();
    expect(component.iconOptions().length).toBe(component.iconKeys.length);
    expect(component.iconOptions().map(option => option.value)).toEqual([...component.iconKeys]);
    // The glyph rides in the option marker; the 3D preview next to the select shows the current one.
    expect(component.iconOptions().every(option => !!option.marker)).toBe(true);
  });

  it('falls back to the icon of the node type until the teacher picks one', async () => {
    await open();

    expect(component.iconKey()).toBeUndefined();
    expect(component.effectiveIconKey()).toBe('generic_sword');
  });

  it('keeps the saved icon and saves the picked one', async () => {
    await open('generic_gem');

    expect(component.effectiveIconKey()).toBe('generic_gem');

    component.setIconKey('generic_skull');

    expect(component.iconKey()).toBe('generic_skull');
  });

  it('ignores an icon the catalogue does not know', async () => {
    await open('generic_gem');

    component.setIconKey('generic_not_an_icon');

    expect(component.iconKey()).toBe('generic_gem');
  });
});

describe('EntityEditorDialogComponent — resources already published for a reading', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  async function open(initialContentId: string): Promise<void> {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [
        provideSpanishI18n(),
        RUBRIC_PROVIDER,
        {
          provide: CourseContentService,
          useValue: { replaceExternal, replaceFile, deleteContent },
        },
      ],
    });
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', false);
    fixture.componentRef.setInput('initialTitle', 'Lectura 1');
    fixture.componentRef.setInput('initialNodeType', 'theory');
    fixture.componentRef.setInput('materials', READY);
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    fixture.componentRef.setInput('initialContentId', initialContentId);
    await fixture.whenStable();
    fixture.detectChanges();
  }

  it('lists the linked resource of a saved reading', async () => {
    await open('mat-1');

    expect(component.visibleResources().map(resource => resource.title)).toEqual([
      'Guía de lectura',
    ]);
    expect(component.hasAssociatedResource()).toBe(true);
  });

  it('asks before removing a published resource and can back out', async () => {
    await open('mat-1');

    component.askRemovePublishedResource(component.visibleResources()[0]);

    expect(component.resourceRemovalOpen()).toBe(true);
    expect(component.resourceToRemove()?.title).toBe('Guía de lectura');

    component.cancelRemovePublishedResource();

    expect(component.resourceRemovalOpen()).toBe(false);
    expect(component.resourceToRemove()).toBeNull();
    expect(component.contentId()).toBe('mat-1');
  });

  it('offers exactly one resource per reading', async () => {
    await open('mat-1');

    expect(component.hasAssociatedResource()).toBe(true);
  });

  it('edits the linked link in place instead of publishing another one', async () => {
    await open('mat-1');
    // The link of a saved reading lives in its own field; the dialog copies it on init.
    component.url.set('https://example.com/guia');

    const linked = component.visibleResources()[0];
    expect(component.canEditResource(linked)).toBe(true);

    component.editResource(linked);
    expect(component.externalModalOpen()).toBe(true);
    expect(component.externalUrl()).toBe('https://example.com/guia');

    component.externalUrl.set('https://example.com/guia-v2');
    component.submitExternalResource();

    // The node's link changed; nothing was published, so the one-resource rule still holds.
    expect(component.url()).toBe('https://example.com/guia-v2');
    expect(component.externalModalOpen()).toBe(false);
  });

  it('offers the edit pencil to replace an uploaded file', async () => {
    await open('mat-1');

    const file = component.visibleResources()[0];
    expect(component.canEditResource(file)).toBe(true);
    expect(component.canReplaceResource(file)).toBe(true);

    component.editResource(file);
    expect(component.uploadModalOpen()).toBe(true);

    component.closeUploadModal();
    expect(component.uploadModalOpen()).toBe(false);
  });

  it('uploads a new version of the file under the same id and deletes nothing', async () => {
    await open('mat-1');
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    replaceFile.mockClear();
    deleteContent.mockClear();
    replaceFile.mockReturnValueOnce(of({ id: 'mat-1', title: 'Guía de lectura' } as CourseContent));

    component.editResource(component.visibleResources()[0]);
    const pdf = new File(['v2'], 'guia-v2.pdf', { type: 'application/pdf' });
    component.selectUploadFiles([pdf]);
    component.submitUpload();

    expect(replaceFile).toHaveBeenCalledWith('mat-1', pdf, 'Lectura 1');
    expect(deleteContent).not.toHaveBeenCalled();
    expect(component.contentId()).toBe('mat-1');
    expect(component.uploadModalOpen()).toBe(false);
  });

  it('keeps the published title when replacing an external link with an empty node title', async () => {
    await open('mat-1');
    fixture.componentRef.setInput('initialResourceType', 'LINK');
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    fixture.componentRef.setInput('initialResourceUrl', 'https://example.com/guide');
    fixture.detectChanges();
    component.title.set('');

    component.editResource(component.visibleResources()[0]);
    component.externalUrl.set('https://example.com/guide-v2');
    replaceExternal.mockClear();
    component.submitExternalResource();

    // Same type: a new version under the same id, with the published title.
    expect(replaceExternal).toHaveBeenCalledWith(
      'mat-1',
      'https://example.com/guide-v2',
      'Guía de lectura',
    );
  });

  it('warns about a legacy link to the YouTube home and does not save it', async () => {
    await open('mat-1');
    component.url.set('https://www.youtube.com');

    component.editResource(component.visibleResources()[0]);
    expect(component.externalUrlNotice()).toBeNull();
    component.onExternalUrlFocusout();
    expect(component.externalUrlNotice()).toEqual({ kind: 'not-a-video' });

    component.submitExternalResource();

    expect(component.externalError()).toBeTruthy();
    expect(component.url()).toBe('https://www.youtube.com');
    expect(component.externalModalOpen()).toBe(true);
  });

  it('rewrites a legacy youtube-nocookie link to the watch format', async () => {
    await open('mat-1');
    component.url.set('https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ');
    publishContent.mockClear();

    component.editResource(component.visibleResources()[0]);
    expect(component.externalResourceType()).toBe('LINK');
    expect(component.externalUrlNotice()).toBeNull();
    expect(component.externalUrl()).toBe('https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ');
    component.submitExternalResource();

    expect(component.url()).toBe('https://www.youtube.com/watch?v=dQw4w9WgXcQ');
    expect(publishContent).not.toHaveBeenCalled();
  });
});

describe('EntityEditorDialogComponent — new node created from a resource already published', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  async function open(initialContentId?: string): Promise<void> {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [
        provideSpanishI18n(),
        RUBRIC_PROVIDER,
        {
          provide: CourseContentService,
          useValue: { replaceExternal, replaceFile, deleteContent },
        },
      ],
    });
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('initialTitle', 'Lectura 1');
    fixture.componentRef.setInput('initialNodeType', 'theory');
    fixture.componentRef.setInput('materials', READY);
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    fixture.componentRef.setInput('initialContentId', initialContentId);
    fixture.componentRef.setInput('canAddResource', true);
    await fixture.whenStable();
    fixture.detectChanges();
  }

  it('shows the preloaded resource in the row of this node, not an empty panel', async () => {
    await open('mat-1');
    fixture.componentRef.setInput('initialResourceType', 'LINK');
    fixture.componentRef.setInput('initialResourceUrl', 'https://example.com/guia');
    fixture.detectChanges();

    expect(component.visibleResources().map(resource => resource.id)).toEqual(['mat-1']);
    expect(component.hasAssociatedResource()).toBe(true);
    expect(component.showSourceCards()).toBe(false);
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Recurso de este nodo');
    expect(text).toContain('Guía de lectura');
  });

  it('keeps the source cards and an empty list when a new node has no preloaded resource', async () => {
    await open(undefined);

    expect(component.visibleResources()).toEqual([]);
    expect(component.showSourceCards()).toBe(true);
  });

  it('does not list twice a resource that is already among the published ones', async () => {
    await open('mat-1');
    component.publishedResources.set([{ id: 'mat-1', title: 'Guía de lectura' }]);
    fixture.detectChanges();

    expect(component.visibleResources().map(resource => resource.id)).toEqual(['mat-1']);
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.uploaded-resources li').length,
    ).toBe(1);
  });
});

describe('EntityEditorDialogComponent — challenge created notice', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  async function openWithNotice(createdNotice = true): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('initialTitle', 'Desafío de Bucles');
    fixture.componentRef.setInput('initialNodeType', 'theoretical-challenge');
    fixture.componentRef.setInput('initialChallengeId', '11111111-1111-1111-1111-111111111111');
    fixture.componentRef.setInput('initialChallengeCreatedNotice', createdNotice);
    fixture.componentRef.setInput('challengePool', CHALLENGE_POOL);
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n()],
    });
  });

  it('renders the created notice callout and announces it when opened with initialChallengeCreatedNotice', async () => {
    await openWithNotice(true);
    expect(text()).toContain('Desafío creado correctamente');
    expect(text()).toContain(
      'El desafío fue creado con éxito y quedó seleccionado para esta actividad.',
    );
    expect(component.liveNotice()).toContain('Desafío creado correctamente');
  });

  it('drops the notice when selecting a different challenge', async () => {
    await openWithNotice(true);
    component.selectChallenge(CHALLENGE_POOL.THEORETICAL.challenges[0]);
    fixture.detectChanges();
    expect(component.challengeCreatedNotice()).toBe(false);
    expect(text()).not.toContain('Desafío creado correctamente');
  });
});

describe('EntityEditorDialogComponent (history tab)', () => {
  const entry = {
    nodeId: 'n-1',
    editedBy: 'u-1',
    editedAt: '2026-10-30T10:00:00Z',
    changedFields: ['name'],
    affectedStudents: 3,
  };
  const getNodeEditLog = vi.fn(() => of([entry]));

  async function open(isNew: boolean): Promise<ComponentFixture<EntityEditorDialogComponent>> {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), { provide: RoadmapDataPort, useValue: { getNodeEditLog } }],
    });
    const fixture = TestBed.createComponent(EntityEditorDialogComponent);
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', isNew);
    fixture.componentRef.setInput('nodeId', 'n-1');
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture;
  }

  it('hides the history tab and never loads the log, even for a saved node', async () => {
    getNodeEditLog.mockClear();
    const fixture = await open(false);

    expect(fixture.componentInstance.tabs().map(tab => tab.id)).not.toContain('history');
    fixture.componentInstance.activeTab.set('history');
    fixture.detectChanges();
    await fixture.whenStable();
    expect(getNodeEditLog).not.toHaveBeenCalled();
  });

  it('has no history tab on a new node', async () => {
    const fixture = await open(true);

    expect(fixture.componentInstance.tabs().map(tab => tab.id)).not.toContain('history');
  });
});

describe('EntityEditorDialogComponent — another professor changes the challenge', () => {
  const AUTHOR = '91acce51-c42a-421f-af24-681d7534c705';

  const version = (versionNumber: number, retries: number) => ({
    id: `v-${versionNumber}`,
    versionNumber,
    title: 'Recursión',
    description: null,
    difficulty: 'MEDIUM',
    mandatory: true,
    retries,
    approvalThreshold: 60,
    changedFields: ['RETRIES'],
    createdBy: AUTHOR,
    createdAt: '2026-11-05T10:00:00Z',
  });

  let versions: ReturnType<typeof vi.fn>;
  let show: ReturnType<typeof vi.fn>;
  let professors: { id: string; name: string }[] = [];
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  /** Runs one watch tick, as the interval and the tab becoming visible do. */
  const poll = (): Promise<void> =>
    (
      component as unknown as {
        pollChanges(): Promise<void>;
      }
    ).pollChanges();

  beforeEach(async () => {
    versions = vi.fn(() => of([version(3, 1)]));
    show = vi.fn();
    professors = [{ id: AUTHOR, name: 'Ana' }];
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [
        provideSpanishI18n(),
        { provide: ToastService, useValue: { show } },
        { provide: ChallengesService, useValue: { getChallengeVersions: versions } },
        { provide: CoursesService, useValue: { getProfessors: () => of(professors) } },
        { provide: RoadmapDataPort, useValue: { getNodeEditLog: () => of([]) } },
      ],
    });
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('nodeId', 'node-1');
    fixture.componentRef.setInput('initialChallengeId', 'challenge-1');
    fixture.componentRef.setInput('initialNodeType', 'practical-challenge');
    fixture.detectChanges();
    await fixture.whenStable();
  });

  it('names the professor, the field and its new value', async () => {
    // The first read only primes the watch: the dialog already shows that version.
    await poll();
    versions.mockReturnValue(of([version(4, 5)]));
    await poll();
    await fixture.whenStable();

    expect(show).toHaveBeenCalledWith(
      'warning',
      'Ana cambió «Intentos sin consumir vidas» a 5',
      undefined,
      8000,
    );
  });

  it('says nothing while the challenge does not change', async () => {
    versions.mockReturnValue(of([version(3, 1)]));
    await poll();
    await poll();
    await fixture.whenStable();

    expect(show).not.toHaveBeenCalled();
  });

  it('falls back to «Otro profesor» when the author cannot be named', async () => {
    professors = [];
    await poll();
    versions.mockReturnValue(of([version(4, 5)]));
    await poll();
    await fixture.whenStable();

    expect(show).toHaveBeenCalledWith(
      'warning',
      'Otro profesor cambió «Intentos sin consumir vidas» a 5',
      undefined,
      8000,
    );
  });
});

describe('EntityEditorDialogComponent — YouTube links in the reading editor', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  async function open(): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    fixture.componentRef.setInput('initialNodeType', 'theory');
    await fixture.whenStable();
    fixture.detectChanges();
    component.title.set('Lectura de prueba');
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  beforeEach(() => {
    publishContent.mockClear();
    publishHtml.mockClear();
    deleteContent.mockClear();
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [
        provideSpanishI18n(),
        { provide: CourseContentService, useValue: { publish: publishContent, deleteContent } },
        { provide: CourseHtmlPageService, useValue: { publish: publishHtml } },
      ],
    });
  });

  it('switches a YouTube video link to an external video and publishes it', async () => {
    await open();
    component.setMaterialSource('link');
    component.onExternalUrlChange('https://youtu.be/dQw4w9WgXcQ');
    fixture.detectChanges();

    expect(component.externalResourceType()).toBe('VIDEO_EXTERNAL');
    expect(component.materialSource()).toBe('video');
    expect(component.externalUrlNotice()).toEqual({ kind: 'switched', normalized: false });
    expect(text()).toContain('Detectamos un enlace de YouTube');

    component.submitExternalResource();
    expect(publishContent).not.toHaveBeenCalled();
    component.commitPendingResource().subscribe();

    expect(publishContent).toHaveBeenCalledWith(
      'cohort-1',
      { type: 'VIDEO_EXTERNAL', title: 'Lectura de prueba', url: 'https://youtu.be/dQw4w9WgXcQ' },
      undefined,
    );
  });

  describe('a resource added to the node is published with it, not before', () => {
    async function addLink(): Promise<void> {
      await open();
      component.setMaterialSource('link');
      component.onExternalUrlChange('https://example.com/guide');
      component.submitExternalResource();
      fixture.detectChanges();
    }

    it('keeps it as a draft: nothing is created until the node is saved', async () => {
      await addLink();

      expect(publishContent).not.toHaveBeenCalled();
      expect(component.pendingResource()).toMatchObject({ title: 'Lectura de prueba' });
      expect(component.hasMaterial()).toBe(true);
      expect(component.visibleResources().map(resource => resource.id)).toEqual([
        component.pendingResourceId,
      ]);
      expect(text()).toContain('Se publica al guardar el nodo');
    });

    it('publishes it first when the node is saved, and the node carries its id', async () => {
      await addLink();
      const saved: { contentId?: string | null }[] = [];
      component.saveResult.subscribe(result => saved.push(result));

      component.save();

      expect(publishContent).toHaveBeenCalledTimes(1);
      expect(saved).toHaveLength(1);
      expect(saved[0]?.contentId).toBe('content-1');
      expect(component.pendingResource()).toBeNull();
    });

    it('does not save the node when publishing fails, and tries again on the next save', async () => {
      await addLink();
      const saved: unknown[] = [];
      component.saveResult.subscribe(result => saved.push(result));
      publishContent.mockReturnValueOnce(throwError(() => new Error('down')));

      component.save();

      expect(saved).toHaveLength(0);
      expect(component.pendingResource()).not.toBeNull();
      expect(component.commitError()).toContain('No pudimos publicar el recurso');
      expect(component.uploadingResource()).toBe(false);

      component.save();

      expect(publishContent).toHaveBeenCalledTimes(2);
      expect(saved).toHaveLength(1);
      expect(component.commitError()).toBe('');
    });

    it('drops it without touching Courses when the teacher removes it', async () => {
      await addLink();
      const [card] = component.visibleResources();

      component.askRemovePublishedResource(card);
      component.confirmRemovePublishedResource();

      expect(component.pendingResource()).toBeNull();
      expect(component.hasMaterial()).toBe(false);
      expect(deleteContent).not.toHaveBeenCalled();
      expect(publishContent).not.toHaveBeenCalled();
    });

    it('changes the draft in place when the teacher edits it', async () => {
      await addLink();
      const [card] = component.visibleResources();

      component.editResource(card);
      component.onExternalUrlChange('https://example.com/other');
      component.submitExternalResource();

      expect(publishContent).not.toHaveBeenCalled();
      expect(component.pendingResource()?.source).toMatchObject({
        kind: 'external',
        url: 'https://example.com/other',
      });
      component.commitPendingResource().subscribe();
      expect(publishContent).toHaveBeenCalledTimes(1);
      expect(publishContent).toHaveBeenCalledWith(
        'cohort-1',
        { type: 'LINK', title: 'Lectura de prueba', url: 'https://example.com/other' },
        undefined,
      );
    });

    it('counts as something typed, so leaving asks first', async () => {
      await addLink();

      expect(component.formDirty()).toBe(true);
    });

    it('waits too when it is a file', async () => {
      await open();
      component.selectUploadFiles([new File(['x'], 'guia.pdf', { type: 'application/pdf' })]);
      component.submitUpload();

      expect(publishContent).not.toHaveBeenCalled();
      expect(component.pendingResource()?.source.kind).toBe('file');
      expect(component.uploadModalOpen()).toBe(false);
      component.commitPendingResource().subscribe();
      expect(publishContent).toHaveBeenCalledWith(
        'cohort-1',
        expect.objectContaining({ type: 'FILE' }),
        undefined,
      );
    });
  });

  it('blocks a YouTube page that is not a video', async () => {
    await open();
    component.setMaterialSource('link');
    component.onExternalUrlChange('https://www.youtube.com');
    fixture.detectChanges();

    expect(component.externalResourceType()).toBe('LINK');
    expect(component.externalUrlNotice()).toBeNull();
    component.onExternalUrlFocusout();
    fixture.detectChanges();
    expect(component.externalUrlNotice()).toEqual({ kind: 'not-a-video' });
    expect(text()).toContain('Ese enlace de YouTube no es un video');

    component.submitExternalResource();

    expect(publishContent).not.toHaveBeenCalled();
    expect(component.externalError()).toContain('Pegá el enlace de un video');
  });

  it('rewrites a youtube-nocookie link before publishing', async () => {
    await open();
    component.setMaterialSource('link');
    component.onExternalUrlChange('https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ');
    fixture.detectChanges();

    expect(component.externalUrl()).toBe('https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ');
    expect(component.externalUrlNotice()).toEqual({ kind: 'switched', normalized: true });

    component.submitExternalResource();
    expect(publishContent).not.toHaveBeenCalled();
    component.commitPendingResource().subscribe();

    expect(publishContent).toHaveBeenCalledWith(
      'cohort-1',
      {
        type: 'VIDEO_EXTERNAL',
        title: 'Lectura de prueba',
        url: 'https://www.youtube.com/watch?v=dQw4w9WgXcQ',
      },
      undefined,
    );
  });

  it('reverts an automatic switch and publishes another site as a link', async () => {
    await open();
    component.setMaterialSource('link');
    component.onExternalUrlChange('https://youtu.be/dQw4w9WgXcQ');
    component.onExternalUrlChange('https://example.com/guide');
    expect(component.externalResourceType()).toBe('LINK');
    expect(component.materialSource()).toBe('link');
    component.submitExternalResource();
    component.commitPendingResource().subscribe();
    expect(publishContent).toHaveBeenCalledWith(
      'cohort-1',
      { type: 'LINK', title: 'Lectura de prueba', url: 'https://example.com/guide' },
      undefined,
    );
  });

  it('preserves the teacher video choice after changing sites', async () => {
    await open();
    component.setMaterialSource('video');
    component.onExternalUrlChange('https://youtu.be/dQw4w9WgXcQ');
    component.onExternalUrlChange('https://example.com/guide');
    expect(component.externalResourceType()).toBe('VIDEO_EXTERNAL');
    expect(component.materialSource()).toBe('video');
  });

  it('requires a YouTube video when the teacher chooses external video', async () => {
    await open();
    component.setMaterialSource('video');
    component.onExternalUrlChange('https://web.telegram.org/a/');
    fixture.detectChanges();

    expect(component.externalUrlNotice()).toBeNull();
    component.submitExternalResource();

    expect(component.externalError()).toContain('enlace de YouTube válido');
    expect(publishContent).not.toHaveBeenCalled();
    expect(component.externalUrl()).toBe('https://web.telegram.org/a/');
  });
});

describe('EntityEditorDialogComponent — nothing typed is lost or saved twice (audit 2026-10-27, theme 05)', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n()],
    });
  });

  async function open(isNew = false): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', isNew);
    fixture.componentRef.setInput('initialTitle', 'Lectura 1');
    fixture.componentRef.setInput('initialNodeType', 'theory');
    fixture.componentRef.setInput('initialUrl', 'https://example.org/guia');
    fixture.componentRef.setInput('materials', { status: 'ready', materials: [] });
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function cancelCount(): () => number {
    let count = 0;
    component.cancelled.subscribe(() => (count += 1));
    return () => count;
  }

  it('ignores a cancellation while the host is saving', async () => {
    await open();
    const cancelled = cancelCount();
    fixture.componentRef.setInput('saving', true);
    fixture.detectChanges();
    component.requestCancel();
    expect(cancelled()).toBe(0);
  });

  it('closes at once when nothing was changed', async () => {
    await open();
    const cancelled = cancelCount();

    component.requestCancel();

    expect(component.discardConfirmationOpen()).toBe(false);
    expect(cancelled()).toBe(1);
  });

  it('asks before discarding a change, and keeps it when the teacher stays', async () => {
    await open();
    const cancelled = cancelCount();
    component.title.set('Lectura 1 revisada');

    component.requestCancel();

    expect(component.discardConfirmationOpen()).toBe(true);
    expect(cancelled()).toBe(0);
    component.keepEditingForm();
    expect(component.title()).toBe('Lectura 1 revisada');
    expect(cancelled()).toBe(0);

    component.requestCancel();
    component.confirmDiscardForm();
    expect(cancelled()).toBe(1);
  });

  it('does not emit a second save while the host is saving the first one', async () => {
    await open(true);
    let saves = 0;
    component.saveResult.subscribe(() => (saves += 1));

    component.save();
    fixture.componentRef.setInput('saving', true);
    // A new node is a wizard: «Guardar» is on its last step only.
    component.activeTab.set(component.tabs().at(-1)!.id as NodeEditorTab);
    fixture.detectChanges();
    component.save();

    expect(saves).toBe(1);
    const footerSave = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
    ].find(button => button.textContent?.includes('Guardando'));
    expect(footerSave?.disabled).toBe(true);
  });

  it('counts the real size of the code instead of a fixed 1 KB', async () => {
    await open(true);
    component.setMaterialSource('html');
    component.setRichContentSource('<p>' + 'a'.repeat(3000) + '</p>');
    fixture.detectChanges();

    expect(component.htmlSizeKb()).toBe(3);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('3 KB de 512 KB');
  });
});

describe('EntityEditorDialogComponent — GitHub repository node editing', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;
  let updateSelection: ReturnType<typeof vi.fn>;
  const repository: CourseContent = {
    id: 'repo-1',
    courseCohortId: 'cohort-1',
    courseSectionId: 'section-1',
    type: 'GITHUB_REPO',
    title: 'Repository',
    externalUrl: 'https://github.com/utn/tp/tree/0123456789abcdef0123456789abcdef01234567',
    repository: {
      owner: 'utn',
      name: 'tp',
      ref: 'main',
      commitSha: '0123456789abcdef0123456789abcdef01234567',
      description: null,
      treeTruncated: false,
      visibility: 'PUBLIC',
    },
    fileName: null,
    contentType: null,
    size: null,
    status: 'READY',
    createdDatetime: '2026-10-10T12:00:00Z',
  };
  const repositoryPreview = {
    repository: repository.repository!,
    entries: [
      { name: 'README.md', path: 'README.md', type: 'FILE' as const, size: 20 },
      { name: 'src', path: 'src', type: 'DIRECTORY' as const, size: null },
      { name: 'main.ts', path: 'src/main.ts', type: 'FILE' as const, size: 30 },
    ],
  };

  beforeEach(() => {
    updateSelection = vi.fn(() => of(repository));
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        RUBRIC_PROVIDER,
        {
          provide: CourseContentService,
          useValue: {
            publish: publishContent,
            listContents: (): unknown => ({
              hasValue: (): boolean => true,
              value: (): CourseContent[] => [repository],
              isLoading: (): boolean => false,
              error: (): undefined => undefined,
              reload: vi.fn(),
            }),
            previewRepository: vi.fn(() => of(repositoryPreview)),
            repositorySelection: vi.fn(() => of({ includePaths: ['README.md'], excludePaths: [] })),
            updateRepositorySelection: updateSelection,
          },
        },
        { provide: CourseHtmlPageService, useValue: { publish: publishHtml } },
        {
          provide: SectionsService,
          useValue: {
            getSectionById: (): unknown => ({
              hasValue: (): boolean => true,
              value: (): { id: string; courseCohortId: string } => ({
                id: 'section-1',
                courseCohortId: 'cohort-1',
              }),
              isLoading: (): boolean => false,
              error: (): undefined => undefined,
              reload: vi.fn(),
            }),
          },
        },
        {
          provide: CohortContextFacade,
          useValue: { cohort: signal(null), canWrite: signal(true) },
        },
        { provide: ToastService, useValue: { success: vi.fn(), error: vi.fn(), warning: vi.fn() } },
      ],
    });
  });

  async function open(): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('initialTitle', 'Lectura del repositorio');
    fixture.componentRef.setInput('initialNodeType', 'theory');
    fixture.componentRef.setInput('initialContentId', repository.id);
    fixture.componentRef.setInput('repositoryContentId', repository.id);
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    fixture.componentRef.setInput('courseSectionId', 'section-1');
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function selectDifferentFiles(): void {
    const editor = fixture.debugElement.query(By.directive(RepositorySelectionPageComponent))
      .componentInstance as RepositorySelectionPageComponent;
    editor.selectAll();
  }

  it('saves the changed file selection before moving to another tab', async () => {
    await open();
    selectDifferentFiles();

    component.onTabChange('availability');

    expect(updateSelection).toHaveBeenCalledWith(
      repository.id,
      { includePaths: [], excludePaths: [] },
      undefined,
    );
    expect(component.activeTab()).toBe('availability');
  });

  it('includes repository changes in the discard confirmation', async () => {
    await open();
    selectDifferentFiles();

    component.requestCancel();

    expect(component.discardConfirmationOpen()).toBe(true);
  });

  it('saves the repository selection before emitting the node result', async () => {
    await open();
    selectDifferentFiles();
    const results: EditorResult[] = [];
    component.saveResult.subscribe(result => results.push(result));

    component.save();
    await fixture.whenStable();

    expect(updateSelection).toHaveBeenCalledTimes(1);
    expect(results).toHaveLength(1);
    expect(results[0]?.contentId).toBe(repository.id);
  });

  it('does not leave a node save pending when the repository selection cannot be saved', async () => {
    await open();
    const editor = fixture.debugElement.query(By.directive(RepositorySelectionPageComponent))
      .componentInstance as RepositorySelectionPageComponent;
    editor.selectNone();
    const results: EditorResult[] = [];
    component.saveResult.subscribe(result => results.push(result));

    component.save();
    expect(editor.canSave()).toBe(false);
    editor.selected.set(new Set(['README.md']));
    editor.saved.emit();
    await fixture.whenStable();

    expect(results).toHaveLength(0);
  });

  it('clears the deferred node save when repository persistence fails', async () => {
    updateSelection
      .mockImplementationOnce(() => throwError(() => new Error('repository save failed')))
      .mockImplementation(() => of(repository));
    await open();
    const editor = fixture.debugElement.query(By.directive(RepositorySelectionPageComponent))
      .componentInstance as RepositorySelectionPageComponent;
    editor.selectAll();
    const results: EditorResult[] = [];
    component.saveResult.subscribe(result => results.push(result));

    component.save();
    await fixture.whenStable();
    editor.selected.set(new Set(['README.md']));
    editor.saved.emit();
    await fixture.whenStable();

    expect(updateSelection).toHaveBeenCalledTimes(1);
    expect(results).toHaveLength(0);
  });
});

describe('EntityEditorDialogComponent — item effects the challenge allows (issue #1954)', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  function defaults(overrides: Partial<MotorChallengeDefaults> = {}): MotorChallengeDefaults {
    return {
      retries: null,
      timeLimitMinutes: null,
      allowedItemEffects: null,
      usesAi: null,
      difficulty: null,
      ...overrides,
    };
  }

  async function open(
    challengeDefaults: MotorChallengeDefaults | null,
    initialItemEffects?: readonly ItemEffect[],
  ): Promise<void> {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', false);
    fixture.componentRef.setInput('initialTitle', 'Nodo 1');
    fixture.componentRef.setInput('initialNodeType', 'practical-challenge');
    fixture.componentRef.setInput('initialChallengeId', '11111111-1111-1111-1111-111111111111');
    fixture.componentRef.setInput('challengeDefaults', challengeDefaults);
    if (initialItemEffects !== undefined) {
      fixture.componentRef.setInput('initialItemEffects', initialItemEffects);
    }
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function saved(): EditorResult {
    let result: EditorResult | undefined;
    component.saveResult.subscribe(r => (result = r));
    component.save();
    if (!result) throw new Error('The dialog did not emit a result');
    return result;
  }

  it('offers every effect while there is no challenge to read', async () => {
    await open(null);

    expect(component.availableItemEffects()).toBeNull();
  });

  it('offers every effect when the challenge does not restrict them', async () => {
    await open(defaults({ itemsAllowed: true }));

    expect(component.availableItemEffects()).toBeNull();
  });

  it('offers only the effects the challenge allows', async () => {
    await open(defaults({ itemsAllowed: true, allowedItemEffects: ['ABSORB_FAILURE'] }));

    expect(component.availableItemEffects()).toEqual(['ABSORB_FAILURE']);
  });

  it('offers no effect when the challenge takes no item', async () => {
    await open(defaults({ itemsAllowed: false }));

    expect(component.availableItemEffects()).toEqual([]);
  });

  it('follows the challenge when its defaults arrive after the editor opened', async () => {
    await open(null);

    fixture.componentRef.setInput(
      'challengeDefaults',
      defaults({ itemsAllowed: true, allowedItemEffects: ['XP_MULTIPLIER'] }),
    );
    fixture.detectChanges();

    expect(component.availableItemEffects()).toEqual(['XP_MULTIPLIER']);
  });

  it('keeps an untouched node without an item override, whatever the challenge allows', async () => {
    await open(defaults({ itemsAllowed: true, allowedItemEffects: ['ABSORB_FAILURE'] }));

    expect(saved().allowedItemEffects).toBeUndefined();
  });

  it('keeps a saved effect the challenge no longer allows when the editor opens', async () => {
    await open(defaults({ itemsAllowed: true, allowedItemEffects: ['ABSORB_FAILURE'] }), [
      'ABSORB_FAILURE',
      'COIN_MULTIPLIER',
    ]);

    expect(component.itemEffects()).toEqual(['ABSORB_FAILURE', 'COIN_MULTIPLIER']);
    expect(saved().allowedItemEffects).toEqual(['ABSORB_FAILURE', 'COIN_MULTIPLIER']);
  });

  it('still saves an empty list as "no item" for the node', async () => {
    await open(defaults({ itemsAllowed: true, allowedItemEffects: ['ABSORB_FAILURE'] }), []);

    expect(saved().allowedItemEffects).toEqual([]);
  });

  describe('a node without an override shows what the challenge really lets in', () => {
    function picker(): AllowedItemsPickerComponent {
      return fixture.debugElement.query(By.directive(AllowedItemsPickerComponent))
        .componentInstance as AllowedItemsPickerComponent;
    }

    it('shows only the challenge effects ticked, not every effect', async () => {
      await open(defaults({ itemsAllowed: true, allowedItemEffects: ['ABSORB_FAILURE'] }));

      expect(component.shownItemEffects()).toEqual(['ABSORB_FAILURE']);
      expect(component.itemEffectsInherited()).toBe(true);
    });

    it('shows nothing ticked when the challenge takes no item', async () => {
      await open(defaults({ itemsAllowed: false }));

      expect(component.shownItemEffects()).toEqual([]);
    });

    it('shows every effect ticked when the challenge does not restrict them', async () => {
      await open(defaults({ itemsAllowed: true }));

      expect(component.shownItemEffects()).toEqual([...ITEM_EFFECTS]);
    });

    it('follows the challenge when its defaults arrive after the editor opened', async () => {
      await open(null);
      expect(component.shownItemEffects()).toEqual([...ITEM_EFFECTS]);

      fixture.componentRef.setInput(
        'challengeDefaults',
        defaults({ itemsAllowed: true, allowedItemEffects: ['XP_MULTIPLIER', 'ABSORB_FAILURE'] }),
      );
      fixture.detectChanges();

      expect(component.shownItemEffects()).toEqual(['ABSORB_FAILURE', 'XP_MULTIPLIER']);
    });

    it('shows a saved override as it was saved', async () => {
      await open(defaults({ itemsAllowed: true, allowedItemEffects: ['ABSORB_FAILURE'] }), [
        'COIN_MULTIPLIER',
      ]);

      expect(component.shownItemEffects()).toEqual(['COIN_MULTIPLIER']);
      expect(component.itemEffectsInherited()).toBe(false);
    });

    it('saves no override when the teacher ticks exactly what the challenge allows', async () => {
      await open(defaults({ itemsAllowed: true, allowedItemEffects: ['ABSORB_FAILURE'] }), []);

      component.setItemEffects(['ABSORB_FAILURE']);

      expect(component.itemEffectsInherited()).toBe(true);
      expect(saved().allowedItemEffects).toBeUndefined();
    });

    it('saves "no item" when the teacher unticks the only allowed effect', async () => {
      await open(defaults({ itemsAllowed: true, allowedItemEffects: ['ABSORB_FAILURE'] }));

      component.setItemEffects([]);

      expect(component.itemEffectsInherited()).toBe(false);
      expect(saved().allowedItemEffects).toEqual([]);
    });

    it('saves a narrower list as the node override', async () => {
      await open(
        defaults({ itemsAllowed: true, allowedItemEffects: ['ABSORB_FAILURE', 'XP_MULTIPLIER'] }),
      );

      component.setItemEffects(['XP_MULTIPLIER']);

      expect(saved().allowedItemEffects).toEqual(['XP_MULTIPLIER']);
    });

    it('reads the same effects in another order as no override', async () => {
      await open(
        defaults({ itemsAllowed: true, allowedItemEffects: ['ABSORB_FAILURE', 'XP_MULTIPLIER'] }),
        [],
      );

      component.setItemEffects(['XP_MULTIPLIER', 'ABSORB_FAILURE']);

      expect(saved().allowedItemEffects).toBeUndefined();
    });

    it('hands the picker the shown effects, and takes its changes back', async () => {
      await open(defaults({ itemsAllowed: true, allowedItemEffects: ['ABSORB_FAILURE'] }));
      component.activeTab.set('availability');
      component.setGroupOpen('items', true);
      fixture.detectChanges();

      expect(picker().selected()).toEqual(['ABSORB_FAILURE']);
      expect(picker().availableEffects()).toEqual(['ABSORB_FAILURE']);

      picker().selected.set([]);

      expect(saved().allowedItemEffects).toEqual([]);
    });
  });
});

describe('EntityEditorDialogComponent — always available, material gate and way back', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  /** A reading node with its material linked; each test adds the inputs it is about. */
  async function open(inputs: Record<string, unknown> = {}): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('initialTitle', 'Lectura 1');
    fixture.componentRef.setInput('initialNodeType', 'theory');
    fixture.componentRef.setInput('materials', READY);
    fixture.componentRef.setInput('initialContentId', 'mat-1');
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function saved(): EditorResult {
    let result: EditorResult | undefined;
    component.saveResult.subscribe(r => (result = r));
    component.save();
    if (!result) throw new Error('The dialog did not emit a result');
    return result;
  }

  function dateFields(): GenericDateTimeField[] {
    return fixture.debugElement
      .queryAll(By.directive(GenericDateTimeField))
      .map(field => field.componentInstance as GenericDateTimeField);
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
  });

  it('opens a saved node without a window with the switch on, and one with a window with it off', async () => {
    await open();
    expect(component.alwaysAvailable()).toBe(true);

    await open({ initialAvailableFrom: '2026-10-24T13:00:00Z' });
    expect(component.alwaysAvailable()).toBe(false);
  });

  it('opens a new node with the switch the restored draft had', async () => {
    await open({ isNew: true, initialAlwaysAvailable: true });
    expect(component.alwaysAvailable()).toBe(true);

    await open({ isNew: true });
    expect(component.alwaysAvailable()).toBe(false);
  });

  it('disables both dates while the switch is on', async () => {
    await open({ isNew: true });
    component.activeTab.set('availability');
    fixture.detectChanges();
    expect(dateFields()).toHaveLength(2);
    expect(dateFields().every(field => field.disabled())).toBe(false);

    component.setAlwaysAvailable(true);
    fixture.detectChanges();

    expect(dateFields().every(field => field.disabled())).toBe(true);
  });

  it('saves no window while the switch is on, even with dates typed', async () => {
    await open({ isNew: true });
    component.setAlwaysAvailable(true);

    const result = saved();

    expect(result.availableFrom).toBeUndefined();
    expect(result.availableUntil).toBeUndefined();
    expect(result.alwaysAvailable).toBe(true);
    // The typed dates stay, so turning the switch off brings them back.
    expect(component.availableFromField()).not.toBe('');
  });

  it('fills a week from now when the switch goes off with both dates empty', async () => {
    await open();
    expect(component.availableFromField()).toBe('');

    component.setAlwaysAvailable(false);

    const now = new Date();
    expect(component.availableFromField()).toBe(dateTimeFieldValue(now));
    expect(component.availableUntilField()).toBe(dateTimeFieldValue(now, 7));
  });

  it('keeps a reading without material on the first step and says what is missing', async () => {
    await open({ initialContentId: undefined });
    component.contentId.set('');

    component.nextStep();

    expect(component.activeTab()).toBe('identity');
    expect(component.canAdvance()).toBe(false);
    expect(component.materialError()).toBe(es.entityEditor.materialRequiredToAdvance);
  });

  it('offers the way back on the last step', async () => {
    await open();
    component.nextStep();
    expect(component.isLastStep()).toBe(true);
    fixture.detectChanges();

    const back = fixture.debugElement
      .queryAll(By.css('generic-button'))
      .find(button =>
        (button.nativeElement as HTMLElement).textContent?.includes(
          es.entityEditor.wizard.previous,
        ),
      );
    expect(back).toBeDefined();
    const previousStep = vi.spyOn(component, 'previousStep');
    back?.triggerEventHandler('click');

    expect(previousStep).toHaveBeenCalledTimes(1);
    expect(component.activeTab()).toBe('identity');
  });
});

describe('EntityEditorDialogComponent — cambio de formato del contenido', () => {
  let fixture: ComponentFixture<EntityEditorDialogComponent>;
  let component: EntityEditorDialogComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EntityEditorDialogComponent],
      providers: [provideSpanishI18n(), RUBRIC_PROVIDER],
    });
  });

  async function openRichNode(): Promise<void> {
    fixture = TestBed.createComponent(EntityEditorDialogComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('kind', 'node');
    fixture.componentRef.setInput('isNew', true);
    fixture.componentRef.setInput('canAddResource', true);
    fixture.componentRef.setInput('initialNodeType', 'theory');
    await fixture.whenStable();
    component.title.set('Lectura de prueba');
    component.setMaterialSource('html');
  }

  it('switches format directly when the current draft is empty', async () => {
    await openRichNode();

    component.setRichContentFormat('markdown');

    expect(component.richContentFormat()).toBe('markdown');
    expect(component.pendingFormatSwitch()).toBeNull();
  });

  it('asks before moving Markdown onto an empty HTML draft, and converts when confirmed', async () => {
    await openRichNode();
    component.setRichContentFormat('markdown');
    component.setRichContentSource('# Hola');

    component.setRichContentFormat('html');

    expect(component.richContentFormat()).toBe('markdown');
    expect(component.pendingFormatSwitch()).toBe('html');
    component.confirmFormatSwitch();
    expect(component.richContentFormat()).toBe('html');
    expect(component.pendingFormatSwitch()).toBeNull();
    expect(component.richContentSources().html).toContain('<h1');
    expect(component.richContentSources().markdown).toBe('# Hola');
  });

  it('asks before moving HTML onto an empty Markdown draft, and keeps the HTML when confirmed', async () => {
    await openRichNode();
    component.setRichContentSource('<h2>Hola</h2>');

    component.setRichContentFormat('markdown');

    expect(component.richContentFormat()).toBe('html');
    expect(component.pendingFormatSwitch()).toBe('markdown');
    component.confirmFormatSwitch();
    expect(component.richContentFormat()).toBe('markdown');
    expect(component.richContentSources()).toEqual({ html: '<h2>Hola</h2>', markdown: '' });
  });

  it('keeps the current format when the teacher cancels the switch', async () => {
    await openRichNode();
    component.setRichContentSource('<h2>Hola</h2>');

    component.setRichContentFormat('markdown');
    component.cancelFormatSwitch();

    expect(component.richContentFormat()).toBe('html');
    expect(component.pendingFormatSwitch()).toBeNull();
    expect(component.richContentSources().html).toBe('<h2>Hola</h2>');
  });

  it('switches directly when the target format already has content', async () => {
    await openRichNode();
    component.richContentSources.set({ html: '<h2>Hola</h2>', markdown: '# Hola' });

    component.setRichContentFormat('markdown');

    expect(component.richContentFormat()).toBe('markdown');
    expect(component.pendingFormatSwitch()).toBeNull();
  });

  /** The segmented control, as the teacher clicks it: its own model changes and emits valueChange. */
  function formatControl(): GenericSegmented {
    return fixture.debugElement.query(By.directive(GenericSegmented))
      .componentInstance as GenericSegmented;
  }

  it('keeps the selector on the real format after the teacher cancels the HTML switch', async () => {
    await openRichNode();
    component.setRichContentFormat('markdown');
    component.setRichContentSource('# Hola');
    fixture.detectChanges();

    formatControl().value.set('html');
    fixture.detectChanges();
    expect(component.pendingFormatSwitch()).toBe('html');
    expect(component.formatSelection()).toBe('html');

    component.cancelFormatSwitch();
    fixture.detectChanges();

    expect(component.formatSelection()).toBe('markdown');
    expect(component.richContentFormat()).toBe('markdown');
    expect(formatControl().value()).toBe('markdown');
  });

  it('lets the teacher write Markdown again after a confirmed switch to HTML and back', async () => {
    await openRichNode();
    component.setRichContentFormat('markdown');
    component.setRichContentSource('# Hola');
    component.setRichContentFormat('html');
    component.confirmFormatSwitch();

    component.setRichContentFormat('markdown');
    expect(component.richContentFormat()).toBe('markdown');
    expect(component.pendingFormatSwitch()).toBeNull();

    component.setRichContentSource('# Hola de nuevo');

    expect(component.richContentSource()).toBe('# Hola de nuevo');
    expect(component.richContentSources().markdown).toBe('# Hola de nuevo');
  });

  it('asks again before replacing an untouched HTML conversion once the Markdown changed', async () => {
    await openRichNode();
    component.setRichContentFormat('markdown');
    component.setRichContentSource('# Hola');
    component.setRichContentFormat('html');
    component.confirmFormatSwitch();
    component.setRichContentFormat('markdown');
    component.setRichContentSource('# Hola cambiado');

    component.setRichContentFormat('html');

    expect(component.richContentFormat()).toBe('markdown');
    expect(component.pendingFormatSwitch()).toBe('html');
    component.confirmFormatSwitch();
    expect(component.richContentFormat()).toBe('html');
    expect(component.richContentSources().html).toContain('cambiado');
    expect(component.richContentSources().markdown).toBe('# Hola cambiado');
  });

  it('keeps HTML the teacher edited by hand, without asking to convert again', async () => {
    await openRichNode();
    component.setRichContentFormat('markdown');
    component.setRichContentSource('# Hola');
    component.setRichContentFormat('html');
    component.confirmFormatSwitch();
    component.setRichContentSource('<p>Mi texto</p>');
    component.setRichContentFormat('markdown');
    component.setRichContentSource('# Hola cambiado');

    component.setRichContentFormat('html');

    expect(component.pendingFormatSwitch()).toBeNull();
    expect(component.richContentFormat()).toBe('html');
    expect(component.richContentSources().html).toBe('<p>Mi texto</p>');
  });

  function markdownFile(content: string, name = 'notas.md'): File {
    return new File([content], name, { type: 'text/markdown' });
  }

  function htmlFile(content: string, name = 'pagina.html'): File {
    return new File([content], name, { type: 'text/html' });
  }

  it('applies a Markdown file directly when the Markdown draft is empty, without asking', async () => {
    await openRichNode();
    component.title.set('');

    await component.selectHtmlFile([markdownFile('# Archivo', 'notas.md')]);

    expect(component.richContentFormat()).toBe('markdown');
    expect(component.richContentSources().markdown).toBe('# Archivo');
    expect(component.pendingFileImport()).toBeNull();
    expect(component.title()).toBe('notas.md');
  });

  it('asks before a Markdown file replaces the Markdown the teacher wrote, and keeps it when cancelled', async () => {
    await openRichNode();
    component.setRichContentFormat('markdown');
    component.setRichContentSource('# Mio');

    await component.selectHtmlFile([markdownFile('# Archivo')]);

    expect(component.pendingFileImport()?.format).toBe('markdown');
    expect(component.pendingFileImport()?.file.name).toBe('notas.md');
    expect(component.richContentSources().markdown).toBe('# Mio');

    component.cancelFileImport();

    expect(component.pendingFileImport()).toBeNull();
    expect(component.richContentFormat()).toBe('markdown');
    expect(component.richContentSources().markdown).toBe('# Mio');
    expect(component.formatSelection()).toBe(component.richContentFormat());
  });

  it('replaces the Markdown the teacher wrote when the file is confirmed', async () => {
    await openRichNode();
    component.setRichContentFormat('markdown');
    component.setRichContentSource('# Mio');
    await component.selectHtmlFile([markdownFile('# Archivo')]);

    component.confirmFileImport();

    expect(component.pendingFileImport()).toBeNull();
    expect(component.richContentFormat()).toBe('markdown');
    expect(component.richContentSources().markdown).toBe('# Archivo');
  });

  it('asks before an HTML file replaces the HTML the teacher wrote, and keeps it when cancelled', async () => {
    await openRichNode();
    component.setRichContentSource('<h2>Mio</h2>');

    await component.selectHtmlFile([htmlFile('<p>Archivo</p>')]);

    expect(component.pendingFileImport()?.format).toBe('html');
    expect(component.pendingFileImport()?.source).toContain('Archivo');
    expect(component.richContentSources().html).toBe('<h2>Mio</h2>');

    component.cancelFileImport();

    expect(component.pendingFileImport()).toBeNull();
    expect(component.richContentFormat()).toBe('html');
    expect(component.richContentSources().html).toBe('<h2>Mio</h2>');

    await component.selectHtmlFile([htmlFile('<p>Archivo</p>')]);
    component.confirmFileImport();

    expect(component.pendingFileImport()).toBeNull();
    expect(component.richContentSources().html).toContain('Archivo');
    expect(component.richContentSources().html).not.toContain('Mio');
  });

  it('applies a Markdown file directly when only the HTML draft has text, and keeps that HTML', async () => {
    await openRichNode();
    component.setRichContentSource('<h2>Hola</h2>');

    await component.selectHtmlFile([markdownFile('# Archivo')]);

    expect(component.richContentFormat()).toBe('markdown');
    expect(component.richContentSources()).toEqual({
      html: '<h2>Hola</h2>',
      markdown: '# Archivo',
    });
    expect(component.pendingFileImport()).toBeNull();
  });

  it('treats an untouched HTML conversion as empty, so a file lands on it directly', async () => {
    await openRichNode();
    component.setRichContentFormat('markdown');
    component.setRichContentSource('# Hola');
    component.setRichContentFormat('html');
    component.confirmFormatSwitch();
    component.setRichContentFormat('markdown');
    expect(component.richContentFormat()).toBe('markdown');

    await component.selectHtmlFile([htmlFile('<p>Archivo</p>')]);

    expect(component.pendingFileImport()).toBeNull();
    expect(component.richContentFormat()).toBe('html');
    expect(component.richContentSources().html).toContain('Archivo');
    expect(component.richContentSources().markdown).toBe('# Hola');
  });

  it('closes the format switch with Escape and leaves nothing pending, in both directions', async () => {
    await openRichNode();
    component.setRichContentFormat('markdown');
    component.setRichContentSource('# Hola');
    fixture.detectChanges();

    formatControl().value.set('html');
    fixture.detectChanges();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();

    expect(component.pendingFormatSwitch()).toBeNull();
    expect(component.richContentFormat()).toBe('markdown');
    expect(formatControl().value()).toBe('markdown');

    component.richContentFormat.set('html');
    component.richContentSources.set({ html: '<h2>Hola</h2>', markdown: '' });
    fixture.detectChanges();
    formatControl().value.set('markdown');
    fixture.detectChanges();
    expect(component.pendingFormatSwitch()).toBe('markdown');

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();

    expect(component.pendingFormatSwitch()).toBeNull();
    expect(component.richContentFormat()).toBe('html');
    expect(formatControl().value()).toBe('html');
  });

  it('asks before leaving when only the inactive format holds code', async () => {
    await openRichNode();
    component.richContentFormat.set('html');
    component.richContentSources.set({ html: '', markdown: '# Solo Markdown' });

    component.requestCloseHtmlEditor();

    expect(component.htmlEditorOpen()).toBe(true);
    expect(component.richContentLeaveConfirmationOpen()).toBe(true);
  });
});
