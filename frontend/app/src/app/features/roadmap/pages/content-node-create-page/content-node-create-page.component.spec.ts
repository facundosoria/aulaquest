import { NO_ERRORS_SCHEMA, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { TPipe } from '../../../../core/i18n';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { CourseContentService } from '../../../courses/data-access/course-content.service';
import { CatalogManageService } from '../../../marketplace/data-access/catalog-manage.service';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { NodeDraftStorage } from '../../data-access/node-draft/node-draft.storage';
import { ContentNodeCreatePageComponent } from './content-node-create-page.component';

const COHORT_ID = 'cohort-1';
const UNIT_ID = 'unit-1';
const RETURN_URL = `/courses/${COHORT_ID}/general/sections/sec-1`;

describe('ContentNodeCreatePageComponent', () => {
  let fixture: ComponentFixture<ContentNodeCreatePageComponent>;
  let navigateByUrl: ReturnType<typeof vi.fn>;
  const addActivityAfterPrevious = vi.fn();
  const addActivityAt = vi.fn();
  const deleteContent = vi.fn();
  const ensureOpen = vi.fn();
  const syncSections = vi.fn();
  const saveNodeEdit = vi.fn();

  const store = {
    roadmapStatus: signal('ready'),
    sections: signal<unknown[]>([]),
    sectionSync: signal({ status: 'idle' }),
    syncSections,
    connections: signal([]),
    courseCohortId: signal(COHORT_ID),
    sectionById: (id: string): { id: string; name: string; activities: never[] } | undefined =>
      id === UNIT_ID ? { id, name: 'Unidad 1', activities: [] } : undefined,
    materialChoicesOf: (): { status: string; materials: never[] } => ({
      status: 'unmatched',
      materials: [],
    }),
    loadMaterials: vi.fn(),
    ensureOpen,
    addActivityAfterPrevious,
    addActivityAt,
    saveNodeEdit,
    requirersOf: () => [],
    failureMessage: (_error: unknown, fallback: string): string => fallback,
  };

  beforeEach(async () => {
    addActivityAfterPrevious.mockReset();
    addActivityAt.mockReset();
    saveNodeEdit.mockReset();
    ensureOpen.mockReset();
    syncSections.mockReset();
    store.sections.set([]);
    deleteContent.mockReset();
    deleteContent.mockReturnValue(of(undefined));
    store.loadMaterials.mockReset();
    // The hosted editor is the one the side panel already tests: here only the page is under test.
    TestBed.overrideComponent(ContentNodeCreatePageComponent, {
      set: { imports: [TPipe], schemas: [NO_ERRORS_SCHEMA] },
    });
    await TestBed.configureTestingModule({
      imports: [ContentNodeCreatePageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: RoadmapStore, useValue: store },
        {
          provide: CohortContextFacade,
          useValue: { cohort: signal(null), canWrite: signal(true) },
        },
        { provide: AuthService, useValue: { currentUser: signal({ id: 'teacher-1' }) } },
        { provide: CourseContentService, useValue: { deleteContent } },
        { provide: TokenStoreService, useValue: { isAdmin: signal(false) } },
        {
          provide: CatalogManageService,
          useValue: {
            catalogResource: (): unknown => ({ error: signal(undefined), value: signal([]) }),
          },
        },
      ],
    }).compileComponents();
    navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);

    fixture = TestBed.createComponent(ContentNodeCreatePageComponent);
    fixture.componentRef.setInput('cohortId', COHORT_ID);
    fixture.componentRef.setInput('sectionId', 'sec-1');
    fixture.componentRef.setInput('nodeUnitId', UNIT_ID);
    fixture.componentRef.setInput('returnUrl', RETURN_URL);
    fixture.detectChanges();
    // The first case pays the cold compile of the page and its editor: on a loaded machine that
    // outruns the 20 s default of the hook, as in the other page specs.
  }, 45_000);

  it('shows the steps and the form skeletons while the roadmap loads', () => {
    store.roadmapStatus.set('loading');
    try {
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('app-form-steps-skeleton')).not.toBeNull();
      expect(host.querySelector('app-form-skeleton')).not.toBeNull();
    } finally {
      store.roadmapStatus.set('ready');
    }
  });

  it('loads an existing node, opens the editor in edit mode and returns with its selection', () => {
    const node = {
      id: 'node-1',
      name: 'Contenido',
      type: 'theory',
      isMandatory: true,
      positionX: 0,
      positionY: 0,
    };
    store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [node], subsections: [] }]);
    fixture.componentRef.setInput('nodeId', node.id);
    fixture.detectChanges();
    expect(fixture.componentInstance.node()).toEqual(node);
    const editor = (fixture.nativeElement as HTMLElement).querySelector<
      HTMLElement & { isNew: boolean }
    >('app-entity-editor-dialog')!;
    expect(editor.isNew).toBe(false);
    saveNodeEdit.mockImplementation(
      (_unit: unknown, _current: unknown, _dto: unknown, _changes: unknown, onOk: () => void) =>
        onOk(),
    );
    fixture.componentInstance.onSave({ title: 'Actualizado', description: '', nodeType: 'theory' });
    expect(saveNodeEdit).toHaveBeenCalledWith(
      UNIT_ID,
      node,
      expect.objectContaining({ name: 'Actualizado' }),
      expect.anything(),
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
    expect(navigateByUrl).toHaveBeenCalledWith(expect.stringContaining('select=node-1'));
  });

  it('keeps the edited reading open and reports a save failure', () => {
    const node = {
      id: 'node-1',
      name: 'Contenido',
      type: 'theory',
      isMandatory: true,
      positionX: 0,
      positionY: 0,
    };
    store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [node], subsections: [] }]);
    fixture.componentRef.setInput('nodeId', node.id);
    fixture.detectChanges();
    saveNodeEdit.mockImplementation(
      (
        _unit: unknown,
        _node: unknown,
        _dto: unknown,
        _changes: unknown,
        _ok: unknown,
        fail: (error: unknown) => void,
      ) => fail(new Error('rejected')),
    );
    fixture.componentInstance.onSave({ title: 'Actualizado', description: '', nodeType: 'theory' });
    expect(fixture.componentInstance.saveError()).not.toBe('');
    expect(fixture.componentInstance.saving()).toBe(false);
    expect(navigateByUrl).not.toHaveBeenCalled();
  });

  it('resumes the saved resource draft once when returning to its unit', () => {
    const drafts = TestBed.inject(NodeDraftStorage);
    drafts.save({
      unitId: UNIT_ID,
      courseSectionId: 'sec-1',
      intent: 'resource',
      knownIds: [],
      savedAt: Date.now(),
      form: {
        title: 'Borrador',
        description: 'Texto',
        url: '',
        isMandatory: true,
        heading: 'Content',
        nodeType: 'theory',
      },
    });
    fixture.componentRef.setInput('resumeNodeDraft', '1');
    fixture.detectChanges();
    expect(fixture.componentInstance.draft()?.form.title).toBe('Borrador');
    expect(drafts.peek(UNIT_ID)).toBeNull();
  });

  it('opens the course roadmap and reads the files of the unit on its own store', () => {
    expect(ensureOpen).toHaveBeenCalledWith(COHORT_ID);
    expect(store.loadMaterials).toHaveBeenCalled();
  });

  it('finds the unit of the Courses section when its own store does not have the id it was sent with', () => {
    store.sections.set([
      {
        id: 'unit-new',
        name: 'Subsección nueva',
        courseSectionId: 'sec-1',
        order: 1,
        activities: [],
        subsections: [],
      },
    ]);
    fixture.componentRef.setInput('nodeUnitId', 'unknown-unit');
    fixture.detectChanges();

    expect(fixture.componentInstance.unit()?.id).toBe('unit-new');
    expect(fixture.componentInstance.unitMissing()).toBe(false);
    expect(syncSections).not.toHaveBeenCalled();
  });

  it('syncs Courses once when the unit is nowhere, before giving up', () => {
    fixture.componentRef.setInput('nodeUnitId', 'unknown-unit');
    fixture.detectChanges();

    expect(syncSections).toHaveBeenCalledTimes(1);
    expect(syncSections).toHaveBeenCalledWith({ quiet: true });
  });

  it('goes back to the course page it came from', () => {
    expect(fixture.componentInstance.exitUrl()).toBe(RETURN_URL);
    expect(TestBed.inject(Router).serializeUrl(fixture.componentInstance.backLink())).toBe(
      RETURN_URL,
    );
  });

  it('publishes the files in the Courses section of the route', () => {
    expect(fixture.componentInstance.courseSectionId()).toBe('sec-1');
  });

  it('creates the reading at the end of the unit and returns to the course', () => {
    addActivityAfterPrevious.mockImplementation((_unit: string, _dto: unknown, done: () => void) =>
      done(),
    );

    fixture.componentInstance.onSave({
      title: 'Apunte de listas',
      description: '',
      nodeType: 'theory',
      isMandatory: true,
    });

    expect(addActivityAfterPrevious).toHaveBeenCalledTimes(1);
    expect(addActivityAfterPrevious.mock.calls[0]?.[0]).toBe(UNIT_ID);
    expect(addActivityAfterPrevious.mock.calls[0]?.[1]).toMatchObject({
      name: 'Apunte de listas',
      type: 'theory',
    });
    expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
    expect(fixture.componentInstance.saving()).toBe(false);
  });

  it('saves the rule at the end of the unit when the teacher set one', () => {
    fixture.componentInstance.onSave({
      title: 'Lectura con reglas',
      description: '',
      nodeType: 'theory',
      isMandatory: true,
      ruleIds: ['node-a'],
      ruleMode: 'AND',
    });

    expect(addActivityAfterPrevious).not.toHaveBeenCalled();
    expect(addActivityAt).toHaveBeenCalledTimes(1);
    expect(addActivityAt.mock.calls[0]?.[0]).toBe(UNIT_ID);
    expect(addActivityAt.mock.calls[0]?.[2]).toBe('__end');
    expect(addActivityAt.mock.calls[0]?.[5]).toMatchObject({ op: 'AND' });
  });

  it('keeps the page when the save fails, ready to try again', () => {
    addActivityAfterPrevious.mockImplementation(
      (_unit: string, _dto: unknown, _done: () => void, failed: () => void) => failed(),
    );

    fixture.componentInstance.onSave({
      title: 'Apunte',
      description: '',
      nodeType: 'theory',
      isMandatory: true,
    });

    expect(navigateByUrl).not.toHaveBeenCalled();
    expect(fixture.componentInstance.saving()).toBe(false);
  });

  it('does not create a reading without a title', () => {
    fixture.componentInstance.onSave({
      title: '   ',
      description: '',
      nodeType: 'theory',
      isMandatory: true,
    });

    expect(addActivityAfterPrevious).not.toHaveBeenCalled();
    expect(addActivityAt).not.toHaveBeenCalled();
  });

  it('can be left right away when nothing was typed', () => {
    expect(fixture.componentInstance.canLeave('/courses')).toBe(true);
    expect(fixture.componentInstance.pendingNavigation()).toBeNull();
  });

  describe('leaving with resources published from the page', () => {
    function holdResources(resources: { id: string; title: string }[]): void {
      // The hosted editor is not rendered here: stand in for what the page reads from it.
      const fakeEditor = {
        publishedResources: (): { id: string; title: string }[] => resources,
        formDirty: (): boolean => false,
      };
      (fixture.componentInstance as unknown as { editor: () => unknown }).editor = (): unknown =>
        fakeEditor;
    }

    it('asks before leaving instead of leaving the resources loose', () => {
      holdResources([{ id: 'r1', title: 'Apunte.pdf' }]);

      fixture.componentInstance.cancel();

      expect(navigateByUrl).not.toHaveBeenCalled();
      expect(fixture.componentInstance.pendingNavigation()).toEqual({ url: RETURN_URL });
      expect(fixture.componentInstance.sessionResourceNames()).toBe('Apunte.pdf');
    });

    it('holds the route guard while a resource is published and no node is saved', () => {
      holdResources([{ id: 'r1', title: 'Apunte.pdf' }]);

      expect(fixture.componentInstance.canLeave('/courses')).toBe(false);
      expect(fixture.componentInstance.pendingNavigation()).toEqual({ url: '/courses' });
    });

    it('does not let the teacher leave with the resources loose', () => {
      holdResources([{ id: 'r1', title: 'Apunte.pdf' }]);
      fixture.componentInstance.cancel();

      fixture.componentInstance.confirmLeave();

      expect(deleteContent).not.toHaveBeenCalled();
      expect(navigateByUrl).not.toHaveBeenCalled();
      expect(fixture.componentInstance.pendingNavigation()).not.toBeNull();
    });

    it('deletes every resource published from the page and then leaves', () => {
      holdResources([
        { id: 'r1', title: 'Apunte.pdf' },
        { id: 'r2', title: 'Enlace' },
      ]);
      fixture.componentInstance.cancel();

      fixture.componentInstance.removeResourcesAndLeave();

      expect(deleteContent).toHaveBeenCalledWith('r1', { quiet: true });
      expect(deleteContent).toHaveBeenCalledWith('r2', { quiet: true });
      expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
      expect(fixture.componentInstance.removingResources()).toBe(false);
    });

    it('stays when a resource cannot be deleted, and says so', () => {
      holdResources([{ id: 'r1', title: 'Apunte.pdf' }]);
      deleteContent.mockReturnValue(throwError(() => new Error('boom')));
      fixture.componentInstance.cancel();

      fixture.componentInstance.removeResourcesAndLeave();

      expect(navigateByUrl).not.toHaveBeenCalled();
      expect(fixture.componentInstance.removalFailed()).toBe(true);
      expect(fixture.componentInstance.pendingNavigation()).not.toBeNull();
    });

    it('leaves right away when nothing was published', () => {
      holdResources([]);

      fixture.componentInstance.cancel();

      expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
    });
  });

  describe('several resources in one load (tabs)', () => {
    interface Fake {
      title: ReturnType<typeof signal<string>>;
      publishedResources: ReturnType<typeof signal<{ id: string; title: string }[]>>;
      formDirty: ReturnType<typeof signal<boolean>>;
      activeTab: ReturnType<typeof signal<string>>;
      uploadingResource: ReturnType<typeof signal<boolean>>;
      saveBlocked: ReturnType<typeof signal<boolean>>;
      canAdvance: ReturnType<typeof vi.fn>;
      canSave: ReturnType<typeof vi.fn>;
      save: ReturnType<typeof vi.fn>;
      nextStep: ReturnType<typeof vi.fn>;
    }

    function fakeEditor(
      init: {
        title?: string;
        resources?: { id: string; title: string }[];
        dirty?: boolean;
        canAdvance?: boolean;
        canSave?: boolean;
        /** Publishing the resource of the tab fails. */
        commitFails?: boolean;
        shared?: Record<string, unknown>;
      } = {},
    ): Fake & Record<string, unknown> {
      const title = signal(init.title ?? '');
      return {
        title,
        canSave: vi.fn(() => init.canSave ?? true),
        commitError: signal('No pudimos publicar el recurso'),
        commitPendingResource: vi.fn(() =>
          init.commitFails ? throwError(() => new Error('publish')) : of(undefined),
        ),
        save: vi.fn(),
        snapshot: (): Record<string, unknown> => ({
          title: title().trim(),
          description: '',
          nodeType: 'theory',
          url: '',
          contentId: 'content-' + title().trim(),
          available: true,
          isMandatory: true,
          ...init.shared,
        }),
        publishedResources: signal(init.resources ?? []),
        formDirty: signal(init.dirty ?? false),
        activeTab: signal('identity'),
        uploadingResource: signal(false),
        uploadModalOpen: signal(false),
        externalModalOpen: signal(false),
        htmlEditorOpen: signal(false),
        saveBlocked: signal(false),
        canAdvance: vi.fn(() => init.canAdvance ?? true),
        nextStep: vi.fn(),
        setGroupOpen: vi.fn(),
        tabs: (): { id: string; label: string }[] => [
          { id: 'identity', label: 'Datos' },
          { id: 'availability', label: 'Disponibilidad' },
          { id: 'rules', label: 'Reglas' },
        ],
      };
    }

    type Page = ContentNodeCreatePageComponent;

    /** Mounts a page whose hosted editors are the given stand-ins (the real one is not rendered here). */
    function mount(fakes: unknown[]): {
      page: Page;
      root: HTMLElement;
      view: ComponentFixture<Page>;
    } {
      const view = TestBed.createComponent(ContentNodeCreatePageComponent);
      view.componentRef.setInput('cohortId', COHORT_ID);
      view.componentRef.setInput('sectionId', 'sec-1');
      view.componentRef.setInput('nodeUnitId', UNIT_ID);
      view.componentRef.setInput('returnUrl', RETURN_URL);
      const page = view.componentInstance;
      const internals = page as unknown as { editor: () => unknown; editors: () => unknown };
      internals.editor = (): unknown => fakes[0];
      internals.editors = (): unknown => fakes;
      view.detectChanges();
      return { page, root: view.nativeElement as HTMLElement, view };
    }

    function editorElements(root: HTMLElement): (HTMLElement & { batchMode?: boolean })[] {
      return Array.from(root.querySelectorAll('app-entity-editor-dialog'));
    }

    function addTabs(page: Page, view: ComponentFixture<Page>, count: number): void {
      for (let i = 0; i < count; i++) page.addSlot();
      view.detectChanges();
    }

    it('with one tab shows no strip and leaves the editor out of the load mode', () => {
      const { page, root } = mount([fakeEditor()]);

      expect(page.batch()).toBe(false);
      expect(root.querySelector('[role="tablist"]')).toBeNull();
      const [editor] = editorElements(root);
      expect(editor?.batchMode).toBe(false);
      expect(editor?.hidden).toBe(false);
      expect(editor?.getAttribute('role')).toBeNull();
      expect(root.querySelector('.cn-batch-add')).not.toBeNull();
    });

    it('adds a tab that becomes the active one and turns the editors into steps of the load', () => {
      const fakes = [fakeEditor({ title: 'Lectura 1' }), fakeEditor()];
      const { page, root, view } = mount(fakes);

      page.addSlot();
      view.detectChanges();

      expect(page.batch()).toBe(true);
      expect(page.activeSlotId()).toBe('slot-2');
      const tabs = Array.from(root.querySelectorAll<HTMLElement>('[role="tab"]'));
      expect(tabs.map(tab => tab.textContent?.trim())).toEqual(['Lectura 1', 'Recurso 2']);
      expect(tabs.map(tab => tab.getAttribute('aria-selected'))).toEqual(['false', 'true']);
      expect(tabs.map(tab => tab.getAttribute('tabindex'))).toEqual(['-1', '0']);
      const [first, second] = editorElements(root);
      expect(first?.batchMode).toBe(true);
      expect(first?.hidden).toBe(true);
      expect(second?.hidden).toBe(false);
      expect(second?.getAttribute('role')).toBe('group');
    });

    it('keeps what was typed when going back to another tab', () => {
      const fakes = [fakeEditor({ title: 'Primero' }), fakeEditor({ title: 'Segundo' })];
      const { page, root, view } = mount(fakes);
      addTabs(page, view, 1);

      expect(page.selectSlot('slot-1')).toBe(true);
      view.detectChanges();

      const [first, second] = editorElements(root);
      expect(first?.hidden).toBe(false);
      expect(second?.hidden).toBe(true);
      expect(fakes[0]?.title()).toBe('Primero');
      expect(fakes[1]?.title()).toBe('Segundo');
    });

    it('stops at 8 tabs and says why', () => {
      const { page, root, view } = mount(Array.from({ length: 8 }, () => fakeEditor()));

      addTabs(page, view, 10);

      expect(page.slots().length).toBe(8);
      expect(page.canAddSlot()).toBe(false);
      expect(root.querySelector('#cn-batch-max')?.textContent).toContain('8');
    });

    it('does not leave a tab while its upload is running, nor add one', () => {
      const fakes = [fakeEditor(), fakeEditor()];
      const { page, view } = mount(fakes);
      addTabs(page, view, 1);
      fakes[1]?.uploadingResource.set(true);

      expect(page.selectSlot('slot-1')).toBe(false);
      expect(page.activeSlotId()).toBe('slot-2');
      page.addSlot();
      expect(page.slots().length).toBe(2);
    });

    it('opens the first tab that lacks its name or resource before the shared steps', () => {
      const fakes = [fakeEditor(), fakeEditor({ canAdvance: false }), fakeEditor()];
      const { page, view } = mount(fakes);
      addTabs(page, view, 2);
      page.selectSlot('slot-1');

      page.goToStep('availability');

      expect(page.activeSlotId()).toBe('slot-2');
      expect(fakes[1]?.nextStep).toHaveBeenCalledTimes(1);
      expect(fakes[0]?.activeTab()).toBe('identity');
    });

    it('opens the shared steps once every tab is ready, and going back is free', () => {
      const fakes = [fakeEditor(), fakeEditor()];
      const { page, root, view } = mount(fakes);
      addTabs(page, view, 1);

      page.goToStep('availability');
      view.detectChanges();

      expect(fakes[0]?.activeTab()).toBe('availability');
      const [first, second] = editorElements(root);
      expect(first?.hidden).toBe(false);
      expect(second?.hidden).toBe(true);
      expect(root.querySelector('[role="tablist"]')).toBeNull();
      expect(root.textContent).toContain('(2)');

      page.goToStep('identity');
      view.detectChanges();
      expect(fakes[0]?.activeTab()).toBe('identity');
      expect(root.querySelector('[role="tablist"]')).not.toBeNull();
    });

    it('does not offer to close the first tab while there are others', () => {
      const { page, root, view } = mount([fakeEditor(), fakeEditor()]);
      addTabs(page, view, 1);

      const [first, second] = page.slots();
      expect(page.closable(first)).toBe(false);
      expect(page.closable(second)).toBe(true);
      expect(root.querySelectorAll('.cn-batch-close').length).toBe(1);
    });

    it('closes an empty tab right away and moves to its neighbour', () => {
      const { page, view } = mount([fakeEditor(), fakeEditor()]);
      addTabs(page, view, 1);

      page.askCloseSlot('slot-2');

      expect(page.pendingClose()).toBeNull();
      expect(page.slots().map(slot => slot.id)).toEqual(['slot-1']);
      expect(page.activeSlotId()).toBe('slot-1');
      expect(page.batch()).toBe(false);
    });

    it('asks before closing a tab with typed text, and keeps it if the teacher stays', () => {
      const { page, view } = mount([fakeEditor(), fakeEditor({ dirty: true })]);
      addTabs(page, view, 1);

      page.askCloseSlot('slot-2');
      expect(page.pendingClose()).toEqual({ slotId: 'slot-2', kind: 'text' });

      page.cancelClose();
      expect(page.slots().length).toBe(2);
      expect(deleteContent).not.toHaveBeenCalled();
    });

    it('deletes the uploaded resource when closing its tab is confirmed', () => {
      const fakes = [
        fakeEditor(),
        fakeEditor({ resources: [{ id: 'r9', title: 'Guia.pdf' }], dirty: true }),
      ];
      const { page, view } = mount(fakes);
      addTabs(page, view, 1);

      page.askCloseSlot('slot-2');
      expect(page.pendingClose()).toEqual({ slotId: 'slot-2', kind: 'resource' });
      expect(page.closeResourceNames()).toBe('Guia.pdf');
      expect(deleteContent).not.toHaveBeenCalled();

      page.confirmClose();

      expect(deleteContent).toHaveBeenCalledWith('r9', { quiet: true });
      expect(page.slots().map(slot => slot.id)).toEqual(['slot-1']);
      expect(page.pendingClose()).toBeNull();
    });

    it('keeps the tab and says so when its resource cannot be deleted', () => {
      const fakes = [fakeEditor(), fakeEditor({ resources: [{ id: 'r9', title: 'Guia.pdf' }] })];
      const { page, view } = mount(fakes);
      addTabs(page, view, 1);
      deleteContent.mockReturnValue(throwError(() => new Error('boom')));

      page.askCloseSlot('slot-2');
      page.confirmClose();

      expect(page.slots().length).toBe(2);
      expect(page.closeFailed()).toBe(true);
      expect(page.pendingClose()).not.toBeNull();
      expect(page.closing()).toBe(false);
    });

    it('does not close a tab while its upload runs', () => {
      const fakes = [fakeEditor(), fakeEditor()];
      const { page, view } = mount(fakes);
      addTabs(page, view, 1);
      fakes[1]?.saveBlocked.set(true);

      page.askCloseSlot('slot-2');

      expect(page.slots().length).toBe(2);
      expect(page.pendingClose()).toBeNull();
    });

    it('moves between tabs with the arrows, Home and End', () => {
      const { page, view } = mount([fakeEditor(), fakeEditor(), fakeEditor()]);
      addTabs(page, view, 2);
      const press = (key: string, index: number): void =>
        page.onTabKeydown(new KeyboardEvent('keydown', { key, cancelable: true }), index);

      expect(page.activeSlotId()).toBe('slot-3');
      press('ArrowRight', 2);
      expect(page.activeSlotId()).toBe('slot-1');
      press('ArrowLeft', 0);
      expect(page.activeSlotId()).toBe('slot-3');
      press('Home', 2);
      expect(page.activeSlotId()).toBe('slot-1');
      press('End', 0);
      expect(page.activeSlotId()).toBe('slot-3');
    });

    it('closes the tab in focus with Delete, but never the first one', () => {
      const { page, view } = mount([fakeEditor(), fakeEditor(), fakeEditor()]);
      addTabs(page, view, 2);
      const press = (index: number): void =>
        page.onTabKeydown(new KeyboardEvent('keydown', { key: 'Delete', cancelable: true }), index);

      press(0);
      expect(page.slots().length).toBe(3);
      press(1);
      expect(page.slots().map(slot => slot.id)).toEqual(['slot-1', 'slot-3']);
    });

    it('warns softly when two tabs share a name, without blocking anything', () => {
      const fakes = [fakeEditor({ title: 'Guía' }), fakeEditor({ title: ' guía ' })];
      const { page, root, view } = mount(fakes);
      addTabs(page, view, 1);

      expect(page.duplicateTitle()).toBe(true);
      expect(root.querySelector('.cn-batch-note')).not.toBeNull();
      fakes[1]?.title.set('Otra');
      expect(page.duplicateTitle()).toBe(false);
    });

    it('lists the resources of every tab when leaving, and deletes them all', () => {
      const fakes = [
        fakeEditor({ resources: [{ id: 'r1', title: 'Apunte.pdf' }] }),
        fakeEditor({ resources: [{ id: 'r2', title: 'Enlace' }] }),
      ];
      const { page, view } = mount(fakes);
      addTabs(page, view, 1);

      page.cancel();

      expect(page.pendingNavigation()).toEqual({ url: RETURN_URL });
      expect(page.sessionResourceNames()).toBe('Apunte.pdf, Enlace');
      page.removeResourcesAndLeave();
      expect(deleteContent).toHaveBeenCalledWith('r1', { quiet: true });
      expect(deleteContent).toHaveBeenCalledWith('r2', { quiet: true });
      expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
    });

    it('holds the route guard for what was typed in a tab that is not on screen', () => {
      const { page, view } = mount([fakeEditor(), fakeEditor({ dirty: true })]);
      addTabs(page, view, 1);
      page.selectSlot('slot-1');

      expect(page.canLeave('/courses')).toBe(false);
    });

    describe('creating the nodes', () => {
      interface Pending {
        dto: { name: string; contentId?: string };
        position: string;
        onOk: (created?: { id: string }) => void;
        onError: (error?: unknown) => void;
        rule: unknown;
        options: unknown;
      }
      let pending: Pending[];

      beforeEach(() => {
        pending = [];
        addActivityAt.mockImplementation(
          (
            _unit: string,
            dto: Pending['dto'],
            position: string,
            onOk: Pending['onOk'],
            onError: Pending['onError'],
            rule: unknown,
            options: unknown,
          ) => pending.push({ dto, position, onOk, onError, rule, options }),
        );
      });

      const SHARED = { ruleIds: ['node-a'], ruleMode: 'AND', isMandatory: false, available: false };

      function three(extra: { second?: Parameters<typeof fakeEditor>[0] } = {}): {
        page: Page;
        view: ComponentFixture<Page>;
        fakes: ReturnType<typeof fakeEditor>[];
      } {
        const fakes = [
          fakeEditor({ title: 'Primero', shared: SHARED }),
          fakeEditor({ title: 'Segundo', ...extra.second }),
          fakeEditor({ title: 'Tercero' }),
        ];
        const { page, view } = mount(fakes);
        addTabs(page, view, 2);
        return { page, view, fakes };
      }

      const save = (page: Page): void =>
        page.onSave({ title: 'Primero', description: '', nodeType: 'theory' });

      it('creates one node per tab, in order, each one only after the previous one finished', () => {
        const { page } = three();

        save(page);

        expect(page.saving()).toBe(true);
        expect(pending.map(call => call.dto.name)).toEqual(['Primero']);
        pending[0]?.onOk({ id: 'n1' });
        expect(pending.map(call => call.dto.name)).toEqual(['Primero', 'Segundo']);
        pending[1]?.onOk({ id: 'n2' });
        expect(pending.map(call => call.dto.name)).toEqual(['Primero', 'Segundo', 'Tercero']);
        expect(navigateByUrl).not.toHaveBeenCalled();
        pending[2]?.onOk({ id: 'n3' });

        expect(addActivityAfterPrevious).not.toHaveBeenCalled();
        expect(pending.every(call => call.position === '__end')).toBe(true);
        expect(pending.map(call => call.dto.contentId)).toEqual([
          'content-Primero',
          'content-Segundo',
          'content-Tercero',
        ]);
        expect(pending.map(call => call.options)).toEqual([
          { silent: true, awaitReload: true },
          { silent: true, awaitReload: true },
          { silent: false, awaitReload: true },
        ]);
        expect(page.saving()).toBe(false);
        expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
      });

      it('gives every node the availability and the prerequisites of the first tab', () => {
        const { page } = three();

        save(page);
        pending[0]?.onOk({ id: 'n1' });
        pending[1]?.onOk({ id: 'n2' });

        for (const call of pending) {
          expect(call.rule).toMatchObject({ op: 'AND' });
          expect(call.dto).toMatchObject({ isMandatory: false, available: false });
        }
        expect(pending[1]?.rule).toEqual(pending[0]?.rule);
      });

      it('creates nothing when a tab cannot be saved, and opens it to say what is missing', () => {
        const { page, fakes } = three({ second: { canSave: false } });

        save(page);

        expect(addActivityAt).not.toHaveBeenCalled();
        expect(page.activeSlotId()).toBe('slot-2');
        expect(fakes[1]?.save).toHaveBeenCalledTimes(1);
        expect(fakes[0]?.activeTab()).toBe('identity');
        expect(page.saving()).toBe(false);
      });

      it('keeps the nodes already created when one fails, says which, and retries only the rest', () => {
        const { page, fakes } = three();

        save(page);
        pending[0]?.onOk({ id: 'n1' });
        pending[1]?.onError(new Error('rejected'));

        expect(pending.length).toBe(2);
        expect(page.slots().map(slot => slot.state)).toEqual(['created', 'draft', 'draft']);
        expect(page.failure()?.slotId).toBe('slot-2');
        expect(page.failureText()).toContain('«Segundo»');
        expect(page.failureText()).toContain('1 de 3');
        expect(page.createLabel()).toBe('Crear los 2 restantes');
        expect(page.activeSlotId()).toBe('slot-2');
        expect(page.saving()).toBe(false);
        expect(navigateByUrl).not.toHaveBeenCalled();

        save(page);
        expect(page.failure()).toBeNull();
        expect(pending.map(call => call.dto.name)).toEqual(['Primero', 'Segundo', 'Segundo']);
        pending[2]?.onOk({ id: 'n2' });
        expect(pending.map(call => call.dto.name)).toEqual([
          'Primero',
          'Segundo',
          'Segundo',
          'Tercero',
        ]);
        pending[3]?.onOk({ id: 'n3' });
        expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
        expect(fakes[2]?.canSave).toHaveBeenCalled();
      });

      it('does not send a node again when it was created but its resource was not linked', () => {
        const { page } = three();

        save(page);
        pending[0]?.onOk({ id: 'n1' });
        pending[1]?.onOk();

        expect(pending.length).toBe(2);
        expect(page.slots().map(slot => slot.state)).toEqual(['created', 'created', 'draft']);
        expect(page.unlinkedNote()).toContain('Segundo');
        expect(page.unlinkedNote()).toContain('Recurso sin nodo');
        expect(page.failure()).toBeNull();
        expect(page.saving()).toBe(false);
        expect(navigateByUrl).not.toHaveBeenCalled();
        expect(page.createLabel()).toBe('Crear los 1 restantes');
      });

      it('publishes the resource of each tab right before its node, never ahead of it', () => {
        const { page, fakes } = three();
        const order: string[] = [];
        fakes.forEach((fake, index) => {
          (fake['commitPendingResource'] as ReturnType<typeof vi.fn>).mockImplementation(() => {
            order.push('publish ' + (index + 1));
            return of(undefined);
          });
        });

        save(page);
        order.push('node ' + pending.length);
        pending[0]?.onOk({ id: 'n1' });
        order.push('node ' + pending.length);

        // The second tab is published only once the first node exists, and the third is not yet.
        expect(order).toEqual(['publish 1', 'node 1', 'publish 2', 'node 2']);
      });

      it('stops at the tab whose resource could not be published and creates nothing for it', () => {
        const { page } = three({ second: { commitFails: true } });

        save(page);
        pending[0]?.onOk({ id: 'n1' });

        expect(pending.length).toBe(1);
        expect(page.saving()).toBe(false);
        expect(page.failure()).toMatchObject({ message: 'No pudimos publicar el recurso' });
        expect(page.slots().map(slot => slot.state)).toEqual(['created', 'draft', 'draft']);
        expect(navigateByUrl).not.toHaveBeenCalled();
      });

      it('ignores a second press while the nodes are being created', () => {
        const { page } = three();

        save(page);
        save(page);

        expect(pending.length).toBe(1);
      });

      it('selects the first node created when the course is shown as a map', () => {
        const { page, view } = three();
        view.componentRef.setInput('returnUrl', '/courses/' + COHORT_ID + '/general/map');

        save(page);
        pending[0]?.onOk({ id: 'n1' });
        pending[1]?.onOk({ id: 'n2' });
        pending[2]?.onOk({ id: 'n3' });

        expect(navigateByUrl).toHaveBeenCalledWith(expect.stringContaining('select=n1'));
      });

      it('leaves the resources of the nodes already created out of the leaving notice', () => {
        const fakes = [
          fakeEditor({ title: 'Primero', resources: [{ id: 'r1', title: 'Uno.pdf' }] }),
          fakeEditor({ title: 'Segundo', resources: [{ id: 'r2', title: 'Dos.pdf' }] }),
          fakeEditor({ title: 'Tercero', resources: [{ id: 'r3', title: 'Tres.pdf' }] }),
        ];
        const { page, view } = mount(fakes);
        addTabs(page, view, 2);

        save(page);
        pending[0]?.onOk({ id: 'n1' });
        pending[1]?.onError(new Error('rejected'));
        page.cancel();

        expect(page.sessionResourceNames()).toBe('Dos.pdf, Tres.pdf');
        page.removeResourcesAndLeave();
        expect(deleteContent).toHaveBeenCalledTimes(2);
        expect(deleteContent).not.toHaveBeenCalledWith('r1', expect.anything());
      });
    });
  });
});
