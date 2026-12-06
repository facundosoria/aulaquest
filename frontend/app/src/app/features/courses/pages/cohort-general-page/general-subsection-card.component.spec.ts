import { HttpResourceRef } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { vi } from 'vitest';

import { GenericDropdown, GenericMenuItem } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseContent } from '../../data-access/course-content.models';
import { CourseContentService } from '../../data-access/course-content.service';
import {
  DEFAULT_SECTION_SETTINGS_RESPONSE,
  SectionResponse,
} from '../../data-access/section.models';
import { provideRoadmapEditorTesting } from '../../../roadmap/embeds/roadmap-editor.testing';
import { GeneralSubsectionCardComponent } from './general-subsection-card.component';
import { SectionResourcesContainerComponent } from './section-resources-container.component';
import { SectionCardAction } from './general-section-card.component';

const SUBSECTION_L2: SectionResponse = {
  id: 'sub-2',
  courseCohortId: 'cohort-200',
  parentSectionId: 'root-1',
  title: 'Subsección Nivel 2',
  description: 'Contenido L2',
  orderIndex: 0,
  isVisible: true,
  isActive: true,
  activeActivityCount: 1,
  settings: DEFAULT_SECTION_SETTINGS_RESPONSE,
  createdAt: '2026-01-01T00:00:00Z',
  updatedAt: '2026-01-01T00:00:00Z',
};

const SUBSECTION_L3: SectionResponse = {
  ...SUBSECTION_L2,
  id: 'sub-3',
  parentSectionId: 'sub-2',
  title: 'Subsección Nivel 3',
  description: 'Contenido L3',
};

