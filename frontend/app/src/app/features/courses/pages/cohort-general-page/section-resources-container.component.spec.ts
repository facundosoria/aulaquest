import { HttpErrorResponse, HttpResourceRef, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { type WritableSignal, computed, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';

import { Observable, of, Subject, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, type MockInstance, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { ToastService } from '../../../../core/services/toast.service';
import { PracticalLaunchHandoff } from '../../../challenges/practical-challenges/data-access/practical-launch-handoff';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { NodeFeedbackService } from '../../../challenges/data-access/node-feedback.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseContent, CourseContentDownload } from '../../data-access/course-content.models';
import { CourseContentService } from '../../data-access/course-content.service';
import { ChallengeIntroService } from '../../data-access/challenge-intro.service';
import type { Activity, Section } from '../../../roadmap/data-access/roadmap/roadmap.models';
import type { OpenAttemptCommand } from '../../../roadmap/data-access/challenge-attempt/challenge-attempt.models';
import {
  ChallengeAttemptService,
  type EntryConfirmation,
} from '../../../roadmap/data-access/challenge-attempt/challenge-attempt.service';
import { ChallengeEntryItemsService } from '../../../roadmap/data-access/challenge-attempt/challenge-entry-items.service';
import { ChallengeEntryConfirmComponent } from '../../../roadmap/ui/challenge-entry-confirm/challenge-entry-confirm.component';
import { LivesNoticeService } from '../../../roadmap/data-access/lives/lives-notice.service';
import { RoadmapStore } from '../../../roadmap/data-access/roadmap/roadmap.store';
import { RoadmapSectionNodesComponent } from '../../../roadmap/embeds';
import { provideRoadmapEditorTesting } from '../../../roadmap/embeds/roadmap-editor.testing';
import { SectionResourceListComponent } from '../../ui/section-resource-list/section-resource-list.component';
import { SectionResourcesContainerComponent } from './section-resources-container.component';

const FILE_CONTENT: CourseContent = {
  id: 'content-1',
  courseCohortId: 'cohort-1',
  courseSectionId: 'section-1',
  type: 'FILE',
  title: 'Guía.pdf',
  externalUrl: null,
  fileName: 'guia.pdf',
  contentType: 'application/pdf',
  size: 2048,
  status: 'READY',
  createdDatetime: '2026-10-10T12:00:00Z',
};

class CourseContentServiceStub {
  readonly contentsValue = signal<CourseContent[] | undefined>([FILE_CONTENT]);
  readonly contentsResource = {
    value: this.contentsValue,
    isLoading: signal(false),
    error: signal<unknown>(undefined),
    reload: vi.fn<() => void>(),
  } as unknown as HttpResourceRef<CourseContent[] | undefined>;
  cohortIdSignal: (() => string | undefined) | undefined;
  sectionIdSignal: (() => string | undefined) | undefined;
  includeSectionsSignal: (() => boolean) | undefined;

  readonly listContents = vi.fn(
    (
      cohortId: () => string | undefined,
      sectionId: () => string | undefined,
      _includeSections?: () => boolean,
    ) => {
      this.cohortIdSignal = cohortId;
      this.sectionIdSignal = sectionId;
      this.includeSectionsSignal = _includeSections;
      return this.contentsResource;
    },
  );
  readonly deleteContent = vi.fn<(_contentId: string) => Observable<void>>(() => of(undefined));
  readonly getDownloadUrl = vi.fn<
    (_contentId: string, _inline: boolean) => Observable<CourseContentDownload>
  >(() =>
    of({
      url: 'https://storage.test/files/guia.pdf',
      expiresAt: '2026-10-10T12:30:00Z',
    }),
  );
  readonly repositoryFolder = vi.fn((): unknown => ({
    error: (): undefined => undefined,
    isLoading: (): boolean => false,
    value: (): { entries: { name: string; path: string; type: 'FILE'; size: number }[] } => ({
      entries: [{ name: 'README.md', path: 'README.md', type: 'FILE', size: 10 }],
    }),
    reload: vi.fn(),
  }));
}

describe('SectionResourcesContainerComponent', () => {
  let fixture: ComponentFixture<SectionResourcesContainerComponent>;
  let service: CourseContentServiceStub;
  const attemptOpening = signal(false);
  const entryConfirmation = signal<EntryConfirmation | null>(null);
  // Like the service, answering clears the question.
  const confirmEntry = vi.fn(() => entryConfirmation.set(null));
  const enterWithoutItems = vi.fn(() => entryConfirmation.set(null));
  // Like the service, a screen drops only the question it asked.
  const cancelEntry = vi.fn((command?: OpenAttemptCommand) => {
    if (!command || entryConfirmation()?.command === command) entryConfirmation.set(null);
  });

  beforeEach(async () => {
    service = new CourseContentServiceStub();
    await TestBed.configureTestingModule({
      imports: [SectionResourcesContainerComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        provideRoadmapEditorTesting(),
        { provide: CourseContentService, useValue: service },
        {
          provide: ChallengeAttemptService,
          useValue: {
            opening: attemptOpening,
            open: vi.fn(),
            isLocked: (): boolean => attemptOpening(),
            canReattach: (): boolean => false,
            entryConfirmation,
            entryConfirmationItems: computed(() => entryConfirmation()?.items ?? []),
            entryConfirmationBlocked: computed(() => entryConfirmation()?.blocked ?? []),
            confirmEntry,
            enterWithoutItems,
            cancelEntry,
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(SectionResourcesContainerComponent);
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    fixture.componentRef.setInput('courseSectionId', 'section-1');
    fixture.detectChanges();
    // The container composes the whole resource block and the roadmap testing providers: its
    // setup outruns the 20 s default of the hook when the suite runs on a loaded machine.
  }, 45_000);

  afterEach(() => {
    attemptOpening.set(false);
    entryConfirmation.set(null);
    confirmEntry.mockClear();
    enterWithoutItems.mockClear();
    cancelEntry.mockClear();
    vi.restoreAllMocks();
  });

  it('tracks in-flight reading requests and ignores duplicate node IDs', () => {
    const store = TestBed.inject(RoadmapStore);
    const request = vi.spyOn(store, 'markContentRead').mockImplementation(() => undefined);
    fixture.componentInstance.markRead('node-1');
    fixture.componentInstance.markRead('node-1');
    expect(request).toHaveBeenCalledTimes(1);
    expect(fixture.componentInstance.markingKeys().has('node-1')).toBe(true);
    request.mock.calls[0][2]?.();
    expect(fixture.componentInstance.markingKeys().has('node-1')).toBe(false);
    fixture.componentInstance.markRead('node-1');
    expect(request).toHaveBeenCalledTimes(2);
    request.mock.calls[1][1]?.();
    expect(fixture.componentInstance.markingKeys().has('node-1')).toBe(false);
    expect(fixture.componentInstance.completedNodeIds().has('node-1')).toBe(true);
    fixture.componentInstance.markRead('node-1');
    expect(request).toHaveBeenCalledTimes(2);
  });

  it('announces that the challenge is opening only while the attempt service is busy', () => {
    const status = (): HTMLElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector('[data-testid="challenge-opening"]');
    expect(status()?.getAttribute('role')).toBe('status');
    expect(status()?.textContent?.trim()).toBe('');

    attemptOpening.set(true);
    fixture.detectChanges();

    expect(status()?.textContent).toContain('Abriendo el desafío');
  });

  describe('entering a challenge with equipped items', () => {
    const dialog = (): HTMLElement | null =>
      document.querySelector<HTMLElement>('[role="alertdialog"]');

    const asked: OpenAttemptCommand = {
      courseId: 'cohort-1',
      nodeId: 'n-1',
      challengeId: 'chal-1',
      nodeType: 'practical-challenge',
      livesPolicy: undefined,
    };

    /** The question this card asked, as after the student's click on one of its challenges. */
    function ask(command = asked): void {
      (
        fixture.componentInstance as unknown as { askedEntry: WritableSignal<OpenAttemptCommand> }
      ).askedEntry.set(command);
      entryConfirmation.set({
        command,
        items: [
          {
            itemInstanceId: 'a',
            itemName: 'Escudo',
            itemEffect: 'ABSORB_FAILURE',
            art: { kind: 'shield', tier: 1 },
          },
          {
            itemInstanceId: 'b',
            itemName: 'Poción',
            itemEffect: null,
            art: { kind: 'heart', tier: 1 },
          },
          {
            itemInstanceId: 'c',
            itemName: 'Poción',
            itemEffect: null,
            art: { kind: 'heart', tier: 1 },
          },
        ],
        blocked: [],
      });
      fixture.detectChanges();
    }

    function button(label: string): HTMLButtonElement {
      const found = [...(dialog()?.querySelectorAll('button') ?? [])].find(
        b => b.textContent?.trim() === label,
      );
      if (!found) throw new Error(`no button ${label}`);
      return found;
    }

    it('asks before entering also without items, with no list', () => {
      ask();
      entryConfirmation.update(pending => pending && { ...pending, items: [] });
      fixture.detectChanges();

      expect(dialog()?.textContent).toContain('¿Entrás al desafío?');
      expect(dialog()?.querySelector('ul')).toBeNull();
      button('Entrar al desafío').click();
      expect(confirmEntry).toHaveBeenCalledTimes(1);
    });

    it('asks only while the attempt service waits for an answer, naming the items', () => {
      expect(dialog()).toBeNull();

      ask();

      expect(dialog()?.textContent).toContain('¿Entrás con estos ítems?');
      const items = [...(dialog()?.querySelectorAll('li') ?? [])].map(li =>
        [...li.querySelectorAll('span')].map(span => span.textContent?.trim()).join(' '),
      );
      expect(items).toEqual(['Escudo', 'Poción ×2']);
      // Each item shows its sprite, as in the inventory.
      expect(dialog()?.querySelectorAll('li generic-item-icon')).toHaveLength(2);
      expect(
        dialog()?.querySelector('a[href*="/accounting/inventory"]')?.getAttribute('href'),
      ).toContain('course=cohort-1');
    });

    it('answers the attempt service with the student choice', () => {
      ask();
      button('Entrar con los ítems').click();
      fixture.detectChanges();
      expect(confirmEntry).toHaveBeenCalledTimes(1);

      ask();
      button('Ahora no').click();
      fixture.detectChanges();
      expect(cancelEntry).toHaveBeenCalledWith(asked);
      expect(enterWithoutItems).not.toHaveBeenCalled();

      ask();
      button('Entrar sin ítems').click();
      expect(enterWithoutItems).toHaveBeenCalledTimes(1);
    });

    it('drops the question when the student leaves for the inventory', () => {
      ask();
      (
        fixture.debugElement.query(By.directive(ChallengeEntryConfirmComponent))
          .componentInstance as ChallengeEntryConfirmComponent
      ).cancelled.emit();

      expect(cancelEntry).toHaveBeenCalledWith(asked);
      expect(enterWithoutItems).not.toHaveBeenCalled();
    });

    it('drops an unanswered question when the screen goes', () => {
      ask();
      fixture.destroy();
      expect(cancelEntry).toHaveBeenCalledWith(asked);
    });

    it('leaves the question of another section card alone', () => {
      ask();
      // Another card asked: this one neither shows its question nor drops it when it goes.
      entryConfirmation.update(pending => pending && { ...pending, command: { ...asked } });
      fixture.detectChanges();

      expect(dialog()).toBeNull();
      fixture.destroy();
      expect(cancelEntry).toHaveBeenCalledWith(asked);
      expect(entryConfirmation()).not.toBeNull();
    });
  });

  it('loads ready resources for the supplied cohort and section', () => {
    expect(service.cohortIdSignal?.()).toBe('cohort-1');
    expect(service.sectionIdSignal?.()).toBe('section-1');

    service.contentsValue.set([{ ...FILE_CONTENT, status: 'PENDING' }, FILE_CONTENT]);

    expect(fixture.componentInstance.contents()).toEqual([FILE_CONTENT]);
  });

  it('loads course-wide content for an OWN roadmap unit without assigning a Courses section', () => {
    fixture.componentRef.setInput('roadmapOnly', true);
    fixture.detectChanges();

    expect(service.cohortIdSignal?.()).toBe('cohort-1');
    expect(service.sectionIdSignal?.()).toBeUndefined();
    expect(service.includeSectionsSignal?.()).toBe(true);
    expect(fixture.componentInstance.contents()).toEqual([FILE_CONTENT]);
  });

  it('carries the indexing state only while the material is pending or failed', () => {
    service.contentsValue.set([
      { ...FILE_CONTENT, id: 'pending', indexingStatus: 'PENDING' },
      {
        ...FILE_CONTENT,
        id: 'failed',
        indexingStatus: 'FAILED',
        indexingFailureReason: 'INVALID_FILE',
      },
      { ...FILE_CONTENT, id: 'indexed', indexingStatus: 'INDEXED' },
      { ...FILE_CONTENT, id: 'none' },
    ]);

    const indexingById = new Map(
      fixture.componentInstance.resources().map(resource => [resource.id, resource.indexing]),
    );
    expect(indexingById.get('pending')).toEqual({ status: 'pending', reason: null });
    expect(indexingById.get('failed')).toEqual({ status: 'failed', reason: 'INVALID_FILE' });
    expect(indexingById.get('indexed')).toBeUndefined();
    expect(indexingById.get('none')).toBeUndefined();
    expect(indexingById.has('indexed')).toBe(true);
  });

  it('opens a file in the viewer page, with the way back to its section', () => {
    const router = TestBed.inject(Router);
    vi.spyOn(router, 'url', 'get').mockReturnValue('/courses/cohort-1/general');
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    fixture.componentRef.setInput('sectionTitle', 'Unidad 1');

    fixture.componentInstance.openFile(FILE_CONTENT);

    expect(navigate).toHaveBeenCalledWith(['/courses', 'cohort-1', 'files', FILE_CONTENT.id], {
      queryParams: {
        sectionId: 'section-1',
        returnUrl: '/courses/cohort-1/general?sectionId=section-1#section-section-1',
        sectionTitle: 'Unidad 1',
      },
    });
    expect(service.getDownloadUrl).not.toHaveBeenCalled();
  });

  it('opens a Markdown file in the viewer page', () => {
    const router = TestBed.inject(Router);
    vi.spyOn(router, 'url', 'get').mockReturnValue('/courses/cohort-1/general');
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const markdown: CourseContent = {
      ...FILE_CONTENT,
      id: 'markdown-1',
      title: 'Apunte Markdown',
      fileName: 'apunte.md',
      contentType: 'text/markdown',
    };

    fixture.componentInstance.openFile(markdown);

    expect(navigate).toHaveBeenCalledWith(['/courses', 'cohort-1', 'files', markdown.id], {
      queryParams: {
        sectionId: 'section-1',
        returnUrl: '/courses/cohort-1/general?sectionId=section-1#section-section-1',
        sectionTitle: undefined,
      },
    });
  });

  it('leaves external links to their own anchor and never opens them from script', () => {
    const open = vi.spyOn(window, 'open').mockReturnValue(null);
    const link = (externalUrl: string): CourseContent => ({
      ...FILE_CONTENT,
      type: 'LINK',
      externalUrl,
      fileName: null,
      contentType: null,
      size: null,
    });

    fixture.componentInstance.openFile(link('https://example.test/guide'));
    fixture.componentInstance.openFile(link('javascript:alert(1)'));

    expect(open).not.toHaveBeenCalled();
    open.mockRestore();
  });

  it('lists the resources as reading nodes, with their node actions, for whoever edits', () => {
    fixture.componentRef.setInput('editNodes', true);
    fixture.componentRef.setInput('sectionTitle', 'Unidad sin roadmap');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelector('app-section-resource-list')).toBeNull();
    expect(host.querySelector('app-roadmap-section-nodes .nodes-heading')?.textContent).toContain(
      'Nodos',
    );
    expect(fixture.componentInstance.resources()).toEqual([
      {
        id: FILE_CONTENT.id,
        courseSectionId: FILE_CONTENT.courseSectionId,
        title: FILE_CONTENT.title,
        kind: 'FILE',
        icon: 'pdf',
        detail: 'Archivo · 2 KB',
        url: null,
      },
    ]);
    expect(host.textContent).toContain('Guía.pdf');

    // Sin menú ⋮: la fila tiene «Editar», las flechas y ✕, como cualquier otra.
    expect(host.querySelector('app-roadmap-section-nodes generic-dropdown')).toBeNull();

    // «Editar» es el texto de la fila. Se deshabilita sin unidad en el roadmap (no se edita el nodo).
    const editButton = [
      ...host.querySelectorAll<HTMLButtonElement>('app-roadmap-section-nodes button'),
    ].find(button => button.textContent?.trim() === 'Editar');
    expect(editButton).toBeDefined();
    expect(editButton?.getAttribute('aria-label')).toContain('Guía.pdf');
    expect(editButton?.disabled).toBe(true);
    expect(
      host
        .querySelector<HTMLButtonElement>('app-roadmap-section-nodes .row-remove button')
        ?.getAttribute('aria-label'),
    ).toBe('Eliminar recurso Guía.pdf');
  });

  it('opens an OWN-unit repository file without using the roadmap unit as a Courses section', () => {
    service.contentsValue.set([
      {
        ...FILE_CONTENT,
        id: 'repo-own',
        courseSectionId: null,
        type: 'GITHUB_REPO',
        repository: {
          owner: 'utn',
          name: 'tp',
          ref: 'main',
          commitSha: 'abc',
          description: null,
          treeTruncated: false,
        },
      },
    ]);
    fixture.componentRef.setInput('editNodes', true);
    fixture.componentRef.setInput('roadmapOnly', true);
    fixture.componentRef.setInput('roadmapUnitId', 'roadmap-unit-1');
    fixture.componentRef.setInput('courseSectionId', 'roadmap-unit-1');
    fixture.detectChanges();

    expect(fixture.componentInstance.resources()[0]?.repository).toBe(true);

    const nodes = fixture.debugElement.query(By.directive(RoadmapSectionNodesComponent))
      .componentInstance as RoadmapSectionNodesComponent;
    nodes.pickResource(fixture.componentInstance.resources()[0]);
    fixture.detectChanges();

    const fileLink = (fixture.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>(
      'app-repository-folder-tree a',
    );
    expect(fileLink?.getAttribute('href')).toContain('path=README.md');
    expect(fileLink?.getAttribute('href')).not.toContain('sectionId=roadmap-unit-1');
    expect(fileLink?.getAttribute('href')).not.toContain('sectionId=');
  });

  describe('removing a resource node', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('editNodes', true);
      fixture.detectChanges();
    });

    it('deletes the content through the service and reloads contents', () => {
      fixture.componentInstance.removeResource(FILE_CONTENT.id);
      fixture.detectChanges();

      // A one-off action: a failure is the global toast.
      expect(service.deleteContent).toHaveBeenCalledWith(FILE_CONTENT.id);
      expect(service.contentsResource.reload).toHaveBeenCalled();
    });
  });

  describe('with the contents shared by the overview page', () => {
    const OTHER_CONTENT: CourseContent = { ...FILE_CONTENT, id: 'content-2', title: 'Otra.pdf' };

    beforeEach(() => {
      fixture.componentRef.setInput('contentsBySection', new Map([['section-1', [OTHER_CONTENT]]]));
      fixture.componentRef.setInput('editNodes', true);
      fixture.detectChanges();
    });

    it('lists the shared contents and leaves its own read idle', () => {
      // An idle read: the stub's resource answers with FILE_CONTENT, the page's with OTHER_CONTENT.
      expect(service.cohortIdSignal?.()).toBeUndefined();
      expect(fixture.componentInstance.contents().map(content => content.id)).toEqual([
        OTHER_CONTENT.id,
      ]);
    });

    it('asks the page to read them again after deleting a material', () => {
      const changed = vi.fn();
      fixture.componentInstance.contentsChanged.subscribe(changed);

      fixture.componentInstance.removeResource(OTHER_CONTENT.id);

      expect(changed).toHaveBeenCalledTimes(1);
      expect(service.contentsResource.reload).not.toHaveBeenCalled();
    });

    it('asks the page to read them again after publishing a repository', () => {
      const changed = vi.fn();
      fixture.componentInstance.contentsChanged.subscribe(changed);

      fixture.componentInstance.onRepositoryFinished();

      expect(changed).toHaveBeenCalledTimes(1);
      expect(service.contentsResource.reload).not.toHaveBeenCalled();
    });

    it('shows the files as loading while the shared read has not answered', () => {
      fixture.componentRef.setInput('contentsBySection', null);
      fixture.detectChanges();

      expect(fixture.componentInstance.contents()).toEqual([]);
      expect(service.cohortIdSignal?.()).toBeUndefined();
    });

    it('reads its own files when the page has none to share (its read failed)', () => {
      fixture.componentRef.setInput('contentsBySection', undefined);
      fixture.detectChanges();

      expect(service.cohortIdSignal?.()).toBe('cohort-1');
      expect(fixture.componentInstance.contents().map(content => content.id)).toEqual([
        FILE_CONTENT.id,
      ]);
    });

    it('keeps reading the whole course for a unit of a roadmap of its own', () => {
      fixture.componentRef.setInput('roadmapOnly', true);
      fixture.detectChanges();

      expect(service.cohortIdSignal?.()).toBe('cohort-1');
    });
  });

  it('opens the challenge of a clicked node read-only, with a way back to the section', () => {
    fixture.componentRef.setInput('editNodes', true);
    fixture.componentRef.setInput('sectionTitle', 'Unidad sin roadmap');
    fixture.detectChanges();
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const nodes = fixture.debugElement.query(By.directive(RoadmapSectionNodesComponent))
      .componentInstance as RoadmapSectionNodesComponent;

    nodes.openChallenge.emit({ id: 'node-1', challengeId: 'challenge-1' } as Activity);

    expect(navigate).toHaveBeenCalledWith(['/challenges', 'challenge-1', 'view'], {
      queryParams: {
        origin: 'course',
        courseCohortId: 'cohort-1',
        sectionId: 'section-1',
        nodeId: 'node-1',
        returnUrl: router.url,
      },
    });
  });

  it('keeps the plain resource list for whoever only reads the course', () => {
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelector('app-section-resource-list')).not.toBeNull();
    expect(host.querySelector('app-roadmap-section-nodes')).toBeNull();
  });

  it('turns the AI tutor notice on in every resource list of the read-only view', () => {
    const lists = fixture.debugElement.queryAll(By.directive(SectionResourceListComponent));

    expect(lists.length).toBeGreaterThan(0);
    for (const list of lists) {
      expect((list.componentInstance as SectionResourceListComponent).showIndexingNotice()).toBe(
        true,
      );
    }
  });

  it('opens the cohort roadmap for a read-only viewer so the unit challenges can be listed', () => {
    expect(TestBed.inject(RoadmapStore).courseCohortId()).toBe('cohort-1');
  });

  describe('completed challenges in the student list', () => {
    const passedNode = {
      id: 'node-passed',
      name: 'Desafío aprobado',
      type: 'practical-challenge',
      challengeId: 'challenge-passed',
    } as Activity;

    /** The mocked store must be in place before the component first reads it. */
    function recreateFixture(): void {
      fixture.destroy();
      fixture = TestBed.createComponent(SectionResourcesContainerComponent);
      fixture.componentRef.setInput('courseCohortId', 'cohort-1');
      fixture.componentRef.setInput('courseSectionId', 'section-1');
    }

    function prepareNode(completed: boolean, extra: Partial<Activity> = {}): void {
      const store = TestBed.inject(RoadmapStore);
      vi.spyOn(store, 'unitOfCourseSection').mockReturnValue({
        id: 'unit-1',
        name: 'Unidad 1',
        xpThreshold: 0,
        order: 1,
        activities: [{ ...passedNode, ...extra }],
      });
      Object.defineProperty(store, 'completedNodeIds', {
        value: computed(() => new Set(completed ? [passedNode.id] : [])),
      });
      recreateFixture();
      fixture.componentRef.setInput('sectionTitle', 'Unidad 1');
      fixture.detectChanges();
    }

    /** A challenge that needs five readings, only the first one passed once `completed` is set. */
    function prepareChips(): { completed: ReturnType<typeof signal<boolean>> } {
      const prerequisite = {
        id: 'node-reading',
        name: 'Lectura previa',
        type: 'theory',
      } as Activity;
      const otherPrerequisites = Array.from(
        { length: 4 },
        (_, index) =>
          ({
            id: `node-reading-${index}`,
            name: `Lectura ${index + 2}`,
            type: 'theory',
          }) as Activity,
      );
      const prerequisites = [prerequisite, ...otherPrerequisites];
      const completed = signal(false);
      const store = TestBed.inject(RoadmapStore);
      vi.spyOn(store, 'unitOfCourseSection').mockReturnValue({
        id: 'unit-1',
        name: 'Unidad 1',
        activities: [...prerequisites, passedNode],
      } as never);
      Object.defineProperty(store, 'sections', {
        value: signal([
          { id: 'unit-1', name: 'Unidad 1', activities: [...prerequisites, passedNode] },
        ]),
      });
      Object.defineProperty(store, 'connections', {
        value: signal(
          prerequisites.map((node, index) => ({
            id: `dependency-${index}`,
            nodeOriginId: node.id,
            nodeDestinationId: passedNode.id,
          })),
        ),
      });
      Object.defineProperty(store, 'completedNodeIds', {
        value: computed(() => new Set(completed() ? [prerequisite.id] : [])),
      });
      recreateFixture();
      fixture.componentRef.setInput('sectionTitle', 'Unidad 1');
      fixture.detectChanges();
      return { completed };
    }

    it('labels a pending prerequisite without a status icon and blocks the node', () => {
      prepareChips();
      const host = fixture.nativeElement as HTMLElement;
      const chip = host.querySelector('.dependency-chip');

      expect(host.querySelector('.dependency-label')?.textContent).toContain('Depende de');
      expect(chip?.textContent).toContain('Lectura previa');
      expect(chip?.textContent).not.toContain('Pendiente');
      expect(chip?.querySelector('.dependency-status-icon')).toBeNull();
      expect(chip?.classList).toContain('tpi-btn-ghost');
      expect(chip?.getAttribute('aria-label')).toContain('Pendiente');
      expect(host.querySelector('.node-state-heading-blocked')).not.toBeNull();
    });

    it('folds the chips past the limit behind an expand control', () => {
      prepareChips();
      const host = fixture.nativeElement as HTMLElement;

      expect(host.querySelectorAll('.dependency-chip')).toHaveLength(3);
      host.querySelector<HTMLButtonElement>('.dependency-more')?.click();
      fixture.detectChanges();
      expect(host.querySelectorAll('.dependency-chip')).toHaveLength(5);
    });

    it('marks a passed prerequisite with the check and the success look', () => {
      const { completed } = prepareChips();
      const chip = (fixture.nativeElement as HTMLElement).querySelector('.dependency-chip');

      completed.set(true);
      fixture.detectChanges();

      expect(chip?.textContent).not.toContain('Completado');
      expect(chip?.querySelector('.dependency-status-icon')).not.toBeNull();
      expect(chip?.classList).toContain('tpi-btn-success');
      expect(chip?.getAttribute('aria-label')).toContain('Completado');
    });

    it('shows a completed challenge as text, without offering to repeat it', () => {
      prepareNode(true);
      const host = fixture.nativeElement as HTMLElement;
      const attempts = TestBed.inject(ChallengeAttemptService);
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      expect(host.querySelector('.node-title-link')).toBeNull();
      expect(host.querySelector('.node-title')?.textContent).toContain(passedNode.name);
      expect(host.textContent).not.toContain('Torre superada');

      Array.from(host.querySelectorAll<HTMLButtonElement>('generic-button button'))
        .find(button => button.textContent?.includes('Ver mis intentos'))
        ?.click();
      expect(navigate).toHaveBeenCalledWith(['/courses', 'cohort-1', 'progress', 'attempts'], {
        queryParams: { challengeId: passedNode.challengeId },
      });
      expect(attempts.open).not.toHaveBeenCalled();

      // A passed normal challenge cannot be played again: no repeat action reaches the intro.
      expect(host.textContent).not.toContain('Repetir');
      expect(navigate).not.toHaveBeenCalledWith(
        ['/courses', 'cohort-1', 'challenges', passedNode.challengeId, 'intro'],
        expect.anything(),
      );
    });

    it('sends the item effects the node allows to the introduction', () => {
      prepareNode(false, { allowedItemEffects: ['ABSORB_FAILURE'] });
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      (fixture.nativeElement as HTMLElement)
        .querySelector<HTMLButtonElement>('.node-title-link button')
        ?.click();

      expect(navigate.mock.calls[0][1]?.queryParams).toEqual(
        expect.objectContaining({ itemEffects: 'ABSORB_FAILURE' }),
      );
    });

    it('opens the introduction of an incomplete challenge from its title', () => {
      prepareNode(false);
      const attempts = TestBed.inject(ChallengeAttemptService);
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const titleButton = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
        '.node-title-link button',
      );

      titleButton?.click();

      const [commands, extras] = navigate.mock.calls[0];
      const query = (extras?.queryParams ?? {}) as Record<string, unknown>;
      expect(commands).toEqual([
        '/courses',
        'cohort-1',
        'challenges',
        passedNode.challengeId,
        'intro',
      ]);
      expect(query).toMatchObject({
        nodeId: passedNode.id,
        nodeType: passedNode.type,
        sectionId: 'unit-1',
        livesPolicy: null,
        nodeAllowedRetries: null,
        nodeTimeLimitMinutes: null,
        nodeUsesAi: null,
        nodeAiRoles: null,
        nodeDifficulty: null,
      });
      // The list names itself as the origin, so the introduction and the attempt return to it.
      expect(query['returnUrl']).toEqual(expect.stringContaining('#section-unit-1'));
      expect(attempts.open).not.toHaveBeenCalled();
    });

    it('sends the node configuration overrides to the introduction', () => {
      prepareNode(false);
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const node = {
        ...passedNode,
        allowedRetries: 0,
        timeLimitMinutes: 20,
        allowedItemEffects: [],
        usesAi: false,
        aiRoles: ['TUTOR'] as const,
        difficulty: 'easy',
      } as Activity;

      fixture.componentInstance.openChallenge(node);

      const [commands, extras] = navigate.mock.calls[0];
      const query = (extras?.queryParams ?? {}) as Record<string, unknown>;
      expect(commands).toEqual([
        '/courses',
        'cohort-1',
        'challenges',
        passedNode.challengeId,
        'intro',
      ]);
      expect(query).toMatchObject({
        nodeId: node.id,
        nodeType: node.type,
        sectionId: 'unit-1',
        livesPolicy: null,
        nodeAllowedRetries: 0,
        nodeTimeLimitMinutes: 20,
        itemEffects: '',
        nodeUsesAi: false,
        nodeAiRoles: 'TUTOR',
        nodeDifficulty: 'easy',
      });
      expect(query['returnUrl']).toEqual(expect.stringContaining('#section-unit-1'));
    });
  });

  describe('line under a challenge of the unit', () => {
    const challenge = (overrides: Partial<Activity>): Activity =>
      ({
        id: 'node-1',
        name: 'Java 21',
        type: 'practical-challenge',
        challengeId: 'challenge-1',
        ...overrides,
      }) as Activity;

    it('names a practical challenge with its kind, obligatoriedad, and rule', () => {
      expect(fixture.componentInstance.challengeDetails(challenge({}))).toBe(
        'Desafío práctico · Obligatorio · Abierto al entrar a la unidad',
      );
    });

    it('names a theoretical challenge with its kind, obligatoriedad, and rule', () => {
      const node = challenge({ type: 'theoretical-challenge' });

      expect(fixture.componentInstance.challengeDetails(node)).toBe(
        'Desafío teórico · Obligatorio · Abierto al entrar a la unidad',
      );
    });

    it('marks a recovery challenge as such, since it only opens when no life is left', () => {
      const node = challenge({ type: 'theoretical-challenge', livesPolicy: 'RECOVERY' });

      expect(fixture.componentInstance.challengeDetails(node)).toBe(
        'Desafío teórico · Recuperación de vida · Obligatorio · Abierto al entrar a la unidad',
      );
    });

    it('does not badge a recovery node as approved: its challenge rotates', () => {
      const node = challenge({ type: 'theoretical-challenge', livesPolicy: 'RECOVERY' });

      expect(fixture.componentInstance.challengeBadge(node)).toBeNull();
    });

    it('does not mark a challenge that spends lives or one that needs none', () => {
      for (const livesPolicy of ['STANDARD', 'LLM'] as const) {
        const details = fixture.componentInstance.challengeDetails(challenge({ livesPolicy }));

        expect(details).not.toContain('Recuperación de vida');
      }
    });

    it('writes the window of the unit with the same notice as the node lists', () => {
      const store = TestBed.inject(RoadmapStore);
      const node = challenge({});
      const closesIn10Hours = new Date(Date.now() + 10 * 60 * 60 * 1000).toISOString();
      const unit: Section = {
        id: 'unit-1',
        name: 'Unidad 1',
        xpThreshold: 0,
        order: 1,
        activities: [node],
        availableUntil: closesIn10Hours,
      };
      vi.spyOn(store, 'unitOfCourseSection').mockReturnValue(unit);
      fixture.componentRef.setInput('sectionTitle', 'Unidad 1');
      fixture.detectChanges();

      expect(fixture.componentInstance.challengeDetails(node)).toContain('Últimas horas');
    });

    it('leaves out the difficulty and the XP of the challenge', () => {
      const details = fixture.componentInstance.challengeDetails(
        challenge({ difficulty: 'MEDIUM' }),
      );

      expect(details).toContain('Desafío práctico');
      expect(details).not.toContain('XP');
      expect(details).not.toContain('MEDIUM');
    });
  });

  describe('node requirements and obligatoriedad in simplified view (HU-68, #581)', () => {
    it('shows obligatoriedad and requirements for challenge nodes', () => {
      const store = TestBed.inject(RoadmapStore);
      const theoryNode: Activity = {
        id: 'theory-1',
        name: 'Teoría 1',
        type: 'theory',
        isMandatory: true,
        positionX: 0,
        positionY: 0,
      };
      const practicalNode: Activity = {
        id: 'practical-2',
        name: 'Práctica 2',
        type: 'practical-challenge',
        isMandatory: true,
        positionX: 50,
        positionY: 0,
      };
      const mandatoryChallenge: Activity = {
        id: 'ch-mandatory',
        name: 'Desafío obligatorio',
        type: 'practical-challenge',
        challengeId: 'c-mand',
        isMandatory: true,
        positionX: 100,
        positionY: 0,
      };
      const optionalChallenge: Activity = {
        id: 'ch-optional',
        name: 'Desafío opcional',
        type: 'theoretical-challenge',
        challengeId: 'c-opt',
        isMandatory: false,
        positionX: 150,
        positionY: 0,
      };

      const unit: Section = {
        id: 'unit-1',
        name: 'Unidad 1',
        xpThreshold: 0,
        order: 1,
        activities: [theoryNode, practicalNode, mandatoryChallenge, optionalChallenge],
      };

      vi.spyOn(store, 'sections').mockReturnValue([unit]);
      vi.spyOn(store, 'connections').mockReturnValue([
        { id: 'c1', nodeOriginId: 'theory-1', nodeDestinationId: 'ch-mandatory' },
        { id: 'c2', nodeOriginId: 'practical-2', nodeDestinationId: 'ch-mandatory' },
      ]);

      vi.spyOn(store, 'unitOfCourseSection').mockReturnValue(unit);
      fixture.componentRef.setInput('sectionTitle', 'Unidad 1');
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const details = Array.from(host.querySelectorAll('.node-details')).map(el =>
        el.textContent?.trim(),
      );
      expect(details).toContain(
        'Desafío práctico · Obligatorio · Requiere: Teoría 1, Práctica 2 (todos)',
      );
      expect(details).toContain('Desafío teórico · Opcional · Abierto al entrar a la unidad');
    });

    it('shows obligatoriedad and requirements on matching reading resources', () => {
      const store = TestBed.inject(RoadmapStore);
      const fileNode: Activity = {
        id: 'theory-file',
        name: 'Guía.pdf',
        type: 'theory',
        contentId: FILE_CONTENT.id,
        isMandatory: true,
        positionX: 50,
        positionY: 0,
      };
      const prereqNode: Activity = {
        id: 'prereq-1',
        name: 'Introducción',
        type: 'theory',
        isMandatory: true,
        positionX: 0,
        positionY: 0,
      };

      const unit: Section = {
        id: 'unit-1',
        name: 'Unidad 1',
        xpThreshold: 0,
        order: 1,
        activities: [prereqNode, fileNode],
      };

      vi.spyOn(store, 'sections').mockReturnValue([unit]);
      vi.spyOn(store, 'connections').mockReturnValue([
        { id: 'c1', nodeOriginId: 'prereq-1', nodeDestinationId: 'theory-file' },
      ]);

      vi.spyOn(store, 'unitOfCourseSection').mockReturnValue(unit);
      fixture.componentRef.setInput('sectionTitle', 'Unidad 1');
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('.resource-details')?.textContent).toContain(
        'Obligatorio · Requiere: Introducción',
      );
    });

    it('does not associate a resource with a same-title reading that has no resource identifier', () => {
      const store = TestBed.inject(RoadmapStore);
      const linkedContent: CourseContent = {
        ...FILE_CONTENT,
        id: 'link-1',
        type: 'LINK',
        title: 'Lectura compartida',
        externalUrl: 'https://example.test/guide',
        fileName: null,
        contentType: null,
        size: null,
      };
      service.contentsValue.set([linkedContent]);
      const prerequisite: Activity = {
        id: 'prerequisite-1',
        name: 'Lectura previa',
        type: 'theory',
      } as Activity;
      const unassociatedDuplicate: Activity = {
        id: 'theory-duplicate',
        name: linkedContent.title,
        type: 'theory',
      } as Activity;
      const matchingLink: Activity = {
        id: 'theory-link',
        name: linkedContent.title,
        type: 'theory',
        resourceUrl: linkedContent.externalUrl ?? undefined,
        isMandatory: true,
        positionX: 50,
        positionY: 0,
      };
      const unit: Section = {
        id: 'unit-1',
        name: 'Unidad 1',
        xpThreshold: 0,
        order: 1,
        activities: [prerequisite, unassociatedDuplicate, matchingLink],
      };

      vi.spyOn(store, 'sections').mockReturnValue([unit]);
      vi.spyOn(store, 'connections').mockReturnValue([
        {
          id: 'c1',
          nodeOriginId: prerequisite.id,
          nodeDestinationId: unassociatedDuplicate.id,
        },
      ]);
      vi.spyOn(store, 'unitOfCourseSection').mockReturnValue(unit);
      fixture.componentRef.setInput('sectionTitle', 'Unidad 1');
      fixture.detectChanges();

      const requirement = fixture.componentInstance.resourceRequirements().get(linkedContent.id);
      expect(requirement).toBeDefined();
      expect(requirement).not.toContain('Requiere: Lectura previa');
    });

    it('displays as plain resources without error when section has no roadmap unit (CA3)', () => {
      const store = TestBed.inject(RoadmapStore);
      vi.spyOn(store, 'unitOfCourseSection').mockReturnValue(undefined);
      fixture.componentRef.setInput('sectionTitle', 'Sección sin roadmap');
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('.challenge-list')).toBeNull();
      expect(host.querySelector('.resource-details')?.textContent).toBe('Archivo · 2 KB');
    });
  });

  it('does not reopen the cohort roadmap the page already opened', () => {
    const store = TestBed.inject(RoadmapStore);
    const open = vi.spyOn(store, 'open');

    store.ensureOpen('cohort-1');

    expect(open).not.toHaveBeenCalled();
  });

  it('opens the cohort roadmap for the pages embedding this container', () => {
    const store = TestBed.inject(RoadmapStore);
    const ensureOpen = vi.spyOn(store, 'ensureOpen');

    const local = TestBed.createComponent(SectionResourcesContainerComponent);
    local.componentRef.setInput('courseCohortId', 'cohort-2');
    local.componentRef.setInput('courseSectionId', 'section-2');
    local.detectChanges();

    expect(ensureOpen).toHaveBeenCalledWith('cohort-2');
  });

  describe('HTML pages of the section', () => {
    const PAGE = {
      ...FILE_CONTENT,
      id: 'page-1',
      title: 'Bienvenida',
      fileName: 'bienvenida.html',
      contentType: 'text/html',
    };

    it('lists HTML pages with their editable source format', () => {
      service.contentsValue.set([FILE_CONTENT, PAGE]);

      expect(
        fixture.componentInstance
          .resources()
          .map(resource => [resource.id, resource.richContentFormat]),
      ).toEqual([
        [FILE_CONTENT.id, undefined],
        ['page-1', 'html'],
      ]);
      expect(fixture.componentInstance.resources()[1].detail).toBe('Página HTML');
      expect(fixture.componentInstance.resources()[1].icon).toBe('book');
    });

    it('shows a file with the file icon whatever its type, as the assistant does', () => {
      service.contentsValue.set([
        { ...FILE_CONTENT, contentType: 'text/csv', fileName: 'datos.csv' },
      ]);

      expect(fixture.componentInstance.resources()[0].icon).toBe('pdf');
    });

    it('says the bytes of a small file, not «0 KB»', () => {
      service.contentsValue.set([{ ...FILE_CONTENT, size: 300 }]);

      expect(fixture.componentInstance.resources()[0].detail).toBe('Archivo · 300 B');
    });

    it('opens a page in its sandboxed viewer, never as a raw file', () => {
      const router = TestBed.inject(Router);
      vi.spyOn(router, 'url', 'get').mockReturnValue('/courses/cohort-1/general');
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      fixture.componentInstance.openFile(PAGE);

      expect(service.getDownloadUrl).not.toHaveBeenCalled();
      expect(navigate).toHaveBeenCalledTimes(1);
      expect(navigate).toHaveBeenCalledWith(
        ['/courses', 'cohort-1', 'general', 'pages', 'page-1'],
        {
          queryParams: {
            sectionId: 'section-1',
            returnUrl: '/courses/cohort-1/general?sectionId=section-1#section-section-1',
            sectionTitle: undefined,
          },
        },
      );
    });

    it('opens the editor for the page of a new reading, or on a saved page, with the way back', () => {
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      const editor = ['/courses', 'cohort-1', 'general', 'sections', 'section-1', 'html-page'];

      fixture.componentInstance.openSectionResources('html');
      fixture.componentInstance.editHtmlPage('page-1');

      expect(navigate.mock.calls).toEqual([
        [editor, { queryParams: { returnUrl: router.url } }],
        [editor, { queryParams: { contentId: 'page-1', returnUrl: router.url } }],
      ]);
    });

    it('opens cohort-level resource creation for a non-primary roadmap without a section id', () => {
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      fixture.componentRef.setInput('roadmapOnly', true);

      fixture.componentInstance.openSectionResources('file');

      expect(navigate).toHaveBeenCalledWith(
        ['/courses', 'cohort-1', 'general', 'resources', 'new'],
        { queryParams: { returnUrl: router.url } },
      );
    });

    it('publishes a Courses section file for a node draft in the section, coming back to it', () => {
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      fixture.componentInstance.openSectionResources('file');

      expect(navigate).toHaveBeenCalledWith(
        ['/courses', 'cohort-1', 'general', 'resources', 'new'],
        {
          queryParams: {
            sectionId: fixture.componentInstance.courseSectionId(),
            nodeDraft: true,
            returnUrl: router.url,
          },
        },
      );
    });

    it('asks for the repository of a unit of its own roadmap in a side sheet, not another page', () => {
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      fixture.componentRef.setInput('roadmapOnly', true);

      fixture.componentInstance.openSectionResources('repository');

      expect(navigate).not.toHaveBeenCalled();
      expect(fixture.componentInstance.repositoryDrawerOpen()).toBe(true);

      fixture.componentInstance.onRepositoryFinished();

      expect(fixture.componentInstance.repositoryDrawerOpen()).toBe(false);
    });
  });
  describe('exam modality of a boss node', () => {
    const bossNode = {
      id: 'node-boss',
      name: 'Examen final',
      type: 'boss',
      challengeId: 'challenge-boss',
    } as Activity;

    /** The unit the boss belongs to, before the component reads it. */
    function prepareBoss(): ChallengeAttemptService {
      const store = TestBed.inject(RoadmapStore);
      vi.spyOn(store, 'unitOfCourseSection').mockReturnValue({
        id: 'unit-1',
        name: 'Unidad 1',
        xpThreshold: 0,
        order: 1,
        activities: [bossNode],
      });
      fixture.destroy();
      fixture = TestBed.createComponent(SectionResourcesContainerComponent);
      fixture.componentRef.setInput('courseCohortId', 'cohort-1');
      fixture.componentRef.setInput('courseSectionId', 'section-1');
      fixture.componentRef.setInput('sectionTitle', 'Unidad 1');
      fixture.detectChanges();
      return TestBed.inject(ChallengeAttemptService);
    }

    /** Answers the modality with the student-readable introduction endpoint. */
    function readModality(): MockInstance<ChallengeIntroService['modality']> {
      return vi.spyOn(TestBed.inject(ChallengeIntroService), 'modality');
    }

    /** The student left this exam's attempt while it was being created, so it opens directly. */
    function pendingBoss(): ChallengeAttemptService {
      const attempts = prepareBoss();
      vi.spyOn(attempts, 'canReattach').mockReturnValue(true);
      return attempts;
    }

    it('sends an exam without a pending attempt to its introduction, as an exam node', () => {
      const attempts = prepareBoss();
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const read = readModality();

      fixture.componentInstance.openChallenge(bossNode);

      const [commands, extras] = navigate.mock.calls[0];
      const query = (extras?.queryParams ?? {}) as Record<string, unknown>;
      expect(commands).toEqual(['/courses', 'cohort-1', 'challenges', 'challenge-boss', 'intro']);
      expect(query).toMatchObject({
        nodeId: 'node-boss',
        nodeType: 'boss',
        sectionId: 'unit-1',
        livesPolicy: null,
        nodeAllowedRetries: null,
        nodeTimeLimitMinutes: null,
        nodeUsesAi: null,
        nodeAiRoles: null,
        nodeDifficulty: null,
      });
      expect(query['returnUrl']).toEqual(expect.stringContaining('#section-unit-1'));
      // The introduction reads the modality the student is allowed to see: no staff read here.
      expect(read).not.toHaveBeenCalled();
      expect(attempts.open).not.toHaveBeenCalled();
    });

    it('does not mark the lives before the student decides to start from the introduction', () => {
      prepareBoss();
      vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const mark = vi.spyOn(TestBed.inject(LivesNoticeService), 'markAttemptOpened');

      fixture.componentInstance.openChallenge(bossNode);

      expect(mark).not.toHaveBeenCalled();
    });

    it('marks the lives only once a pending exam attempt is really entered', () => {
      const attempts = pendingBoss();
      readModality().mockReturnValue(of('THEORETICAL' as const));
      const mark = vi.spyOn(TestBed.inject(LivesNoticeService), 'markAttemptOpened');

      fixture.componentInstance.openChallenge(bossNode);
      expect(mark).not.toHaveBeenCalled();

      // The service runs the entering hook once the student is really in.
      vi.mocked(attempts.open).mock.calls[0][0].entering?.();

      expect(mark).toHaveBeenCalledTimes(1);
      expect(mark.mock.calls[0].slice(0, 2)).toEqual(['cohort-1', 'unit-1']);
    });

    it('opens a pending theoretical exam with the theoretical screen', () => {
      const attempts = pendingBoss();
      readModality().mockReturnValue(of('THEORETICAL' as const));

      fixture.componentInstance.openChallenge(bossNode);

      expect(attempts.open).toHaveBeenCalledWith(
        expect.objectContaining({ nodeType: 'theoretical-challenge', isExam: true }),
      );
    });

    it('opens a pending practical exam with the practical screen, not the theoretical one', () => {
      const attempts = pendingBoss();
      const read = readModality().mockReturnValue(of('PRACTICAL' as const));

      fixture.componentInstance.openChallenge(bossNode);

      expect(read).toHaveBeenCalledWith('cohort-1', 'challenge-boss');
      expect(attempts.open).toHaveBeenCalledWith(
        expect.objectContaining({ nodeType: 'practical-challenge', isExam: true }),
      );
    });

    it('refuses to re-enter a pending exam when the modality cannot be read instead of guessing', () => {
      const attempts = pendingBoss();
      const toast = TestBed.inject(ToastService);
      const warn = vi.spyOn(toast, 'error');
      readModality().mockReturnValue(throwError(() => new Error('403')));

      fixture.componentInstance.openChallenge(bossNode);

      expect(attempts.open).not.toHaveBeenCalled();
      expect(warn.mock.calls[0][0]).toContain('modalidad');
    });
  });
});

describe('SectionResourcesContainerComponent · challenge button with a pending attempt', () => {
  const intentos = (req: { url: string }): boolean => req.url.endsWith('/intentos');
  const eligibility = {
    data: { eligible: true, reason: null, challengeId: null, attemptType: 'NORMAL' },
    success: true,
    timestamp: '2026-10-21T00:00:00Z',
  };
  const node = (id: string): Activity =>
    ({
      id,
      name: 'Desafío ' + id,
      type: 'practical-challenge',
      challengeId: 'challenge-' + id,
    }) as Activity;

  let fixture: ComponentFixture<SectionResourcesContainerComponent>;
  let http: HttpTestingController;
  let navigate: MockInstance<Router['navigate']>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [SectionResourcesContainerComponent],
      providers: [
        provideSpanishI18n(),
        provideRoadmapEditorTesting(),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: CourseContentService, useValue: new CourseContentServiceStub() },
        // No equipped items: the attempt opens without the entry question.
        {
          provide: ChallengeEntryItemsService,
          useValue: {
            forChallenge: (): Observable<{ items: never[]; blocked: never[] }> =>
              of({ items: [], blocked: [] }),
            hasOpenAttempt: (): Observable<boolean> => of(false),
          },
        },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ id: 'student-1' }),
            roles: computed(() => 'student'),
          },
        },
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const store = TestBed.inject(RoadmapStore);
    vi.spyOn(store, 'unitOfCourseSection').mockReturnValue({
      id: 'unit-1',
      name: 'Unidad 1',
      xpThreshold: 0,
      order: 1,
      activities: [node('a'), node('b')],
    });
    // A node without a progress row reads as blocked, so both nodes report one.
    Object.defineProperty(store, 'progress', {
      value: signal({
        nodes: [
          { nodeId: 'a', status: 'enabled' },
          { nodeId: 'b', status: 'enabled' },
        ],
      }),
    });

    fixture = TestBed.createComponent(SectionResourcesContainerComponent);
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    fixture.componentRef.setInput('courseSectionId', 'section-1');
    fixture.componentRef.setInput('sectionTitle', 'Unidad 1');
    fixture.detectChanges();
  });

  afterEach(() => vi.restoreAllMocks());

  /** The native buttons of the challenge list, the ones a student actually clicks. */
  function buttons(): HTMLButtonElement[] {
    return Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
        '.challenge-list generic-button button',
      ),
    );
  }

  it('sends a node without a pending attempt to its introduction, not to the Motor', () => {
    buttons()[0].click();

    const [commands, extras] = navigate.mock.calls[0];
    const query = (extras?.queryParams ?? {}) as Record<string, unknown>;
    expect(commands).toEqual(['/courses', 'cohort-1', 'challenges', 'challenge-a', 'intro']);
    expect(query).toMatchObject({
      nodeId: 'a',
      nodeType: 'practical-challenge',
      sectionId: 'unit-1',
      livesPolicy: null,
      nodeAllowedRetries: null,
      nodeTimeLimitMinutes: null,
      nodeUsesAi: null,
      nodeAiRoles: null,
      nodeDifficulty: null,
    });
    expect(query['returnUrl']).toEqual(expect.stringContaining('#section-unit-1'));
    http.expectNone(req => req.url.endsWith('/eligibility'));
    http.expectNone(intentos);
  });

  it('re-enters the pending attempt of the same node and keeps the others disabled', async () => {
    expect(buttons()).toHaveLength(2);
    // The introduction started the attempt of node a, as its Start button does.
    TestBed.inject(ChallengeAttemptService).open({
      courseId: 'cohort-1',
      nodeId: 'a',
      challengeId: 'challenge-a',
      nodeType: 'practical-challenge',
      sectionId: 'unit-1',
      livesPolicy: undefined,
    });
    // The gate read next to the items, before the question, lets the student in.
    http.expectOne(req => req.url.endsWith('/eligibility')).flush(eligibility);
    // The student confirms the entry question the introduction asked.
    TestBed.inject(ChallengeAttemptService).confirmEntry();
    await Promise.resolve();
    expect(navigate).toHaveBeenCalledTimes(1);
    // The preparing screen is reached once that navigation settles, before the student can leave.
    await new Promise<void>(resolve => setTimeout(resolve));
    http.expectOne(req => req.url.endsWith('/eligibility')).flush(eligibility);
    expect(http.match(intentos)).toHaveLength(1);

    // The preparing screen is up: every control waits.
    fixture.detectChanges();
    expect(buttons().map(button => button.disabled)).toEqual([true, true]);

    // The student left it while the Motor was still creating the attempt.
    TestBed.inject(PracticalLaunchHandoff).leave();
    fixture.detectChanges();
    expect(buttons().map(button => button.disabled)).toEqual([false, true]);

    navigate.mockClear();
    buttons()[0].click();

    // reattach() ran: back to the preparing screen, with no second Motor POST or gate request.
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate.mock.calls[0][0]).toEqual(['/challenges/practical/attempts', 'pending']);
    expect(navigate.mock.calls[0][1]?.queryParams).toEqual(
      expect.objectContaining({ desafioId: 'challenge-a' }),
    );
    http.expectNone(intentos);
    http.expectNone(req => req.url.endsWith('/eligibility'));
  });

  it('explains the block reason of a locked node in the student list', () => {
    const store = TestBed.inject(RoadmapStore);
    const progress = (store as unknown as { progress: WritableSignal<unknown> }).progress;
    progress.set({
      nodes: [
        { nodeId: 'a', status: 'locked', blockReason: 'lives_available' },
        { nodeId: 'b', status: 'enabled' },
      ],
    });
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Se habilita cuando te quedes sin vidas',
    );
  });

  it('explains that a recovery node waits for the student to spend their lives', () => {
    const store = TestBed.inject(RoadmapStore);
    const progress = (store as unknown as { progress: WritableSignal<unknown> }).progress;
    progress.set({
      nodes: [{ nodeId: 'recovery', status: 'locked', blockReason: 'lives_available' }],
    });
    const node = {
      id: 'recovery',
      name: 'Recuperación de vida',
      type: 'practical-challenge',
      livesPolicy: 'RECOVERY',
    } as Activity;

    expect(fixture.componentInstance.studentNodeState(node)).toBe('blocked');
    expect(fixture.componentInstance.blockedDetail(node)).toBe('Solo sin vidas');
  });
});

