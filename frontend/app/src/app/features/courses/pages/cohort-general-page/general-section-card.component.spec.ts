import { HttpResourceRef } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { vi } from 'vitest';

import {
  GenericCheckbox,
  GenericDisclosure,
  GenericDropdown,
  GenericMenuItem,
} from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseContent } from '../../data-access/course-content.models';
import { CourseContentService } from '../../data-access/course-content.service';
import {
  DEFAULT_SECTION_SETTINGS_RESPONSE,
  SectionResponse,
} from '../../data-access/section.models';
import { provideRoadmapEditorTesting } from '../../../roadmap/embeds/roadmap-editor.testing';
import { NodeDraftStorage } from '../../../roadmap/data-access/node-draft/node-draft.storage';
import { SectionResourcesContainerComponent } from './section-resources-container.component';
import { GeneralSectionCardComponent, SectionCardAction } from './general-section-card.component';

const SECTION: SectionResponse = {
  id: 'section-1',
  courseCohortId: 'cohort-200',
  title: 'Unidad 1',
  description: 'Fundamentos',
  orderIndex: 0,
  isVisible: true,
  isActive: true,
  activeActivityCount: 2,
  settings: DEFAULT_SECTION_SETTINGS_RESPONSE,
  createdAt: '2026-01-01T00:00:00Z',
  updatedAt: '2026-01-01T00:00:00Z',
};

const SUBSECTION: SectionResponse = {
  ...SECTION,
  id: 'subsection-1',
  parentSectionId: SECTION.id,
  title: 'Material teórico',
};

