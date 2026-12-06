import { Location } from '@angular/common';
import { ChallengePoolStore } from '../../data-access/challenge-pool/challenge-pool.store';
import { Component, TemplateRef, viewChild } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NavigationEnd, Router, provideRouter, type Event as RouterEvent } from '@angular/router';
import { DECORATIVE_ICON_NAMES } from '@2026-p4-fe/ui';
import { Observable, Subject, map, of, switchMap, throwError } from 'rxjs';
import { type MockInstance, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { meWithRole } from '../../../../testing/me-with-role.testing';
import { RequestOptions } from '../../../../core/http';
import { ChallengesService } from '../../../challenges/data-access/challenges.service';
import type { ChallengeLookup } from '../../../challenges/types/challenge-response';
import { SaveFeedbackService } from '../../data-access/feedback/save-feedback.service';
import { NodeDraftStorage } from '../../data-access/node-draft/node-draft.storage';
import { COURSE_SEED_ID } from '../../data-access/mocks/seed';
import { RoadmapDataPort } from '../../data-access/roadmap/roadmap-data.port';
import {
  type Activity,
  type EditableActivity,
  type NodeType,
  type Section,
} from '../../data-access/roadmap/roadmap.models';
import { isEditableActivity } from '../../data-access/roadmap/roadmap.models';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import { NODE_TYPE_LABEL } from '../../ui/labels';
import { ResourceWizardHandoffService } from '../../ui/resource-wizard/resource-wizard-handoff.service';
import { provideRoadmapEditorTesting } from '../roadmap-editor.testing';
import { RoadmapUnitSettingsComponent } from '../unit-settings/roadmap-unit-settings.component';
import { RoadmapSectionNodesComponent, readsResource } from './roadmap-section-nodes.component';
import type { SectionResource } from './section-resource';

describe('RoadmapSectionNodesComponent (roadmap nodes of a Courses section)', () => {
  type Fixture = ComponentFixture<RoadmapSectionNodesComponent>;

  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        provideRoadmapEditorTesting(),
        {
          provide: ChallengesService,
          useValue: {
            getChallengePreview: (): Observable<{ retries: number }> => of({ retries: 2 }),
            getOwnChallenges: (): Observable<{ content: never[] }> => of({ content: [] }),
            // The lookup of the real service on the list page; the tests spy on getOwnChallenges.
            findChallenge(
              this: Pick<ChallengesService, 'getOwnChallenges'>,
              id: string,
              options?: RequestOptions,
            ): Observable<ChallengeLookup | undefined> {
              return this.getOwnChallenges({ size: 100 }, options).pipe(
                map(page => page.content.find(item => item.id === id)),
              );
            },
          },
        },
      ],
    });
    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    // The page around the sections opens the cohort and reads its materials.
    store().open(COURSE_SEED_ID);
    store().loadMaterials();
  });

  afterEach(() => {
    localStorage.clear();
    sessionStorage.clear();
  });

  function store(): RoadmapStore {
    return TestBed.inject(RoadmapStore);
  }

  /** Mounts the nodes of the Courses section with this title. */
  function mount(sectionTitle: string): Fixture {
    const fixture = TestBed.createComponent(RoadmapSectionNodesComponent);
    fixture.componentRef.setInput('sectionTitle', sectionTitle);
    fixture.detectChanges();
    return fixture;
  }

  /** Opens the challenge picker of the node dialog: the list lives behind «Cambiar desafío». */
  function openChallengePicker(): void {
    const i18n = spanishI18n();
    const labels = [
      i18n.t('entityEditor.challengePicker.change'),
      i18n.t('entityEditor.challengePicker.pickChallenge'),
    ];
    const hosts = document.querySelectorAll('.roadmap-node-dialogs');
    const host = hosts[hosts.length - 1];
    const trigger = Array.from(host?.querySelectorAll<HTMLElement>('generic-button') ?? []).find(
      button => labels.some(label => (button.textContent ?? '').includes(label)),
    );
    trigger?.click();
  }

  function buttonLabels(): string[] {
    const hosts = document.querySelectorAll('.roadmap-node-dialogs');
    const host = hosts[hosts.length - 1];
    return Array.from(host?.querySelectorAll<HTMLElement>('generic-button') ?? []).map(
      button => button.textContent ?? '',
    );
  }

  function asProfessor(): void {
    TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
  }

  /**
   * Opens the node dialog on a new challenge of the mounted unit. «Añadir → Desafío» now goes to
   * its own page, so the dialog for a new challenge node is opened directly.
   */
  function openNewChallenge(fixture: Fixture): void {
    const unit = fixture.componentInstance.unit();
    if (!unit) throw new Error('the section is not a unit');
    fixture.componentInstance.newNode(
      unit.id,
      'theoretical-challenge',
      'roadmapNodes.newChallengeHeading',
    );
  }

  /** First unit of the seed that matches, with its nodes mounted. */
  function unitWhere(match: (section: Section) => boolean): { fixture: Fixture; section: Section } {
    const section = store().sections().find(match);
    if (!section) throw new Error('the seed has no unit to test against');
    return { fixture: mount(section.name), section };
  }

  function firstNodeWhere(match: (activity: EditableActivity) => boolean): {
    fixture: Fixture;
    section: Section;
    node: EditableActivity;
  } {
    const { fixture, section } = unitWhere(s =>
      s.activities.some(activity => isEditableActivity(activity) && match(activity)),
    );
    const node = section.activities.filter(isEditableActivity).find(match);
    if (!node) throw new Error('the seed has no node to test against');
    return { fixture, section, node };
  }

  /** A node row of the list, for a node the store returned (it only ever lists editable nodes). */
  function nodeRow(node: Activity): { kind: 'node'; node: EditableActivity } {
    if (!isEditableActivity(node)) throw new Error('the node is not editable');
    return { kind: 'node', node };
  }

  function text(fixture: Fixture): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  /**
   * What the section header says about the same unit: its biome slot (with the hidden badge) and
   * its unit rule, which the header shows as text when locked and as a tooltip when open.
   */
  function headerText(fixture: Fixture): string {
    const header = TestBed.createComponent(RoadmapUnitSettingsComponent);
    header.componentRef.setInput('sectionTitle', fixture.componentInstance.sectionTitle());
    header.componentRef.setInput('canWrite', true);
    header.detectChanges();
    const shown = (header.nativeElement as HTMLElement).textContent ?? '';
    return `${shown} ${header.componentInstance.unitRuleText()}`;
  }

  function nodeIds(sectionId: string): string[] {
    return (
      store()
        .sectionById(sectionId)
        ?.activities.map(a => a.id) ?? []
    );
  }

  function buttonByText(fixture: Fixture, label: string): HTMLElement {
    const button = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('generic-button'),
    ).find(b => b.textContent?.includes(label));
    if (!button) throw new Error(`no "${label}" button to click`);
    return button;
  }

  it('lists the nodes of the unit named after the section, ignoring case', () => {
    const section = store().sections()[0];
    const fixture = mount(section.name.toUpperCase());

    expect(text(fixture)).toContain('Nodos');
    for (const node of section.activities) expect(text(fixture)).toContain(node.name);
    expect(fixture.componentInstance.unit()?.id).toBe(section.id);
  });

  describe('actions of each row: «Editar», the two arrows, then ✕', () => {
    interface ControlShape {
      label: string;
      disabled: boolean;
      title: string | null;
    }

    const LOOSE: SectionResource = {
      id: 'content-loose-1',
      title: 'Apunte suelto',
      kind: 'FILE',
      icon: 'pdf',
      detail: 'Archivo · 240 KB',
      url: null,
    };

    /** The controls of a row in the order they are drawn: «Editar», ↑, ↓ and ✕. */
    function controlsOf(fixture: Fixture, key: string): HTMLElement[] {
      const row = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
        `li[data-row-key="${CSS.escape(key)}"]`,
      );
      return Array.from(row?.querySelectorAll<HTMLElement>('.node-actions generic-button') ?? []);
    }

    function shapeOf(fixture: Fixture, key: string): ControlShape[] {
      return controlsOf(fixture, key).map(control => ({
        label: control.querySelector('button')?.getAttribute('aria-label') ?? '',
        disabled: control.querySelector('button')?.disabled ?? true,
        title: control.getAttribute('title'),
      }));
    }

    it('gives the first node an ↑ disabled, and an enabled ↓ and ✕', () => {
      const { fixture } = unitWhere(s => s.activities.filter(isEditableActivity).length >= 3);
      const component = fixture.componentInstance;
      const [first] = component.rows().filter(r => r.kind === 'node');
      const name = component.titleOf(first);

      expect(shapeOf(fixture, component.rowKey(first))).toEqual([
        { label: `Editar ${name}`, disabled: false, title: null },
        { label: `Subir ${name}`, disabled: true, title: null },
        { label: `Bajar ${name}`, disabled: false, title: null },
        { label: `Eliminar recurso ${name}`, disabled: false, title: 'Eliminar recurso' },
      ]);
    });

    it('gives a node in the middle every control enabled, all the same size', () => {
      const { fixture } = unitWhere(s => s.activities.filter(isEditableActivity).length >= 3);
      const component = fixture.componentInstance;
      const middle = component.rows().filter(r => r.kind === 'node')[1];
      const name = component.titleOf(middle);

      expect(shapeOf(fixture, component.rowKey(middle))).toEqual([
        { label: `Editar ${name}`, disabled: false, title: null },
        { label: `Subir ${name}`, disabled: false, title: null },
        { label: `Bajar ${name}`, disabled: false, title: null },
        { label: `Eliminar desafío ${name}`, disabled: false, title: 'Eliminar desafío' },
      ]);
      // The icon buttons are small like «Editar», so the row keeps one height.
      for (const control of controlsOf(fixture, component.rowKey(middle))) {
        expect(control.querySelector('button')?.classList).toContain('tpi-btn-sm');
      }
      expect(
        controlsOf(fixture, component.rowKey(middle))[1].querySelector('button')?.classList,
      ).toContain('tpi-btn-icon');
    });

    it('gives the last node a ↓ disabled, and an enabled ↑', () => {
      const { fixture } = unitWhere(s => s.activities.filter(isEditableActivity).length >= 3);
      const component = fixture.componentInstance;
      const nodes = component.rows().filter(r => r.kind === 'node');
      const last = nodes[nodes.length - 1];
      const name = component.titleOf(last);

      expect(shapeOf(fixture, component.rowKey(last))).toEqual([
        { label: `Editar ${name}`, disabled: false, title: null },
        { label: `Subir ${name}`, disabled: false, title: null },
        { label: `Bajar ${name}`, disabled: true, title: null },
        { label: `Eliminar examen ${name}`, disabled: false, title: 'Eliminar examen' },
      ]);
    });

    it('names the ✕ of a challenge «Eliminar desafío», not «Eliminar recurso»', () => {
      const { fixture, node } = firstNodeWhere(a => a.type === 'practical-challenge');
      const component = fixture.componentInstance;
      const row = component.rows().find(r => r.kind === 'node' && r.node.id === node.id);
      if (!row) throw new Error('no row for the challenge');

      expect(shapeOf(fixture, component.rowKey(row))).toEqual([
        { label: `Editar ${node.name}`, disabled: false, title: null },
        { label: `Subir ${node.name}`, disabled: false, title: null },
        { label: `Bajar ${node.name}`, disabled: false, title: null },
        { label: `Eliminar desafío ${node.name}`, disabled: false, title: 'Eliminar desafío' },
      ]);
    });

    it('gives a resource without node the same controls, with both arrows disabled and the reason', () => {
      const section = store().sections()[0];
      const fixture = TestBed.createComponent(RoadmapSectionNodesComponent);
      fixture.componentRef.setInput('sectionTitle', section.name);
      fixture.componentRef.setInput('resources', [LOOSE]);
      fixture.detectChanges();
      const component = fixture.componentInstance;
      const loose = component.rows().find(r => r.kind === 'resource');
      if (!loose) throw new Error('no resource row');

      expect(shapeOf(fixture, component.rowKey(loose))).toEqual([
        { label: `Editar ${LOOSE.title}`, disabled: false, title: null },
        {
          label: `Subir ${LOOSE.title}`,
          disabled: true,
          title: 'Para ordenarlo, primero tiene que estar en el recorrido',
        },
        {
          label: `Bajar ${LOOSE.title}`,
          disabled: true,
          title: 'Para ordenarlo, primero tiene que estar en el recorrido',
        },
        { label: `Eliminar recurso ${LOOSE.title}`, disabled: false, title: 'Eliminar recurso' },
      ]);
      expect((fixture.nativeElement as HTMLElement).querySelector('generic-dropdown')).toBeNull();
    });
  });

  describe('type of each node, under its name', () => {
    function typeTexts(fixture: Fixture): string[] {
      return Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('li .node-type'),
        el => el.textContent?.trim() ?? '',
      );
    }

    /** The nodes that write a type: a reading node has none, its icon says it. */
    function typedNodes(section: Section): EditableActivity[] {
      return section.activities.filter(isEditableActivity).filter(node => node.type !== 'theory');
    }

    it('writes the type of every node of the unit that has one, in its order', () => {
      const { fixture, section } = unitWhere(s => s.activities.length > 1);

      expect(typeTexts(fixture)).toEqual(
        typedNodes(section).map(node => spanishI18n().t(NODE_TYPE_LABEL[node.type])),
      );
    });

    it('writes no «Contenido» under a reading node', () => {
      const { fixture, node } = firstNodeWhere(activity => activity.type === 'theory');
      const row = (fixture.nativeElement as HTMLElement).querySelector(
        `li[data-row-key="${CSS.escape(node.id)}"]`,
      );

      expect(row?.querySelector('.node-type')).toBeNull();
      expect(typeTexts(fixture)).not.toContain('Contenido');
    });

    it('puts the type right after the name, apart from it', () => {
      const { fixture, node } = firstNodeWhere(activity => activity.type !== 'theory');
      const row = (fixture.nativeElement as HTMLElement).querySelector(
        `li[data-row-key="${CSS.escape(node.id)}"]`,
      );
      const type = row?.querySelector('.node-type');

      expect(type?.previousElementSibling?.textContent).toContain(node.name);
      expect(type?.textContent).not.toContain(node.name);
    });

    it('shows a recovery node as «Recuperación de vida» without a type subtitle', () => {
      const { fixture, section, node } = firstNodeWhere(
        activity => activity.type === 'practical-challenge',
      );
      store().editActivity(section.id, node.id, { ...node, livesPolicy: 'RECOVERY' });
      fixture.detectChanges();

      const rows = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('li'),
      );
      const row = rows.find(item =>
        item.textContent?.includes(spanishI18n().t('recovery.nodeTitle')),
      );
      expect(row).toBeTruthy();
      expect(row?.querySelector('.node-type')).toBeNull();
      expect(typeTexts(fixture)).not.toContain('Desafío práctico - Recuperación de vida');
    });

    it('names a challenge node by its kind of challenge', () => {
      const { fixture } = firstNodeWhere(a => a.type === 'practical-challenge');

      expect(typeTexts(fixture)).toContain('Desafío práctico');
    });

    it('shows the type of a node created in the unit as soon as it is saved', () => {
      const { fixture } = unitWhere(() => true);
      const component = fixture.componentInstance;

      openNewChallenge(fixture);
      component.onSave({ title: 'Parcial', description: '', nodeType: 'boss' });
      fixture.detectChanges();

      expect(typeTexts(fixture).at(-1)).toBe('Examen final');
    });

    it('writes no type for a resource of the section that is not a node yet', () => {
      const section = store().sections()[0];
      const fixture = TestBed.createComponent(RoadmapSectionNodesComponent);
      fixture.componentRef.setInput('sectionTitle', section.name);
      fixture.componentRef.setInput('resources', [
        {
          id: 'content-file-1',
          title: 'Apunte suelto',
          kind: 'FILE',
          icon: 'pdf',
          detail: 'Archivo · 240 KB',
          url: null,
        },
      ] satisfies SectionResource[]);
      fixture.detectChanges();
      const row = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('li')).find(
        li => li.textContent?.includes('Apunte suelto'),
      );

      expect(row).toBeDefined();
      expect(row?.querySelector('.node-type')).toBeNull();
      expect(typeTexts(fixture)).toHaveLength(typedNodes(section).length);
    });
  });

  it('says the section is not a unit yet when the roadmap has no unit with its name', () => {
    const fixture = mount('Sección nueva que todavía no se sincronizó');

    expect(fixture.componentInstance.unit()).toBeUndefined();
    expect(text(fixture)).toContain('todavía no es una unidad del roadmap');
    expect(() => buttonByText(fixture, 'Asistente')).toThrow();
  });

  it('has no sync button and no way to edit the section itself', () => {
    const { fixture } = unitWhere(() => true);

    expect(text(fixture)).not.toContain('Sincronizar');
    for (const action of ['addSection', 'editSection', 'moveSection', 'removeSection']) {
      expect(action in fixture.componentInstance).toBe(false);
    }
  });

  it('never opens the editor on a unit boundary (HU-64)', () => {
    const { fixture, section } = unitWhere(() => true);
    const component = fixture.componentInstance;

    component.editNode(section.id, {
      id: 'start-1',
      name: 'Bienvenidos',
      boundary: 'start',
      isMandatory: true,
      allowedRetries: 0,
      positionX: 0,
      positionY: 0,
    });

    expect(component.editing()).toBeNull();
  });

  it('tells the teacher the course is still loading instead of doing nothing', () => {
    const { fixture } = unitWhere(() => true);
    const component = fixture.componentInstance;
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const errorToast = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');
    vi.spyOn(store(), 'courseCohortId').mockReturnValue(null);

    component.addChallenge();

    expect(navigate).not.toHaveBeenCalled();
    expect(errorToast).toHaveBeenCalledWith(expect.stringContaining('cargando'));
  });

  it('takes «Añadir contenido → Desafío» to the challenge page of the unit, with the way back', () => {
    const { fixture, section } = unitWhere(() => true);
    const component = fixture.componentInstance;
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    expect(() => buttonByText(fixture, '+ Nodo')).toThrow();
    // The assistant button moved out of the units (sections workspace of the course).
    expect(() => buttonByText(fixture, 'Asistente')).toThrow();

    component.addChallenge();

    expect(component.editing()).toBeNull();
    expect(navigate).toHaveBeenCalledWith(
      ['/courses', store().courseCohortId(), 'general', 'challenge', 'new'],
      {
        queryParams: {
          nodeUnitId: section.id,
          returnUrl: `${router.url}#section-${section.id}`,
          group: null,
          roadmapId: null,
        },
      },
    );
  });

  it('opens the page of the resource wizard on «Recurso», with the rows of the unit', () => {
    const { fixture } = unitWhere(() => true);
    fixture.componentRef.setInput('courseSectionId', 'course-section-1');
    vi.spyOn(TestBed.inject(Router), 'url', 'get').mockReturnValue('/courses/cohort-1/general');
    vi.spyOn(fixture.componentInstance.store, 'courseCohortId').mockReturnValue('cohort-1');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    expect(fixture.componentInstance.addContent()).toBe(true);
    fixture.detectChanges();

    expect(navigate.mock.calls[0]?.[0]).toEqual([
      '/courses',
      'cohort-1',
      'general',
      'sections',
      'course-section-1',
      'resource-wizard',
    ]);
    expect(navigate.mock.calls[0]?.[1]?.queryParams).toMatchObject({
      nodeUnitId: fixture.componentInstance.unit()?.id,
    });
    expect(fixture.componentInstance.editing()).toBeNull();
    const handoff = TestBed.inject(ResourceWizardHandoffService).take();
    expect(handoff?.edit).toBeNull();
    expect(handoff?.unitRows).toEqual(fixture.componentInstance.wizardPanelRows());
  });

  it('names the Courses section in the challenge page when the unit has one', () => {
    const { fixture } = unitWhere(() => true);
    fixture.componentRef.setInput('courseSectionId', 'course-section-1');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    fixture.componentInstance.addChallenge();

    expect(navigate.mock.calls[0]?.[0]).toEqual([
      '/courses',
      store().courseCohortId(),
      'general',
      'sections',
      'course-section-1',
      'challenge',
      'new',
    ]);
  });

  /**
   * Holds the Courses sync in flight until `settle`, which brings the unit named `unitName` the way
   * the sync would (or none).
   */
  function holdSync(): {
    sync: MockInstance<RoadmapStore['syncSections']>;
    settle: (unitName?: string) => void;
  } {
    const state = (store() as unknown as { _sectionSync: { set: (s: unknown) => void } })
      ._sectionSync;
    const sync = vi
      .spyOn(store(), 'syncSections')
      .mockImplementation(() => state.set({ status: 'syncing' }));
    const settle = (unitName?: string): void => {
      if (unitName) store().addSection({ name: unitName, biome: 'Forest', xpThreshold: 0 });
      state.set({ status: 'idle' });
    };
    return { sync, settle };
  }

  it('opens the challenge page on «Desafío» once the sync brings the unit', () => {
    const fixture = mount('Sección nueva que todavía no se sincronizó');
    const { sync, settle } = holdSync();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    fixture.componentInstance.addChallenge();
    fixture.componentInstance.addChallenge();
    expect(sync).toHaveBeenCalledTimes(1);
    expect(sync).toHaveBeenCalledWith({ quiet: true });
    expect(navigate).not.toHaveBeenCalled();

    settle('Sección nueva que todavía no se sincronizó');
    fixture.detectChanges();

    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate.mock.calls[0]?.[1]?.queryParams).toMatchObject({
      nodeUnitId: fixture.componentInstance.unit()?.id,
    });
  });

  it('synchronizes a missing section before opening the assistant of a resource', () => {
    const fixture = mount('Otra sección no sincronizada');
    const { sync, settle } = holdSync();
    vi.spyOn(TestBed.inject(Router), 'url', 'get').mockReturnValue('/courses/cohort-1/general');
    vi.spyOn(fixture.componentInstance.store, 'courseCohortId').mockReturnValue('cohort-1');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    expect(fixture.componentInstance.addContent()).toBe(true);
    expect(navigate).not.toHaveBeenCalled();

    settle('Otra sección no sincronizada');
    fixture.detectChanges();

    expect(sync).toHaveBeenCalledTimes(1);
    expect(fixture.componentInstance.editing()).toBeNull();
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate.mock.calls[0]?.[0]).toContain('resource-wizard');
  });

  it('leaves the biome to the section header (app-roadmap-unit-settings)', () => {
    const { fixture } = unitWhere(() => true);

    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Bioma de la unidad');
  });

  it('lists an optional node in the same list as the mandatory ones', () => {
    const section = store().sections()[0];
    const fixture = mount(section.name);
    const component = fixture.componentInstance;
    const before = component.rows().filter(row => row.kind === 'node').length;

    store().addActivityAfterPrevious(section.id, {
      name: 'Lectura opcional',
      type: 'theory',
      isMandatory: false,
    });

    const rows = component.rows();
    const saved = store().sectionById(section.id)?.activities.at(-1);
    expect(saved?.isMandatory).toBe(false);
    expect(rows.filter(row => row.kind === 'node')).toHaveLength(before + 1);
    expect(rows.some(row => row.kind === 'node' && row.node.id === saved?.id)).toBe(true);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Lectura opcional');
  });

  it('shows two small arrows per node right before its ✕, disabled at the ends of the unit', () => {
    const { fixture, section } = unitWhere(s => s.activities.length >= 2);
    const root = fixture.nativeElement as HTMLElement;
    const first = section.activities[0];
    const last = section.activities[section.activities.length - 1];
    const ups = root.querySelectorAll<HTMLButtonElement>('li .move-up button');
    const downs = root.querySelectorAll<HTMLButtonElement>('li .move-down button');
    const actions = root.querySelector<HTMLElement>('li .node-actions');

    expect(actions?.lastElementChild?.classList).toContain('row-remove');
    expect(actions?.lastElementChild?.previousElementSibling?.classList).toContain('move-arrows');
    expect(ups[0].getAttribute('aria-label')).toBe(`Subir ${first.name}`);
    expect(ups[0].textContent?.trim()).toBe('');
    expect(ups[0].disabled).toBe(true);
    expect(downs[0].disabled).toBe(false);
    expect(downs[downs.length - 1].getAttribute('aria-label')).toBe(`Bajar ${last.name}`);
    expect(downs[downs.length - 1].disabled).toBe(true);
    const hint = root.querySelector('.drag-hint')?.textContent ?? '';
    expect(hint).toContain('flechas');
    expect(hint).toContain('Alt + ↑');
  });

  it('moves a node with its arrow, announces its place and keeps the focus on the arrow', async () => {
    // Three nodes or more: the first one moved down is not the last, so its ↓ stays enabled.
    const { fixture, section } = unitWhere(s => s.activities.length >= 3);
    const root = fixture.nativeElement as HTMLElement;
    const [first, second] = section.activities;
    const firstKey = root.querySelectorAll<HTMLElement>('li')[0].dataset['rowKey']!;

    root.querySelectorAll<HTMLButtonElement>('li .move-down button')[0].click();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(nodeIds(section.id).slice(0, 2)).toEqual([second.id, first.id]);
    expect(root.querySelector('.move-status')?.textContent).toContain(
      `«${first.name}» quedó en la posición 2 de`,
    );
    const movedRow = root.querySelector<HTMLElement>(`li[data-row-key="${CSS.escape(firstKey)}"]`);
    expect(document.activeElement).toBe(movedRow?.querySelector('.move-down button'));
  });

  it('gives the focus to the row when its arrow takes the node to an end of the unit', async () => {
    const { fixture, section } = unitWhere(s => s.activities.length >= 3);
    const root = fixture.nativeElement as HTMLElement;
    const keyOf = (index: number): string =>
      root.querySelectorAll<HTMLElement>('li')[index].dataset['rowKey']!;
    const rowWithKey = (key: string): HTMLElement | null =>
      root.querySelector<HTMLElement>(`li[data-row-key="${CSS.escape(key)}"]`);
    const settle = async (): Promise<void> => {
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
    };

    // The second node goes up and becomes the first: its ↑ turns disabled.
    const secondKey = keyOf(1);
    root.querySelectorAll<HTMLButtonElement>('li .move-up button')[1].click();
    await settle();

    expect(nodeIds(section.id)[0]).toBe(section.activities[1].id);
    expect(
      rowWithKey(secondKey)?.querySelector<HTMLButtonElement>('.move-up button')?.disabled,
    ).toBe(true);
    expect(document.activeElement).toBe(rowWithKey(secondKey));

    // The one before last goes down and becomes the last: its ↓ turns disabled.
    const total = nodeIds(section.id).length;
    const beforeLastKey = keyOf(total - 2);
    root.querySelectorAll<HTMLButtonElement>('li .move-down button')[total - 2].click();
    await settle();

    expect(document.activeElement).toBe(rowWithKey(beforeLastKey));
  });

  it('has no ⋮ menu: the node row ends with its ✕, named after the node', () => {
    const { fixture, section } = unitWhere(s => s.activities.length >= 2);
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('generic-dropdown')).toBeNull();
    expect(root.querySelector('li .row-remove button')?.getAttribute('aria-label')).toBe(
      `Eliminar recurso ${section.activities[0].name}`,
    );
    expect(root.querySelector('li .row-remove')?.getAttribute('title')).toBe('Eliminar recurso');
  });

  it('lets the node row receive focus and move with its advertised shortcut', async () => {
    const { fixture, section } = unitWhere(s => s.activities.length >= 2);
    const root = fixture.nativeElement as HTMLElement;
    const [first, second] = section.activities;
    const firstRow = root.querySelectorAll<HTMLElement>('li')[0];

    expect(firstRow.tabIndex).toBe(0);
    expect(firstRow.getAttribute('aria-keyshortcuts')).toBe('Alt+ArrowUp Alt+ArrowDown');
    firstRow.focus();
    firstRow.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'ArrowDown', altKey: true, bubbles: true }),
    );
    fixture.detectChanges();
    await fixture.whenStable();

    expect(nodeIds(section.id).slice(0, 2)).toEqual([second.id, first.id]);
    expect(document.activeElement).toBe(firstRow);
  });

  it('restores focus immediately when moving a node up, before the save responds', async () => {
    const { fixture, section } = unitWhere(s => s.activities.length >= 3);
    const root = fixture.nativeElement as HTMLElement;
    const [first, second] = section.activities;
    const secondRow = root.querySelectorAll<HTMLElement>('li')[1];
    const request = new Subject<void>();
    vi.spyOn(TestBed.inject(RoadmapDataPort), 'reorderActivity').mockReturnValue(request);

    secondRow.focus();
    secondRow.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'ArrowUp', altKey: true, bubbles: true }),
    );
    fixture.detectChanges();
    await fixture.whenStable();

    expect(nodeIds(section.id).slice(0, 2)).toEqual([second.id, first.id]);
    expect(document.activeElement).toBe(secondRow);

    request.next();
    request.complete();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(document.activeElement).toBe(secondRow);
  });

  it('queues three consecutive shortcuts and keeps focus through each saved move', async () => {
    const { fixture, section } = unitWhere(s => s.activities.length >= 4);
    const root = fixture.nativeElement as HTMLElement;
    const movedNode = section.activities[3];
    const movedRow = root.querySelectorAll<HTMLElement>('li')[3];
    const requests = [
      new Subject<void>(),
      new Subject<void>(),
      new Subject<void>(),
      new Subject<void>(),
    ];
    let requestIndex = 0;
    const port = TestBed.inject(RoadmapDataPort);
    vi.spyOn(port, 'reorderActivity').mockImplementation(() => requests[requestIndex++]);

    movedRow.focus();
    movedRow.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'ArrowUp', altKey: true, bubbles: true }),
    );
    movedRow.blur();
    for (let index = 0; index < 2; index++) {
      document.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'ArrowUp', altKey: true, bubbles: true }),
      );
    }
    fixture.detectChanges();
    await fixture.whenStable();

    expect(requestIndex).toBe(1);
    expect(document.activeElement).toBe(movedRow);
    expect(nodeIds(section.id)).toEqual([
      movedNode.id,
      section.activities[0].id,
      section.activities[1].id,
      section.activities[2].id,
      ...section.activities.slice(4).map(node => node.id),
    ]);

    requests[0].next();
    requests[0].complete();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(requestIndex).toBe(2);
    expect(document.activeElement).toBe(movedRow);
    expect(nodeIds(section.id)).toEqual([
      movedNode.id,
      section.activities[0].id,
      section.activities[1].id,
      section.activities[2].id,
      ...section.activities.slice(4).map(node => node.id),
    ]);

    // The moved node is already at the top, so another up shortcut is ignored.
    document.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'ArrowUp', altKey: true, bubbles: true }),
    );
    expect(requestIndex).toBe(2);

    requests[1].next();
    requests[1].complete();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(requestIndex).toBe(3);
    expect(document.activeElement).toBe(movedRow);
    expect(nodeIds(section.id)).toEqual([
      movedNode.id,
      section.activities[0].id,
      section.activities[1].id,
      section.activities[2].id,
      ...section.activities.slice(4).map(node => node.id),
    ]);

    requests[2].next();
    requests[2].complete();
    fixture.detectChanges();
    await fixture.whenStable();

    // The network is idle now. If focus briefly fell to body after the second render, the next
    // shortcut still belongs to the same node and must not need a click or page reload.
    movedRow.blur();
    document.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'ArrowDown', altKey: true, bubbles: true }),
    );
    expect(requestIndex).toBe(4);
    expect(nodeIds(section.id).slice(0, 2)).toEqual([section.activities[0].id, movedNode.id]);
    requests[3].next();
    requests[3].complete();
  });

  it('keeps all DOM rows and the chosen neighbor across five shortcuts and stale refreshes', async () => {
    const { fixture, section } = unitWhere(s => s.activities.length >= 4);
    const root = fixture.nativeElement as HTMLElement;
    const staleRoadmap = structuredClone(store().roadmap()!);
    const expectedOrder = section.activities.map(node => node.id);
    const movedId = expectedOrder[3];
    const rowsById = new Map(
      Array.from(root.querySelectorAll<HTMLElement>('li[data-row-key]')).map(element => [
        element.dataset['rowKey'],
        element,
      ]),
    );
    const movedRow = rowsById.get(movedId)!;
    const requests = Array.from({ length: 5 }, () => new Subject<void>());
    const port = TestBed.inject(RoadmapDataPort);
    let requestIndex = 0;
    const reorder = vi
      .spyOn(port, 'reorderActivity')
      .mockImplementation(() => requests[requestIndex++]);
    const read = vi.spyOn(port, 'getRoadmap');
    const expectRenderedOrder = (): void => {
      const elements = Array.from(root.querySelectorAll<HTMLElement>('li[data-row-key]'));
      expect(elements.map(element => element.dataset['rowKey'])).toEqual(expectedOrder);
      for (const element of elements) {
        expect(element).toBe(rowsById.get(element.dataset['rowKey']));
      }
      expect(document.activeElement).toBe(movedRow);
    };

    movedRow.focus();
    for (const [index, direction] of ['up', 'up', 'up', 'down', 'down'].entries()) {
      const oldRead = new Subject<typeof staleRoadmap>();
      read.mockReturnValueOnce(oldRead);
      store().reload();
      const from = expectedOrder.indexOf(movedId);
      const to = from + (direction === 'up' ? -1 : 1);
      const neighborId = expectedOrder[to];
      expectedOrder.splice(from, 1);
      expectedOrder.splice(to, 0, movedId);
      movedRow.dispatchEvent(
        new KeyboardEvent('keydown', {
          key: direction === 'up' ? 'ArrowUp' : 'ArrowDown',
          altKey: true,
          bubbles: true,
        }),
      );
      fixture.detectChanges();
      await fixture.whenStable();
      expectRenderedOrder();
      expect(reorder).toHaveBeenLastCalledWith(
        COURSE_SEED_ID,
        section.id,
        movedId,
        neighborId,
        direction === 'up',
      );

      requests[index].next();
      requests[index].complete();
      fixture.detectChanges();
      await fixture.whenStable();
      expectRenderedOrder();

      // A read started before the movement is canceled, so its late response cannot undo
      // the visible order or change which neighbor the next shortcut will use.
      oldRead.next(staleRoadmap);
      oldRead.complete();
      fixture.detectChanges();
      await fixture.whenStable();
      expectRenderedOrder();
    }
  });

  it('honors a fresh server insertion and external order after a completed move', () => {
    const { fixture, section } = unitWhere(unit => unit.activities.length >= 2);
    const component = fixture.componentInstance;
    const [first, second] = component.rows().filter(row => row.kind === 'node');
    component.onRowDragStart({ preventDefault: () => undefined } as unknown as DragEvent, second);
    component.onRowDrop(section.id, first);
    fixture.detectChanges();

    const fresh = structuredClone(store().roadmap()!);
    const unit = fresh.sections.find(candidate => candidate.id === section.id)!;
    const inserted = { ...unit.activities[0], id: 'inserted-in-middle', sortOrder: 2 };
    unit.activities.splice(1, 0, inserted);
    const read = vi.spyOn(TestBed.inject(RoadmapDataPort), 'getRoadmap').mockReturnValue(of(fresh));
    store().reload();
    fixture.detectChanges();
    expect(
      component
        .rows()
        .slice(0, 3)
        .map(row => component.rowKey(row)),
    ).toEqual([second.node.id, inserted.id, first.node.id]);

    const external = structuredClone(fresh);
    const externalUnit = external.sections.find(candidate => candidate.id === section.id)!;
    externalUnit.activities.reverse();
    read.mockReturnValue(of(external));
    store().reload();
    fixture.detectChanges();
    expect(component.rows().map(row => component.rowKey(row))).toEqual(
      externalUnit.activities.map(node => node.id),
    );
  });

  it('recovers lost focus only for the last focused list when several sections are expanded', async () => {
    const sections = store()
      .sections()
      .filter(section => section.activities.length >= 2);
    const firstFixture = mount(sections[0].name);
    const secondFixture = mount(sections[1].name);
    const firstRow = (firstFixture.nativeElement as HTMLElement).querySelector<HTMLElement>('li')!;
    const secondRow = (secondFixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
      'li',
    )!;
    firstRow.focus();
    secondRow.focus();
    secondRow.blur();
    const reorder = vi.spyOn(TestBed.inject(RoadmapDataPort), 'reorderActivity');

    document.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'ArrowDown', altKey: true, bubbles: true }),
    );
    firstFixture.detectChanges();
    secondFixture.detectChanges();
    await secondFixture.whenStable();

    expect(reorder).toHaveBeenCalledExactlyOnceWith(
      COURSE_SEED_ID,
      sections[1].id,
      sections[1].activities[0].id,
      sections[1].activities[1].id,
      false,
    );
    expect(document.activeElement).toBe(secondRow);
  });

  it('ignores arrows without Alt, and never moves past the ends of the unit', () => {
    const { fixture, section } = unitWhere(s => s.activities.length >= 2);
    const root = fixture.nativeElement as HTMLElement;
    const before = nodeIds(section.id);
    const rows = root.querySelectorAll<HTMLElement>('li');
    const press = (row: HTMLElement, key: string, altKey: boolean): void => {
      row.dispatchEvent(new KeyboardEvent('keydown', { key, altKey, bubbles: true }));
      fixture.detectChanges();
    };

    press(rows[0], 'ArrowDown', false);
    press(rows[0], 'ArrowUp', true);
    press(rows[section.activities.length - 1], 'ArrowDown', true);

    expect(nodeIds(section.id)).toEqual(before);
  });

  /** A unit with three editable nodes where the 2nd and 3rd require the 1st (or none, if asked). */
  function nodeWithDependents(withDependents: boolean): {
    fixture: Fixture;
    section: Section;
    node: EditableActivity;
    dependents: EditableActivity[];
  } {
    const { fixture, section } = unitWhere(
      s => s.activities.filter(isEditableActivity).length >= 3,
    );
    const [first, second, third] = section.activities.filter(isEditableActivity);
    if (withDependents) {
      store().saveRules(second.id, { mode: 'AND', prerequisiteIds: [first.id] });
      store().saveRules(third.id, { mode: 'AND', prerequisiteIds: [first.id] });
      fixture.detectChanges();
      return { fixture, section, node: first, dependents: [second, third] };
    }
    const free = section.activities
      .filter(isEditableActivity)
      .find(activity => fixture.componentInstance.dependentsOf(activity.id).length === 0);
    if (!free) throw new Error('the seed has no node without dependents');
    return { fixture, section, node: free, dependents: [] };
  }

  it('asks before removing a node nothing depends on, and removes it only once confirmed', () => {
    const { fixture, section, node } = nodeWithDependents(false);
    const component = fixture.componentInstance;
    const row = component.rows().find(r => r.kind === 'node' && r.node.id === node.id)!;

    component.removeRow(row);
    fixture.detectChanges();

    expect(nodeIds(section.id)).toContain(node.id);
    expect(component.pendingRemoval()).toEqual(row);
    // The kit's two-choice confirmation, the same as for a node with material: its real button.
    const buttons = Array.from(
      document.body.querySelectorAll<HTMLButtonElement>(
        'generic-confirm-modal .tpi-modal-foot button',
      ),
    );
    expect(buttons.map(button => button.textContent?.trim())).toEqual([
      'Cancelar',
      'Eliminar nodo',
    ]);
    buttons[1].click();
    fixture.detectChanges();

    expect(component.pendingRemoval()).toBeNull();
    expect(nodeIds(section.id)).not.toContain(node.id);
  });

  it('does not remove a node when «Editar dependientes» has nothing to edit', () => {
    const { fixture, section, node } = nodeWithDependents(false);
    const component = fixture.componentInstance;

    component.editDependents({ kind: 'node', node });
    fixture.detectChanges();

    expect(component.pendingRemoval()).toBeNull();
    expect(nodeIds(section.id)).toContain(node.id);
  });

  it('asks about a node other nodes require, names them and removes it with «Borrar igual»', () => {
    const { fixture, section, node, dependents } = nodeWithDependents(true);
    const component = fixture.componentInstance;
    // The dialogs are drawn in their own container at the end of the body, not inside the list.
    const root = document.body;

    component.removeRow({ kind: 'node', node });
    fixture.detectChanges();

    expect(nodeIds(section.id)).toContain(node.id);
    const dialog = root.querySelector('generic-modal');
    for (const dependent of dependents) expect(dialog?.textContent).toContain(dependent.name);
    const actions = Array.from(
      root.querySelectorAll<HTMLButtonElement>('generic-modal .modal-actions button'),
    );
    expect(actions.map(button => button.textContent?.trim())).toEqual([
      'Cancelar',
      'Borrar igual',
      'Editar dependientes',
    ]);

    // The real «Borrar igual» button of the dialog, not the handler called by hand.
    actions[1].click();
    fixture.detectChanges();

    expect(nodeIds(section.id)).not.toContain(node.id);
  });

  it('keeps the rest of the recovery node when a challenge is picked for it', () => {
    const { fixture, node } = nodeWithDependents(false);
    const component = fixture.componentInstance;
    const recovery = {
      ...node,
      livesPolicy: 'RECOVERY' as const,
      description: 'Texto del nodo',
      iconKey: 'generic_star' as const,
      allowedRetries: 2,
    };
    vi.spyOn(component, 'recoveryEmptyNode').mockReturnValue(recovery);
    vi.spyOn(component, 'recoveryPoolItems').mockReturnValue([
      { challengeId: 'pick-1', type: 'THEORETICAL' },
    ] as never);
    const edit = vi.spyOn(store(), 'editActivity').mockImplementation(() => undefined);

    component.pickRecoveryChallenge('pick-1');

    expect(edit).toHaveBeenCalledOnce();
    expect(edit.mock.calls[0][2]).toMatchObject({
      challengeId: 'pick-1',
      livesPolicy: 'RECOVERY',
      type: 'theoretical-challenge',
      description: 'Texto del nodo',
      iconKey: 'generic_star',
      allowedRetries: 2,
    });
  });

  it('offers for the recovery node only the challenges of this cohort', () => {
    // Before the component exists: its computed reads the catalog and the cohort the first time it renders.
    vi.spyOn(store(), 'courseCohortId').mockReturnValue('cohort-1');
    const item = (challengeId: string, courseCohortId?: string) =>
      ({
        challengeId,
        type: 'THEORETICAL',
        title: challengeId,
        difficulty: 'MEDIUM',
        authorId: 'a',
        courseCohortId,
      }) as never;
    vi.spyOn(TestBed.inject(ChallengePoolStore), 'catalog').mockReturnValue({
      THEORETICAL: {
        status: 'ready',
        challenges: [item('own', 'cohort-1'), item('other', 'cohort-2'), item('personal')],
      },
      PRACTICAL: { status: 'ready', challenges: [] },
    });
    const { fixture } = nodeWithDependents(false);

    expect(fixture.componentInstance.recoveryPoolItems().map(entry => entry.challengeId)).toEqual([
      'own',
    ]);
  });

  it('warns that lives cannot be recovered when the node removed is a recovery one', () => {
    const { fixture, node } = nodeWithDependents(false);
    const component = fixture.componentInstance;

    const recovery = { ...node, livesPolicy: 'RECOVERY' as const };

    expect(component.removalTexts({ kind: 'node', node: recovery }).lead).toBe(
      'roadmapNodes.removeRecoveryConfirmLead',
    );
    expect(component.removalTexts({ kind: 'node', node }).lead).not.toContain('Recovery');
  });

  it('says so when the recovery node removed is the last one of the course', () => {
    const { fixture, node } = nodeWithDependents(false);
    const component = fixture.componentInstance;
    vi.spyOn(component.store, 'isLastRecoveryNode').mockReturnValue(true);

    const recovery = { ...node, livesPolicy: 'RECOVERY' as const };

    expect(component.removalTexts({ kind: 'node', node: recovery }).lead).toBe(
      'roadmapNodes.removeLastRecoveryConfirmLead',
    );
  });

  it('reads the recovery pool again after removing a recovery node', () => {
    const { fixture, section, node } = nodeWithDependents(false);
    const component = fixture.componentInstance;
    const loadPool = vi.spyOn(component.recovery, 'loadPool').mockReturnValue();
    const recovery = { ...node, livesPolicy: 'RECOVERY' as const };
    vi.spyOn(component.store, 'removeActivity').mockImplementation((_unit, _id, ok) => ok?.());
    component.pendingRemoval.set({ kind: 'node', node: recovery });

    component.confirmRemoval();

    expect(loadPool).toHaveBeenCalledWith(section.id);
  });

  it('keeps a required node when the removal is cancelled', () => {
    const { fixture, section, node } = nodeWithDependents(true);
    const component = fixture.componentInstance;

    component.removeRow({ kind: 'node', node });
    fixture.detectChanges();
    const cancel = document.body.querySelector<HTMLButtonElement>(
      'generic-modal .modal-actions button',
    );
    if (!cancel) throw new Error('the dialog has no cancel button');
    cancel.click();
    fixture.detectChanges();

    expect(component.pendingRemoval()).toBeNull();
    expect(nodeIds(section.id)).toContain(node.id);
  });

  it('keeps the removal confirmation open if there are no dependents left to edit', () => {
    const { fixture, section, node } = nodeWithDependents(true);
    const component = fixture.componentInstance;
    const row = { kind: 'node' as const, node };
    component.removeRow(row);
    vi.spyOn(component, 'dependentsOf').mockReturnValue([]);

    component.editDependents(row);
    fixture.detectChanges();

    expect(component.pendingRemoval()).toEqual(row);
    expect(nodeIds(section.id)).toContain(node.id);
  });

  it('opens the rules of each dependent in turn and comes back to this page', () => {
    const { fixture, node, dependents } = nodeWithDependents(true);
    const component = fixture.componentInstance;
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    const here = router.url;

    component.removeRow({ kind: 'node', node });
    component.editDependents({ kind: 'node', node });

    expect(component.pendingRemoval()).toBeNull();
    const first = router.parseUrl(navigate.mock.calls[0][0] as string);
    expect(first.root.children['primary'].segments.at(-1)?.path).toBe('requirements');
    expect(first.queryParams['owner']).toBe('node');
    expect(first.queryParams['id']).toBe(dependents[0].id);
    const second = router.parseUrl(first.queryParams['returnUrl'] as string);
    expect(second.queryParams['id']).toBe(dependents[1].id);
    expect(second.queryParams['returnUrl']).toBe(here);
  });

  it('opens a unit requirement with the unit as the rule owner', () => {
    const { fixture } = unitWhere(section => section.activities.some(isEditableActivity));
    const component = fixture.componentInstance;
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    const row = component.rows().find(candidate => candidate.kind === 'node');
    if (row?.kind !== 'node') throw new Error('no node row');
    const node = row.node;
    vi.spyOn(component, 'dependentsOf').mockReturnValue([
      { owner: 'section', id: 'unit-2', name: 'Unidad 2' },
    ]);

    component.editDependents({ kind: 'node', node });

    const first = router.parseUrl(navigate.mock.calls[0][0] as string);
    expect(first.queryParams['owner']).toBe('section');
    expect(first.queryParams['id']).toBe('unit-2');
  });

  it('reorders a node by dragging it before another one', () => {
    const { fixture, section } = unitWhere(() => true);
    const component = fixture.componentInstance;
    const nodeRows = component.rows().filter(r => r.kind === 'node');
    const dragging = nodeRows[nodeRows.length - 1];
    const target = nodeRows[0];
    if (dragging.kind !== 'node' || target.kind !== 'node') throw new Error('no node rows');

    component.onRowDragStart({ preventDefault: () => undefined } as unknown as DragEvent, dragging);
    component.onRowDrop(section.id, target);
    fixture.detectChanges();

    const after = store().sectionById(section.id)?.activities ?? [];
    expect(after[0].id).toBe(dragging.node.id);
  });

  it('moves a node onto the next row even when the pointer is in its upper half', () => {
    const { fixture, section } = unitWhere(unit => unit.activities.length >= 2);
    const component = fixture.componentInstance;
    const nodes = component.rows().filter(row => row.kind === 'node');
    const [dragging, target] = nodes;
    const targetElement = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
      'li[data-row-key]',
    )[1];
    vi.spyOn(targetElement, 'getBoundingClientRect').mockReturnValue({
      top: 100,
      height: 40,
    } as DOMRect);

    component.onRowDragStart({ preventDefault: () => undefined } as unknown as DragEvent, dragging);
    component.onRowDragOver(
      {
        preventDefault: () => undefined,
        currentTarget: targetElement,
        clientY: 105,
      } as unknown as DragEvent,
      target,
    );
    component.onRowDrop(section.id, target);
    fixture.detectChanges();

    expect(
      component
        .rows()
        .slice(0, 2)
        .map(row => component.rowKey(row)),
    ).toEqual([component.rowKey(target), component.rowKey(dragging)]);
    store().reload();
    expect(
      store()
        .sectionById(section.id)
        ?.activities.slice(0, 2)
        .map(node => node.id),
    ).toEqual([target.node.id, dragging.node.id]);
  });

  it('renders five consecutive native drops immediately and persists their final order', async () => {
    const { fixture, section } = unitWhere(unit => unit.activities.length >= 4);
    const component = fixture.componentInstance;
    const root = fixture.nativeElement as HTMLElement;
    const expected = section.activities.map(node => node.id);
    const movedId = expected[3];
    const rowElements = new Map(
      Array.from(root.querySelectorAll<HTMLElement>('li[data-row-key]')).map(element => [
        element.dataset['rowKey'],
        element,
      ]),
    );
    const movedRow = rowElements.get(movedId)!;
    const port = TestBed.inject(RoadmapDataPort);
    const persist = port.reorderActivity.bind(port);
    const responses = Array.from({ length: 5 }, () => new Subject<void>());
    let requestIndex = 0;
    vi.spyOn(port, 'reorderActivity').mockImplementation((...args) =>
      responses[requestIndex++].pipe(switchMap(() => persist(...args))),
    );
    const expectOrder = (): void => {
      const elements = Array.from(root.querySelectorAll<HTMLElement>('li[data-row-key]'));
      expect(elements.map(element => element.dataset['rowKey'])).toEqual(expected);
      for (const element of elements) {
        expect(element).toBe(rowElements.get(element.dataset['rowKey']));
      }
    };

    for (const direction of ['up', 'up', 'up', 'down', 'down']) {
      expect(movedRow.draggable).toBe(true);
      const from = expected.indexOf(movedId);
      const to = from + (direction === 'up' ? -1 : 1);
      const target = rowElements.get(expected[to])!;
      movedRow.dispatchEvent(new Event('dragstart', { bubbles: true, cancelable: true }));
      component.dropBefore.set(direction === 'up');
      const drop = new Event('drop', { bubbles: true, cancelable: true });
      target.dispatchEvent(drop);
      expect(drop.defaultPrevented).toBe(true);
      expected.splice(from, 1);
      expected.splice(to, 0, movedId);
      fixture.detectChanges();
      await fixture.whenStable();
      expectOrder();
      expect(requestIndex).toBe(1);
    }

    for (const response of responses) {
      response.next();
      response.complete();
      fixture.detectChanges();
      await fixture.whenStable();
      expectOrder();
    }
    expect(requestIndex).toBe(5);
    store().reload();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(nodeIds(section.id)).toEqual(expected);
    expectOrder();
  });

  it('drops a material between two challenges, creating its reading node there', () => {
    const { fixture, section } = unitWhere(() => true);
    const component = fixture.componentInstance;
    const nodeRows = component.rows().filter(r => r.kind === 'node');
    const secondChallenge = nodeRows[1];
    if (secondChallenge?.kind !== 'node') throw new Error('need two node rows');

    // A material of the section that is not a node yet.
    const material = {
      id: 'mat-x',
      title: 'Material nuevo',
      kind: 'FILE' as const,
      icon: 'pdf' as const,
      detail: 'Archivo · 1 KB',
      url: null,
    };
    const resourceRow = { kind: 'resource' as const, resource: material };

    component.onRowDragStart(
      { preventDefault: () => undefined } as unknown as DragEvent,
      resourceRow,
    );
    component.onRowDrop(section.id, secondChallenge);
    fixture.detectChanges();

    const after = store().sectionById(section.id)?.activities ?? [];
    const created = after.find(a => a.contentId === 'mat-x');
    expect(created).toBeDefined();
    // It lands before the second node it was dropped onto.
    expect(after[1].id).toBe(created?.id);
  });

  it('saves the rules assistant and closes it', () => {
    const { fixture, node } = firstNodeWhere(() => true);
    const component = fixture.componentInstance;

    component.openRules(node.id);
    fixture.detectChanges();
    expect(document.body.textContent).toContain(`Reglas de «${node.name}»`);

    component.onRulesSave(node.id, { mode: 'OR', prerequisiteIds: [] });

    expect(component.rulesNodeId()).toBeNull();
  });

  it('names what each node requires, and says when one is open from the start', () => {
    const connection = store().connections()[0];
    const { fixture } = firstNodeWhere(a => a.id === connection?.nodeDestinationId);
    const origin = store()
      .sections()
      .flatMap(s => s.activities)
      .find(a => a.id === connection?.nodeOriginId);

    const destNode = store()
      .sections()
      .flatMap(s => s.activities)
      .find(a => a.id === connection?.nodeDestinationId);

    expect(
      fixture.componentInstance.prerequisiteCountFor(connection.nodeDestinationId),
    ).toBeGreaterThan(0);
    expect(destNode).toBeDefined();
    expect(fixture.componentInstance.detailsOf(nodeRow(destNode!))).not.toContain('Requiere');
    expect(fixture.componentInstance.requirementText(nodeRow(destNode!))).toBe(
      `Después de «${origin?.name}»`,
    );
    expect((fixture.nativeElement as HTMLElement).querySelector('.node-details')).toBeNull();
  });

  it('says what a row requires as the boceto does: «Después de «X»», or the count of resources', () => {
    const { fixture } = unitWhere(() => true);
    const component = fixture.componentInstance;

    expect(component.requirementWords(['Teoría 1'])).toBe('Después de «Teoría 1»');
    expect(component.requirementWords(['Teoría 1', 'Práctica 2'])).toBe('Después de 2 recursos');
  });

  it('shows the rule of the unit and saves the units it requires', () => {
    const sections = store().sections();
    if (sections.length < 2) throw new Error('The seed course needs two units');
    const [first, second] = sections;
    const fixture = mount(second.name);
    const component = fixture.componentInstance;

    expect(headerText(fixture)).toContain('Unidad abierta desde el inicio');
    // Order no longer limits eligibility: every other unit is offered, never the owner itself.
    const offered = component
      .unitCandidates(second.id)
      .filter(c => !c.blocked)
      .map(c => c.id);
    expect(offered).toContain(first.id);
    expect(offered).not.toContain(second.id);

    component.openUnitRules();
    fixture.detectChanges();
    expect(document.body.textContent).toContain(`Reglas de la unidad «${second.name}»`);

    component.onUnitRulesSave(second.id, { mode: 'AND', prerequisiteIds: [first.id] });
    fixture.detectChanges();

    expect(store().sectionById(second.id)?.prerequisiteSectionIds).toEqual([first.id]);
    expect(component.unitRulesOpen()).toBe(false);
    expect(headerText(fixture)).toContain(`Se abre al completar: ${first.name}`);
  });

  it('saves a unit rule with a minimum XP, shows it and opens the editor with it', () => {
    const [first, second] = store().sections();
    const fixture = mount(second.name);
    const component = fixture.componentInstance;
    const rule = { op: 'AND' as const, operands: [{ elementId: first.id }], minXp: 500 };

    component.onUnitRulesSave(second.id, { mode: 'AND', prerequisiteIds: [first.id], rule });
    fixture.detectChanges();

    expect(store().sectionById(second.id)?.rule).toEqual(rule);
    expect(headerText(fixture)).toContain(`Se abre al completar: ${first.name} · XP mínimo: 500`);

    component.openUnitRules();
    fixture.detectChanges();
    const input = document.body.querySelector<HTMLInputElement>('.xp-field input');
    expect(input?.value).toBe('500');
  });

  it('reads a unit rule with groups and XP as it is, not as a flat «all»', () => {
    const [first, second, third] = store().sections();
    const fixture = mount(third.name);
    fixture.componentInstance.onUnitRulesSave(third.id, {
      mode: 'AND',
      prerequisiteIds: [first.id, second.id],
      rule: {
        op: 'AND',
        operands: [
          { elementId: first.id },
          { op: 'OR', operands: [{ elementId: second.id }], minXp: 100 },
        ],
        minXp: 500,
      },
    });
    fixture.detectChanges();

    expect(headerText(fixture)).toContain(
      `Se abre al completar: ${first.name} y (${second.name}, al menos 100 XP), al menos 500 XP`,
    );
    expect(text(fixture)).not.toContain('(todas)');
  });

  it('keeps the editor open and the rule as it was when the unit rule is rejected', () => {
    const [first, second] = store().sections();
    const fixture = mount(second.name);
    const component = fixture.componentInstance;
    component.openUnitRules();

    component.onUnitRulesSave(second.id, {
      mode: 'AND',
      prerequisiteIds: [first.id],
      rule: { op: 'AND', operands: [{ elementId: first.id }], minXp: -1 },
    });

    expect(component.unitRulesOpen()).toBe(true);
    expect(store().sectionById(second.id)?.rule).toBeUndefined();
  });

  it.each([
    ['theory', 'content', undefined],
    ['practical-challenge', 'challenge', 'PRACTICAL'],
    ['theoretical-challenge', 'challenge', 'THEORETICAL'],
  ] as const)('opens the %s creation page with the section context', (type, kind, expectedType) => {
    const { fixture, section } = unitWhere(() => true);
    fixture.componentRef.setInput('courseSectionId', 'course-section');
    fixture.detectChanges();
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    fixture.componentInstance.newNode(section.id, type);
    const [commands, options] = navigate.mock.calls[0];
    expect(commands.slice(-4)).toEqual(['sections', 'course-section', kind, 'new']);
    expect(options?.queryParams?.['nodeUnitId']).toBe(section.id);
    expect(options?.queryParams?.['roadmapId']).toBe(store().roadmapId());
    expect(options?.queryParams?.['type']).toBe(expectedType);
    expect(options?.queryParams?.['returnUrl']).toContain('#section-course-section');
  });

  it('opens content edit with resource and rich-format context', () => {
    const { fixture, section, node } = firstNodeWhere(a => a.type === 'theory');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const resource: SectionResource = {
      id: 'resource-1',
      title: 'Notes',
      kind: 'FILE',
      icon: 'pdf',
      detail: '',
      url: null,
      richContentFormat: 'markdown',
      repository: true,
    };
    fixture.componentInstance.editNode(section.id, node, resource, 'markdown');
    const [commands, options] = navigate.mock.calls[0];
    expect(commands.slice(-3)).toEqual(['content', node.id, 'edit']);
    expect(options?.queryParams?.['resourceId']).toBe(resource.id);
    expect(options?.queryParams?.['repositoryId']).toBe(resource.id);
    expect(options?.queryParams?.['openRichFormat']).toBe('markdown');
    expect(options?.queryParams?.['nodeUnitId']).toBe(section.id);
  });

  it('opens the challenge edit page with the unit and return context', () => {
    const { fixture, section, node } = firstNodeWhere(a => a.type === 'practical-challenge');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture.componentInstance.editNode(section.id, node);
    const [commands, options] = navigate.mock.calls[0];
    expect(commands.slice(-3)).toEqual(['challenge', node.id, 'edit']);
    expect(options?.queryParams?.['nodeUnitId']).toBe(section.id);
    expect(typeof options?.queryParams?.['returnUrl']).toBe('string');
  });

  describe('node the teacher switched off with «Disponible»', () => {
    /** Rewrites the first practical node of the seed the way the backend answers for it. */
    function editFirstChallengeNode(change: Partial<Activity>): { fixture: Fixture } {
      const target = store()
        .sections()
        .flatMap(s => s.activities)
        .find(a => a.type === 'practical-challenge');
      if (!target) throw new Error('the seed has no practical node');
      const port = TestBed.inject(RoadmapDataPort);
      const original = port.getRoadmap.bind(port);
      vi.spyOn(port, 'getRoadmap').mockImplementation(id =>
        original(id).pipe(
          map(roadmap => ({
            ...roadmap,
            sections: roadmap.sections.map(s => ({
              ...s,
              activities: s.activities.map(a => (a.id === target.id ? { ...a, ...change } : a)),
            })),
          })),
        ),
      );
      store().reload();
      const { fixture } = firstNodeWhere(a => a.id === target.id);
      return { fixture };
    }

    it('tells the teacher that the students do not see it, with a flag of its own', () => {
      const { fixture } = editFirstChallengeNode({ available: false });

      expect(text(fixture)).toContain('No disponible: los alumnos no lo ven');
      const root = fixture.nativeElement as HTMLElement;
      expect(root.querySelectorAll('.node-flag')).toHaveLength(1);
    });

    it('leaves a node whose challenge was archived to its own flag', () => {
      const { fixture } = editFirstChallengeNode({ available: false, challengeUnavailable: true });

      expect(text(fixture)).toContain('Desafío dado de baja');
      expect(text(fixture)).not.toContain('No disponible: los alumnos no lo ven');
    });
  });

  describe('node whose challenge the Motor archived (HU-01 CA8, T-32.2)', () => {
    /** Marks a challenge node of the seed the way the backend does on CHALLENGE_ARCHIVED. */
    function archiveFirstChallengeNode(): { fixture: Fixture; section: Section; node: Activity } {
      const target = store()
        .sections()
        .flatMap(s => s.activities)
        .find(a => a.type === 'practical-challenge');
      if (!target) throw new Error('the seed has no practical node');
      const port = TestBed.inject(RoadmapDataPort);
      const original = port.getRoadmap.bind(port);
      vi.spyOn(port, 'getRoadmap').mockImplementation(id =>
        original(id).pipe(
          map(roadmap => ({
            ...roadmap,
            sections: roadmap.sections.map(s => ({
              ...s,
              activities: s.activities.map(a =>
                a.id === target.id ? { ...a, available: false, challengeUnavailable: true } : a,
              ),
            })),
          })),
        ),
      );
      store().reload();
      return firstNodeWhere(a => a.id === target.id);
    }

    it('flags the node so the teacher tells it apart from one turned off by hand', () => {
      const { fixture, node } = archiveFirstChallengeNode();

      expect(text(fixture)).toContain('Desafío dado de baja');
      expect(fixture.componentInstance.detailsOf(nodeRow(node))).toContain(
        'Desafío dado de baja: elegí otro',
      );
      const root = fixture.nativeElement as HTMLElement;
      expect(root.querySelectorAll('.node-flag')).toHaveLength(1);
    });

    it('shows the name of a challenge dado de baja as text, not as a way into its data', () => {
      const { fixture, node } = archiveFirstChallengeNode();

      const row = (fixture.nativeElement as HTMLElement).querySelector('.node-flag')?.parentElement;
      expect(row?.querySelector('.node-title')?.textContent).toContain(node.name);
      expect(row?.querySelector('.node-title-link')).toBeNull();
    });
  });

  it('shows saved typed node and section requirements and their dependents', () => {
    const sections = store().sections();
    const owner = sections.find(
      section => section.activities.filter(isEditableActivity).length >= 2,
    );
    const other = sections.find(section => section.id !== owner?.id);
    if (!owner || !other) throw new Error('the seed needs two sections and two nodes');
    const [required, dependent] = owner.activities.filter(isEditableActivity);
    dependent.rule = {
      op: 'AND',
      operands: [
        { elementId: required.id, elementType: 'NODE' },
        { elementId: other.id, elementType: 'SECTION' },
      ],
    };
    const fixture = mount(owner.name);
    const connections = fixture.componentInstance.savedConnections();
    expect(connections.get(dependent.id)?.requirements.join(' ')).toContain(required.name);
    expect(connections.get(dependent.id)?.requirements.join(' ')).toContain(other.name);
    expect(connections.get(required.id)?.dependents).toContain(dependent.name);
    expect(text(fixture)).not.toContain('Conexiones');
  });

  it('reads a combined rule with its «or», not as a list that looks like «all»', () => {
    const sections = store().sections();
    const owner = sections.find(
      section => section.activities.filter(isEditableActivity).length >= 2,
    );
    const other = sections.find(section => section.id !== owner?.id);
    if (!owner || !other) throw new Error('the seed needs two sections and two nodes');
    const [required, dependent] = owner.activities.filter(isEditableActivity);
    const join = (op: 'AND' | 'OR'): string => {
      dependent.rule = {
        op,
        operands: [
          { elementId: required.id, elementType: 'NODE' },
          { elementId: other.id, elementType: 'SECTION' },
        ],
      };
      const fixture = mount(owner.name);
      return fixture.componentInstance.savedConnections().get(dependent.id)?.ruleText ?? '';
    };

    expect(join('OR')).toBe(`Requiere: ${required.name} o ${other.name}`);
    expect(join('AND')).toBe(`Requiere: ${required.name} y ${other.name}`);
  });

  describe('dependency focus (what a node needs, shown on hover or focus)', () => {
    /** A unit with three nodes or more, where the third one requires only the first one. */
    function unitWithRule(): { fixture: Fixture; section: Section; rows: HTMLElement[] } {
      const section = store()
        .sections()
        .find(s => s.activities.length >= 3);
      if (!section) throw new Error('the seed has no unit with three nodes');
      const [first, , third] = section.activities;
      store().updateRules(third.id, 'AND', [first.id]);
      const fixture = mount(section.name);
      return { fixture, section, rows: rowsOf(fixture) };
    }

    function rowsOf(fixture: Fixture): HTMLElement[] {
      return Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('li[data-row-key]'),
      );
    }

    function hover(fixture: Fixture, row: HTMLElement): void {
      row.dispatchEvent(new MouseEvent('mouseover', { bubbles: true }));
      fixture.detectChanges();
    }

    it('marks a hovered recovery node with the danger outline class', () => {
      const { fixture, section, node } = firstNodeWhere(
        activity => activity.type === 'practical-challenge',
      );
      store().editActivity(section.id, node.id, { ...node, livesPolicy: 'RECOVERY' });
      fixture.detectChanges();

      const rows = rowsOf(fixture);
      const recoveryRow = rows.find(row =>
        row.textContent?.includes(spanishI18n().t('recovery.nodeTitle')),
      );
      if (!recoveryRow) throw new Error('the recovery row is not in the list');
      hover(fixture, recoveryRow);

      expect(recoveryRow.classList).toContain('dep-focus');
      expect(recoveryRow.classList).toContain('dep-focus-recovery');
    });

    it('only reacts to the pointer when it moves to another row, not across one row', () => {
      const { fixture, section, rows } = unitWithRule();
      const [first, , third] = section.activities;
      const component = fixture.componentInstance;

      hover(fixture, rows[2]);
      expect(component.focusedNodeId()).toBe(third.id);

      // Crossing the children of the same row does no work at all.
      component.focusedNodeId.set(null);
      const child = rows[2].querySelector('.node-copy');
      if (!child) throw new Error('the row has no content');
      hover(fixture, child as HTMLElement);
      expect(component.focusedNodeId()).toBeNull();

      hover(fixture, rows[0]);
      expect(component.focusedNodeId()).toBe(first.id);
    });

    it('shows prerequisite chips at rest without arrows or fading', () => {
      const { fixture } = unitWithRule();
      const root = fixture.nativeElement as HTMLElement;

      expect(fixture.componentInstance.focusedNodeId()).toBeNull();
      expect(root.querySelector('.dependency-chip')).not.toBeNull();
      expect(
        root.querySelector('.dep-focus, .dep-prerequisite, .dep-dimmed, .dep-badge'),
      ).toBeNull();
    });

    it('on hover, marks the node and its prerequisites while keeping the chips visible', async () => {
      const { fixture, section, rows } = unitWithRule();
      const [first, second, third] = section.activities;

      hover(fixture, rows[2]);
      await fixture.whenStable();
      fixture.detectChanges();

      expect(fixture.componentInstance.focusedNodeId()).toBe(third.id);
      expect(rows[2].classList).toContain('dep-focus');
      expect(rows[0].classList).toContain('dep-prerequisite');
      expect(rows[0].querySelector('.dep-badge')).toBeNull();
      expect(rows[2].querySelector('.dependency-list')?.textContent).toContain(first.name);
      expect(rows[1].classList).toContain('dep-dimmed');
      expect(rows[2].querySelector('.dep-panel')).toBeNull();
      expect(rows[2].querySelector('.dependency-list')?.textContent).not.toContain(second.name);
      expect(rows[2].querySelectorAll('.dependency-chip')).toHaveLength(1);
    });

    it('takes a prerequisite chip to its node and focuses its action', () => {
      const { fixture, rows } = unitWithRule();
      const destination = rows[0];
      destination.scrollIntoView = vi.fn();
      rows[2].querySelector<HTMLElement>('.dependency-chip')?.click();

      expect(destination.scrollIntoView).toHaveBeenCalled();
      fixture.destroy();
    });

    it('also follows the keyboard focus, closes with Escape and clears when it leaves', async () => {
      const { fixture, section, rows } = unitWithRule();
      const control = rows[2].querySelector<HTMLElement>('.node-actions button');
      if (!control) throw new Error('the row has no control to focus');

      control.focus();
      fixture.detectChanges();
      expect(fixture.componentInstance.focusedNodeId()).toBe(section.activities[2].id);

      control.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();
      expect(fixture.componentInstance.focusedNodeId()).toBeNull();
      expect(rows[2].querySelector('.dependency-list')).not.toBeNull();

      hover(fixture, rows[1]);
      expect(fixture.componentInstance.focusedNodeId()).toBe(section.activities[1].id);
      control.blur();
      (fixture.nativeElement as HTMLElement).dispatchEvent(new MouseEvent('mouseleave'));
      await new Promise(resolve => setTimeout(resolve, 200));
      fixture.detectChanges();

      expect(fixture.componentInstance.focusedNodeId()).toBeNull();
      expect((fixture.nativeElement as HTMLElement).querySelector('.dep-dimmed')).toBeNull();
    });

    it('names prerequisites in the saved connections and disclosure', async () => {
      const sections = store().sections();
      const index = sections.findIndex((s, i) => i > 0 && s.activities.length >= 2);
      if (index < 1) throw new Error('the seed has no second unit with two nodes');
      const section = sections[index];
      const other = sections[0];
      const outside = other.activities[0];
      const [first, second] = section.activities;
      store().updateRules(second.id, 'OR', [first.id, outside.id]);
      const fixture = mount(section.name);
      const rows = rowsOf(fixture);

      hover(fixture, rows[1]);
      await fixture.whenStable();
      fixture.detectChanges();

      expect(rows[1].querySelector('.dependency-details')).toBeNull();
      const dependencyText = rows[1].textContent ?? '';
      expect(dependencyText).toContain(outside.name);
      expect(dependencyText).toContain(first.name);
    });

    it('shows no dependencies for open nodes and keeps saved requirements readable', () => {
      const { fixture, section, rows } = unitWithRule();
      const [first] = section.activities;

      // Saved requirements remain available without hover.
      expect(rows[2].textContent).toContain(first.name);

      store().updateRules(first.id, 'AND', []);
      fixture.detectChanges();
      hover(fixture, rows[0]);

      expect(rows[0].querySelector('.dependency-list')).toBeNull();
    });

    it('drops the focus as soon as a drag starts', () => {
      const { fixture, rows } = unitWithRule();
      const component = fixture.componentInstance;

      hover(fixture, rows[2]);
      component.onRowDragStart(
        { preventDefault: () => undefined } as unknown as DragEvent,
        component.rows()[2],
      );
      hover(fixture, rows[1]);

      expect(component.focusedNodeId()).toBeNull();
      component.onRowDragEnd();
    });
  });

  describe('material of a reading node (T-04.3)', () => {
    it('flags a linked material Courses no longer lists', () => {
      const { fixture, section, node } = firstNodeWhere(a => a.type === 'theory');
      store().editActivity(
        section.id,
        node.id,
        { ...node, contentId: 'mat-gone' },
        () => undefined,
      );
      fixture.detectChanges();

      const updated = store()
        .sectionById(section.id)
        ?.activities.find(a => a.id === node.id);
      expect(fixture.componentInstance.detailsOf(nodeRow(updated!))).toContain(
        'Material: no disponible en Materias',
      );
    });
  });

  describe('resources of the section are its reading nodes', () => {
    const FILE: SectionResource = {
      id: 'content-file-1',
      title: 'Apunte de la unidad',
      kind: 'FILE',
      icon: 'pdf',
      detail: 'Archivo · 240 KB',
      url: null,
    };
    const LINK: SectionResource = {
      id: 'content-link-1',
      title: 'Lectura complementaria',
      kind: 'LINK',
      icon: 'link',
      detail: 'Enlace externo',
      url: 'https://example.org/lectura',
    };

    function mountWith(resources: SectionResource[]): { fixture: Fixture; section: Section } {
      const section = store().sections()[0];
      const fixture = TestBed.createComponent(RoadmapSectionNodesComponent);
      fixture.componentRef.setInput('sectionTitle', section.name);
      fixture.componentRef.setInput('resources', resources);
      fixture.detectChanges();
      return { fixture, section };
    }

    function rowOf(fixture: Fixture, title: string): HTMLElement {
      const row = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('li')).find(
        li => li.textContent?.includes(title),
      );
      if (!row) throw new Error(`no row for ${title}`);
      return row;
    }

    it('keeps one node per link when two links share the same address', () => {
      const first: SectionResource = { ...LINK, id: 'link-a', title: 'yt1' };
      const second: SectionResource = { ...LINK, id: 'link-b', title: 'yt2' };
      const section = store().sections()[0];
      for (const resource of [first, second]) {
        store().addActivityAfterPrevious(section.id, {
          name: resource.title,
          type: 'theory',
          isMandatory: true,
          resourceUrl: resource.url ?? undefined,
          contentId: resource.id,
        });
      }
      const { fixture } = mountWith([first, second]);

      const rows = fixture.componentInstance.rows();

      expect(rows.filter(row => row.kind === 'resource')).toEqual([]);
      const linked = rows.flatMap(row =>
        row.kind === 'node' && row.resource ? [[row.node.contentId, row.resource.id]] : [],
      );
      expect(linked).toEqual([
        ['link-a', 'link-a'],
        ['link-b', 'link-b'],
      ]);
    });

    it('opens the wizard of a file in edit mode, with the resource and no node yet', () => {
      const { fixture } = mountWith([FILE]);
      const component = fixture.componentInstance;
      const row = component.rows().find(item => item.kind === 'resource');
      if (!row) throw new Error('no resource row');
      vi.spyOn(component.store, 'courseCohortId').mockReturnValue('cohort-1');
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      component.edit(row);
      fixture.detectChanges();

      expect(navigate.mock.calls[0]?.[0]).toContain('resource-wizard');
      expect(TestBed.inject(ResourceWizardHandoffService).take()?.edit).toEqual(
        expect.objectContaining({
          rowKey: component.rowKey(row),
          contentId: FILE.id,
          kind: 'file',
          title: FILE.title,
          node: null,
          availability: { kind: 'always', from: '', to: '' },
          requirement: { kind: 'order', picked: [] },
        }),
      );
    });

    it('opens the wizard of a link with its address, not the content page', () => {
      const { fixture } = mountWith([LINK]);
      const component = fixture.componentInstance;
      const row = component.rows().find(item => item.resource?.id === LINK.id);
      if (!row) throw new Error('no row for the link');
      vi.spyOn(component.store, 'courseCohortId').mockReturnValue('cohort-1');
      component.edit(row);

      expect(TestBed.inject(ResourceWizardHandoffService).take()?.edit).toEqual(
        expect.objectContaining({ kind: 'link', url: LINK.url }),
      );
    });

    it('heads the list «Nodos» and lists a resource without node as one more node', () => {
      const { fixture, section: _section } = mountWith([FILE, LINK]);
      const rows = fixture.componentInstance.rows();

      expect(text(fixture)).toContain('Nodos');
      expect(text(fixture)).not.toContain('Recursos');
      const fileRow = rows.find(r => r.resource?.id === FILE.id);
      const linkRow = rows.find(r => r.resource?.id === LINK.id);
      expect(fileRow).toBeDefined();
      expect(fixture.componentInstance.detailsOf(fileRow!)).toContain('Archivo · 240 KB');
      expect(linkRow).toBeDefined();
      expect(fixture.componentInstance.detailsOf(linkRow!)).toContain(
        'Los alumnos lo ven en la lista',
      );
      const linkAnchor = rowOf(fixture, LINK.title).querySelector<HTMLAnchorElement>(
        'a.node-title-link',
      );
      expect(linkAnchor?.getAttribute('href')).toBe(LINK.url);
      // The anchor opens in a new tab and drops the opener, with the note that says so.
      expect(linkAnchor?.getAttribute('target')).toBe('_blank');
      expect(linkAnchor?.getAttribute('rel')).toBe('noopener noreferrer');
      expect(linkAnchor?.querySelector('.sr-only')?.textContent).toContain('pestaña nueva');
      expect((fixture.nativeElement as HTMLElement).querySelector('.node-details')).toBeNull();
    });

    it('asks before deleting a material from Courses, and deletes it only once confirmed', () => {
      const { fixture } = mountWith([FILE]);
      const component = fixture.componentInstance;
      const removed: string[] = [];
      component.removeResource.subscribe(id => removed.push(id));
      const row = component.rows().find(r => r.resource?.id === FILE.id);
      if (!row) throw new Error('no row for the material');

      component.removeRow(row);
      fixture.detectChanges();
      expect(removed).toEqual([]);
      // The material is deleted from the course, not unlinked: the confirmation says so.
      expect(component.removalTexts(row).lead).toBe('roadmapNodes.removeResourceConfirmLead');

      // The confirmation lives in its own container at the end of the body: click its real
      // confirm button, the flow the teacher uses (the kit closes the modal after emitting).
      const modal = document.querySelector('generic-confirm-modal');
      const buttons = Array.from(
        modal?.querySelectorAll<HTMLButtonElement>('.tpi-modal-foot button') ?? [],
      );
      expect(buttons.map(button => button.textContent?.trim())).toEqual([
        'Cancelar',
        'Eliminar recurso',
      ]);
      buttons[1].click();
      fixture.detectChanges();

      expect(removed).toEqual([FILE.id]);
      expect(component.pendingRemoval()).toBeNull();
    });

    it('keeps the material when the confirmation is dismissed with Escape', () => {
      const { fixture } = mountWith([FILE]);
      const component = fixture.componentInstance;
      const removed: string[] = [];
      component.removeResource.subscribe(id => removed.push(id));
      const row = component.rows().find(r => r.resource?.id === FILE.id);
      if (!row) throw new Error('no row for the material');

      component.removeRow(row);
      fixture.detectChanges();

      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();

      expect(component.pendingRemoval()).toBeNull();
      expect(removed).toEqual([]);
    });

    it('has no ⋮ menu for a material: its row has the same actions, and its wizard edits it too', () => {
      const { fixture } = mountWith([FILE]);

      expect((fixture.nativeElement as HTMLElement).querySelector('generic-dropdown')).toBeNull();
      expect(rowOf(fixture, FILE.title).querySelector('.row-remove')).not.toBeNull();
    });

    it('says «Sin límite de tiempo» and «Sin requisito» for a material without node', () => {
      const { fixture } = mountWith([FILE]);
      const row = rowOf(fixture, FILE.title);

      expect(row.querySelector('.node-avail')?.textContent?.trim()).toBe('Sin límite de tiempo');
      expect(row.querySelector('.node-req')?.textContent?.trim()).toBe('Sin requisito');
    });

    it('starts the node of a material from «Editar»', () => {
      const { fixture } = mountWith([FILE]);
      const component = fixture.componentInstance;
      const edit = vi.spyOn(component, 'edit').mockImplementation(() => undefined);
      const row = component.rows().find(r => r.resource?.id === FILE.id);
      if (!row) throw new Error('no row for the material');
      const [create] = Array.from(
        rowOf(fixture, FILE.title).querySelectorAll<HTMLElement>('generic-button'),
      );
      create.click();

      expect(edit).toHaveBeenCalledWith(row);
    });

    it('asks before deleting a material from its ✕, and deletes it only once confirmed', () => {
      const { fixture } = mountWith([FILE]);
      const component = fixture.componentInstance;
      const removed: string[] = [];
      component.removeResource.subscribe(id => removed.push(id));
      const row = component.rows().find(r => r.resource?.id === FILE.id);
      if (!row) throw new Error('no row for the material');
      const remove = rowOf(fixture, FILE.title).querySelector<HTMLElement>('.row-remove');
      if (!remove) throw new Error('no ✕ on the material row');
      remove.click();
      fixture.detectChanges();

      expect(component.pendingRemoval()).toEqual(row);
      expect(removed).toEqual([]);
      const modal = document.querySelector('generic-confirm-modal');
      const buttons = Array.from(
        modal?.querySelectorAll<HTMLButtonElement>('.tpi-modal-foot button') ?? [],
      );
      expect(buttons.map(button => button.textContent?.trim())).toEqual([
        'Cancelar',
        'Eliminar recurso',
      ]);
      buttons[1].click();
      fixture.detectChanges();

      expect(removed).toEqual([FILE.id]);
    });

    it('shows one «Editar» and one ✕ on every row, and no «Eliminar» text', () => {
      const { fixture } = mountWith([FILE]);
      const component = fixture.componentInstance;
      expect(component.rows().some(r => r.kind === 'node')).toBe(true);
      const root = fixture.nativeElement as HTMLElement;
      const labels = Array.from(root.querySelectorAll<HTMLElement>('generic-button')).map(button =>
        (button.textContent ?? '').trim(),
      );

      expect(labels.filter(label => label === 'Editar')).toHaveLength(component.rows().length);
      expect(labels.filter(label => label === 'Eliminar')).toHaveLength(0);
      expect(root.querySelectorAll('li .row-remove')).toHaveLength(component.rows().length);
    });

    it('a text row has one «Editar» and no second pencil for its HTML code', () => {
      const TEXT: SectionResource = {
        ...FILE,
        id: 'content-text-1',
        title: 'Página de bienvenida',
        kind: 'FILE',
        richContentFormat: 'html',
      };
      const { fixture } = mountWith([TEXT]);
      const component = fixture.componentInstance;
      const row = component.rows().find(item => item.resource?.id === TEXT.id);
      if (!row) throw new Error('no text row');
      const host = fixture.nativeElement as HTMLElement;
      const rowEl = host.querySelector<HTMLElement>(`li[data-row-key="${component.rowKey(row)}"]`);
      if (!rowEl) throw new Error('no text row element');
      const buttons = Array.from(rowEl.querySelectorAll<HTMLElement>('generic-button'));

      expect(buttons.filter(button => button.textContent?.trim() === 'Editar')).toHaveLength(1);
      expect(
        buttons.filter(button => button.getAttribute('aria-label')?.includes('código HTML')),
      ).toHaveLength(0);
    });

    it('has no button under the list: the assistant opens from «Recurso»', () => {
      const { fixture } = mountWith([FILE]);
      const component = fixture.componentInstance;
      fixture.componentRef.setInput('canLeaveToCreate', true);
      fixture.detectChanges();
      const buttons = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('generic-button'),
      );

      expect(buttons.some(button => button.textContent?.includes('Agregar recursos'))).toBe(false);
      expect(component.editing()).toBeNull();
    });

    it('the wizard page is handed the unit as it is', () => {
      const { fixture } = mountWith([FILE]);
      const component = fixture.componentInstance;
      fixture.componentRef.setInput('canLeaveToCreate', true);
      fixture.detectChanges();
      vi.spyOn(component.store, 'courseCohortId').mockReturnValue('cohort-1');
      component.openResourceWizard();
      fixture.detectChanges();

      const rows = TestBed.inject(ResourceWizardHandoffService).take()?.unitRows ?? [];
      expect(rows.map(row => row.id)).toEqual(component.rows().map(row => component.rowKey(row)));
    });

    it('reads the availability of a node row from its dates, in words', () => {
      const { fixture } = mountWith([FILE]);
      const component = fixture.componentInstance;
      const node = component.rows().find(r => r.kind === 'node');
      if (node?.kind !== 'node') throw new Error('no node row');
      const withWindow = {
        kind: 'node' as const,
        node: {
          ...node.node,
          availableFrom: '2026-11-18T12:00:00Z',
          availableUntil: '2026-11-30T12:00:00Z',
        },
      };
      const fromOnly = {
        kind: 'node' as const,
        node: { ...node.node, availableFrom: '2026-11-18T12:00:00Z', availableUntil: undefined },
      };

      expect(component.availabilityText(node)).toBe('Sin límite de tiempo');
      expect(component.isLimited(node)).toBe(false);
      expect(component.availabilityText(withWindow)).toBe('Del 18/11/2026 al 30/11/2026');
      expect(component.isLimited(withWindow)).toBe(true);
      expect(component.availabilityText(fromOnly)).toBe('Desde el 18/11/2026');
    });

    it('gives a repository the same row as a link, without ⋮ menu; the link is edited from its wizard', () => {
      const repository: SectionResource = { ...FILE, id: 'repo-1', repository: true };
      const { fixture } = mountWith([LINK, repository]);
      const component = fixture.componentInstance;
      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelector('generic-dropdown')).toBeNull();
      expect(rowOf(fixture, LINK.title).querySelector('.row-remove')).not.toBeNull();
      expect(rowOf(fixture, FILE.title).querySelector('.row-remove')).not.toBeNull();
      const linkRow = component.rows().find(r => r.resource?.id === LINK.id);
      if (!linkRow) throw new Error('no row for the link');
      vi.spyOn(component.store, 'courseCohortId').mockReturnValue('cohort-1');
      component.edit(linkRow);
      expect(TestBed.inject(ResourceWizardHandoffService).take()?.edit).toEqual(
        expect.objectContaining({ kind: 'link' }),
      );
    });

    it('sends a material to its wizard page with the way back to this section', () => {
      const { fixture } = mountWith([FILE]);
      const component = fixture.componentInstance;
      const row = component.rows().find(r => r.resource?.id === FILE.id);
      if (!row) throw new Error('no row for the material');
      vi.spyOn(component.store, 'courseCohortId').mockReturnValue('cohort-1');
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      component.edit(row);

      expect(navigate.mock.calls[0]?.[0]).toContain('resource-wizard');
      expect(navigate.mock.calls[0]?.[1]?.queryParams).toHaveProperty('returnUrl');
      expect(TestBed.inject(ResourceWizardHandoffService).take()?.edit?.rowKey).toBe(
        component.rowKey(row),
      );
    });

    it('removes a material the wizard page asked to delete only through the confirmation of the list', () => {
      const { fixture } = mountWith([FILE]);
      const component = fixture.componentInstance;
      const row = component.rows().find(r => r.resource?.id === FILE.id);
      if (!row) throw new Error('no row for the material');
      const removed: string[] = [];
      component.removeResource.subscribe(id => removed.push(id));

      // The page goes back to the section with the row to remove in the history entry.
      history.replaceState({ removeRowKey: component.rowKey(row) }, '');
      fixture.componentRef.setInput('resources', [{ ...FILE }]);
      fixture.detectChanges();

      expect(component.pendingRemoval()).toEqual(expect.objectContaining({ kind: 'resource' }));
      expect(removed).toEqual([]);
      expect((history.state as { removeRowKey?: string } | null)?.removeRowKey).toBeUndefined();
    });

    it('asks with the node and material texts, not the prerequisites dialog, when nobody requires it', () => {
      const { fixture, section } = mountWith([FILE]);
      const component = fixture.componentInstance;
      const resourceRow = component.rows().find(r => r.kind === 'resource');
      if (!resourceRow) throw new Error('no resource row');

      store().addActivityAfterPrevious(section.id, {
        name: FILE.title,
        type: 'theory',
        isMandatory: true,
        contentId: FILE.id,
      });
      fixture.detectChanges();

      const nodeRow = component.rows().find(r => r.kind === 'node' && r.resource?.id === FILE.id);
      if (nodeRow?.kind !== 'node') throw new Error('no linked node row');
      const removed: string[] = [];
      component.removeResource.subscribe(id => removed.push(id));

      component.removeRow(nodeRow);
      fixture.detectChanges();

      expect(component.pendingRemoval()).toBe(nodeRow);
      expect(component.dependentsOf(nodeRow.node.id)).toEqual([]);
      // The prerequisites dialog names nodes that need it; with none, the material one is asked.
      expect(document.body.querySelector('generic-modal')).toBeNull();
      const modal = document.body.querySelector('generic-confirm-modal');
      const buttons = Array.from(
        modal?.querySelectorAll<HTMLButtonElement>('.tpi-modal-foot button') ?? [],
      );
      expect(buttons.map(button => button.textContent?.trim())).toEqual([
        'Cancelar',
        'Eliminar nodo y recurso',
      ]);
      buttons[1].click();
      fixture.detectChanges();

      expect(removed).toEqual([FILE.id]);
      expect(
        store()
          .sectionById(section.id)
          ?.activities.some(activity => activity.name === FILE.title),
      ).toBe(false);
    });

    it('lists the dependent and the material when both would go with the node', () => {
      const { fixture, section } = mountWith([FILE]);
      const component = fixture.componentInstance;

      store().addActivityAfterPrevious(section.id, {
        name: FILE.title,
        type: 'theory',
        isMandatory: true,
        contentId: FILE.id,
      });
      const linked = store()
        .sectionById(section.id)
        ?.activities.find(activity => activity.contentId === FILE.id);
      if (!linked) throw new Error('no linked node');
      store().addActivityAfterPrevious(section.id, {
        name: 'Desafío que lo pide',
        type: 'theoretical-challenge',
        isMandatory: true,
      });
      const dependent = store()
        .sectionById(section.id)
        ?.activities.find(activity => activity.name === 'Desafío que lo pide');
      if (!dependent) throw new Error('no dependent node');
      store().saveRules(dependent.id, { mode: 'AND', prerequisiteIds: [linked.id] });
      fixture.detectChanges();

      const nodeRow = component.rows().find(r => r.kind === 'node' && r.node.id === linked.id);
      if (nodeRow?.kind !== 'node') throw new Error('no linked node row');
      component.removeRow(nodeRow);
      fixture.detectChanges();

      const dialog = document.body.querySelector('generic-modal');
      expect(dialog?.textContent).toContain('Desafío que lo pide');
      expect(dialog?.textContent).toContain('Se va a eliminar el nodo y el recurso');
      expect(document.body.querySelector('generic-confirm-modal')).toBeNull();
    });

    it('turns a link into its reading node before opening its rules', () => {
      const { fixture, section } = mountWith([LINK]);
      const component = fixture.componentInstance;
      const row = component.rows().find(r => r.kind === 'resource');
      if (!row) throw new Error('no resource row');

      component.rules(row);
      fixture.detectChanges();

      const created = store()
        .sectionById(section.id)
        ?.activities.find(a => a.resourceUrl === LINK.url);
      expect(created?.type).toBe('theory');
      expect(created?.name).toBe(LINK.title);
      expect(component.rulesNodeId()).toBe(created?.id);
    });

    it('opens what the page draws under an expandable resource from its title', () => {
      @Component({
        template: `
          <ng-template #detail let-resource>
            <p class="detail-probe">{{ resource.title }}</p>
          </ng-template>
        `,
      })
      class DetailProbe {
        readonly detail = viewChild.required<TemplateRef<{ $implicit: SectionResource }>>('detail');
      }
      const probe = TestBed.createComponent(DetailProbe);
      probe.detectChanges();
      const REPOSITORY: SectionResource = { ...FILE, id: 'content-repo-1', expandable: true };
      const { fixture } = mountWith([REPOSITORY]);
      fixture.componentRef.setInput('resourceDetail', probe.componentInstance.detail());
      fixture.detectChanges();
      let opened = '';
      fixture.componentInstance.openResource.subscribe(id => (opened = id));
      const title = rowOf(fixture, FILE.title).querySelector<HTMLElement>('.node-title-link');
      expect(title?.getAttribute('aria-expanded')).toBe('false');

      title?.click();
      fixture.detectChanges();

      expect(opened).toBe('');
      expect(title?.getAttribute('aria-expanded')).toBe('true');
      expect(rowOf(fixture, FILE.title).querySelector('.node-detail')?.textContent).toContain(
        FILE.title,
      );

      title?.click();
      fixture.detectChanges();
      expect(rowOf(fixture, FILE.title).querySelector('.node-detail')).toBeNull();
    });

    it('asks the page to open a file through Courses', () => {
      const { fixture } = mountWith([FILE]);
      let opened = '';
      fixture.componentInstance.openResource.subscribe(id => (opened = id));

      rowOf(fixture, FILE.title).querySelector<HTMLElement>('.node-title-link')?.click();

      expect(opened).toBe(FILE.id);
    });

    it.each(['html', 'markdown'] as const)('opens a %s resource from the node title', format => {
      const richResource: SectionResource = {
        ...FILE,
        kind: 'LINK',
        url: null,
        richContentFormat: format,
      };
      const { fixture } = mountWith([richResource]);
      let opened = '';
      fixture.componentInstance.openResource.subscribe(id => (opened = id));

      rowOf(fixture, richResource.title).querySelector<HTMLElement>('.node-title-link')?.click();

      expect(opened).toBe(richResource.id);
    });

    it('hides unit configuration, drag hint, and editing actions when canWrite is false', () => {
      const { fixture } = mountWith([FILE]);
      fixture.componentRef.setInput('canWrite', false);
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;

      expect(el.querySelector('.unit-head')).toBeNull();
      expect(el.querySelector('.drag-hint')).toBeNull();
      expect(el.querySelector('.node-actions')).toBeNull();
      expect(el.querySelector('li')?.getAttribute('draggable')).toBe('false');
    });

    it('emits openChallenge when a challenge node is clicked in read-only mode', () => {
      const { fixture, section } = unitWhere(s =>
        s.activities.some(
          a => a.type === 'theoretical-challenge' || a.type === 'practical-challenge',
        ),
      );
      fixture.componentRef.setInput('canWrite', false);
      fixture.detectChanges();

      const challengeNode = section.activities.find(
        a =>
          (a.type === 'theoretical-challenge' || a.type === 'practical-challenge') &&
          !!a.challengeId,
      );
      if (!challengeNode) throw new Error('no challenge node in seed section');

      let clickedNode: Activity | undefined;
      fixture.componentInstance.openChallenge.subscribe(node => (clickedNode = node));

      const row = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
        `#roadmap-node-${challengeNode.id}`,
      );
      row?.querySelector<HTMLElement>('button.node-title-link')?.click();

      expect(clickedNode).toEqual(challengeNode);
    });
  });

  it('shows an icon for every node type, the exam too, also in the sober appearance', () => {
    const { fixture } = unitWhere(() => true);
    const types: NodeType[] = [
      'theory',
      'theoretical-challenge',
      'practical-challenge',
      'boss',
      'milestone',
    ];

    for (const type of types) {
      const icon = fixture.componentInstance.iconOf({
        kind: 'node',
        node: { type } as EditableActivity,
      });
      // GenericIcon hides decorative names (trophy, medal…) in the sober appearance.
      expect(DECORATIVE_ICON_NAMES.has(icon)).toBe(false);
    }
  });

  it('does not offer a new challenge in the node dialog: the course creates them on their own page', async () => {
    asProfessor();
    const section = store().sections()[0];
    const fixture = mount(section.name);

    openNewChallenge(fixture);
    await fixture.whenStable();
    fixture.detectChanges();
    openChallengePicker();
    fixture.detectChanges();

    expect(buttonLabels().some(label => label.includes('Crear desafío nuevo'))).toBe(false);
  });

  it('assigns the pool but does not offer challenge authoring to a GESTOR', async () => {
    TestBed.inject(TokenStoreService).setFromMe(meWithRole('GESTOR'));
    const section = store().sections()[0];
    const fixture = mount(section.name);

    openNewChallenge(fixture);
    await fixture.whenStable();
    fixture.detectChanges();

    expect(buttonLabels().some(label => label.includes('Crear desafío nuevo'))).toBe(false);
  });

  it('says the section is not a unit, and creates none, when the sync does not bring it', () => {
    const fixture = mount('Subsección que no es unidad');
    const addSection = vi.spyOn(store(), 'addSection');
    const { settle } = holdSync();
    const errorToast = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');

    fixture.componentInstance.addChallenge();
    settle();
    fixture.detectChanges();

    expect(addSection).not.toHaveBeenCalled();
    expect(fixture.componentInstance.editing()).toBeNull();
    expect(errorToast).toHaveBeenCalledWith(spanishI18n().t('roadmapNodes.unitMissing'));

    // The flag is released: a later click asks again.
    fixture.componentInstance.addChallenge();
    expect(store().syncSections).toHaveBeenCalledTimes(2);
  });

  it('shows why the sync failed instead of saying the section is not a unit', () => {
    const fixture = mount('Sección con sync caída');
    holdSync();
    const errorToast = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');

    fixture.componentInstance.addChallenge();
    (store() as unknown as { _sectionSync: { set: (s: unknown) => void } })._sectionSync.set({
      status: 'error',
      message: spanishI18n().t('roadmapStore.syncDown'),
      retryable: true,
    });
    fixture.detectChanges();

    const shown = errorToast.mock.calls[0][0];
    expect(shown).toBe(spanishI18n().t('roadmapStore.syncDown'));
    expect(shown).not.toMatch(/Materias|Motor|backend/i);
    expect(shown).toContain('Intentá de nuevo más tarde');
    expect(fixture.componentInstance.editing()).toBeNull();
  });

  /** Saves the draft the challenge dialog leaves before going to the authoring form. */
  function saveChallengeDraft(section: Section): void {
    TestBed.inject(NodeDraftStorage).save({
      unitId: section.id,
      courseSectionId: '',
      intent: 'challenge',
      knownIds: [],
      savedAt: Date.now(),
      form: {
        heading: 'roadmapNodes.newChallengeHeading',
        title: 'Bucles',
        description: 'Practicar for',
        url: '',
        isMandatory: false,
        nodeType: 'theoretical-challenge',
        livesPolicy: 'RECOVERY',
      },
    });
  }

  /** Page the Motor returns for the challenge authored from the first unit. */
  function challengePage(
    status: 'DRAFT' | 'PUBLISHED',
    type: 'THEORETICAL' | 'PRACTICAL' = 'THEORETICAL',
  ): {
    content: {
      id: string;
      title: string;
      description: string;
      type: string;
      difficulty: string;
      status: string;
    }[];
  } {
    return {
      content: [
        {
          id: 'motor-new-1',
          title: 'Bucles',
          description: 'Practicar for',
          type,
          difficulty: 'BASIC',
          status,
        },
      ],
    };
  }

  /** Leaves the draft and the history state, and has the Motor answer with that status. */
  function handBack(
    status: 'DRAFT' | 'PUBLISHED',
    type: 'THEORETICAL' | 'PRACTICAL' = 'THEORETICAL',
  ): Section {
    const section = store().sections()[0];
    vi.spyOn(TestBed.inject(ChallengesService), 'getOwnChallenges').mockReturnValue(
      of(challengePage(status, type)) as unknown as ReturnType<
        ChallengesService['getOwnChallenges']
      >,
    );
    saveChallengeDraft(section);
    TestBed.inject(Location).replaceState('/courses/x', '', {
      createdChallengeForNode: { nodeUnitId: section.id, challengeId: 'motor-new-1' },
    });
    return section;
  }

  /** Comes back from the content editor of a challenge whose node the creation page made. */
  function handBackLinked(status: 'DRAFT' | 'PUBLISHED', publishVisible: boolean): Section {
    const section = store().sections()[0];
    vi.spyOn(TestBed.inject(ChallengesService), 'getOwnChallenges').mockReturnValue(
      of(challengePage(status, 'THEORETICAL')) as unknown as ReturnType<
        ChallengesService['getOwnChallenges']
      >,
    );
    TestBed.inject(Location).replaceState('/courses/x', '', {
      createdChallengeForNode: {
        nodeUnitId: section.id,
        challengeId: 'motor-new-1',
        nodeId: 'node-linked',
        publishVisible,
      },
    });
    return section;
  }

  it('only reports a challenge whose node already exists, and shows it once published', () => {
    const section = handBackLinked('PUBLISHED', true);
    const availability = vi
      .spyOn(store(), 'updateAvailability')
      .mockImplementation(() => undefined);
    const add = vi.spyOn(store(), 'addActivityAfterPrevious');

    const fixture = mount(section.name);

    expect(fixture.componentInstance.editing()).toBeNull();
    expect(add).not.toHaveBeenCalled();
    expect(availability).toHaveBeenCalledWith('node-linked', true);
  });

  it('keeps the node of a draft challenge hidden', () => {
    const section = handBackLinked('DRAFT', true);
    const availability = vi
      .spyOn(store(), 'updateAvailability')
      .mockImplementation(() => undefined);

    const fixture = mount(section.name);

    expect(fixture.componentInstance.editing()).toBeNull();
    expect(availability).not.toHaveBeenCalled();
  });

  it('keeps hidden a published challenge the teacher did not want visible yet', () => {
    const section = handBackLinked('PUBLISHED', false);
    const availability = vi
      .spyOn(store(), 'updateAvailability')
      .mockImplementation(() => undefined);

    mount(section.name);

    expect(availability).not.toHaveBeenCalled();
  });

  describe('the authored challenge cannot be found (audit ERR-281)', () => {
    const CREATED_MISSING = (): string => spanishI18n().t('roadmapNodes.createdChallengeMissing');

    function expectMissingToast(errorToast: { mock: { calls: unknown[][] } }): void {
      expect(errorToast.mock.calls[0][0]).toBe(CREATED_MISSING());
      expect(CREATED_MISSING()).not.toMatch(/Motor|backend/i);
      expect(CREATED_MISSING()).toContain('Asignalo desde la lista');
    }

    it('tells so when the catalogue does not list it', () => {
      const section = handBack('PUBLISHED');
      vi.spyOn(TestBed.inject(ChallengesService), 'getOwnChallenges').mockReturnValue(
        of({ content: [] }) as unknown as ReturnType<ChallengesService['getOwnChallenges']>,
      );
      const errorToast = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');

      mount(section.name);

      expectMissingToast(errorToast);
    });

    it('says it could not read it when the catalogue read fails, once: no toast of its own', () => {
      const section = handBack('PUBLISHED');
      const read = vi
        .spyOn(TestBed.inject(ChallengesService), 'getOwnChallenges')
        .mockReturnValue(throwError(() => ({ status: 503 })));
      const errorToast = vi.spyOn(TestBed.inject(SaveFeedbackService), 'error');

      mount(section.name);

      // a failed read is not "it does not exist": it says it could not be read, once
      const failed = spanishI18n().t('roadmapNodes.createdChallengeLookupFailed');
      expect(errorToast).toHaveBeenCalledTimes(1);
      expect(errorToast.mock.calls[0][0]).toBe(failed);
      expect(failed).not.toBe(CREATED_MISSING());
      const options = read.mock.calls[0][1];
      expect(options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });
  });

  describe('materials the AI tutor cannot use yet', () => {
    const FILE: SectionResource = {
      id: 'content-file-1',
      title: 'Apunte de la unidad',
      kind: 'FILE',
      icon: 'pdf',
      detail: 'Archivo · 240 KB',
      url: null,
    };

    function mountWith(
      resources: SectionResource[],
      inputs: { courseSectionId?: string; roadmapOnly?: boolean } = {},
    ): Fixture {
      vi.spyOn(store(), 'courseCohortId').mockReturnValue('cohort-1');
      vi.spyOn(TestBed.inject(Router), 'url', 'get').mockReturnValue('/courses/cohort-1/general');
      const fixture = TestBed.createComponent(RoadmapSectionNodesComponent);
      fixture.componentRef.setInput('sectionTitle', store().sections()[0].name);
      fixture.componentRef.setInput('resources', resources);
      if (inputs.courseSectionId)
        fixture.componentRef.setInput('courseSectionId', inputs.courseSectionId);
      if (inputs.roadmapOnly) fixture.componentRef.setInput('roadmapOnly', true);
      fixture.detectChanges();
      return fixture;
    }

    function noticesOf(fixture: Fixture): HTMLElement[] {
      return Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
          'app-content-indexing-notice',
        ),
      );
    }

    it('draws nothing for a material without an indexing state', () => {
      expect(noticesOf(mountWith([FILE]))).toHaveLength(0);
    });

    it('draws nothing while the material is being prepared', () => {
      const fixture = mountWith([{ ...FILE, indexing: { status: 'pending', reason: null } }]);
      expect(fixture.componentInstance.indexingNotices().has(FILE.id)).toBe(false);
      expect(noticesOf(fixture)).toHaveLength(0);
    });

    it('draws the notice when the material failed', () => {
      const fixture = mountWith([
        { ...FILE, indexing: { status: 'failed', reason: 'INVALID_FILE' } },
      ]);
      expect(noticesOf(fixture)).toHaveLength(1);
    });

    it('links a failed repository to its file selection under its section', () => {
      const repository: SectionResource = {
        ...FILE,
        id: 'repo-1',
        repository: true,
        indexing: { status: 'failed', reason: 'INVALID_FILE' },
      };
      const fixture = mountWith([repository], { courseSectionId: 'section-9' });
      const link = noticesOf(fixture)[0]?.querySelector('a');

      const href = new URL(link?.getAttribute('href') ?? '', 'http://host');
      expect(href.pathname).toBe('/courses/cohort-1/general/sections/section-9/repository');
      expect(href.searchParams.get('contentId')).toBe('repo-1');
      expect(href.searchParams.get('returnUrl')).toBe(
        '/courses/cohort-1/general#section-section-9',
      );
    });

    it('keeps the way back current when the address changes after the list is drawn', () => {
      const repository: SectionResource = {
        ...FILE,
        id: 'repo-1',
        repository: true,
        indexing: { status: 'failed', reason: 'INVALID_FILE' },
      };
      const fixture = mountWith([repository], { courseSectionId: 'section-9' });
      const router = TestBed.inject(Router);
      const moved = '/courses/cohort-1/general?group=g-2';
      vi.spyOn(router, 'url', 'get').mockReturnValue(moved);
      // Changing the group only moves the address: the resources and the unit stay the same.
      (router.events as Subject<RouterEvent>).next(new NavigationEnd(2, moved, moved));
      fixture.detectChanges();
      const link = noticesOf(fixture)[0]?.querySelector('a');

      const href = new URL(link?.getAttribute('href') ?? '', 'http://host');
      expect(href.searchParams.get('returnUrl')).toBe(
        '/courses/cohort-1/general?group=g-2#section-section-9',
      );
    });

    it('comes back without a fragment when there is no section to point at', () => {
      const repository: SectionResource = {
        ...FILE,
        id: 'repo-1',
        repository: true,
        indexing: { status: 'failed', reason: 'INVALID_FILE' },
      };
      // A roadmap-only list with no unit resolved has neither a Courses section nor a unit id.
      const fixture = mountWith([repository], { roadmapOnly: true });
      expect(fixture.componentInstance.unit()).toBeUndefined();
      const link = noticesOf(fixture)[0]?.querySelector('a');

      const href = new URL(link?.getAttribute('href') ?? '', 'http://host');
      expect(href.searchParams.get('returnUrl')).toBe('/courses/cohort-1/general');
    });

    it('links a failed repository of a roadmap-only unit to the course-wide selection', () => {
      const repository: SectionResource = {
        ...FILE,
        id: 'repo-1',
        repository: true,
        indexing: { status: 'failed', reason: 'QUALITY_CHECK_FAILED' },
      };
      const fixture = mountWith([repository], { courseSectionId: 'section-9', roadmapOnly: true });
      const link = noticesOf(fixture)[0]?.querySelector('a');

      const href = new URL(link?.getAttribute('href') ?? '', 'http://host');
      expect(href.pathname).toBe('/courses/cohort-1/general/repository');
      expect(href.searchParams.get('contentId')).toBe('repo-1');
    });

    it('gives no selection link to a failed file', () => {
      const fixture = mountWith([
        { ...FILE, indexing: { status: 'failed', reason: 'INVALID_FILE' } },
      ]);
      expect(noticesOf(fixture)[0]?.querySelector('a')).toBeNull();
    });

    it('hands the reason to the edit wizard, so the replacement fixes it', () => {
      const failed: SectionResource = {
        ...FILE,
        indexing: { status: 'failed', reason: 'INVALID_FILE' },
      };
      const component = mountWith([failed]).componentInstance;
      const row = component.rows().find(item => item.resource?.id === FILE.id);
      if (!row) throw new Error('no row for the file');
      component.edit(row);

      const target = TestBed.inject(ResourceWizardHandoffService).take()?.edit;
      expect(target?.indexingNotice).toEqual(component.indexingNotices().get(FILE.id)?.notice);
      expect(target?.indexingNotice).toBeTruthy();
    });

    it('opens the edit wizard without a notice while the material is being prepared', () => {
      const component = mountWith([
        { ...FILE, indexing: { status: 'pending', reason: null } },
      ]).componentInstance;
      const row = component.rows().find(item => item.resource?.id === FILE.id);
      if (!row) throw new Error('no row for the file');
      component.edit(row);

      expect(TestBed.inject(ResourceWizardHandoffService).take()?.edit?.indexingNotice).toBeNull();
    });
  });

  describe('start and end of the unit (HU-64)', () => {
    /** A unit of the seed, which brings neither a start nor an end. */
    function rootUnit(): { fixture: Fixture; section: Section } {
      return unitWhere(s => !s.parentSectionId && s.activities.some(isEditableActivity));
    }

    function host(fixture: Fixture): HTMLElement {
      return fixture.nativeElement as HTMLElement;
    }

    /** The card of the start or end; the end card carries its own accent class. */
    function card(fixture: Fixture, boundary: 'start' | 'end'): HTMLElement | null {
      const cards = Array.from(
        host(fixture).querySelectorAll<HTMLElement>('app-boundary-node-card'),
      );
      return (
        cards.find(c => !!c.querySelector('.boundary-card-end') === (boundary === 'end')) ?? null
      );
    }

    function restoreButton(fixture: Fixture): HTMLButtonElement | null {
      return host(fixture).querySelector('.boundary-restore button');
    }

    async function settle(fixture: Fixture): Promise<void> {
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
    }

    /** Gives the unit its start and end, the way a unit created by the backend comes. */
    async function withBoundaries(): Promise<{ fixture: Fixture; section: Section }> {
      const { fixture, section } = rootUnit();
      store().restoreBoundaries(section.id);
      await settle(fixture);
      return { fixture, section };
    }

    it('offers to restore both while the unit has neither, and focuses the restored start', async () => {
      const { fixture, section } = rootUnit();

      expect(card(fixture, 'start')).toBeNull();
      expect(restoreButton(fixture)?.textContent).toContain('Restaurar inicio y fin');

      restoreButton(fixture)!.click();
      await settle(fixture);

      expect(card(fixture, 'start')).not.toBeNull();
      expect(card(fixture, 'end')).not.toBeNull();
      expect(restoreButton(fixture)).toBeNull();
      expect(
        store()
          .sectionById(section.id)
          ?.activities.filter(a => a.boundary),
      ).toHaveLength(2);
      expect(document.activeElement).toBe(
        card(fixture, 'start')!.querySelector('.boundary-edit button'),
      );
    });

    it('draws the start before the node list and the end after it', async () => {
      const { fixture } = await withBoundaries();
      const list = host(fixture).querySelector('.node-list')!;

      expect(
        card(fixture, 'start')!.compareDocumentPosition(list) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
      expect(
        card(fixture, 'end')!.compareDocumentPosition(list) & Node.DOCUMENT_POSITION_PRECEDING,
      ).toBeTruthy();
    });

    it('deletes the start after the confirmation and moves the focus to «Restaurar inicio»', async () => {
      const { fixture, section } = await withBoundaries();

      card(fixture, 'start')!.querySelector<HTMLButtonElement>('.boundary-remove button')!.click();
      fixture.detectChanges();
      const confirm = Array.from(
        document.querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'),
      ).find(button => button.textContent?.trim() === 'Borrar');
      confirm!.click();
      await settle(fixture);

      expect(card(fixture, 'start')).toBeNull();
      expect(card(fixture, 'end')).not.toBeNull();
      expect(
        store()
          .sectionById(section.id)
          ?.activities.some(a => a.boundary === 'start'),
      ).toBe(false);
      expect(restoreButton(fixture)?.textContent).toContain('Restaurar inicio');
      expect(document.activeElement).toBe(restoreButton(fixture));
    });

    it('offers «Restaurar fin» after the list when only the end is missing, and focuses the end', async () => {
      const { fixture, section } = await withBoundaries();
      const end = store()
        .sectionById(section.id)!
        .activities.find(a => a.boundary === 'end')!;
      store().removeActivity(section.id, end.id);
      await settle(fixture);

      const button = restoreButton(fixture)!;
      expect(button.textContent).toContain('Restaurar fin');
      button.click();
      await settle(fixture);

      expect(document.activeElement).toBe(
        card(fixture, 'end')!.querySelector('.boundary-edit button'),
      );
    });

    it('saves the name and text of the end and closes its form', async () => {
      const { fixture, section } = await withBoundaries();
      card(fixture, 'end')!.querySelector<HTMLButtonElement>('.boundary-edit button')!.click();
      await settle(fixture);

      const name = card(fixture, 'end')!.querySelector('input')!;
      const text = card(fixture, 'end')!.querySelector('textarea')!;
      name.value = 'Cierre';
      name.dispatchEvent(new Event('input'));
      text.value = 'Nos vemos en la próxima';
      text.dispatchEvent(new Event('input'));
      card(fixture, 'end')!.querySelector('form')!.dispatchEvent(new Event('submit'));
      await settle(fixture);

      const end = store()
        .sectionById(section.id)!
        .activities.find(a => a.boundary === 'end');
      expect(end).toMatchObject({ name: 'Cierre', description: 'Nos vemos en la próxima' });
      expect(card(fixture, 'end')!.querySelector('form')).toBeNull();
      expect(card(fixture, 'end')!.textContent).toContain('Nos vemos en la próxima');
    });

    it('offers neither the cards nor the restore to whoever cannot write the roadmap', () => {
      const section = store()
        .sections()
        .find(s => !s.parentSectionId)!;
      const fixture = TestBed.createComponent(RoadmapSectionNodesComponent);
      fixture.componentRef.setInput('sectionTitle', section.name);
      fixture.componentRef.setInput('canWrite', false);
      fixture.detectChanges();

      expect(restoreButton(fixture)).toBeNull();
    });
  });
});