describe('SectionResourcesContainerComponent counted attempts', () => {
  const challengeNode = {
    id: 'node-1',
    name: 'Desafío',
    type: 'practical-challenge',
    challengeId: 'challenge-1',
  } as Activity;

  function setup(isStudent: boolean): ReturnType<typeof vi.fn> {
    const countedAttempt = vi.fn(() => of(null));
    TestBed.configureTestingModule({
      imports: [SectionResourcesContainerComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        provideRoadmapEditorTesting(),
        { provide: CourseContentService, useValue: new CourseContentServiceStub() },
        { provide: NodeFeedbackService, useValue: { countedAttempt } },
        {
          provide: CohortContextFacade,
          useValue: { isStudent: signal(isStudent), cohort: signal(null) },
        },
        {
          provide: ChallengeAttemptService,
          useValue: {
            opening: signal(false),
            isLocked: (): boolean => false,
            canReattach: (): boolean => false,
            entryConfirmation: signal(null),
            entryConfirmationItems: signal([]),
          },
        },
      ],
    });
    const store = TestBed.inject(RoadmapStore);
    vi.spyOn(store, 'unitOfCourseSection').mockReturnValue({
      id: 'unit-1',
      name: 'Unidad 1',
      activities: [challengeNode],
    } as never);
    const fixture = TestBed.createComponent(SectionResourcesContainerComponent);
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    fixture.componentRef.setInput('courseSectionId', 'section-1');
    fixture.detectChanges();
    TestBed.tick();
    return countedAttempt;
  }

  it('asks the student for the counted attempt of an unblocked challenge', () => {
    expect(setup(true)).toHaveBeenCalledWith('cohort-1', 'node-1', 'challenge-1', { quiet: true });
  });

  it('does not ask a professor, who only gets a 403 for it', () => {
    expect(setup(false)).not.toHaveBeenCalled();
  });
});