describe('GeneralSectionCardComponent', () => {
  let fixture: ComponentFixture<GeneralSectionCardComponent>;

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
      imports: [GeneralSectionCardComponent],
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
    fixture = TestBed.createComponent(GeneralSectionCardComponent);
    fixture.componentRef.setInput('section', SECTION);
    fixture.componentRef.setInput('position', 0);
  });

  it('shows the title, description and a two-digit position', () => {
    // The description opens the unit body, so it is only there once the unit is open.
    fixture.componentInstance.sectionExpanded.set(true);
    fixture.detectChanges();

    expect(text('generic-disclosure .title-text')).toBe('Unidad 1');
    expect(host().querySelector('generic-disclosure .title-text')).toBeTruthy();
    expect(host().querySelector('generic-disclosure .chevron')).toBeTruthy();
    expect(text('.section-description')).toContain('Fundamentos');
    expect(text('generic-disclosure .order').trim()).toBe('1');
  });

  it('draws the unit flat, without the kit card', () => {
    fixture.detectChanges();
    const card = host().querySelector('article.section-card');

    expect(card?.classList).not.toContain('tpi-card');
    expect(card?.classList).not.toContain('tpi-studs');
  });

  it('shows a student the locked unit as a kit disclosure, with what unlocks it', () => {
    fixture.componentRef.setInput('studentView', true);
    fixture.componentRef.setInput('section', { ...SECTION, accessState: 'LOCKED' });
    fixture.detectChanges();

    expect(host().querySelector('generic-disclosure')).not.toBeNull();
    expect(host().querySelector('generic-disclosure.student-section-disclosure')).not.toBeNull();
    expect(host().querySelector('article.section-card')).toBeNull();
    expect(text('generic-status-label')).toContain('Este contenido todavía no está disponible');
  });

  it('keeps long student section and subsection titles in their own text columns', () => {
    const longSectionTitle =
      'Fundamentos de arquitectura, navegación y resolución de problemas complejos';
    const longSubsectionTitle =
      'Material teórico complementario para prácticas de integración y evaluación';
    fixture.componentRef.setInput('studentView', true);
    fixture.componentRef.setInput('section', { ...SECTION, title: longSectionTitle });
    fixture.componentRef.setInput('subsections', [{ ...SUBSECTION, title: longSubsectionTitle }]);
    fixture.componentInstance.sectionExpanded.set(true);
    fixture.detectChanges();

    expect(text('.student-section-disclosure')).toContain(longSectionTitle);
    expect(text('.subsection-disclosure .title-text')).toBe(longSubsectionTitle);
  });

  it('keeps the kit title class the long-title wrap depends on (ui-kit#401)', () => {
    fixture.componentRef.setInput('studentView', true);
    fixture.detectChanges();

    // general-section-card.component.css targets `.title-text`: if the kit renames it, the long
    // title spills over again. Drop this test with the workaround once ui-kit#401 ships.
    expect(host().querySelector('generic-disclosure .title-text')).not.toBeNull();
  });

  it('says a student finished a unit, and the one they are on is in progress', () => {
    fixture.componentRef.setInput('studentView', true);
    fixture.componentRef.setInput('section', { ...SECTION, isCompleted: true });
    fixture.detectChanges();
    expect(text('generic-status-label')).toContain('Completa');

    fixture.componentRef.setInput('section', SECTION);
    fixture.detectChanges();
    expect(text('generic-status-label')).toContain('En curso');

    fixture.componentRef.setInput('notCurrentForStudent', true);
    fixture.detectChanges();
    expect(host().querySelector('generic-status-label')).toBeNull();
  });

  it('keeps the numeric treatment without changing disclosure semantics', () => {
    fixture.detectChanges();

    expect(host().querySelector('generic-disclosure .order.tpi-num')).toBeTruthy();
  });

  it('shows the visibility of the section and its subsections by default', () => {
    fixture.componentRef.setInput('subsections', [{ ...SUBSECTION, isVisible: false }]);
    fixture.componentInstance.sectionExpanded.set(true);
    fixture.detectChanges();

    expect(text('generic-disclosure generic-badge')).toContain('Visible');
    expect(text('.subsection-disclosure generic-badge')).toContain('Oculta');
  });

  it('hides the visibility of the section and its subsections in the student view', () => {
    fixture.componentRef.setInput('subsections', [SUBSECTION]);
    fixture.componentRef.setInput('studentView', true);
    fixture.componentInstance.sectionExpanded.set(true);
    fixture.detectChanges();

    expect(host().querySelector('generic-disclosure generic-badge')).toBeNull();
    expect(
      host().querySelector('.subsection-disclosure generic-badge[disclosurebadges]'),
    ).toBeNull();
    expect(text('.subsection-card')).toContain('Material teórico');
  });

  it('keeps the out-of-index badge in the student view', () => {
    fixture.componentRef.setInput('section', {
      ...SECTION,
      settings: {
        ...SECTION.settings,
        navigation: { ...SECTION.settings.navigation, displayInCourseIndex: false },
      },
    });
    fixture.componentRef.setInput('studentView', true);
    fixture.detectChanges();

    expect(host().querySelectorAll('generic-disclosure generic-badge').length).toBe(1);
  });

  it('hides the write menus for a read-only role', () => {
    fixture.componentRef.setInput('subsections', [SUBSECTION]);
    fixture.detectChanges();

    expect(host().querySelector('.section-menu-slot')).toBeNull();
    expect(host().querySelector('.content-actions')).toBeNull();
  });

  it('edits the roadmap nodes of the section for whoever can write the course', () => {
    fixture.componentRef.setInput('canWrite', true);
    fixture.componentInstance.sectionExpanded.set(true);
    fixture.detectChanges();

    expect(host().querySelector('app-roadmap-section-nodes')).not.toBeNull();
    expect(text('app-roadmap-section-nodes .nodes-heading')).toContain('Nodos');
  });

  it('opens the challenge entry of the section from «Añadir contenido», without leaving the page', () => {
    fixture.componentRef.setInput('canWrite', true);
    fixture.detectChanges();
    const emitted: SectionCardAction[] = [];
    fixture.componentInstance.action.subscribe(action => emitted.push(action));
    const resources = {
      addChallenge: vi.fn<() => void>(),
      addContent: vi.fn(() => false),
    };
    const pick = (item: GenericMenuItem): void =>
      fixture.componentInstance.onContentAction(
        SECTION,
        item,
        resources as unknown as Parameters<GeneralSectionCardComponent['onContentAction']>[2],
      );

    pick({ id: 'add-challenge', label: 'Desafío' });
    pick({ id: 'add-resource', label: 'Recurso' });

    expect(resources.addChallenge).toHaveBeenCalledTimes(1);
    expect(emitted.map(action => action.item.id)).toEqual(['add-resource']);
  });

  it('opens the node dialog on a new reading from «Recurso» when the section is a roadmap unit', () => {
    fixture.componentRef.setInput('canWrite', true);
    fixture.detectChanges();
    const emitted: SectionCardAction[] = [];
    fixture.componentInstance.action.subscribe(action => emitted.push(action));
    const resources = { addChallenge: vi.fn<() => void>(), addContent: vi.fn(() => true) };

    fixture.componentInstance.onContentAction(
      SECTION,
      { id: 'add-resource', label: 'Recurso' },
      resources as unknown as Parameters<GeneralSectionCardComponent['onContentAction']>[2],
    );

    expect(resources.addContent).toHaveBeenCalledTimes(1);
    expect(emitted).toEqual([]);
  });

  it('keeps the native drag of a node row away from the cdkDrag of the section card', () => {
    // cdkDrag cancels every native dragstart that reaches the card: the node rows would not move.
    fixture.componentRef.setInput('canWrite', true);
    fixture.componentInstance.sectionExpanded.set(true);
    fixture.detectChanges();
    const reachedCard = vi.fn<() => void>();
    host().addEventListener('dragstart', reachedCard);

    host()
      .querySelector('.section-expanded')
      ?.dispatchEvent(new Event('dragstart', { bubbles: true, cancelable: true }));

    expect(reachedCard).not.toHaveBeenCalled();
  });

  it('shows no roadmap nodes to whoever cannot write the course', () => {
    fixture.componentRef.setInput('canWrite', false);
    fixture.detectChanges();

    expect(host().querySelector('app-roadmap-section-nodes')).toBeNull();
  });

  it('lets a student mark an available prerequisite as completed', () => {
    fixture.componentRef.setInput('studentView', true);
    const prerequisiteSection = {
      ...SECTION,
      isCompletionPrerequisite: true,
    } satisfies SectionResponse;
    fixture.componentRef.setInput('section', prerequisiteSection);
    fixture.componentRef.setInput('completionEligibleSectionIds', new Set([SECTION.id]));
    fixture.componentInstance.sectionExpanded.set(true);
    fixture.detectChanges();

    const completion = fixture.debugElement.query(By.css('generic-checkbox'));
    expect(completion.componentInstance as GenericCheckbox).toBeTruthy();
    expect(text('generic-checkbox')).toContain('Marcar como completada');

    const requested: SectionResponse[] = [];
    fixture.componentInstance.completionRequested.subscribe(section => requested.push(section));
    host().querySelector<HTMLInputElement>('generic-checkbox input')?.click();

    expect(requested).toEqual([prerequisiteSection]);
  });

  it('does not show a completion control for an available section without dependents', () => {
    fixture.componentRef.setInput('studentView', true);
    fixture.detectChanges();

    expect(host().querySelector('generic-checkbox')).toBeNull();
  });

  it('does not show a completion control for a locked student section', () => {
    fixture.componentRef.setInput('studentView', true);
    fixture.componentRef.setInput('section', { ...SECTION, accessState: 'LOCKED' });
    fixture.detectChanges();

    expect(host().querySelector('generic-checkbox')).toBeNull();
    expect(text('generic-status-label')).toContain('Este contenido todavía no está disponible');
  });

  it('shows a locked subsection without loading its completion control', () => {
    fixture.componentRef.setInput('studentView', true);
    fixture.componentRef.setInput('subsections', [
      {
        ...SUBSECTION,
        accessState: 'LOCKED',
        isCompleted: false,
        blockedBy: [{ sectionId: SECTION.id, title: 'Unidad 1' }],
      },
    ]);
    fixture.componentInstance.sectionExpanded.set(true);
    fixture.detectChanges();

    expect(text('.subsection-card')).toContain('Bloqueada');
    expect(text('.subsection-card')).toContain('Completá primero: Unidad 1.');
    expect(host().querySelector('.subsection-card generic-checkbox')).toBeNull();
  });

  it('lists a subsection under its parent with its own menu and no third nesting level', () => {
    fixture.componentRef.setInput('canWrite', true);
    fixture.componentRef.setInput('subsections', [SUBSECTION]);
    fixture.componentInstance.sectionExpanded.set(true);
    fixture.detectChanges();

    expect(text('.subsection-card')).toContain('Material teórico');
    const component = fixture.componentInstance;
    expect(component.contentActionItems(false)).toEqual([
      { id: 'add-resource', label: 'Recurso' },
      { id: 'add-repository', label: 'Repositorio de GitHub' },
      { id: 'add-challenge', label: 'Desafío' },
    ]);
    expect(component.contentActionItems(true).map(item => item.id)).toEqual([
      'add-resource',
      'add-repository',
      'add-challenge',
      'add-subsection',
    ]);
  });

  it('offers view, settings, visibility and delete for each section', () => {
    const items = fixture.componentInstance.sectionActionItems(SECTION);

    expect(items.map(item => item.id)).toEqual(['view', 'settings', 'visibility', 'delete']);
    expect(items.find(item => item.id === 'visibility')?.label).toBe('Ocultar');
    expect(
      fixture.componentInstance
        .sectionActionItems({ ...SECTION, isVisible: false })
        .find(item => item.id === 'visibility')?.label,
    ).toBe('Mostrar');
  });

  it('applies bulk expansion changes while preserving individual disclosure behavior', () => {
    fixture.componentRef.setInput('bulkExpanded', true);
    fixture.detectChanges();
    expect(fixture.componentInstance.sectionExpanded()).toBe(true);

    fixture.componentRef.setInput('bulkExpanded', false);
    fixture.detectChanges();
    expect(fixture.componentInstance.sectionExpanded()).toBe(false);
  });

  it('disables the menu entries only of the section that is being modified', () => {
    fixture.componentRef.setInput('mutatingId', SECTION.id);
    const component = fixture.componentInstance;

    expect(component.sectionActionItems(SECTION).every(item => item.disabled)).toBe(true);
    expect(component.sectionActionItems(SUBSECTION).some(item => item.disabled)).toBe(false);
  });

  it('shows the access restrictions of the section and of its subsections', () => {
    fixture.componentRef.setInput('subsections', [SUBSECTION]);
    fixture.componentRef.setInput('restrictions', {
      [SECTION.id]: ['Bloqueada hasta el 01/11/2026.'],
      [SUBSECTION.id]: ['Bloqueada para quienes no pertenezcan al grupo 2W2.'],
    });
    fixture.componentInstance.sectionExpanded.set(true);
    fixture.detectChanges();

    const blocks = host().querySelectorAll('.section-restrictions');
    expect(blocks.length).toBe(2);
    expect(blocks[0].textContent).toContain('01/11/2026');
    expect(blocks[1].textContent).toContain('grupo 2W2');
  });

  it('shows no restriction block when the section has none', () => {
    fixture.detectChanges();

    expect(host().querySelector('.section-restrictions')).toBeNull();
  });

  it('does not render obsolete section-meta captions', () => {
    fixture.detectChanges();

    expect(host().querySelector('.section-meta')).toBeNull();
  });

  it('renders section HTML content as markup regardless of API format casing', () => {
    fixture.componentRef.setInput('section', {
      ...SECTION,
      settings: {
        ...SECTION.settings,
        content: {
          ...SECTION.settings.content,
          format: 'html' as unknown as 'HTML',
          html: '<p>Texto destacado</p><ul><li>Primer punto</li></ul>',
        },
      },
    });
    fixture.componentInstance.sectionExpanded.set(true);
    fixture.detectChanges();

    expect(host().querySelector('.section-content p')?.textContent).toBe('Texto destacado');
    expect(host().querySelector('.section-content ul li')?.textContent).toBe('Primer punto');
    expect(host().querySelector('.section-content')?.textContent).not.toContain('<p>');
  });

  it('renders sanitized MARKDOWN format in the expanded section body', () => {
    fixture.componentRef.setInput('section', {
      ...SECTION,
      settings: {
        ...SECTION.settings,
        content: {
          ...SECTION.settings.content,
          format: 'MARKDOWN',
          html: '### Subtítulo\nTexto con **negrita**\n<script>alert("malicioso")</script>',
        },
      },
    });
    fixture.componentInstance.sectionExpanded.set(true);
    fixture.detectChanges();

    expect(host().querySelector('.section-markdown')).not.toBeNull();
    expect(host().querySelector('.section-markdown script')).toBeNull();
    expect(host().textContent).toContain('Subtítulo');
    expect(host().textContent).toContain('Texto con negrita');
    expect(host().querySelector('strong')?.textContent).toBe('negrita');
  });

  it('places a # of the Markdown body one level under the section title', () => {
    fixture.componentRef.setInput('section', {
      ...SECTION,
      settings: {
        ...SECTION.settings,
        content: { ...SECTION.settings.content, format: 'MARKDOWN', html: '# Tema' },
      },
    });
    fixture.componentInstance.sectionExpanded.set(true);
    fixture.detectChanges();

    expect(host().querySelector('.section-markdown h4')?.textContent).toBe('Tema');
    expect(host().querySelector('.section-markdown h3')).toBeNull();
  });

  it('renders PLAIN_TEXT format as plain text', () => {
    fixture.componentRef.setInput('section', {
      ...SECTION,
      settings: {
        ...SECTION.settings,
        content: {
          ...SECTION.settings.content,
          format: 'PLAIN_TEXT',
          html: 'Texto plano sin procesar: **no negrita**',
        },
      },
    });
    fixture.componentInstance.sectionExpanded.set(true);
    fixture.detectChanges();

    expect(host().querySelector('.section-content.plain-text')?.textContent).toContain(
      'Texto plano sin procesar: **no negrita**',
    );
    expect(host().querySelector('.section-markdown')).toBeNull();
    expect(host().querySelector('strong')).toBeNull();
  });

  it('emits the picked entry together with the section it belongs to', () => {
    fixture.componentRef.setInput('canWrite', true);
    fixture.componentRef.setInput('subsections', [SUBSECTION]);
    fixture.componentInstance.sectionExpanded.set(true);
    fixture.detectChanges();
    const emitted: SectionCardAction[] = [];
    fixture.componentInstance.action.subscribe(event => emitted.push(event));
    const item: GenericMenuItem = { id: 'settings', label: 'Editar' };

    const pick = (selector: string): void => {
      const menu = fixture.debugElement.query(By.css(selector));
      (menu.componentInstance as GenericDropdown).itemSelect.emit(item);
    };
    pick('generic-disclosure .section-header-actions generic-dropdown');
    pick('.subsection-disclosure generic-dropdown[disclosureactions]');

    expect(emitted).toEqual([
      { section: SECTION, item },
      { section: SUBSECTION, item },
    ]);
  });

  it('starts collapsed by default when entering a course', () => {
    fixture.detectChanges();
    expect(fixture.componentInstance.sectionExpanded()).toBe(false);
    const disclosure = fixture.debugElement.query(By.directive(GenericDisclosure))
      .componentInstance as GenericDisclosure;
    expect(disclosure.open()).toBe(false);
  });

  it('opens a unit of its own roadmap that waits for a node draft, so the node dialog comes back', () => {
    TestBed.inject(NodeDraftStorage).save({
      unitId: SECTION.id,
      courseSectionId: '',
      intent: 'challenge',
      knownIds: [],
      savedAt: Date.now(),
      form: {
        heading: 'roadmapNodes.newChallengeHeading',
        title: 'Bucles',
        description: '',
        url: '',
        isMandatory: true,
        nodeType: 'theoretical-challenge',
      },
    });
    fixture = TestBed.createComponent(GeneralSectionCardComponent);
    fixture.componentRef.setInput('section', SECTION);
    fixture.componentRef.setInput('position', 0);
    fixture.componentRef.setInput('roadmapOnly', true);
    fixture.detectChanges();

    expect(fixture.componentInstance.sectionExpanded()).toBe(true);
    TestBed.inject(NodeDraftStorage).clear();
  });

  it('preserves user collapsed state when section input is updated', () => {
    fixture.detectChanges();
    fixture.componentInstance.setSectionExpanded({
      currentTarget: { open: true },
    } as unknown as Event);
    fixture.detectChanges();

    expect(fixture.componentInstance.sectionExpanded()).toBe(true);

    // Simulate backend reload with a new object reference after reordering
    fixture.componentRef.setInput('section', { ...SECTION, orderIndex: 3 });
    fixture.detectChanges();

    expect(fixture.componentInstance.sectionExpanded()).toBe(true);
  });

  it('expands or collapses when bulkExpanded input changes', () => {
    fixture.detectChanges();
    expect(fixture.componentInstance.sectionExpanded()).toBe(false);

    fixture.componentRef.setInput('bulkExpanded', true);
    fixture.detectChanges();
    expect(fixture.componentInstance.sectionExpanded()).toBe(true);

    fixture.componentRef.setInput('bulkExpanded', false);
    fixture.detectChanges();
    expect(fixture.componentInstance.sectionExpanded()).toBe(false);
  });

  it('hides description when showDescription is false but keeps section content when expanded', () => {
    fixture.componentRef.setInput('section', {
      ...SECTION,
      settings: {
        ...DEFAULT_SECTION_SETTINGS_RESPONSE,
        content: {
          ...DEFAULT_SECTION_SETTINGS_RESPONSE.content,
          html: '<p>Cuerpo de la sección</p>',
        },
        presentation: {
          ...DEFAULT_SECTION_SETTINGS_RESPONSE.presentation,
          showDescription: false,
        },
      },
    });
    fixture.detectChanges();
    expect(host().querySelector('app-rich-content.section-description')).toBeNull();

    fixture.componentInstance.sectionExpanded.set(true);
    fixture.detectChanges();
    expect(host().querySelector('.section-content')).not.toBeNull();
  });

  it('does not duplicate description as section content when content is empty or matches description', () => {
    fixture.componentRef.setInput('section', {
      ...SECTION,
      description: 'HOLAAA',
      settings: {
        ...DEFAULT_SECTION_SETTINGS_RESPONSE,
        content: {
          ...DEFAULT_SECTION_SETTINGS_RESPONSE.content,
          html: '',
        },
      },
    });
    fixture.detectChanges();
    fixture.componentInstance.sectionExpanded.set(true);
    fixture.detectChanges();

    expect(host().querySelector('app-rich-content.section-description')).not.toBeNull();
    expect(host().querySelector('.section-content')).toBeNull();
  });

  for (const [displayStyle, cssClass] of [
    ['BANNER', 'banner'],
    ['PAINTED', 'painted'],
    ['COMPACT', 'compact'],
  ] as const) {
    it(`marks the card of the ${displayStyle} display style with the ${cssClass} class`, () => {
      fixture.componentRef.setInput('section', {
        ...SECTION,
        settings: {
          ...DEFAULT_SECTION_SETTINGS_RESPONSE,
          presentation: { ...DEFAULT_SECTION_SETTINGS_RESPONSE.presentation, displayStyle },
        },
      });
      fixture.detectChanges();

      const card = host().querySelector('article.section-card');
      expect(card?.classList.contains(cssClass)).toBe(true);
      for (const other of ['banner', 'painted', 'compact'].filter(name => name !== cssClass)) {
        expect(card?.classList.contains(other)).toBe(false);
      }
    });
  }

  it('applies presentation display styles and accent color in studentView', () => {
    fixture.componentRef.setInput('studentView', true);
    fixture.componentRef.setInput('section', {
      ...SECTION,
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

    const studentCard = host().querySelector('.student-section');
    expect(studentCard?.classList.contains('painted')).toBe(true);
    expect(studentCard?.classList.contains('has-accent')).toBe(true);
    expect((studentCard as HTMLElement)?.style.getPropertyValue('--section-accent')).toBe(
      '#10b981',
    );
  });

  it('keeps section literally without color when accent color is default', () => {
    fixture.componentRef.setInput('studentView', true);
    fixture.componentRef.setInput('section', {
      ...SECTION,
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

    const studentCard = host().querySelector('.student-section');
    expect(studentCard?.classList.contains('has-accent')).toBe(false);
    expect((studentCard as HTMLElement)?.style.getPropertyValue('--section-accent')).toBe('');
  });

  it('hides stats when showActivityCount is false', () => {
    fixture.componentRef.setInput('section', {
      ...SECTION,
      settings: {
        ...DEFAULT_SECTION_SETTINGS_RESPONSE,
        presentation: {
          ...DEFAULT_SECTION_SETTINGS_RESPONSE.presentation,
          showActivityCount: false,
        },
      },
    });
    fixture.detectChanges();
    expect(host().querySelector('.section-stats')).toBeNull();
  });

  it('keeps section always expanded when collapsible is false', () => {
    fixture.componentRef.setInput('section', {
      ...SECTION,
      settings: {
        ...DEFAULT_SECTION_SETTINGS_RESPONSE,
        presentation: {
          ...DEFAULT_SECTION_SETTINGS_RESPONSE.presentation,
          collapsible: false,
        },
      },
    });
    fixture.detectChanges();
    expect(fixture.componentInstance.sectionExpanded()).toBe(true);
    expect(host().querySelector('.section-chevron')).toBeNull();
  });

  it('keeps a non collapsible section open for a student on another section', () => {
    fixture.componentRef.setInput('studentView', true);
    fixture.componentRef.setInput('notCurrentForStudent', true);
    fixture.componentRef.setInput('section', {
      ...SECTION,
      settings: {
        ...DEFAULT_SECTION_SETTINGS_RESPONSE,
        presentation: {
          ...DEFAULT_SECTION_SETTINGS_RESPONSE.presentation,
          collapsible: false,
        },
      },
    });
    fixture.detectChanges();
    expect(fixture.componentInstance.sectionExpanded()).toBe(true);

    fixture.componentInstance.setSectionExpanded(false);

    expect(fixture.componentInstance.sectionExpanded()).toBe(true);
  });

  /** Section whose professor chose whether it starts collapsed. */
  const startingCollapsed = (collapsedByDefault: boolean): SectionResponse => ({
    ...SECTION,
    settings: {
      ...DEFAULT_SECTION_SETTINGS_RESPONSE,
      presentation: { ...DEFAULT_SECTION_SETTINGS_RESPONSE.presentation, collapsedByDefault },
    },
  });

  it('opens a section set to start open for a student on another section', () => {
    fixture.componentRef.setInput('studentView', true);
    fixture.componentRef.setInput('notCurrentForStudent', true);
    fixture.componentRef.setInput('section', startingCollapsed(false));
    fixture.detectChanges();

    expect(fixture.componentInstance.sectionExpanded()).toBe(true);
  });

  it('keeps a section set to start collapsed closed for the student on it', () => {
    fixture.componentRef.setInput('studentView', true);
    fixture.componentRef.setInput('notCurrentForStudent', false);
    fixture.componentRef.setInput('section', startingCollapsed(true));
    fixture.detectChanges();

    expect(fixture.componentInstance.sectionExpanded()).toBe(false);
  });

  it('starts each section as the professor configured it, in both views', () => {
    for (const studentView of [false, true]) {
      fixture.componentRef.setInput('studentView', studentView);
      fixture.componentRef.setInput('section', startingCollapsed(true));
      fixture.detectChanges();
      expect(fixture.componentInstance.sectionExpanded()).toBe(false);

      fixture.componentRef.setInput('section', { ...startingCollapsed(false), id: 'section-2' });
      fixture.detectChanges();
      expect(fixture.componentInstance.sectionExpanded()).toBe(true);
    }
  });

  it('prevents summary toggle when mouse was dragged', () => {
    fixture.detectChanges();
    const event = new MouseEvent('click', { cancelable: true });
    const preventDefaultSpy = vi.spyOn(event, 'preventDefault');

    // Simulate pointer down and pointer move (drag movement > 4px)
    fixture.componentInstance.onSummaryPointerDown(
      new PointerEvent('pointerdown', { clientX: 100, clientY: 100, button: 0 }),
    );
    fixture.componentInstance.onSummaryPointerMove(
      new PointerEvent('pointermove', { clientX: 110, clientY: 110 }),
    );

    fixture.componentInstance.onSummaryClick(event);
    expect(preventDefaultSpy).toHaveBeenCalled();
  });

  it('clears the pointer hold after release while retaining drag suppression through click', () => {
    fixture.detectChanges();
    const component = fixture.componentInstance;
    component.onSummaryPointerDown(
      new PointerEvent('pointerdown', { clientX: 100, clientY: 100, button: 0 }),
    );
    component.onSummaryPointerMove(new PointerEvent('pointermove', { clientX: 110, clientY: 110 }));
    component.onSummaryPointerUp();

    const event = new MouseEvent('click', { cancelable: true });
    const preventDefaultSpy = vi.spyOn(event, 'preventDefault');
    component.onSummaryClick(event);

    expect(preventDefaultSpy).toHaveBeenCalled();
  });

  it('toggles after a long press that did not move, since only the handle starts a drag', () => {
    fixture.detectChanges();
    const component = fixture.componentInstance;
    const now = vi.spyOn(Date, 'now').mockReturnValue(1_000);
    component.onSummaryPointerDown(
      new PointerEvent('pointerdown', { clientX: 100, clientY: 100, button: 0 }),
    );
    now.mockReturnValue(1_600);

    const event = new MouseEvent('click', { cancelable: true });
    const preventDefaultSpy = vi.spyOn(event, 'preventDefault');
    component.onSummaryClick(event);

    expect(preventDefaultSpy).not.toHaveBeenCalled();
    now.mockRestore();
  });

  it('prevents summary toggle when isDragging input is true', () => {
    fixture.componentRef.setInput('isDragging', true);
    fixture.detectChanges();

    const event = new MouseEvent('click', { cancelable: true });
    const preventDefaultSpy = vi.spyOn(event, 'preventDefault');

    fixture.componentInstance.onSummaryClick(event);
    expect(preventDefaultSpy).toHaveBeenCalled();
  });

  it('allows summary toggle when click was a normal quick click without drag', () => {
    fixture.detectChanges();
    const event = new MouseEvent('click', { cancelable: true });
    const preventDefaultSpy = vi.spyOn(event, 'preventDefault');

    // Pointer down and up at same location without significant time
    fixture.componentInstance.onSummaryPointerDown(
      new PointerEvent('pointerdown', { clientX: 100, clientY: 100, button: 0 }),
    );
    fixture.componentInstance.onSummaryPointerMove(
      new PointerEvent('pointermove', { clientX: 101, clientY: 101 }),
    );

    fixture.componentInstance.onSummaryClick(event);
    expect(preventDefaultSpy).not.toHaveBeenCalled();
  });

  it('displays descriptive stats for subsections and published resources', () => {
    fixture.componentRef.setInput('subsections', [SUBSECTION]);
    fixture.componentRef.setInput('resourceCounts', new Map([[SECTION.id, 2]]));
    fixture.componentRef.setInput('section', {
      ...SECTION,
      settings: {
        ...SECTION.settings,
        presentation: { ...SECTION.settings.presentation, showActivityCount: true },
      },
    });
    fixture.detectChanges();

    const stats = text('.section-stats');
    expect(stats).toContain('1 subsección');
    expect(stats).toContain('2 recursos');
  });

  it('displays multiple subsections plural correctly', () => {
    fixture.componentRef.setInput('subsections', [
      SUBSECTION,
      { ...SUBSECTION, id: 'subsection-2', title: 'Práctica' },
    ]);
    fixture.detectChanges();

    const stats = text('.section-stats');
    expect(stats).toContain('2 subsecciones');
  });

  describe('roadmapOnly mode', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('roadmapOnly', true);
      fixture.componentRef.setInput('canWrite', true);
    });

    it('shows the visibility badge and keeps drag handle for writers', () => {
      fixture.detectChanges();

      const badge = host().querySelector('generic-disclosure generic-badge');
      expect(badge).not.toBeNull();
      expect(badge?.textContent?.trim()).toBe('Visible');
      expect(host().querySelector('.drag-handle')).not.toBeNull();
      expect(host().querySelector('.drag-handle') !== null).toBe(true);
    });

    it('shows Oculta badge when section is hidden in roadmapOnly mode', () => {
      fixture.componentRef.setInput('section', { ...SECTION, isVisible: false });
      fixture.detectChanges();

      const badge = host().querySelector('generic-disclosure generic-badge');
      expect(badge).not.toBeNull();
      expect(badge?.textContent?.trim()).toBe('Oculta');
    });

    it('opens the unit rules itself instead of leaving the entry to the page', () => {
      fixture.componentInstance.sectionExpanded.set(true);
      fixture.detectChanges();
      const container = fixture.debugElement.query(
        By.directive(SectionResourcesContainerComponent),
      );
      const openUnitRules = vi
        .spyOn(container.componentInstance as SectionResourcesContainerComponent, 'openUnitRules')
        .mockImplementation(() => undefined);
      const emitted: SectionCardAction[] = [];
      fixture.componentInstance.action.subscribe(event => emitted.push(event));

      (
        fixture.debugElement.query(
          By.css('generic-disclosure .section-header-actions generic-dropdown'),
        ).componentInstance as GenericDropdown
      ).itemSelect.emit({ id: 'unit-rules', label: 'Reglas de la unidad' });

      expect(openUnitRules).toHaveBeenCalledTimes(1);
      expect(emitted).toEqual([]);
    });

    it('opens the section first when its unit rules are asked for while it is collapsed', async () => {
      const openUnitRules = vi
        .spyOn(SectionResourcesContainerComponent.prototype, 'openUnitRules')
        .mockImplementation(() => undefined);
      try {
        fixture.componentInstance.sectionExpanded.set(false);
        fixture.detectChanges();
        expect(
          fixture.debugElement.query(By.directive(SectionResourcesContainerComponent)),
        ).toBeNull();

        (
          fixture.debugElement.query(
            By.css('generic-disclosure .section-header-actions generic-dropdown'),
          ).componentInstance as GenericDropdown
        ).itemSelect.emit({ id: 'unit-rules', label: 'Reglas de la unidad' });
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(fixture.componentInstance.sectionExpanded()).toBe(true);
        expect(openUnitRules).toHaveBeenCalledTimes(1);
      } finally {
        openUnitRules.mockRestore();
      }
    });

    it('offers roadmap-owned actions without Courses-only view or settings controls', () => {
      const items = fixture.componentInstance.sectionActionItems(SECTION);
      expect(items.map(item => item.id)).toEqual(['edit', 'unit-rules', 'visibility', 'delete']);
    });

    it('offers the same content as the primary roadmap in roadmapOnly mode', () => {
      const items = fixture.componentInstance.contentActionItems(true);
      expect(items.map(item => item.id)).toEqual([
        'add-resource',
        'add-repository',
        'add-challenge',
        'add-subsection',
      ]);
      expect(items.map(item => item.label)).toEqual([
        'Recurso',
        'Repositorio de GitHub',
        'Desafío',
        'Subsección',
      ]);
      for (const item of items) {
        expect(item.label.startsWith('courses.')).toBe(false);
      }
    });

    it('disables student completion toggle in roadmapOnly mode', () => {
      fixture.componentRef.setInput('studentView', true);
      fixture.componentRef.setInput('completionEligibleSectionIds', new Set([SECTION.id]));
      expect(
        fixture.componentInstance.canToggleCompletion({
          ...SECTION,
          isCompletionPrerequisite: true,
        }),
      ).toBe(false);
    });
  });
});
