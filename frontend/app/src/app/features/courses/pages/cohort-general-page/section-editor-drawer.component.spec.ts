import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { signal } from '@angular/core';
import { defer, of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { SectionsService } from '../../data-access/sections.service';
import { SectionRestrictionsService } from '../../data-access/section-restrictions.service';
import { CohortGroupsService } from '../../data-access/cohort-groups.service';
import { RoadmapStore } from '../../../roadmap/data-access/roadmap/roadmap.store';
import type { Activity } from '../../../roadmap/data-access/roadmap/roadmap.models';
import {
  DEFAULT_SECTION_SETTINGS,
  DEFAULT_SECTION_SETTINGS_RESPONSE,
  SectionResponse,
} from '../../data-access/section.models';
import { SectionSettingsEditorComponent } from '../../ui/section-settings-editor/section-settings-editor.component';
import { SectionEditorDrawerComponent } from './section-editor-drawer.component';

describe('SectionEditorDrawerComponent', () => {
  let fixture: ComponentFixture<SectionEditorDrawerComponent>;
  let component: SectionEditorDrawerComponent;

  /** The settings form inside the drawer, to type into and read from. */
  function editor(): SectionSettingsEditorComponent {
    const found = fixture.debugElement.query(By.directive(SectionSettingsEditorComponent));
    return found.componentInstance as SectionSettingsEditorComponent;
  }

  const mockSection: SectionResponse = {
    id: 'section-1',
    courseCohortId: 'cohort-1',
    title: 'Unidad 1: Introducción',
    description: 'Conceptos fundamentales',
    orderIndex: 0,
    isVisible: true,
    isActive: true,
    activeActivityCount: 0,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    settings: {
      revision: 1,
      schemaVersion: 1,
      presentation: {
        displayStyle: 'CARD',
        accentColor: '#3b82f6',
        icon: 'book',
        collapsedByDefault: false,
        collapsible: true,
        showDescription: true,
        showActivityCount: true,
      },
      content: {
        format: 'HTML',
        html: '<p>Contenido</p>',
      },
      navigation: {
        displayInCourseIndex: true,
        openMode: 'INLINE',
        permalinkEnabled: true,
      },
      studentExperience: {
        showProgress: true,
        showCompletion: true,
      },
    },
  };

  const sectionsStub = {
    getSectionSettings: vi.fn().mockReturnValue({
      value: signal(null),
      isLoading: signal(false),
      error: signal(null),
      reload: vi.fn(),
    }),
    updateSectionSettings: vi.fn(),
  };

  const restrictionsStub = {
    getRestrictions: vi.fn().mockReturnValue(of({ conditions: [] })),
    getRestrictionConfiguration: vi.fn().mockReturnValue({
      value: signal(null),
      isLoading: signal(false),
      error: signal(null),
      reload: vi.fn(),
    }),
    saveRestrictionConfiguration: vi.fn(),
    replaceRestrictions: vi.fn().mockReturnValue(of({ conditions: [] })),
  };

  const groupsStub = {
    listGroups: vi.fn().mockReturnValue({
      value: signal([]),
      hasValue: signal(true),
      isLoading: signal(false),
      error: signal(null),
      reload: vi.fn(),
    }),
    getCohortGroups: vi.fn().mockReturnValue({
      value: signal([]),
      hasValue: signal(true),
      isLoading: signal(false),
      error: signal(null),
      reload: vi.fn(),
    }),
  };

  const roadmapStoreStub = {
    courseMap: signal(null),
    unitOfCourseSection: vi.fn().mockReturnValue(undefined),
    sections: vi.fn().mockReturnValue([]),
    connections: vi.fn().mockReturnValue([]),
    updateSection: vi.fn(),
    saveUnitRules: vi.fn(),
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [SectionEditorDrawerComponent],
      providers: [
        provideSpanishI18n(),
        { provide: SectionsService, useValue: sectionsStub },
        { provide: SectionRestrictionsService, useValue: restrictionsStub },
        { provide: CohortGroupsService, useValue: groupsStub },
        { provide: RoadmapStore, useValue: roadmapStoreStub },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(SectionEditorDrawerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('section', mockSection);
    fixture.detectChanges();
  });

  it('initializes with section title and default effectiveSection', () => {
    expect(component.effectiveSection().id).toBe('section-1');
    expect(component.effectiveSection().title).toBe('Unidad 1: Introducción');
  });

  it('resolves the roadmap unit by section id even when its name differs', () => {
    const unit = { id: 'unit-1', name: 'Roadmap name', biome: 'Forest' };
    roadmapStoreStub.unitOfCourseSection.mockReturnValue(unit);
    fixture = TestBed.createComponent(SectionEditorDrawerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('section', mockSection);
    fixture.detectChanges();
    expect(component.unit()).toBe(unit);
    expect(roadmapStoreStub.unitOfCourseSection).toHaveBeenLastCalledWith(
      mockSection.title,
      mockSection.id,
    );
    roadmapStoreStub.unitOfCourseSection.mockReturnValue(undefined);
  });

  it('saves an XP-only rule as an empty AND tree with a minimum', () => {
    const unit = { id: 'unit-1', name: 'Roadmap name', biome: 'Forest' };
    roadmapStoreStub.unitOfCourseSection.mockReturnValue(unit);
    roadmapStoreStub.sections.mockReturnValue([{ ...unit, activities: [] }]);
    roadmapStoreStub.saveUnitRules = vi.fn((_id: string, _rules: unknown, done: () => void): void =>
      done(),
    );
    fixture = TestBed.createComponent(SectionEditorDrawerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('section', mockSection);
    fixture.detectChanges();
    Object.defineProperty(component, 'settingsEditor', {
      value: () => ({ collect: () => ({ ...mockSection, settings: DEFAULT_SECTION_SETTINGS }) }),
    });
    Object.assign(sectionsStub, {
      replaceSectionSettings: vi.fn().mockReturnValue(of(DEFAULT_SECTION_SETTINGS_RESPONSE)),
      invalidateListingCache: vi.fn(),
    });
    component.setRuleMinXp('200');
    component.save();
    expect(roadmapStoreStub.saveUnitRules).toHaveBeenCalledWith(
      'unit-1',
      expect.objectContaining({ rule: { op: 'AND', minXp: 200, operands: [] } }),
      expect.any(Function),
      expect.any(Function),
      { inlineError: true },
    );
    roadmapStoreStub.unitOfCourseSection.mockReturnValue(undefined);
  });

  it('renders the XP field before the prerequisite picker', () => {
    roadmapStoreStub.unitOfCourseSection.mockReturnValue({ id: 'unit-1', name: 'Unit' });
    roadmapStoreStub.sections.mockReturnValue([{ id: 'unit-1', name: 'Unit', activities: [] }]);
    fixture = TestBed.createComponent(SectionEditorDrawerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('section', mockSection);
    component.activeTab.set('rules');
    fixture.detectChanges();
    const panel = fixture.nativeElement as HTMLElement;
    const input = panel.querySelector('.xp-field');
    const picker = panel.querySelector('app-prerequisite-picker');
    if (!input || !picker) throw new Error('Expected XP input and prerequisite picker');
    expect(input.compareDocumentPosition(picker) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    roadmapStoreStub.unitOfCourseSection.mockReturnValue(undefined);
  });

  it('blocks own-section nodes and cyclic section nodes with a specific reason', () => {
    const owner = { id: 'unit-1', name: 'Unit', activities: [] as Activity[] };
    const later = { id: 'unit-2', name: 'Later', activities: [] as Activity[] };
    const depends = {
      id: 'unit-3',
      name: 'Depends',
      activities: [] as Activity[],
      prerequisiteSectionIds: ['unit-1'],
    };
    const ownNode = {
      id: 'own-node',
      name: 'Own node',
      type: 'theory' as const,
      isMandatory: true,
      positionX: 0,
      positionY: 0,
    };
    const laterNode = {
      id: 'later-node',
      name: 'Later node',
      type: 'theory' as const,
      isMandatory: true,
      positionX: 0,
      positionY: 0,
    };
    const dependsNode = {
      id: 'depends-node',
      name: 'Depends node',
      type: 'theory' as const,
      isMandatory: true,
      positionX: 0,
      positionY: 0,
    };
    owner.activities.push(ownNode);
    later.activities.push(laterNode);
    depends.activities.push(dependsNode);
    roadmapStoreStub.unitOfCourseSection.mockReturnValue(owner);
    roadmapStoreStub.sections.mockReturnValue([owner, later, depends]);
    fixture = TestBed.createComponent(SectionEditorDrawerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('section', mockSection);
    fixture.detectChanges();
    const options = component.ruleOptions().elements;
    const ownOption = options.find(option => option.id === 'own-node');
    const laterOption = options.find(option => option.id === 'later-node');
    const dependsOption = options.find(option => option.id === 'depends-node');
    expect(ownOption?.blocked).toBe(true);
    expect(ownOption?.reason).toContain('misma sección');
    expect(laterOption?.blocked).toBe(false);
    expect(dependsOption?.blocked).toBe(true);
    expect(dependsOption?.reason).toContain('ciclo');
    roadmapStoreStub.unitOfCourseSection.mockReturnValue(undefined);
  });

  it('blocks a node that depends on this section through a legacy connection', () => {
    const node = (id: string): Activity => ({
      id,
      name: id,
      type: 'theory' as const,
      isMandatory: true,
      positionX: 0,
      positionY: 0,
    });
    const owner = { id: 'unit-1', name: 'Unit', activities: [node('own-node')] };
    const later = { id: 'unit-2', name: 'Later', activities: [node('legacy-node')] };
    roadmapStoreStub.unitOfCourseSection.mockReturnValue(owner);
    roadmapStoreStub.sections.mockReturnValue([owner, later]);
    roadmapStoreStub.connections.mockReturnValue([
      { id: 'c-1', nodeOriginId: 'own-node', nodeDestinationId: 'legacy-node' },
    ]);
    fixture = TestBed.createComponent(SectionEditorDrawerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('section', mockSection);
    fixture.detectChanges();
    const legacy = component.ruleOptions().elements.find(option => option.id === 'legacy-node');
    expect(legacy?.blocked).toBe(true);
    expect(legacy?.reason).toContain('ciclo');
    roadmapStoreStub.connections.mockReturnValue([]);
    roadmapStoreStub.unitOfCourseSection.mockReturnValue(undefined);
  });

  it('blocks save when minimum XP is invalid', () => {
    roadmapStoreStub.unitOfCourseSection.mockReturnValue({ id: 'unit-1', name: 'Unit' });
    fixture = TestBed.createComponent(SectionEditorDrawerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('section', mockSection);
    const saveSettings = vi.fn();
    Object.defineProperty(component, 'settingsEditor', {
      value: () => ({ collect: saveSettings }),
    });
    component.setRuleMinXp('-1');
    component.save();
    expect(saveSettings).not.toHaveBeenCalled();
    expect(component.saveError()).toContain('número entero');
    roadmapStoreStub.unitOfCourseSection.mockReturnValue(undefined);
  });

  it('emits closed output when drawer is dismissed', () => {
    let closed = false;
    component.closed.subscribe(() => (closed = true));

    component.close();
    expect(closed).toBe(true);
  });

  it('saves the settings before the section, so renaming does not stale their revision', () => {
    const calls: string[] = [];
    Object.defineProperty(component, 'settingsEditor', {
      value: () => ({
        collect: () => ({
          title: 'Unidad renombrada',
          description: 'Conceptos fundamentales',
          isVisible: true,
          settings: DEFAULT_SECTION_SETTINGS,
        }),
      }),
    });
    Object.assign(sectionsStub, {
      // Cold, like a request: it is told only when somebody subscribes to it.
      replaceSectionSettings: vi.fn((_id: string, revision: number) =>
        defer(() => {
          calls.push(`settings@${revision}`);
          return of({ ...DEFAULT_SECTION_SETTINGS_RESPONSE, revision: revision + 1 });
        }),
      ),
      updateSection: vi.fn(() =>
        defer(() => {
          calls.push('section');
          return of(mockSection);
        }),
      ),
      invalidateListingCache: vi.fn(),
    });

    component.save();

    expect(calls).toEqual(['settings@1', 'section']);
  });

  it('puts the discard of the selection first (ghost) and the selection action after it', () => {
    roadmapStoreStub.unitOfCourseSection.mockReturnValue({
      id: 'unit-1',
      title: 'Unidad 1: Introducción',
      biome: 'Forest',
    });
    fixture = TestBed.createComponent(SectionEditorDrawerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('section', mockSection);
    component.activeTab.set('rules');
    component.selecting.set(true);
    fixture.detectChanges();

    const buttons = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
        '.rule-actions generic-button',
      ),
    );

    expect(buttons).toHaveLength(2);
    expect(buttons[0].textContent).toContain('Descartar la selección');
    expect(buttons[0].getAttribute('variant')).toBe('ghost');
    expect(buttons[1].textContent).toContain('Terminar selección');
    roadmapStoreStub.unitOfCourseSection.mockReturnValue(undefined);
  });

  it('copies the presentation to every subsection with its own revision, one after another', () => {
    const child = (id: string, revision: number): SectionResponse => ({
      ...mockSection,
      id,
      parentSectionId: 'section-1',
      settings: { ...mockSection.settings, revision },
    });
    fixture.componentRef.setInput('subsections', [child('sub-1', 4), child('sub-2', 7)]);
    const calls: string[] = [];
    const saved = vi.fn();
    component.saved.subscribe(saved);
    const patchSectionSettings = vi.fn((id: string, revision: number, _payload: unknown) =>
      defer(() => {
        calls.push(`${id}@${revision}`);
        return of({ ...DEFAULT_SECTION_SETTINGS_RESPONSE, revision: revision + 1 });
      }),
    );
    Object.assign(sectionsStub, { patchSectionSettings, invalidateListingCache: vi.fn() });
    const presentation = {
      ...DEFAULT_SECTION_SETTINGS.presentation,
      displayStyle: 'PAINTED' as const,
    };

    component.inheritPresentation(presentation);

    expect(calls).toEqual(['sub-1@4', 'sub-2@7']);
    expect(patchSectionSettings).toHaveBeenCalledWith('sub-1', 4, { presentation });
    expect(component.inheriting()).toBe(false);
    expect(component.inheritFeedback()).toEqual({
      text: 'Se aplicaron estos cambios visuales a las subsecciones anidadas.',
      error: false,
    });
    expect(saved).toHaveBeenCalledTimes(1);
  });

  it('does not copy the presentation when the section has no subsections', () => {
    const patchSectionSettings = vi.fn();
    Object.assign(sectionsStub, { patchSectionSettings });

    component.inheritPresentation(DEFAULT_SECTION_SETTINGS.presentation);

    expect(patchSectionSettings).not.toHaveBeenCalled();
  });

  it('opens on General, with Datos and Visibilidad y acceso, and keeps the rest in its own tabs', () => {
    const host = fixture.nativeElement as HTMLElement;
    const tabs = Array.from(host.querySelectorAll('[role="tab"]')).map(t => t.textContent?.trim());
    expect(tabs).toEqual(['General', 'Prerrequisitos', 'Contenido y apariencia']);
    expect(component.activeTab()).toBe('general');
    expect(
      Array.from(host.querySelectorAll('h3.group-title')).map(h => h.textContent?.trim()),
    ).toEqual(['Datos', 'Visibilidad y acceso']);
    expect(host.querySelector('.xp-field')).toBeNull();
  });

  it('goes to the tab of the problem when saving fails', () => {
    roadmapStoreStub.unitOfCourseSection.mockReturnValue({ id: 'unit-1', name: 'Unit' });
    roadmapStoreStub.sections.mockReturnValue([{ id: 'unit-1', name: 'Unit', activities: [] }]);
    fixture = TestBed.createComponent(SectionEditorDrawerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('section', mockSection);
    try {
      fixture.detectChanges();
      component.setRuleMinXp('-5');
      component.activeTab.set('content');
      component.save();
      expect(component.activeTab()).toBe('rules');
    } finally {
      roadmapStoreStub.unitOfCourseSection.mockReturnValue(undefined);
    }
  });

  it('goes to General when the name is empty', () => {
    editor().title.set('');
    component.activeTab.set('content');
    fixture.detectChanges();

    component.save();

    expect(component.activeTab()).toBe('general');
  });

  it('keeps what was typed while the person moves between tabs', () => {
    editor().title.set('Unidad nueva');
    for (const tab of ['rules', 'content', 'general'] as const) {
      component.activeTab.set(tab);
      fixture.detectChanges();
    }

    expect(editor().title()).toBe('Unidad nueva');
    expect(editor().collect()?.title).toBe('Unidad nueva');
  });

  it('gives every tab a panel with the id its tab points to', () => {
    const host = fixture.nativeElement as HTMLElement;
    for (const tab of component.tabs()) {
      const panel = host.querySelector('#section-drawer-panel-' + tab.id);
      expect(panel?.getAttribute('role')).toBe('tabpanel');
      expect(panel?.getAttribute('aria-labelledby')).toBe('section-drawer-tab-' + tab.id);
    }
  });

  it('shows group choices only when the selected roadmap has at least two groups', () => {
    groupsStub.listGroups.mockReturnValue({
      value: signal([
        { id: 'group-1', name: 'Group one' },
        { id: 'group-2', name: 'Group two' },
      ]),
      hasValue: signal(true),
      isLoading: signal(false),
      error: signal(null),
      reload: vi.fn(),
    });
    fixture = TestBed.createComponent(SectionEditorDrawerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('section', mockSection);
    fixture.componentRef.setInput('roadmapGroupIds', ['group-1']);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('.group-selection')).toBeNull();

    fixture.componentRef.setInput('roadmapGroupIds', ['group-1', 'group-2']);
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.group-selection generic-checkbox'),
    ).toHaveLength(2);
  });

  it('saves one GROUP restriction for each checked group', () => {
    fixture.componentRef.setInput('roadmapGroupIds', ['group-1', 'group-2']);
    Object.defineProperty(component, 'settingsEditor', {
      value: () => ({ collect: () => ({ ...mockSection, settings: DEFAULT_SECTION_SETTINGS }) }),
    });
    Object.assign(sectionsStub, {
      replaceSectionSettings: vi.fn().mockReturnValue(of(DEFAULT_SECTION_SETTINGS_RESPONSE)),
      invalidateListingCache: vi.fn(),
    });
    component.setSelectedGroup('group-1', true);
    component.setSelectedGroup('group-2', true);

    component.save();

    expect(restrictionsStub.replaceRestrictions).toHaveBeenLastCalledWith(
      'section-1',
      expect.objectContaining({
        conditions: [
          { type: 'GROUP', cohortGroupId: 'group-1' },
          { type: 'GROUP', cohortGroupId: 'group-2' },
        ],
      }),
    );
  });

  it('keeps persisted GROUP restrictions outside the roadmap when saving', () => {
    restrictionsStub.getRestrictions.mockReturnValue(
      of({
        operator: 'ALL',
        onUnmet: 'LOCKED',
        conditions: [{ type: 'GROUP', cohortGroupId: 'outside-group' }],
      }),
    );
    fixture = TestBed.createComponent(SectionEditorDrawerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('section', mockSection);
    fixture.componentRef.setInput('roadmapGroupIds', ['group-1', 'group-2']);
    fixture.detectChanges();
    Object.defineProperty(component, 'settingsEditor', {
      value: () => ({ collect: () => ({ ...mockSection, settings: DEFAULT_SECTION_SETTINGS }) }),
    });
    Object.assign(sectionsStub, {
      replaceSectionSettings: vi.fn().mockReturnValue(of(DEFAULT_SECTION_SETTINGS_RESPONSE)),
      invalidateListingCache: vi.fn(),
    });
    component.setSelectedGroup('group-1', true);

    component.save();

    expect(restrictionsStub.replaceRestrictions).toHaveBeenLastCalledWith(
      'section-1',
      expect.objectContaining({
        conditions: [
          { type: 'GROUP', cohortGroupId: 'outside-group' },
          { type: 'GROUP', cohortGroupId: 'group-1' },
        ],
      }),
    );
    restrictionsStub.getRestrictions.mockReturnValue(of({ conditions: [] }));
  });

  it('lists every roadmap group next to outside groups when none is checked', () => {
    restrictionsStub.getRestrictions.mockReturnValue(
      of({
        operator: 'ALL',
        onUnmet: 'LOCKED',
        conditions: [{ type: 'GROUP', cohortGroupId: 'outside-group' }],
      }),
    );
    fixture = TestBed.createComponent(SectionEditorDrawerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('section', mockSection);
    fixture.componentRef.setInput('roadmapGroupIds', ['group-1', 'group-2']);
    fixture.detectChanges();
    Object.defineProperty(component, 'settingsEditor', {
      value: () => ({ collect: () => ({ ...mockSection, settings: DEFAULT_SECTION_SETTINGS }) }),
    });
    Object.assign(sectionsStub, {
      replaceSectionSettings: vi.fn().mockReturnValue(of(DEFAULT_SECTION_SETTINGS_RESPONSE)),
      invalidateListingCache: vi.fn(),
    });
    component.setVisibleFrom('2026-11-10T10:00');

    component.save();

    expect(restrictionsStub.replaceRestrictions).toHaveBeenLastCalledWith(
      'section-1',
      expect.objectContaining({
        conditions: [
          { type: 'GROUP', cohortGroupId: 'outside-group' },
          { type: 'GROUP', cohortGroupId: 'group-1' },
          { type: 'GROUP', cohortGroupId: 'group-2' },
          expect.objectContaining({ type: 'DATE' }),
        ],
      }),
    );
    restrictionsStub.getRestrictions.mockReturnValue(of({ conditions: [] }));
  });
});