describe('SectionResourcesContainerComponent · audience of the theoretical challenges', () => {
  const theory = (id: string): Activity =>
    ({
      id,
      name: 'Teórico ' + id,
      type: 'theoretical-challenge',
      challengeId: 'challenge-' + id,
    }) as Activity;
  const batchUrl = (req: { url: string }): boolean =>
    req.url.endsWith('/theoretical-challenge/contents/eligibility');
  const RESTRICTED_TEXT = 'Este desafío está habilitado solo para algunos alumnos del curso';

  function setup(isStudent: boolean): {
    fixture: ComponentFixture<SectionResourcesContainerComponent>;
    http: HttpTestingController;
  } {
    TestBed.configureTestingModule({
      imports: [SectionResourcesContainerComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        provideRoadmapEditorTesting(),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: CourseContentService, useValue: new CourseContentServiceStub() },
        {
          provide: NodeFeedbackService,
          useValue: { countedAttempt: (): Observable<null> => of(null) },
        },
        {
          provide: CohortContextFacade,
          useValue: { isStudent: signal(isStudent), cohort: signal(null) },
        },
        {
          provide: ChallengeAttemptService,
          useValue: {
            opening: signal(false),
            isLocked: (): boolean => false,
            canReattach: (): boolean => false,
            entryConfirmation: signal(null),
            entryConfirmationItems: signal([]),
          },
        },
      ],
    });
    const store = TestBed.inject(RoadmapStore);
    vi.spyOn(store, 'unitOfCourseSection').mockReturnValue({
      id: 'unit-1',
      name: 'Unidad 1',
      activities: [theory('a'), theory('b')],
    } as never);
    const fixture = TestBed.createComponent(SectionResourcesContainerComponent);
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    fixture.componentRef.setInput('courseSectionId', 'section-1');
    fixture.detectChanges();
    TestBed.tick();
    return { fixture, http: TestBed.inject(HttpTestingController) };
  }

  /** The native buttons of the challenge list: the ones a student can still press. */
  function buttons(fixture: ComponentFixture<SectionResourcesContainerComponent>): HTMLElement[] {
    return Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
        '.challenge-list generic-button button',
      ),
    );
  }

  it('asks one batch for the unit and locks the challenge the audience leaves out', () => {
    const { fixture, http } = setup(true);
    const requests = http.match(batchUrl);
    expect(requests).toHaveLength(1);
    expect(requests[0].request.method).toBe('POST');
    expect(requests[0].request.body).toEqual({ challengeIds: ['challenge-a', 'challenge-b'] });
    requests[0].flush({
      items: [
        { challengeId: 'challenge-a', eligible: false, reason: 'NOT_IN_AUDIENCE' },
        { challengeId: 'challenge-b', eligible: true, reason: null },
      ],
    });
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const blocked = host.querySelectorAll('.challenge-list .node-blocked');
    expect(blocked).toHaveLength(1);
    expect(blocked[0].textContent).toContain('Teórico a');
    expect(blocked[0].querySelector('.node-state-heading-blocked generic-icon')).not.toBeNull();
    expect(host.textContent).toContain(RESTRICTED_TEXT);
    expect(host.textContent).not.toContain('challenge-a');
    expect(buttons(fixture)).toHaveLength(1);
  });

  it('keeps a challenge the audience admits open to the student', () => {
    const { fixture, http } = setup(true);
    http.match(batchUrl)[0].flush({
      items: [
        { challengeId: 'challenge-a', eligible: true, reason: null },
        { challengeId: 'challenge-b', eligible: true, reason: null },
      ],
    });
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('.node-blocked')).toBeNull();
    expect(buttons(fixture)).toHaveLength(2);
  });

  it('blocks nothing when the batch read fails', () => {
    const { fixture, http } = setup(true);
    http.match(batchUrl)[0].flush('boom', { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('.node-blocked')).toBeNull();
    expect(buttons(fixture)).toHaveLength(2);
  });

  it('asks the batch once for the screen, not again when it renders again', () => {
    const { fixture, http } = setup(true);
    http.match(batchUrl)[0].flush({ items: [] });
    fixture.detectChanges();
    TestBed.tick();
    fixture.detectChanges();

    http.expectNone(batchUrl);
  });

  it('does not check a teacher: no batch and no lock', () => {
    const { fixture, http } = setup(false);
    TestBed.tick();
    fixture.detectChanges();

    http.expectNone(batchUrl);
    expect((fixture.nativeElement as HTMLElement).querySelector('.node-blocked')).toBeNull();
  });
});

