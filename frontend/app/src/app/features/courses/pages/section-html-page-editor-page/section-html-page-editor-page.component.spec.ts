import { HttpErrorResponse } from '@angular/common/http';
import { Component, input, model, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, Router } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, type MockInstance, vi } from 'vitest';

import { GenericFileModal, ToastService } from '@2026-p4-fe/ui';

import { englishI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseContent } from '../../data-access/course-content.models';
import { CourseContentService } from '../../data-access/course-content.service';
import {
  CourseHtmlPageService,
  HtmlPageReplaceError,
  HtmlPageReplacement,
} from '../../data-access/course-html-page.service';
import { SectionsService } from '../../data-access/sections.service';
import { MonacoEditorComponent } from '../../../challenges/practical-challenges/ui/monaco/monaco-editor.component';
import { SectionHtmlPageEditorPageComponent } from './section-html-page-editor-page.component';

/** Monaco does not run in the test DOM: a textarea stands in for it with the same bindings. */
@Component({
  selector: 'app-monaco-editor',
  template: `
    <textarea class="code" [value]="value()" (input)="type($event)"></textarea>
  `,
})
class MonacoStubComponent {
  readonly value = model('');
  readonly language = input('');
  readonly theme = input('');
  readonly readOnly = input(false);
  readonly ariaLabel = input('');
  protected type(event: Event): void {
    this.value.set((event.target as HTMLTextAreaElement).value);
  }
}

const section = { id: 's1', title: 'Unidad 1', courseCohortId: 'c1' };
const savedPage = {
  id: 'k1',
  type: 'FILE',
  title: 'Bienvenida',
  fileName: 'bienvenida.html',
  contentType: 'text/html',
  status: 'READY',
} as CourseContent;
const savedCode = '<style>h1 { color: red; }</style>\n<h1>Hola</h1>';

