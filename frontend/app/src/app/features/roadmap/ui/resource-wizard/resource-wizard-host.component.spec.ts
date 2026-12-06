import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Observable, Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { I18nPort } from '../../../../core/i18n';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { CourseContentService } from '../../../courses/data-access/course-content.service';
import { CourseHtmlPageService } from '../../../courses/data-access/course-html-page.service';
import type { Activity, Section } from '../../data-access/roadmap/roadmap.models';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { ResourceWizardHostComponent } from './resource-wizard-host.component';
import type { BatchItemSubmission } from './resource-wizard.batch';
import { ResourceWizardComponent } from './resource-wizard.component';
import {
  emptyResourceDraft,
  type ResourceDraft,
  type WizardPanelRow,
} from './resource-wizard.state';

type AddCallback = (created: unknown) => void;
type AddError = (error: unknown) => void;

const UNIT_ID = 'unit-1';

function node(id: string): Activity {
  return { id, name: `Nodo ${id}`, type: 'theory', isMandatory: true } as Activity;
}

const unit: Section = {
  id: UNIT_ID,
  name: 'Unidad 1',
  xpThreshold: 0,
  order: 1,
  activities: [node('a'), node('b')],
};

/** The arguments of the n-th call of a mocked service. */
function callArgs(spy: { mock: { calls: unknown[][] } }, index: number): unknown[] {
  return spy.mock.calls[index] ?? [];
}

function linkDraft(overrides: Partial<ResourceDraft> = {}): ResourceDraft {
  return {
    ...emptyResourceDraft(),
    kind: 'link',
    title: 'Guía de SQL',
    linkUrl: 'https://example.com/sql',
    ...overrides,
  };
}

/** One resource of the batch, as the wizard hands it over; the id is the one the wizard gave it. */
function submission(overrides: Partial<BatchItemSubmission> = {}): BatchItemSubmission {
  return {
    id: 1,
    draft: linkDraft(),
    availability: { kind: 'always', from: '', to: '' },
    requirement: { kind: 'order', picked: [] },
    file: null,
    ...overrides,
  };
}