describe('readsResource', () => {
  const link = (id: string, url: string): SectionResource => ({
    id,
    title: id,
    kind: 'LINK',
    icon: 'link',
    detail: 'Enlace externo',
    url,
  });
  const reading = (fields: Partial<Activity>): Activity =>
    ({ id: 'n', name: 'Nodo', type: 'theory', ...fields }) as Activity;

  it('reads the content its node points at', () => {
    expect(readsResource(reading({ contentId: 'a' }), link('a', 'https://x.org'))).toBe(true);
  });

  it('does not read another content that has the same address as its own', () => {
    // Two links of one address: each node reads its own, so none is paired with the other's.
    const node = reading({ contentId: 'b', resourceUrl: 'https://x.org' });

    expect(readsResource(node, link('a', 'https://x.org'))).toBe(false);
    expect(readsResource(node, link('b', 'https://x.org'))).toBe(true);
  });

  it('still reads a link by its address when the node has no content of its own', () => {
    expect(
      readsResource(reading({ resourceUrl: 'https://x.org' }), link('a', 'https://x.org')),
    ).toBe(true);
  });

  it('is never read by a node that is not a reading', () => {
    expect(
      readsResource(reading({ type: 'quiz' as Activity['type'], contentId: 'a' }), link('a', 'u')),
    ).toBe(false);
  });
});