describe('SectionHtmlPageEditorPageComponent', () => {
  let sectionLoading = false;
  let fixture: ComponentFixture<SectionHtmlPageEditorPageComponent>;
  let page: SectionHtmlPageEditorPageComponent;
  let publish: () => Observable<CourseContent>;
  let replace: () => Observable<HtmlPageReplacement>;
  const published: unknown[][] = [];
  const replaced: unknown[][] = [];
  const toast = vi.fn();

  beforeEach(async () => {
    vi.useFakeTimers();
    sectionLoading = false;
    published.length = 0;
    replaced.length = 0;
    toast.mockClear();
    publish = () => of({ id: 'k2' } as CourseContent);
    replace = () =>
      of({ content: { id: 'k2' } as CourseContent, relinkedNodes: 1, previousRemoved: true });
    await TestBed.configureTestingModule({
      imports: [SectionHtmlPageEditorPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: SectionsService,
          useValue: {
            getSectionById: () => ({
              hasValue: () => true,
              value: () => section,
              isLoading: () => sectionLoading,
              error: () => undefined,
              reload: () => true,
            }),
          },
        },
        {
          provide: CourseContentService,
          useValue: {
            listContents: () => ({
              hasValue: () => true,
              value: () => [savedPage],
              status: () => 'resolved',
            }),
          },
        },
        {
          provide: CohortContextFacade,
          useValue: { cohort: signal(null), canWrite: signal(true) },
        },
        {
          provide: CourseHtmlPageService,
          useValue: {
            publish: (...args: unknown[]) => {
              published.push(args);
              return publish();
            },
            replace: (...args: unknown[]) => {
              replaced.push(args);
              return replace();
            },
            source: () => of(savedCode),
          },
        },
        { provide: ToastService, useValue: { show: toast, toasts: signal([]) } },
      ],
    })
      .overrideComponent(SectionHtmlPageEditorPageComponent, {
        remove: { imports: [MonacoEditorComponent] },
        add: { imports: [MonacoStubComponent] },
      })
      .compileComponents();
  });

  afterEach(() => vi.useRealTimers());

  const create = async (contentId?: string): Promise<void> => {
    fixture = TestBed.createComponent(SectionHtmlPageEditorPageComponent);
    fixture.componentRef.setInput('sectionId', 's1');
    if (contentId) fixture.componentRef.setInput('contentId', contentId);
    page = fixture.componentInstance;
    fixture.detectChanges();
    await vi.runOnlyPendingTimersAsync();
    fixture.detectChanges();
  };

  it('shows the editor skeleton while the section loads', async () => {
    sectionLoading = true;
    await create();

    expect(host().querySelector('app-form-skeleton')).not.toBeNull();
  });

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => (host().textContent ?? '').replace(/\s+/g, ' ');
  const navigate = (): MockInstance<Router['navigateByUrl']> =>
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);

  it('saves a page of a unit that exists only in its roadmap for the course, without a section', async () => {
    fixture = TestBed.createComponent(SectionHtmlPageEditorPageComponent);
    fixture.componentRef.setInput('cohortId', 'c9');
    page = fixture.componentInstance;
    fixture.detectChanges();
    await vi.runOnlyPendingTimersAsync();
    const go = navigate();

    page.title.set('Clase 1');
    page.setHtml('<p>Contenido</p>');
    page.save();

    expect(published).toEqual([['c9', undefined, 'Clase 1', '<p>Contenido</p>']]);
    expect(go).toHaveBeenCalledWith('/courses/c9/general');
  });

  describe('a new page', () => {
    beforeEach(() => create());

    it('shows only the editor, without a preview, and the rules for students', () => {
      expect(host().querySelector('generic-segmented')?.textContent).toContain('Código HTML');
      expect(host().querySelector('generic-title')?.textContent?.trim()).toBe('HTML');
      expect(host().querySelector('.eyebrow')?.textContent?.trim()).toBe('Unidad 1');
      const fields = host().querySelector('.fields');
      expect(fields?.querySelector('generic-input')).not.toBeNull();
      expect(fields?.querySelector('.file-button')?.textContent).toContain('Cargar archivo .html');
      expect(text()).toContain('nunca el código');
      expect(host().querySelector('app-html-page-frame')).toBeNull();
      expect(text()).not.toContain('En vivo');
      expect(page.canSave()).toBe(false);
    });

    it('names only the section above the title, since the course layout already names the course', () => {
      const cohort = TestBed.inject(CohortContextFacade).cohort as ReturnType<
        typeof signal<unknown>
      >;
      cohort.set({ id: 'c1', name: 'Base de Datos I' });
      fixture.detectChanges();

      expect(host().querySelector('.eyebrow')?.textContent?.trim()).toBe('Unidad 1');
    });

    it('loads a page from the kit file picker and names it after the document', async () => {
      host().querySelector<HTMLElement>('.file-button button')?.click();
      expect(page.filePickerOpen()).toBe(true);

      const file = new File(
        ['<html><head><title>Bienvenida</title></head><body><h1>Hola</h1></body></html>'],
        'bienvenida.html',
        { type: 'text/html' },
      );
      page.pickFile([file]);
      await vi.waitFor(() => expect(page.html()).toContain('<h1>Hola</h1>'));

      expect(page.filePickerOpen()).toBe(false);
      expect(page.title()).toBe('Bienvenida');
    });

    it('provides an actionable rejection message for files that exceed the size limit (ERR-206)', () => {
      const modal = fixture.debugElement.query(By.directive(GenericFileModal))
        .componentInstance as GenericFileModal;
      const message = modal.rejectionMessage()('gran-pagina.html', 1);
      expect(message).toContain('gran-pagina.html');
      expect(message).toContain('1 MB');
      expect(message).toContain('Seleccioná un archivo más liviano o comprimilo');
      expect(message).not.toBe('gran-pagina.html supera 1 MB');
    });

    it('enforces file modal configuration, single file selection and 1 MB limit consistency', () => {
      const modal = fixture.debugElement.query(By.directive(GenericFileModal))
        .componentInstance as GenericFileModal;
      expect(modal.accept()).toBe('.html,.htm,text/html');
      expect(modal.multiple()).toBe(false);
      expect(modal.maxSizeMb()).toBe(1);
      expect(modal.maxSizeHint()(1)).toBe('Hasta 1 MB');
    });

    it('renders visible rejection message and emits rejected output when an HTML file exceeds 1 MB', () => {
      page.filePickerOpen.set(true);
      fixture.detectChanges();

      const modal = fixture.debugElement.query(By.directive(GenericFileModal))
        .componentInstance as GenericFileModal;
      const rejectedSpy = vi.fn();
      modal.rejected.subscribe(rejectedSpy);

      const oversized = new File(['<html>...large...</html>'], 'gran-pagina.html', {
        type: 'text/html',
      });
      Object.defineProperty(oversized, 'size', { value: 1024 * 1024 + 1 });

      modal.onDrop({
        preventDefault: vi.fn(),
        dataTransfer: { files: [oversized] },
      } as unknown as DragEvent);
      fixture.detectChanges();

      expect(rejectedSpy).toHaveBeenCalledWith([{ file: oversized, reason: 'size' }]);
      expect(modal.error()).toBe(
        'El archivo gran-pagina.html supera el límite de 1 MB. Seleccioná un archivo más liviano o comprimilo antes de continuar.',
      );
      expect(text()).toContain(
        'El archivo gran-pagina.html supera el límite de 1 MB. Seleccioná un archivo más liviano o comprimilo antes de continuar.',
      );
    });

    it('accepts an HTML file within the exact 1 MB limit', () => {
      page.filePickerOpen.set(true);
      fixture.detectChanges();

      const modal = fixture.debugElement.query(By.directive(GenericFileModal))
        .componentInstance as GenericFileModal;
      const rejectedSpy = vi.fn();
      modal.rejected.subscribe(rejectedSpy);

      const boundary = new File(['<html>...exact...</html>'], 'pagina.html', {
        type: 'text/html',
      });
      Object.defineProperty(boundary, 'size', { value: 1024 * 1024 });

      modal.onDrop({
        preventDefault: vi.fn(),
        dataTransfer: { files: [boundary] },
      } as unknown as DragEvent);
      fixture.detectChanges();

      expect(rejectedSpy).not.toHaveBeenCalled();
      expect(modal.error()).toBe('');
      expect(modal.files()).toEqual([boundary]);
    });

    it('translates HTML page file rejection message into English when English dictionary is active', () => {
      const en = englishI18n();
      const enMessage = en.t('courses.htmlPage.picker.rejectionMessage', {
        name: 'document.html',
        mb: 1,
      });
      expect(enMessage).toBe(
        'File document.html exceeds the 1 MB limit. Select a smaller file or compress it before continuing.',
      );
    });

    it('takes pasted code as HTML', async () => {
      await vi.runOnlyPendingTimersAsync();
      fixture.detectChanges();
      const code = host().querySelector<HTMLTextAreaElement>('textarea.code');
      expect(code).not.toBeNull();

      code!.value = '<h1 class="titulo">Programación III</h1>';
      code!.dispatchEvent(new Event('input'));
      vi.advanceTimersByTime(400);
      fixture.detectChanges();

      expect(page.html()).toBe('<h1 class="titulo">Programación III</h1>');
    });

    it('also offers the visual editor, keeping what was written', () => {
      page.setHtml('<p>Hola</p>');
      page.setMode('visual');
      fixture.detectChanges();
      expect(host().querySelector('#html-page-editor')).not.toBeNull();
      expect(host().querySelector('textarea.code')).toBeNull();
      expect(page.html()).toBe('<p>Hola</p>');
    });

    it('warns about the parts of the page it will not keep, such as scripts', () => {
      page.setHtml('<h1 style="color: blue">Hola</h1><script>alert(1)</script>');
      fixture.detectChanges();

      expect(host().querySelector('app-html-page-frame')).toBeNull();
      expect(text()).toContain('Quitamos partes que no se pueden usar');
      expect(text()).toContain('Scripts: 1');
    });

    it('asks for a title, then saves the page in the section and goes back to the course', () => {
      const go = navigate();
      page.setHtml('<p>Contenido</p>');
      fixture.detectChanges();

      page.save();
      fixture.detectChanges();
      expect(published).toEqual([]);
      expect(text()).toContain('Escribí un título para la página.');

      page.title.set('Clase 1');
      page.save();
      expect(published).toEqual([['c1', 's1', 'Clase 1', '<p>Contenido</p>']]);
      expect(toast).toHaveBeenCalledWith(
        'Página guardada',
        expect.objectContaining({ tone: 'success' }),
      );
      expect(go).toHaveBeenCalledWith('/courses/c1/general');
    });

    it('goes back where the professor came from, only inside the app', () => {
      const go = navigate();
      fixture.componentRef.setInput('returnUrl', '/courses/c1/sections/s1');
      page.cancel();
      fixture.componentRef.setInput('returnUrl', 'https://evil.example');
      page.cancel();
      expect(go.mock.calls).toEqual([['/courses/c1/sections/s1'], ['/courses/c1/general']]);
    });

    it('explains a rejected page and keeps what was written', () => {
      publish = () => throwError(() => new HttpErrorResponse({ status: 403 }));
      page.title.set('Clase 1');
      page.setHtml('<p>Contenido</p>');
      page.save();
      fixture.detectChanges();
      expect(text()).toContain('No tenés permiso para agregar contenido en esta sección.');
      expect(page.html()).toBe('<p>Contenido</p>');
      expect(page.saving()).toBe(false);
    });

    it('picks the message by status, never by the English detail of the backend', () => {
      publish = () =>
        throwError(
          () =>
            new HttpErrorResponse({
              status: 400,
              error: { detail: 'Allowed types: PDF, DOC, DOCX, TXT, PNG, JPEG and WEBP.' },
            }),
        );
      page.title.set('Clase 1');
      page.setHtml('<p>Contenido</p>');
      page.save();
      fixture.detectChanges();
      expect(text()).toContain('El servidor no aceptó la página.');
      expect(text()).not.toContain('Allowed types');
    });

    it('says in plain words when Courses does not accept the page file', () => {
      publish = () => throwError(() => new HttpErrorResponse({ status: 415 }));
      page.title.set('Clase 1');
      page.setHtml('<p>Contenido</p>');
      page.save();
      fixture.detectChanges();
      expect(text()).toContain('El servidor no aceptó el archivo de la página.');
    });

    it('refuses a page over the size limit', () => {
      page.title.set('Grande');
      page.setHtml(`<p>${'a'.repeat(600 * 1024)}</p>`);
      fixture.detectChanges();
      expect(page.tooLarge()).toBe(true);
      expect(page.canSave()).toBe(false);
      expect(text()).toContain('La página es demasiado grande');
    });

    it('asks before leaving with unsaved work, and lets go once confirmed', () => {
      expect(page.canLeave('/courses/c1/general')).toBe(true);
      page.setHtml('<p>Algo</p>');
      expect(page.canLeave('/courses/c1/general')).toBe(false);
      fixture.detectChanges();
      expect(page.leaveConfirmationOpen()).toBe(true);

      const go = navigate();
      page.confirmLeave();
      expect(go).toHaveBeenCalledWith('/courses/c1/general');
      expect(page.canLeave('/courses/c1/general')).toBe(true);
    });
  });

  describe('editing a saved page', () => {
    beforeEach(() => create('k1'));

    it('comes with the saved title and code already loaded, ready to change', () => {
      expect(text()).toContain('Editar página HTML');
      expect(page.title()).toBe('Bienvenida');
      expect(page.html()).toBe(savedCode);
      expect(page.canLeave('/courses/c1/general')).toBe(true);
    });

    it('replaces the saved page with the new version in the same section', () => {
      const go = navigate();
      page.setHtml('<h1>Hola de nuevo</h1>');
      expect(page.canLeave('/courses/c1/general')).toBe(false);
      page.cancelLeave();

      page.save();

      expect(published).toEqual([]);
      expect(replaced).toEqual([['c1', 's1', 'k1', 'Bienvenida', '<h1>Hola de nuevo</h1>']]);
      expect(toast).toHaveBeenCalledWith(
        'Página actualizada',
        expect.objectContaining({ tone: 'success' }),
      );
      expect(go).toHaveBeenCalledWith('/courses/c1/general');
    });

    it('warns when the previous version could not be deleted', () => {
      navigate();
      replace = () =>
        of({ content: { id: 'k2' } as CourseContent, relinkedNodes: 1, previousRemoved: false });
      page.setHtml('<h1>Otra</h1>');
      page.save();
      expect(toast).toHaveBeenCalledWith(
        'La versión anterior no se pudo borrar: eliminala desde la unidad.',
        expect.objectContaining({ tone: 'warning' }),
      );
    });

    const failReplace = (nodesRestored: boolean, newVersionRemoved: boolean): void => {
      const roadmapDown = new HttpErrorResponse({ status: 500 });
      replace = () =>
        throwError(() => new HtmlPageReplaceError(roadmapDown, nodesRestored, newVersionRemoved));
      page.setHtml('<h1>Otra</h1>');
      page.save();
      fixture.detectChanges();
    };

    it('only says the save failed when the undo left the course as it was', () => {
      failReplace(true, true);

      expect(text()).toContain('Ocurrió un error al guardar. Probá de nuevo en un momento.');
      expect(text()).not.toContain('Además');
    });

    it('says which nodes were left on the new version when they could not go back', () => {
      failReplace(false, false);

      expect(text()).toContain(
        'Además, algunos nodos de lectura quedaron mostrando la versión nueva y las dos versiones siguen en la unidad',
      );
    });

    it('says the new version was left in the unit when it could not be deleted', () => {
      failReplace(true, false);

      expect(text()).toContain(
        'Además, la versión nueva quedó en la unidad como una página aparte: eliminala desde la unidad.',
      );
    });
  });

  it('says so when the page to edit is not there', async () => {
    await create('missing');
    expect(text()).toContain('No pudimos abrir la página para editarla');
    expect(host().querySelector('generic-segmented')).toBeNull();
  });
});