describe('ResourceWizardHostComponent', () => {
  let addActivityAt: ReturnType<typeof vi.fn>;
  let publishContent: ReturnType<typeof vi.fn>;
  let deleteContent: ReturnType<typeof vi.fn>;
  let publishPage: ReturnType<typeof vi.fn>;
  let updateContent: ReturnType<typeof vi.fn>;
  let saveNodeEdit: ReturnType<typeof vi.fn>;
  let show: ReturnType<typeof vi.fn>;

  beforeEach(async () => {
    // The unit is shared by the suite: every test starts from the same two nodes.
    unit.activities.splice(0, unit.activities.length, node('a'), node('b'));
    // The store answers as the roadmap does: the node is created and the reload is awaited.
    addActivityAt = vi.fn((_sectionId: string, _dto: unknown, _pos: unknown, ok: AddCallback) =>
      ok({ id: 'new-node' }),
    );
    publishContent = vi.fn((): Observable<{ id: string }> => of({ id: 'content-1' }));
    deleteContent = vi.fn(() => of(undefined));
    publishPage = vi.fn((): Observable<{ id: string }> => of({ id: 'page-1' }));
    updateContent = vi.fn((): Observable<{ id: string }> => of({ id: 'up-1' }));
    saveNodeEdit = vi.fn(
      (_unit: string, _node: Activity, _dto: unknown, _changes: unknown, ok: () => void): void =>
        ok(),
    );
    show = vi.fn();

    const store = {
      sections: signal([unit]),
      sectionById: (id: string): Section | undefined => (id === UNIT_ID ? unit : undefined),
      courseCohortId: (): string => 'cohort-1',
      addActivityAt,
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
          useValue: { publish: publishContent, deleteContent, updateContent },
        },
        { provide: CourseHtmlPageService, useValue: { publish: publishPage } },
        { provide: ToastService, useValue: { show } },
      ],
    }).compileComponents();
  });

  afterEach(() => vi.restoreAllMocks());

  function create(): ComponentFixture<ResourceWizardHostComponent> {
    const fixture = TestBed.createComponent(ResourceWizardHostComponent);
    fixture.componentRef.setInput('unitId', UNIT_ID);
    fixture.detectChanges();
    return fixture;
  }

  interface HostHandle {
    onSubmitted(value: readonly BatchItemSubmission[]): void;
    requestClose(): void;
    confirmLeave(): void;
    errorMessage: () => string;
    busy: () => boolean;
    leaveConfirmation: () => boolean;
  }

  /** Sends one resource as a batch of one, the way the wizard sends a batch. */
  function submitOne(
    fixture: ComponentFixture<ResourceWizardHostComponent>,
    item: BatchItemSubmission,
  ): void {
    host(fixture).onSubmitted([item]);
  }

  /** The protected members are read the way the template reads them. */
  function host(fixture: ComponentFixture<ResourceWizardHostComponent>): HostHandle {
    return fixture.componentInstance as unknown as {
      onSubmitted(value: readonly BatchItemSubmission[]): void;
      requestClose(): void;
      confirmLeave(): void;
      errorMessage: () => string;
      busy: () => boolean;
      leaveConfirmation: () => boolean;
    };
  }

  describe('content of a resource whose node failed', () => {
    const row = (id: string): WizardPanelRow => ({
      id,
      title: 'youtube',
      icon: 'link',
      availability: 'always',
      requirement: null,
    });
    const panelIds = (fixture: ComponentFixture<ResourceWizardHostComponent>): string[] =>
      (fixture.componentInstance as unknown as { panelRows: () => WizardPanelRow[] })
        .panelRows()
        .map(item => item.id);
    const failNodeOnce = (): void => {
      addActivityAt.mockImplementationOnce((_s, _d, _p, _ok, error: AddError) =>
        error(new Error('nombre repetido')),
      );
    };

    it('is not shown a second time in the panel while the wizard holds it', () => {
      const fixture = create();
      fixture.componentRef.setInput('unitRows', [row('node-1'), row('resource:content-1')]);
      expect(panelIds(fixture)).toEqual(['node-1', 'resource:content-1']);
      failNodeOnce();

      submitOne(fixture, submission());

      expect(panelIds(fixture)).toEqual(['node-1']);
    });

    it('is deleted before the renamed resource publishes, so the list never has both', () => {
      const fixture = create();
      failNodeOnce();
      submitOne(fixture, submission());

      submitOne(fixture, submission({ draft: linkDraft({ title: 'youtube 2' }) }));

      expect(deleteContent).toHaveBeenCalledWith('content-1', { quiet: true });
      expect(deleteContent.mock.invocationCallOrder[0]).toBeLessThan(
        publishContent.mock.invocationCallOrder[1],
      );
    });

    it('is deleted when its resource is taken out of the batch', () => {
      const fixture = create();
      failNodeOnce();
      submitOne(fixture, submission({ id: 1 }));

      submitOne(fixture, submission({ id: 2, draft: linkDraft({ title: 'Otro' }) }));

      expect(deleteContent).toHaveBeenCalledWith('content-1', { quiet: true });
    });

    it('leaves the list without it: reads it again only after the removal ended', () => {
      const removal = new Subject<void>();
      deleteContent.mockReturnValueOnce(removal);
      const fixture = create();
      const progressed = vi.fn();
      const closed = vi.fn();
      fixture.componentInstance.progressed.subscribe(progressed);
      fixture.componentInstance.closed.subscribe(closed);
      failNodeOnce();
      submitOne(fixture, submission());

      host(fixture).confirmLeave();
      expect(progressed).not.toHaveBeenCalled();
      expect(closed).not.toHaveBeenCalled();

      removal.next();
      removal.complete();
      expect(progressed).toHaveBeenCalledTimes(1);
      expect(closed).toHaveBeenCalledTimes(1);
    });

    it('still closes the wizard when the removal fails', () => {
      deleteContent.mockReturnValueOnce(throwError(() => new Error('sin conexión')));
      const fixture = create();
      const closed = vi.fn();
      fixture.componentInstance.closed.subscribe(closed);
      failNodeOnce();
      submitOne(fixture, submission());

      host(fixture).confirmLeave();

      expect(closed).toHaveBeenCalledTimes(1);
    });
  });

  it('publishes the link in Courses and adds its reading at the end of the unit, with its rule', () => {
    const fixture = create();
    const finished = vi.fn();
    fixture.componentInstance.finished.subscribe(finished);

    submitOne(fixture, submission());

    expect(publishContent).toHaveBeenCalledWith(
      'cohort-1',
      { type: 'LINK', title: 'Guía de SQL', url: 'https://example.com/sql' },
      undefined,
    );
    expect(addActivityAt).toHaveBeenCalledTimes(1);
    const [sectionId, dto, position, , , rule, options] = callArgs(addActivityAt, 0);
    expect(sectionId).toBe(UNIT_ID);
    expect(position).toBe('__end');
    expect(dto).toMatchObject({
      name: 'Guía de SQL',
      type: 'theory',
      isMandatory: true,
      contentId: 'content-1',
      resourceUrl: 'https://example.com/sql',
    });
    // «Seguir el orden de la unidad»: the last resource of the unit before the new one.
    expect(rule).toEqual({ op: 'AND', operands: [{ elementId: 'b' }] });
    expect(options).toEqual({ silent: true, awaitReload: true });
    expect(finished).toHaveBeenCalledTimes(1);
    expect(show).toHaveBeenCalledWith('success', expect.any(String), undefined, 3000);
  });

  it('publishes an HTML text as a page and a Markdown text as a .md file', () => {
    const fixture = create();

    submitOne(
      fixture,
      submission({
        draft: linkDraft({
          kind: 'text',
          textFormat: 'html',
          html: '<p>Hola</p><script>x</script>',
        }),
      }),
    );
    expect(publishPage).toHaveBeenCalledWith(
      'cohort-1',
      undefined,
      'Guía de SQL',
      expect.not.stringContaining('<script'),
    );

    submitOne(
      fixture,
      submission({
        draft: linkDraft({ kind: 'text', textFormat: 'markdown', markdown: '# Hola' }),
      }),
    );
    const [, draft] = callArgs(publishContent, 0) as [unknown, { type: string; file: File }];
    expect(draft.type).toBe('FILE');
    expect(draft.file.name).toBe('Guía de SQL.md');
  });

  it('keeps the requirement that was picked and the availability window on the node', () => {
    const fixture = create();

    submitOne(
      fixture,
      submission({
        availability: { kind: 'range', from: '2026-11-18', to: '2026-11-30' },
        requirement: { kind: 'pick', picked: ['a'] },
      }),
    );

    const [, dto, , , , rule] = callArgs(addActivityAt, 0);
    expect(rule).toEqual({ op: 'AND', operands: [{ elementId: 'a' }] });
    expect(dto).toHaveProperty('availableFrom');
    expect(dto).toHaveProperty('availableUntil');
  });

  it('shows the error of the content and does not add the node when the upload fails', () => {
    publishContent.mockReturnValueOnce(throwError(() => new Error('sin cuota')));
    const fixture = create();

    submitOne(fixture, submission());

    expect(addActivityAt).not.toHaveBeenCalled();
    expect(host(fixture).errorMessage()).toContain('resourceWizard.errors.contentFailed');
    expect(host(fixture).busy()).toBe(false);
  });

  it('retries the node without uploading the content again when only the node failed', () => {
    addActivityAt.mockImplementationOnce((_s, _d, _p, _ok, error: AddError) =>
      error(new Error('sin conexión')),
    );
    const fixture = create();
    const finished = vi.fn();
    fixture.componentInstance.finished.subscribe(finished);

    submitOne(fixture, submission());
    expect(host(fixture).errorMessage()).toContain('resourceWizard.errors.nodeFailed');
    expect(finished).not.toHaveBeenCalled();

    submitOne(fixture, submission());

    expect(publishContent).toHaveBeenCalledTimes(1);
    expect(addActivityAt).toHaveBeenCalledTimes(2);
    const [, retried] = callArgs(addActivityAt, 1);
    expect(retried).toMatchObject({ contentId: 'content-1' });
    expect(finished).toHaveBeenCalledTimes(1);
    expect(host(fixture).errorMessage()).toBe('');
  });

  it('uploads again when the teacher changed the content before retrying', () => {
    addActivityAt.mockImplementationOnce((_s, _d, _p, _ok, error: AddError) =>
      error(new Error('sin conexión')),
    );
    const fixture = create();

    submitOne(fixture, submission());
    submitOne(fixture, submission({ draft: linkDraft({ linkUrl: 'https://example.com/otra' }) }));

    expect(publishContent).toHaveBeenCalledTimes(2);
  });

  it('closes at once when nothing was written, and asks first when a try left content behind', () => {
    const fixture = create();
    const closed = vi.fn();
    fixture.componentInstance.closed.subscribe(closed);

    host(fixture).requestClose();
    expect(closed).toHaveBeenCalledTimes(1);

    addActivityAt.mockImplementationOnce((_s, _d, _p, _ok, error: AddError) =>
      error(new Error('sin conexión')),
    );
    submitOne(fixture, submission());
    host(fixture).requestClose();
    expect(host(fixture).leaveConfirmation()).toBe(true);
    expect(closed).toHaveBeenCalledTimes(1);

    host(fixture).confirmLeave();
    expect(deleteContent).toHaveBeenCalledWith('content-1', { quiet: true });
    expect(closed).toHaveBeenCalledTimes(2);
  });

  it('keeps going after a failed resource, names it, and retries only that one', () => {
    addActivityAt
      .mockImplementationOnce((_s, _d, _p, ok: AddCallback) => ok({ id: 'n-1' }))
      .mockImplementationOnce((_s, _d, _p, _ok, error: AddError) =>
        error(new Error('sin conexión')),
      );
    const fixture = create();
    const finished = vi.fn();
    const progressed = vi.fn();
    fixture.componentInstance.finished.subscribe(finished);
    fixture.componentInstance.progressed.subscribe(progressed);
    const first = submission({
      id: 1,
      draft: linkDraft({ title: 'Uno', linkUrl: 'https://example.com/1' }),
    });
    const second = submission({
      id: 2,
      draft: linkDraft({ title: 'Dos', linkUrl: 'https://example.com/2' }),
    });
    const third = submission({
      id: 3,
      draft: linkDraft({ title: 'Tres', linkUrl: 'https://example.com/3' }),
    });

    host(fixture).onSubmitted([first, second, third]);

    expect(addActivityAt).toHaveBeenCalledTimes(3);
    expect(finished).not.toHaveBeenCalled();
    expect(progressed).toHaveBeenCalledTimes(1);
    expect(host(fixture).errorMessage()).toContain('resourceWizard.errors.partialDone');
    expect(host(fixture).errorMessage()).toContain('resourceWizard.errors.itemFailed');
    expect(host(fixture).errorMessage()).toContain('resourceWizard.errors.nodeFailed');
    const itemErrors = (
      fixture.componentInstance as unknown as { itemErrors: () => Record<number, string> }
    ).itemErrors;
    expect(itemErrors()[2]).toContain('resourceWizard.errors.nodeFailed');

    submitOne(fixture, second);

    expect(publishContent).toHaveBeenCalledTimes(3);
    expect(addActivityAt).toHaveBeenCalledTimes(4);
    expect(finished).toHaveBeenCalledTimes(1);
    expect(host(fixture).errorMessage()).toBe('');
  });

  it('chains the order of the unit: each resource requires the one added just before it', () => {
    const original = [...unit.activities];
    let counter = 0;
    addActivityAt.mockImplementation((_s, _d, _p, ok: AddCallback) => {
      counter++;
      const created = node(`created-${counter}`);
      unit.activities.push(created);
      ok({ id: created.id });
    });
    try {
      const fixture = create();
      host(fixture).onSubmitted([
        submission({ id: 1, draft: linkDraft({ title: 'Uno' }) }),
        submission({ id: 2, draft: linkDraft({ title: 'Dos', linkUrl: 'https://example.com/2' }) }),
      ]);

      expect(callArgs(addActivityAt, 0)[5]).toEqual({ op: 'AND', operands: [{ elementId: 'b' }] });
      expect(callArgs(addActivityAt, 1)[5]).toEqual({
        op: 'AND',
        operands: [{ elementId: 'created-1' }],
      });
    } finally {
      unit.activities.splice(0, unit.activities.length, ...original);
    }
  });

  it('adds a file the wizard already uploaded, renamed when the teacher changed its title', () => {
    const fixture = create();
    const uploaded = submission({
      id: 1,
      draft: { ...emptyResourceDraft(), kind: 'file', title: 'Apunte nuevo', file: null },
      file: { contentId: 'up-1', title: 'Apunte', rowVersion: 4 },
    });

    submitOne(fixture, uploaded);

    expect(publishContent).not.toHaveBeenCalled();
    expect(updateContent).toHaveBeenCalledWith('up-1', { title: 'Apunte nuevo' }, 4);
    expect(callArgs(addActivityAt, 0)[1]).toMatchObject({
      contentId: 'up-1',
      name: 'Apunte nuevo',
    });
  });

  it('opens the resource the roadmap refused on its name on step 1, with the name marked', () => {
    const refused = Object.assign(
      new Error('El nombre tiene que tener entre 2 y 80 caracteres..'),
      {
        fieldErrors: [{ field: 'name', code: 'Size', params: { min: 2, max: 80 } }],
      },
    );
    addActivityAt.mockImplementationOnce((_s, _d, _p, _ok, error: AddError) => error(refused));
    const i18n = TestBed.inject(I18nPort);
    const translate = vi.spyOn(i18n, 't');
    const fixture = create();

    submitOne(fixture, submission({ id: 1, draft: linkDraft({ title: 'a' }) }));

    // The roadmap's text loses its own full stops: the template adds one, never two.
    expect(translate).toHaveBeenCalledWith('resourceWizard.errors.nodeFailed', {
      reason: 'El nombre tiene que tener entre 2 y 80 caracteres',
    });
    const wizard = fixture.debugElement.query(By.directive(ResourceWizardComponent))
      .componentInstance as ResourceWizardComponent;
    expect(wizard.state.step()).toBe(1);
    expect(wizard.batch.active().id).toBe(1);
    expect(wizard.state.serverError()).toEqual({
      field: 'title',
      message: 'El nombre tiene que tener entre 2 y 80 caracteres.',
    });
  });

  it('opens on step 1 with the title marked when the roadmap refuses a name already in the unit', () => {
    const refused = Object.assign(new Error('Ya existe un elemento con ese nombre'), {
      status: 409,
      backendCode: 'ROADMAP_NODE_DUPLICATE_NAME',
    });
    addActivityAt.mockImplementationOnce((_s, _d, _p, _ok, error: AddError) => error(refused));
    const fixture = create();

    submitOne(fixture, submission({ id: 1, draft: linkDraft({ title: 'Guía' }) }));

    const wizard = fixture.debugElement.query(By.directive(ResourceWizardComponent))
      .componentInstance as ResourceWizardComponent;
    expect(wizard.state.step()).toBe(1);
    expect(wizard.state.serverError()).toEqual({
      field: 'title',
      message: 'resourceWizard.errors.titleDuplicate',
    });
  });

  it('refuses a link with the name and address of a node that was already there, and writes nothing', () => {
    const existing = {
      ...node('c'),
      name: 'Guía de SQL',
      resourceUrl: 'https://example.com/sql',
      contentId: 'content-of-another-node',
    } as Activity;
    const before = unit.activities;
    unit.activities = [...before, existing];
    try {
      const fixture = create();

      submitOne(fixture, submission({ id: 1, draft: linkDraft() }));

      expect(addActivityAt).not.toHaveBeenCalled();
      expect(saveNodeEdit).not.toHaveBeenCalled();
      const wizard = fixture.debugElement.query(By.directive(ResourceWizardComponent))
        .componentInstance as ResourceWizardComponent;
      expect(wizard.state.serverError()).toEqual({
        field: 'title',
        message: 'resourceWizard.errors.duplicateName',
      });
    } finally {
      unit.activities = before;
    }
  });

  it('lets the teacher pick prerequisites from earlier units when adding a resource to a subsection', () => {
    const sub3: Section = {
      id: 'sub-3',
      name: 'sub seccion 3',
      xpThreshold: 0,
      order: 2,
      parentSectionId: UNIT_ID,
      activities: [],
    };
    const sub1: Section = {
      id: 'sub-1',
      name: 'sub seccion 1',
      xpThreshold: 0,
      order: 1,
      parentSectionId: UNIT_ID,
      activities: [node('c')],
    };
    const rootWithSubs: Section = {
      ...unit,
      subsections: [sub1, sub3],
    };
    const sections = [rootWithSubs];
    const store = TestBed.inject(RoadmapStore) as unknown as {
      sections: ReturnType<typeof signal<Section[]>>;
      sectionById: (id: string) => Section | undefined;
    };
    store.sections.set(sections);
    store.sectionById = (id: string): Section | undefined =>
      [rootWithSubs, sub1, sub3].find(s => s.id === id);

    const fixture = TestBed.createComponent(ResourceWizardHostComponent);
    fixture.componentRef.setInput('unitId', 'sub-3');
    fixture.detectChanges();

    const wizard = fixture.debugElement.query(By.directive(ResourceWizardComponent))
      .componentInstance as ResourceWizardComponent;
    wizard.state.pickKind('link');
    wizard.state.patch({ title: 'Nuevo link', linkUrl: 'https://example.com/new' });
    wizard.batch.goTo(2);
    wizard.batch.goTo(3);
    fixture.detectChanges();

    const pickButton = fixture.debugElement
      .queryAll(By.css('.resource-settings-row .inline-options generic-button button'))
      .find(
        btn =>
          (btn.nativeElement as HTMLElement).textContent?.trim() ===
          'resourceWizard.requirements.pick',
      );
    expect(pickButton).toBeDefined();
    (pickButton!.nativeElement as HTMLButtonElement).click();
    fixture.detectChanges();

    const picker = fixture.debugElement.query(By.css('.picker'));
    expect(picker).not.toBeNull();
    const row = fixture.debugElement.query(By.css('.resource-settings-row'));
    expect((row.nativeElement as HTMLElement).nextElementSibling).toBe(
      picker.nativeElement as HTMLElement,
    );
    const checkboxes = picker.queryAll(By.css('.picklist generic-checkbox input[type="checkbox"]'));
    expect(checkboxes.length).toBeGreaterThan(0);
    const enabled = checkboxes.filter(cb => !(cb.nativeElement as HTMLInputElement).disabled);
    expect(enabled.length).toBeGreaterThan(0);

    (enabled[0].nativeElement as HTMLInputElement).click();
    fixture.detectChanges();

    expect(wizard.state.requirement().kind).toBe('pick');
    expect(wizard.state.requirement().picked.length).toBe(1);
  });

  it('updates the node a failed try already created instead of creating another one', () => {
    // The create reached the roadmap and the answer was lost: the unit now has the node.
    const created: Activity = {
      id: 'node-created',
      name: 'Guía de SQL',
      type: 'theory',
      isMandatory: true,
      contentId: 'content-1',
    } as Activity;
    addActivityAt.mockImplementationOnce(() => {
      unit.activities.push(created);
      throw new Error('timeout');
    });

    const fixture = create();
    // The first try stores the content and fails on the node; the retry finds the node.
    expect(() => submitOne(fixture, submission())).not.toThrow();
    addActivityAt.mockClear();
    submitOne(fixture, submission());

    expect(addActivityAt).not.toHaveBeenCalled();
    expect(saveNodeEdit).toHaveBeenCalledTimes(1);
    expect(callArgs(saveNodeEdit, 0)[1]).toBe(created);
  });

  it('refuses a title another resource of the unit already uses, before publishing it', () => {
    unit.activities.push({
      id: 'node-taken',
      name: 'Guía de SQL',
      type: 'theory',
      isMandatory: true,
      contentId: 'other-content',
    } as Activity);
    const showServerError = vi.spyOn(ResourceWizardComponent.prototype, 'showServerError');

    const fixture = create();
    submitOne(fixture, submission());

    expect(publishContent).not.toHaveBeenCalled();
    expect(addActivityAt).not.toHaveBeenCalled();
    expect(showServerError).toHaveBeenCalledWith(1, expect.objectContaining({ field: 'title' }));
  });

  it('refuses two resources of the same batch with the same name', () => {
    const showServerError = vi.spyOn(ResourceWizardComponent.prototype, 'showServerError');

    const fixture = create();
    host(fixture).onSubmitted([
      submission({ id: 1 }),
      submission({ id: 2, draft: linkDraft({ linkUrl: 'https://example.com/otra' }) }),
    ]);

    expect(publishContent).not.toHaveBeenCalled();
    expect(addActivityAt).not.toHaveBeenCalled();
    expect(showServerError).toHaveBeenCalledWith(2, expect.objectContaining({ field: 'title' }));
  });

  it('marks the title when the roadmap refuses the name as duplicate', () => {
    addActivityAt.mockImplementationOnce((_s, _d, _p, _ok, error: AddError) =>
      error({ code: 'ROADMAP_NODE_DUPLICATE_NAME' }),
    );
    const showServerError = vi.spyOn(ResourceWizardComponent.prototype, 'showServerError');

    const fixture = create();
    submitOne(fixture, submission());

    expect(showServerError).toHaveBeenCalledWith(1, expect.objectContaining({ field: 'title' }));
    expect(host(fixture).errorMessage()).not.toBe('');
  });
});