describe('GeneralSubsectionCardComponent', () => {
  let fixture: ComponentFixture<GeneralSubsectionCardComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (selector: string): string => host().querySelector(selector)?.textContent ?? '';

  beforeEach(() => {
    const contentsResource = {
      value: signal<CourseContent[] | undefined>([]),
      isLoading: () => false,
      error: () => undefined,
      reload: vi.fn<() => void>(),
    } as unknown as HttpResourceRef<CourseContent[] | undefined>;

    TestBed.configureTestingModule({
      imports: [GeneralSubsectionCardComponent],
      providers: [
        provideSpanishI18n(),
        provideRoadmapEditorTesting(),
        {
          provide: CourseContentService,
          useValue: {
            listContents: (): HttpResourceRef<CourseContent[] | undefined> => contentsResource,
          },
        },
      ],
    });

    fixture = TestBed.createComponent(GeneralSubsectionCardComponent);
    fixture.componentRef.setInput('subsection', SUBSECTION_L2);
    fixture.componentRef.setInput('depth', 2);
  });

  it('renders subsection title and description', () => {
    fixture.detectChanges();

    expect(text('generic-disclosure .title-text')).toContain('Subsección Nivel 2');
    expect(text('.subsection-desc')).toContain('Contenido L2');
  });

  it('allows adding a child subsection when depth is less than 5', () => {
    fixture.componentRef.setInput('canWrite', true);
    fixture.componentRef.setInput('depth', 2);
    fixture.detectChanges();

    expect(fixture.componentInstance.canAddSubsection()).toBe(true);

    const items = fixture.componentInstance.contentActionItems(true);
    expect(items.some(i => i.id === 'add-subsection')).toBe(true);
  });

  it('disallows adding child subsections when depth reaches 5', () => {
    fixture.componentRef.setInput('canWrite', true);
    fixture.componentRef.setInput('depth', 5);
    fixture.detectChanges();

    expect(fixture.componentInstance.canAddSubsection()).toBe(false);

    const items = fixture.componentInstance.contentActionItems(false);
    expect(items.some(i => i.id === 'add-subsection')).toBe(false);
  });

  it('offers the challenge entry and, when allowed, a child subsection', () => {
    const component = fixture.componentInstance;

    expect(component.contentActionItems(true).map(item => item.id)).toEqual([
      'add-resource',
      'add-repository',
      'add-challenge',
      'add-subsection',
    ]);
    expect(component.contentActionItems(false)).toEqual([
      { id: 'add-resource', label: 'Recurso' },
      { id: 'add-repository', label: 'Repositorio de GitHub' },
      { id: 'add-challenge', label: 'Desafío' },
    ]);
  });

  it('opens the subsection first when its unit rules are asked for while it is collapsed', async () => {
    const openUnitRules = vi
      .spyOn(SectionResourcesContainerComponent.prototype, 'openUnitRules')
      .mockImplementation(() => undefined);
    try {
      fixture.componentInstance.expanded.set(false);
      fixture.detectChanges();
      expect(
        fixture.debugElement.query(By.directive(SectionResourcesContainerComponent)),
      ).toBeNull();

      fixture.componentInstance.onSectionAction(SUBSECTION_L2, {
        id: 'unit-rules',
        label: 'Reglas de la unidad',
      });
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(fixture.componentInstance.expanded()).toBe(true);
      expect(openUnitRules).toHaveBeenCalledTimes(1);
    } finally {
      openUnitRules.mockRestore();
    }
  });

  it('limits OWN subsection actions to its roadmap controls and hides Courses restrictions', () => {
    fixture.componentRef.setInput('roadmapOnly', true);
    fixture.componentRef.setInput('restrictions', {
      [SUBSECTION_L2.id]: ['Restricción de Courses'],
    });
    fixture.detectChanges();

    expect(
      fixture.componentInstance.sectionActionItems(SUBSECTION_L2).map(item => item.id),
    ).toEqual(['edit', 'unit-rules', 'visibility', 'delete']);
    expect(host().textContent).not.toContain('Restricción de Courses');
  });

  it('offers no challenge entry while no roadmap unit carries the subsection name', () => {
    expect(fixture.componentInstance.contentActionItems(true, false).map(item => item.id)).toEqual([
      'add-resource',
      'add-repository',
      'add-subsection',
    ]);
  });

  it('attaches a challenge from the subsection menu', () => {
    fixture.componentRef.setInput('canWrite', true);
    fixture.detectChanges();
    const emitted: SectionCardAction[] = [];
    fixture.componentInstance.action.subscribe(e => emitted.push(e));
    const resources = {
      addChallenge: vi.fn<() => void>(),
      addContent: vi.fn(() => false),
    };
    const pick = (item: GenericMenuItem): void =>
      fixture.componentInstance.onContentAction(
        SUBSECTION_L2,
        item,
        resources as unknown as Parameters<GeneralSubsectionCardComponent['onContentAction']>[2],
      );

    pick({ id: 'add-challenge', label: 'Desafío' });

    expect(resources.addChallenge).toHaveBeenCalledTimes(1);
    expect(emitted).toEqual([]);
  });

  it('recursively renders child subsections once it is expanded', () => {
    fixture.componentRef.setInput('canWrite', true);
    fixture.componentRef.setInput('subsectionsByParent', (parentId: string) =>
      parentId === 'sub-2' ? [SUBSECTION_L3] : [],
    );
    fixture.detectChanges();
    // The default settings start it collapsed, as a section: its children stay hidden until then.
    expect(host().querySelectorAll('app-general-subsection-card').length).toBe(0);

    fixture.componentInstance.toggleExpanded();
    fixture.detectChanges();

    const nestedCards = host().querySelectorAll('app-general-subsection-card');
    expect(nestedCards.length).toBe(1);
    expect(nestedCards[0].textContent).toContain('Subsección Nivel 3');
  });

  it('emits action event when an action is selected from dropdown', () => {
    fixture.componentRef.setInput('canWrite', true);
    fixture.detectChanges();

    const emitted: SectionCardAction[] = [];
    fixture.componentInstance.action.subscribe(e => emitted.push(e));

    const dropdown = fixture.debugElement.query(
      By.css('generic-disclosure generic-dropdown[disclosureactions]'),
    );
    const item: GenericMenuItem = { id: 'settings', label: 'Configuración' };
    (dropdown.componentInstance as GenericDropdown).itemSelect.emit(item);

    expect(emitted).toEqual([{ section: SUBSECTION_L2, item }]);
  });

  it('displays locked state for student when subsection is locked', () => {
    fixture.componentRef.setInput('studentView', true);
    fixture.componentRef.setInput('subsection', { ...SUBSECTION_L2, accessState: 'LOCKED' });
    fixture.componentRef.setInput(
      'blockedBy',
      new Map([['sub-2', [{ sectionId: 'root-1', title: 'Unidad 1' }]]]),
    );
    fixture.detectChanges();

    expect(text('.badge-content')).toContain('Bloqueada');
    expect(text('.locked-message')).toContain('Completá primero: Unidad 1.');
  });

  it('displays descriptive stats for subsection published resources', () => {
    fixture.componentRef.setInput('resourceCounts', new Map([[SUBSECTION_L2.id, 1]]));
    fixture.detectChanges();

    const stats = text('.subsection-stats');
    expect(stats).toContain('1 recurso');
  });

  it('applies has-accent when subsection has a custom accent color', () => {
    fixture.componentRef.setInput('subsection', {
      ...SUBSECTION_L2,
      settings: {
        ...DEFAULT_SECTION_SETTINGS_RESPONSE,
        presentation: {
          ...DEFAULT_SECTION_SETTINGS_RESPONSE.presentation,
          displayStyle: 'PAINTED',
          accentColor: '#10b981',
        },
      },
    });
    fixture.detectChanges();

    const card = host().querySelector('article.subsection-card');
    expect(card?.classList.contains('painted')).toBe(true);
    expect(card?.classList.contains('has-accent')).toBe(true);
    expect((card as HTMLElement)?.style.getPropertyValue('--section-accent')).toBe('#10b981');
  });

  it('keeps subsection literally without color when accent color is default', () => {
    fixture.componentRef.setInput('subsection', {
      ...SUBSECTION_L2,
      settings: {
        ...DEFAULT_SECTION_SETTINGS_RESPONSE,
        presentation: {
          ...DEFAULT_SECTION_SETTINGS_RESPONSE.presentation,
          displayStyle: 'PAINTED',
          accentColor: DEFAULT_SECTION_SETTINGS_RESPONSE.presentation.accentColor,
        },
      },
    });
    fixture.detectChanges();

    const card = host().querySelector('article.subsection-card');
    expect(card?.classList.contains('has-accent')).toBe(false);
    expect((card as HTMLElement)?.style.getPropertyValue('--section-accent')).toBe('');
  });
});
