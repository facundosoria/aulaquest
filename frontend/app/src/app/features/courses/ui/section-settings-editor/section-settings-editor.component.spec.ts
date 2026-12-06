import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import {
  DEFAULT_SECTION_SETTINGS_RESPONSE,
  SectionPresentationSettings,
  SectionResponse,
} from '../../data-access/section.models';
import {
  SectionEditorValue,
  SectionSettingsEditorComponent,
} from './section-settings-editor.component';

describe('SectionSettingsEditorComponent', () => {
  let fixture: ComponentFixture<SectionSettingsEditorComponent>;

  const section: SectionResponse = {
    id: 'section-1',
    courseCohortId: 'cohort-1',
    title: 'Unidad 1',
    description: 'Descripción inicial',
    orderIndex: 0,
    isVisible: true,
    isActive: true,
    activeActivityCount: 0,
    settings: DEFAULT_SECTION_SETTINGS_RESPONSE,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [SectionSettingsEditorComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(SectionSettingsEditorComponent);
    fixture.componentRef.setInput('section', section);
    fixture.detectChanges();
  });

  it('disables copying the presentation while there are no subsections', () => {
    expect(inheritButton().disabled).toBe(true);
    fixture.componentRef.setInput('subsectionCount', 2);
    fixture.detectChanges();
    expect(inheritButton().disabled).toBe(false);
  });

  it('emits the presentation the form holds, saved or not, for the subsections', () => {
    const component = fixture.componentInstance;
    const inherited = vi.fn<(value: SectionPresentationSettings) => void>();
    component.inheritPresentation.subscribe(inherited);
    fixture.componentRef.setInput('subsectionCount', 1);
    component.setDisplayStyle('PAINTED');
    component.accentColor.set('#f97316');
    fixture.detectChanges();

    inheritButton().click();

    const emitted = inherited.mock.calls[0][0];
    expect(emitted.displayStyle).toBe('PAINTED');
    expect(emitted.accentColor).toBe('#f97316');
  });

  function inheritButton(): HTMLButtonElement {
    const host = (fixture.nativeElement as HTMLElement).querySelector(
      '.inherit-row generic-button',
    );
    const button = host?.querySelector('button');
    if (!button) throw new Error('Missing inherit button');
    return button;
  }

  it('inside a drawer groups the form as Datos and Visibilidad y acceso, with a visibility select', () => {
    fixture.componentRef.setInput('embedded', true);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    const headings = Array.from(host.querySelectorAll('h3.group-title')).map(h =>
      h.textContent?.trim(),
    );
    expect(headings).toEqual(['Datos', 'Visibilidad y acceso']);
    expect(host.textContent).toContain('Visibilidad');
    expect(host.textContent).not.toContain('Visible para estudiantes');

    fixture.componentInstance.isVisible.set(false);
    fixture.detectChanges();
    expect(fixture.componentInstance.collect()?.isVisible).toBe(false);
  });

  it('builds the content part only once it is shown, and keeps it after', () => {
    // Its own editor: the shared one was already drawn with every part.
    const own = TestBed.createComponent(SectionSettingsEditorComponent);
    own.componentRef.setInput('section', section);
    own.componentRef.setInput('embedded', true);
    own.componentRef.setInput('parts', 'general');
    own.detectChanges();
    const host = own.nativeElement as HTMLElement;
    expect(host.querySelector('generic-disclosure')).toBeNull();

    own.componentRef.setInput('parts', 'content');
    own.detectChanges();
    expect(host.querySelector('.part:not([hidden]) generic-disclosure')).not.toBeNull();

    own.componentRef.setInput('parts', 'general');
    own.detectChanges();
    expect(host.querySelectorAll('.part[hidden] generic-disclosure').length).toBeGreaterThan(0);
  });

  it('uses one id per editor for the group headings', () => {
    fixture.componentRef.setInput('embedded', true);
    fixture.detectChanges();
    const other = TestBed.createComponent(SectionSettingsEditorComponent);
    other.componentRef.setInput('section', section);
    other.componentRef.setInput('embedded', true);
    other.detectChanges();

    const ids = [fixture, other].flatMap(f =>
      Array.from((f.nativeElement as HTMLElement).querySelectorAll('h3.group-title')).map(
        h => h.id,
      ),
    );
    expect(new Set(ids).size).toBe(ids.length);
  });

  it('emits core data and the complete typed settings document', () => {
    const component = fixture.componentInstance;
    const saved = vi.fn<(value: SectionEditorValue) => void>();
    component.saved.subscribe(saved);
    component.title.set('Unidad editada');
    component.accentColor.set('#FF0000');
    component.description.set('Resumen breve');
    component.contentHtml.set('<p>Texto introductorio</p>');
    component.setDisplayStyle('BANNER');
    component.submit(new Event('submit') as SubmitEvent);

    const emitted = saved.mock.calls[0][0];
    expect(emitted.title).toBe('Unidad editada');
    expect(emitted.description).toBe('Resumen breve');
    expect(emitted.settings.schemaVersion).toBe(1);
    expect(emitted.settings.content).toEqual({
      format: 'HTML',
      html: '<p>Texto introductorio</p>',
    });
    expect(emitted.settings.presentation.accentColor).toBe('#FF0000');
    expect(emitted.settings.presentation.displayStyle).toBe('BANNER');
  });

  it('knows when the form differs from the saved section, to ask before leaving', () => {
    const component = fixture.componentInstance;
    expect(component.hasChanges()).toBe(false);

    component.title.set('Unidad editada');
    expect(component.hasChanges()).toBe(true);

    component.title.set('Unidad 1');
    expect(component.hasChanges()).toBe(false);

    component.setDisplayStyle('BANNER');
    expect(component.hasChanges()).toBe(true);
  });

  it('offers the painted display style and emits it', () => {
    const component = fixture.componentInstance;
    const saved = vi.fn<(value: SectionEditorValue) => void>();
    component.saved.subscribe(saved);

    expect(component.displayOptions().map(option => option.value)).toEqual([
      'CARD',
      'BANNER',
      'COMPACT',
      'PAINTED',
    ]);

    component.setDisplayStyle('PAINTED');
    component.submit(new Event('submit') as SubmitEvent);

    expect(saved.mock.calls[0][0].settings.presentation.displayStyle).toBe('PAINTED');
  });

  it('does not render a duplicate remove color button in the header', () => {
    const extraButton = (fixture.nativeElement as HTMLElement).querySelector(
      '.color-header generic-button',
    );
    expect(extraButton).toBeNull();
  });

  it('normalizes default accent color to empty string for the color picker', () => {
    expect(fixture.componentInstance.accentColor()).toBe('');
  });

  it('preserves custom accent color', () => {
    const component = fixture.componentInstance;
    component.accentColor.set('#f97316');
    fixture.detectChanges();
    expect(component.accentColor()).toBe('#f97316');
  });

  it('renders the hex color picker in the presentation group', () => {
    const colorPicker = (fixture.nativeElement as HTMLElement).querySelector(
      'app-cohort-color-picker',
    );
    expect(colorPicker).not.toBeNull();
  });

  it('allows picking MARKDOWN format and emits it in settings', () => {
    const component = fixture.componentInstance;
    const saved = vi.fn<(value: SectionEditorValue) => void>();
    component.saved.subscribe(saved);

    expect(component.formatOptions().map(opt => opt.value)).toEqual(['HTML', 'MARKDOWN']);

    component.setContentFormat('MARKDOWN');
    component.contentHtml.set('# Título en Markdown\n- Elemento 1');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-textarea#section-content-editor')).not.toBeNull();
    expect(host.querySelector('editor#section-content-editor')).toBeNull();

    component.submit(new Event('submit') as SubmitEvent);

    const emitted = saved.mock.calls[0][0];
    expect(emitted.settings.content).toEqual({
      format: 'MARKDOWN',
      html: '# Título en Markdown\n- Elemento 1',
    });
  });

  it('keeps PLAIN_TEXT as an option only for a section that already has it', () => {
    const plain: SectionResponse = {
      ...section,
      settings: {
        ...DEFAULT_SECTION_SETTINGS_RESPONSE,
        content: { format: 'PLAIN_TEXT', html: 'Texto sin formato' },
      },
    };
    fixture.componentRef.setInput('section', plain);
    fixture.detectChanges();
    const component = fixture.componentInstance;

    expect(component.contentFormat()).toBe('PLAIN_TEXT');
    expect(component.formatOptions().map(opt => opt.value)).toEqual([
      'HTML',
      'MARKDOWN',
      'PLAIN_TEXT',
    ]);

    const saved = vi.fn<(value: SectionEditorValue) => void>();
    component.saved.subscribe(saved);
    component.submit(new Event('submit') as SubmitEvent);
    expect(saved.mock.calls[0][0].settings.content).toEqual({
      format: 'PLAIN_TEXT',
      html: 'Texto sin formato',
    });
  });

  it('shows add content items and future options', () => {
    const component = fixture.componentInstance;

    expect(component.addContentItems().length).toBeGreaterThan(0);
    expect(component.moreItems().map(item => item.label)).toEqual([
      'Permisos',
      'Cursos',
      'Filtros',
      'Restaurar sección',
      'Plantillas de plan de aprendizaje',
      'Marcos de competencias',
      'Banco de contenidos',
    ]);
    expect(component.moreItems().every(item => item.disabled)).toBe(true);
    expect(component.editorConfig.plugins).toContain('table');
    expect(component.editorConfig.plugins).toContain('code');
    expect(component.editorConfig.plugins).not.toContain('image');
    expect(component.editorConfig.skin).toBe('oxide-dark');
    expect(component.editorConfig.content_css).toBe('dark');
    expect(component.editorConfig.content_style).toContain('background: #121316');
  });

  it('emits addContent event when an add item is picked', () => {
    const component = fixture.componentInstance;
    const emitted = vi.fn();
    component.addContent.subscribe(emitted);

    const item = component.addContentItems()[0];
    component.addContent.emit(item);

    expect(emitted).toHaveBeenCalledWith(item);
  });

  it('keeps collapsedByDefault false when collapsing is disabled', () => {
    const component = fixture.componentInstance;
    component.collapsedByDefault.set(true);

    component.setCollapsible(false);

    expect(component.collapsible()).toBe(false);
    expect(component.collapsedByDefault()).toBe(false);
  });

  it('renders a plain summary and the rich content editor', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    const groups = disclosureStates(compiled);

    expect(groups.length).toBe(4);
    expect(groups[0]).toBe(true);
    expect(compiled.textContent).toContain('Resumen');
    expect(compiled.querySelector('generic-textarea')).toBeTruthy();
    expect(compiled.querySelector('#section-content-editor')).toBeTruthy();
    expect(compiled.textContent).not.toContain('Navegación');
    expect(compiled.textContent).not.toContain('Experiencia del estudiante');
    expect(compiled.textContent).not.toContain('Vista previa de settings JSON');
    expect(compiled.querySelector('.json-preview')).toBeNull();
  });

  it('preserves hidden navigation and student experience settings when saving', () => {
    const component = fixture.componentInstance;
    const saved = vi.fn<(value: SectionEditorValue) => void>();
    component.saved.subscribe(saved);
    const navigation = {
      displayInCourseIndex: false,
      openMode: 'SEPARATE_PAGE' as const,
      permalinkEnabled: false,
    };
    const studentExperience = { showProgress: false, showCompletion: false };
    fixture.componentRef.setInput('section', {
      ...section,
      settings: {
        ...section.settings,
        navigation,
        studentExperience,
      },
    });
    fixture.detectChanges();

    component.submit(new Event('submit') as SubmitEvent);

    const emitted = saved.mock.calls[0][0];
    expect(emitted.settings.navigation).toBe(navigation);
    expect(emitted.settings.studentExperience).toBe(studentExperience);
  });

  it('moves a legacy HTML description into the content and keeps a plain summary', () => {
    const html = `<h2>Programación III</h2><p>${'Material de la clase. '.repeat(80)}</p>`;
    fixture.componentRef.setInput('section', { ...section, description: html });
    fixture.detectChanges();
    const component = fixture.componentInstance;

    expect(component.contentHtml()).toBe(html);
    expect(component.description().startsWith('Programación III Material')).toBe(true);
    expect(component.description()).not.toContain('<');
    expect(component.description().length).toBe(1000);
  });

  it('keeps the saved content HTML over the description', () => {
    fixture.componentRef.setInput('section', {
      ...section,
      settings: { ...section.settings, content: { format: 'HTML', html: '<p>Cuerpo</p>' } },
    });
    fixture.detectChanges();

    expect(fixture.componentInstance.contentHtml()).toBe('<p>Cuerpo</p>');
    expect(fixture.componentInstance.description()).toBe('Descripción inicial');
  });

  it('rejects a summary longer than 1000 characters', () => {
    const component = fixture.componentInstance;
    const saved = vi.fn<(value: SectionEditorValue) => void>();
    component.saved.subscribe(saved);
    component.description.set('x'.repeat(1001));

    component.submit(new Event('submit') as SubmitEvent);

    expect(component.descriptionError()).toContain('1000');
    expect(saved).not.toHaveBeenCalled();
  });

  it('requires a title before emitting', () => {
    const component = fixture.componentInstance;
    const saved = vi.fn<(value: SectionEditorValue) => void>();
    component.saved.subscribe(saved);
    component.title.set('   ');

    component.submit(new Event('submit') as SubmitEvent);

    expect(component.titleError()).toContain('obligatorio');
    expect(saved).not.toHaveBeenCalled();
  });

  it('moves tinymce aux sink inside a dialog on init and OpenWindow when setup hook is invoked', () => {
    const component = fixture.componentInstance;
    const dialog = document.createElement('dialog');
    document.body.appendChild(dialog);

    const aux = document.createElement('div');
    aux.className = 'tox-tinymce-aux';
    document.body.appendChild(aux);

    const targetEl = document.createElement('div');
    dialog.appendChild(targetEl);

    const callbacks = new Map<string, () => void>();
    const fakeEditor = {
      on: (event: string, cb: () => void): void => {
        callbacks.set(event, cb);
      },
      getElement: (): HTMLElement => targetEl,
    };

    component.editorConfig.setup?.(fakeEditor);
    callbacks.get('init')?.();

    expect(dialog.contains(aux)).toBe(true);

    callbacks.get('remove')?.();
    dialog.remove();
    aux.remove();
  });

  it('moves tinymce aux sink inside a drawer overlay on init when setup hook is invoked', () => {
    const component = fixture.componentInstance;
    const overlay = document.createElement('div');
    overlay.className = 'overlay';
    document.body.appendChild(overlay);

    const aux = document.createElement('div');
    aux.className = 'tox-tinymce-aux';
    document.body.appendChild(aux);

    const targetEl = document.createElement('div');
    overlay.appendChild(targetEl);

    const callbacks = new Map<string, () => void>();
    const fakeEditor = {
      on: (event: string, cb: () => void): void => {
        callbacks.set(event, cb);
      },
      getElement: (): HTMLElement => targetEl,
    };

    component.editorConfig.setup?.(fakeEditor);
    callbacks.get('init')?.();

    expect(overlay.contains(aux)).toBe(true);

    callbacks.get('remove')?.();
    overlay.remove();
    aux.remove();
  });
});
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { disclosureStates } from '../../../../testing/disclosure.testing';
