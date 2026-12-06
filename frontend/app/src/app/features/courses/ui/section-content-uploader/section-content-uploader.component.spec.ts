import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { CourseContent, CourseContentDraft } from '../../data-access/course-content.models';
import { SectionContentUploaderComponent } from './section-content-uploader.component';

const CONFIRMED_CONTENT: CourseContent = {
  id: 'content-uploaded-1',
  courseCohortId: 'cohort-1',
  courseSectionId: 'section-1',
  type: 'FILE',
  title: 'apunte.pdf',
  externalUrl: null,
  fileName: 'apunte.pdf',
  contentType: 'application/pdf',
  size: 1024,
  status: 'READY',
  createdDatetime: '2026-10-24T10:00:00Z',
};

describe('SectionContentUploaderComponent (HU-69, #582)', () => {
  let fixture: ComponentFixture<SectionContentUploaderComponent>;
  let component: SectionContentUploaderComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [SectionContentUploaderComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(SectionContentUploaderComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('renders the allowed type selector and defaults to FILE', () => {
    expect(component.selectedType()).toBe('FILE');
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-segmented')).not.toBeNull();
    expect(host.querySelector('generic-import-button')).not.toBeNull();
  });

  it('does not render modal dialogs and can be composed inside an existing drawer', () => {
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-modal')).toBeNull();
    expect(host.querySelector('generic-drawer')).toBeNull();
  });

  it('keeps the upload status region mounted before and during publication', () => {
    const host = fixture.nativeElement as HTMLElement;
    const statusRegion = host.querySelector<HTMLElement>('[role="status"][aria-live="polite"]');
    expect(statusRegion).not.toBeNull();

    fixture.componentRef.setInput('publishing', true);
    fixture.detectChanges();

    expect(host.querySelector('[role="status"][aria-live="polite"]')).toBe(statusRegion);
    expect(statusRegion?.textContent).toContain(
      'Estamos subiendo y confirmando el recurso. No cierres esta página.',
    );
  });

  it('renders one primary publish action for each active content type', () => {
    const host = fixture.nativeElement as HTMLElement;
    component.onTypeChange('LINK');
    fixture.detectChanges();
    expect(host.querySelectorAll('generic-button')).toHaveLength(1);

    component.onTypeChange('FILE');
    component.selectFiles([new File(['content'], 'apunte.pdf', { type: 'application/pdf' })]);
    fixture.detectChanges();
    expect(host.querySelectorAll('generic-button')).toHaveLength(1);
  });

  it('emits a valid file draft for the container to publish', () => {
    const file = new File(['dummy content'], 'apunte.pdf', { type: 'application/pdf' });
    const emitted: CourseContentDraft[] = [];
    component.publishRequested.subscribe(draft => emitted.push(draft));

    component.selectFiles([file]);
    component.submitFile();

    expect(emitted).toEqual([{ type: 'FILE', title: 'apunte.pdf', file }]);
    expect(component.lastDraft()).toEqual({ type: 'FILE', title: 'apunte.pdf', file });
  });

  it('shows a local validation error without emitting an invalid file draft', () => {
    const emptyFile = new File([], 'empty.pdf', { type: 'application/pdf' });
    const emitted = vi.fn();
    component.publishRequested.subscribe(emitted);

    component.selectFiles([emptyFile]);
    component.submitFile();
    fixture.detectChanges();

    expect(emitted).not.toHaveBeenCalled();
    expect(component.requestError()).not.toBe('');
  });

  it('validates external details and emits a link draft', () => {
    const emitted: CourseContentDraft[] = [];
    component.publishRequested.subscribe(draft => emitted.push(draft));

    component.onTypeChange('LINK');
    component.submitExternal();
    // A field error under the title, not a form error.
    expect(component.titleError()).toContain('título');

    component.title.set('Documentación Oficial');
    component.externalUrl.set('https://angular.dev');
    component.submitExternal();

    expect(emitted).toEqual([
      { type: 'LINK', title: 'Documentación Oficial', url: 'https://angular.dev' },
    ]);
  });

  it('uses the section title-length validation message for an oversized external title', () => {
    component.onTypeChange('LINK');
    component.title.set('a'.repeat(component.titleMaxLength + 1));
    component.externalUrl.set('https://angular.dev');

    component.submitExternal();

    expect(component.titleError()).toBe(
      `El título puede tener hasta ${component.titleMaxLength} caracteres.`,
    );
  });

  it('lets the container-owned error retry the last submitted draft', () => {
    const file = new File(['content'], 'apunte.pdf', { type: 'application/pdf' });
    const emitted: CourseContentDraft[] = [];
    component.publishRequested.subscribe(draft => emitted.push(draft));

    component.selectFiles([file]);
    component.submitFile();
    fixture.componentRef.setInput('publishError', 'No se pudo publicar el contenido.');
    fixture.detectChanges();
    component.retry();

    expect(emitted).toEqual([
      { type: 'FILE', title: 'apunte.pdf', file },
      { type: 'FILE', title: 'apunte.pdf', file },
    ]);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'No se pudo publicar el contenido.',
    );
  });

  it('shows container-owned progress and clears the draft after confirmed publication', () => {
    const file = new File(['content'], 'apunte.pdf', { type: 'application/pdf' });
    component.selectFiles([file]);
    component.submitFile();

    fixture.componentRef.setInput('publishing', true);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Estamos subiendo y confirmando el recurso. No cierres esta página.',
    );

    fixture.componentRef.setInput('publishing', false);
    fixture.componentRef.setInput('publishedContent', CONFIRMED_CONTENT);
    fixture.detectChanges();

    expect(component.lastDraft()).toBeNull();
    expect(component.selectedFiles()).toEqual([]);
  });

  it('updates isDragging on dragover and dragleave', () => {
    const dragEvent = {
      preventDefault: vi.fn(),
      stopPropagation: vi.fn(),
    } as unknown as DragEvent;
    component.onDragOver(dragEvent);
    expect(component.isDragging()).toBe(true);
    expect(dragEvent.preventDefault).toHaveBeenCalled();

    const leaveEvent = {
      preventDefault: vi.fn(),
      stopPropagation: vi.fn(),
    } as unknown as DragEvent;
    component.onDragLeave(leaveEvent);
    expect(component.isDragging()).toBe(false);
  });

  it('selects dropped file on drop event', () => {
    const file = new File(['sample'], 'recurso.pdf', { type: 'application/pdf' });
    const dropEvent = {
      preventDefault: vi.fn(),
      stopPropagation: vi.fn(),
      dataTransfer: { files: [file] },
    } as unknown as DragEvent;
    component.onDrop(dropEvent);

    expect(component.isDragging()).toBe(false);
    expect(component.selectedFiles().length).toBe(1);
    expect(component.selectedFiles()[0].name).toBe('recurso.pdf');
  });
});