describe('SectionResourcesContainerComponent · counted attempt of the viewer', () => {
  const isStudent = signal(true);
  const progress = signal({
    nodes: [
      { nodeId: 'a', status: 'enabled' },
      { nodeId: 'b', status: 'enabled' },
    ],
  });
  const counted = {
    state: 'NONE',
    countedAttemptId: null,
    countedScore: null,
    verdict: null,
    attemptsLeft: null,
  };
  const node = (id: string): Activity =>
    ({
      id,
      name: `Desafío ${id}`,
      type: 'practical-challenge',
      challengeId: `challenge-${id}`,
    }) as Activity;

  let fixture: ComponentFixture<SectionResourcesContainerComponent>;
  let countedAttempt: ReturnType<typeof vi.fn>;
  const activities = signal<Activity[]>([]);

  beforeEach(async () => {
    isStudent.set(true);
    activities.set([node('a'), node('b')]);
    progress.set({
      nodes: [
        { nodeId: 'a', status: 'enabled' },
        { nodeId: 'b', status: 'enabled' },
      ],
    });
    countedAttempt = vi.fn(() => of(counted));
    await TestBed.configureTestingModule({
      imports: [SectionResourcesContainerComponent],
      providers: [
        provideSpanishI18n(),
        provideRoadmapEditorTesting(),
        provideRouter([]),
        { provide: CourseContentService, useValue: new CourseContentServiceStub() },
        {
          provide: ChallengeAttemptService,
          useValue: {
            opening: signal(false),
            open: vi.fn(),
            isLocked: (): boolean => false,
            canReattach: (): boolean => false,
            entryConfirmation: signal(null),
            entryConfirmationItems: computed(() => []),
            entryConfirmationBlocked: computed(() => []),
            confirmEntry: vi.fn(),
            cancelEntry: vi.fn(),
          },
        },
        // Equipped items are not part of this behaviour: the challenge opens without questions.
        {
          provide: ChallengeEntryItemsService,
          useValue: {
            forChallenge: (): Observable<never[]> => of([]),
            hasOpenAttempt: (): Observable<boolean> => of(false),
          },
        },
        { provide: NodeFeedbackService, useValue: { countedAttempt } },
        {
          provide: CohortContextFacade,
          useValue: { isStudent, cohort: signal(null) },
        },
      ],
    }).compileComponents();
    const store = TestBed.inject(RoadmapStore);
    vi.spyOn(store, 'unitOfCourseSection').mockImplementation(() => ({
      id: 'unit-1',
      name: 'Unidad 1',
      xpThreshold: 0,
      order: 1,
      activities: activities(),
    }));
    // A node without a progress row reads as blocked, so both nodes report one.
    Object.defineProperty(store, 'progress', { value: progress });
  }, 45_000);

  const mount = (): void => {
    fixture = TestBed.createComponent(SectionResourcesContainerComponent);
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    fixture.componentRef.setInput('courseSectionId', 'section-1');
    fixture.componentRef.setInput('sectionTitle', 'Unidad 1');
    fixture.detectChanges();
  };

  afterEach(() => vi.restoreAllMocks());

  it('does not read the counted attempt of a viewer who is not a student of the course', () => {
    isStudent.set(false);
    mount();

    expect(countedAttempt).not.toHaveBeenCalled();
  });

  it('reads the counted attempt of every challenge for a student of the course', () => {
    mount();

    expect(countedAttempt).toHaveBeenCalledWith('cohort-1', 'a', 'challenge-a', { quiet: true });
    expect(countedAttempt).toHaveBeenCalledWith('cohort-1', 'b', 'challenge-b', { quiet: true });
  });

  it('does not ask again for a counted attempt the engine refused', () => {
    countedAttempt.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));
    mount();
    expect(countedAttempt).toHaveBeenCalled();
    countedAttempt.mockClear();

    // Any later run of the effect (the progress read brings a new object) must not repeat a 403.
    progress.set({
      nodes: [
        { nodeId: 'a', status: 'enabled' },
        { nodeId: 'b', status: 'enabled' },
      ],
    });
    fixture.detectChanges();

    expect(countedAttempt).not.toHaveBeenCalled();
  });

  it('asks again once a read finished, so the badge shows a new attempt', () => {
    mount();
    countedAttempt.mockClear();

    // The progress read after an attempt brings a new object and re-runs the effect.
    progress.set({
      nodes: [
        { nodeId: 'a', status: 'enabled' },
        { nodeId: 'b', status: 'enabled' },
      ],
    });
    fixture.detectChanges();

    expect(countedAttempt).toHaveBeenCalledWith('cohort-1', 'a', 'challenge-a', { quiet: true });
    expect(countedAttempt).toHaveBeenCalledWith('cohort-1', 'b', 'challenge-b', { quiet: true });
  });

  it('does not repeat a read that is still in flight', () => {
    countedAttempt.mockReturnValue(new Subject<typeof counted>());
    mount();
    expect(countedAttempt).toHaveBeenCalledTimes(2);
    countedAttempt.mockClear();

    progress.set({
      nodes: [
        { nodeId: 'a', status: 'enabled' },
        { nodeId: 'b', status: 'enabled' },
      ],
    });
    fixture.detectChanges();

    expect(countedAttempt).not.toHaveBeenCalled();
  });

  it('drops the badges of the previous course and reads the new one', () => {
    mount();
    expect(fixture.componentInstance.countedAttempts().size).toBe(2);
    const pending = new Subject<typeof counted>();
    countedAttempt.mockReturnValue(pending);

    fixture.componentRef.setInput('courseCohortId', 'cohort-2');
    fixture.detectChanges();

    expect(fixture.componentInstance.countedAttempts().size).toBe(0);
    expect(countedAttempt).toHaveBeenCalledWith('cohort-2', 'a', 'challenge-a', { quiet: true });
  });

  it('reads a new challenge linked to a node whose previous challenge was refused', () => {
    countedAttempt.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
    mount();
    countedAttempt.mockClear();
    countedAttempt.mockReturnValue(of(counted));

    activities.set([{ ...node('a'), challengeId: 'challenge-replacement' }, node('b')]);
    fixture.detectChanges();

    expect(countedAttempt).toHaveBeenCalledWith('cohort-1', 'a', 'challenge-replacement', {
      quiet: true,
    });
    expect(countedAttempt).not.toHaveBeenCalledWith('cohort-1', 'b', 'challenge-b', {
      quiet: true,
    });
  });
});
