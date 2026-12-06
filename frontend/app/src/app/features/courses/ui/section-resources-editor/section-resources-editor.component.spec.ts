import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CONTENT_FILE_ACCEPT } from '../../data-access/course-content.models';
import { SectionResourcesEditorComponent } from './section-resources-editor.component';

describe('SectionResourcesEditorComponent', () => {
  let fixture: ComponentFixture<SectionResourcesEditorComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [SectionResourcesEditorComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(SectionResourcesEditorComponent);
    fixture.detectChanges();
  });

  it('hands a GitHub repository to the board that chooses what students see', () => {
    let requested = 0;
    const emitted: unknown[] = [];
    fixture.componentInstance.repositoryRequested.subscribe(() => requested++);
    fixture.componentInstance.externalSubmitted.subscribe(value => emitted.push(value));

    fixture.componentInstance.setSelectedType('GITHUB_REPO');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('repositorio de GitHub');
    expect(host.querySelector('input[type="url"]')).toBeNull();
    host.querySelector<HTMLButtonElement>('.publish-panel generic-button button')?.click();
    fixture.componentInstance.submitExternal();

    expect(requested).toBe(1);
    expect(emitted).toEqual([]);
  });

  it('publishes a link with its title and address', () => {
    const emitted: unknown[] = [];
    fixture.componentInstance.externalSubmitted.subscribe(value => emitted.push(value));

    fixture.componentInstance.setSelectedType('LINK');
    fixture.componentInstance.title.set('Guía');
    fixture.componentInstance.externalUrl.set('https://example.com');
    fixture.componentInstance.submitExternal();

    expect(emitted).toEqual([{ type: 'LINK', title: 'Guía', externalUrl: 'https://example.com' }]);
  });

  it('displays the dropzone when file resource is selected and accepts dropped files', () => {
    const host = fixture.nativeElement as HTMLElement;
    const dropzone = host.querySelector('.dropzone');
    expect(dropzone).not.toBeNull();

    const importButton = host.querySelector('generic-import-button');
    expect(importButton).not.toBeNull();
    expect(importButton?.querySelector('input[type="file"]')?.getAttribute('accept')).toBe(
      CONTENT_FILE_ACCEPT,
    );
    expect(CONTENT_FILE_ACCEPT).toContain('.md,.markdown');

    const file = new File(['content'], 'document.pdf', { type: 'application/pdf' });
    const dropEvent = {
      preventDefault: vi.fn(),
      stopPropagation: vi.fn(),
      dataTransfer: { files: [file] },
    } as unknown as DragEvent;
    fixture.componentInstance.onDrop(dropEvent);
    fixture.detectChanges();

    expect(fixture.componentInstance.selectedFiles()).toEqual([file]);
    expect(host.querySelector('.selected-file')?.textContent).toContain('document.pdf');
  });

  it('emits the selected file as chosen', () => {
    const emitted: File[] = [];
    fixture.componentInstance.fileSelected.subscribe(file => emitted.push(file));

    const selected = new File(['# title'], 'notes.md', { type: '' });
    fixture.componentInstance.selectFiles([selected]);
    fixture.componentInstance.submitFile();

    expect(emitted.length).toBe(1);
    expect(emitted[0]).toBe(selected);
  });

  it('keeps the selected file local until the user confirms publication', () => {
    const selected = new File(['content'], 'guide.pdf', { type: 'application/pdf' });
    const emitted: File[] = [];
    fixture.componentInstance.fileSelected.subscribe(file => emitted.push(file));

    fixture.componentInstance.selectFiles([selected]);

    expect(fixture.componentInstance.selectedFiles()).toEqual([selected]);
    expect(emitted).toEqual([]);
  });

  it('offers «Código HTML» as a type of resource, which opens the HTML page editor', () => {
    const component = fixture.componentInstance;
    expect(component.resourceTypeOptions().map(option => option.label)).toContain('Código HTML');
    let requested = 0;
    component.htmlPageRequested.subscribe(() => requested++);

    component.setSelectedType('HTML_PAGE');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('Los alumnos ven la página, nunca el código.');
    host.querySelector<HTMLButtonElement>('.publish-panel generic-button button')?.click();

    expect(requested).toBe(1);
  });

  it('does not offer a repository where nobody opens its board', () => {
    const component = fixture.componentInstance;
    const values = (): unknown[] => component.resourceTypeOptions().map(option => option.value);
    expect(values()).toContain('GITHUB_REPO');

    fixture.componentRef.setInput('allowRepository', false);

    expect(values()).not.toContain('GITHUB_REPO');
    expect(values()).toContain('FILE');
  });

  it('names a published HTML page as such, not as a file', () => {
    fixture.componentRef.setInput('contents', [
      {
        id: 'k1',
        courseCohortId: 'c1',
        courseSectionId: 's1',
        type: 'FILE',
        title: 'Bienvenida',
        externalUrl: null,
        fileName: 'bienvenida.html',
        contentType: 'text/html',
        size: 10,
        status: 'READY',
        createdDatetime: '2026-01-01T00:00:00Z',
      },
    ]);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Código HTML · READY');
  });

  it('rejects invalid dropped file and displays validation error', () => {
    const invalidFile = new File(['binary'], 'virus.exe', { type: 'application/x-msdownload' });
    const dropEvent = {
      preventDefault: vi.fn(),
      stopPropagation: vi.fn(),
      dataTransfer: { files: [invalidFile] },
    } as unknown as DragEvent;
    fixture.componentInstance.onDrop(dropEvent);
    fixture.detectChanges();

    expect(fixture.componentInstance.selectedFiles()).toEqual([]);
    expect(fixture.componentInstance.validationError()).toBeTruthy();
  });

  it('names the external video option after YouTube', () => {
    const option = fixture.componentInstance
      .resourceTypeOptions()
      .find(candidate => candidate.value === 'VIDEO_EXTERNAL');
    expect(option?.label).toBe('Video externo (YouTube)');
  });

  it('switches a YouTube video link to an external video', () => {
    const component = fixture.componentInstance;
    const emitted: unknown[] = [];
    component.externalSubmitted.subscribe(value => emitted.push(value));

    component.setSelectedType('LINK');
    component.title.set('Clase 1');
    component.onExternalUrlChange('https://www.youtube.com/watch?v=dQw4w9WgXcQ');
    fixture.detectChanges();

    expect(component.selectedType()).toBe('VIDEO_EXTERNAL');
    expect(component.title()).toBe('Clase 1');
    expect(component.externalUrl()).toBe('https://www.youtube.com/watch?v=dQw4w9WgXcQ');
    expect(component.youtubeNotice()).toEqual({ kind: 'switched', normalized: false });
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Detectamos un enlace de YouTube',
    );

    component.submitExternal();

    expect(emitted).toEqual([
      {
        type: 'VIDEO_EXTERNAL',
        title: 'Clase 1',
        externalUrl: 'https://www.youtube.com/watch?v=dQw4w9WgXcQ',
      },
    ]);
  });

  it('keeps a YouTube page that is not a video as a link and does not publish it', () => {
    const component = fixture.componentInstance;
    const emitted: unknown[] = [];
    component.externalSubmitted.subscribe(value => emitted.push(value));

    component.setSelectedType('LINK');
    component.title.set('Canal');
    component.onExternalUrlChange('https://www.youtube.com');
    fixture.detectChanges();

    expect(component.selectedType()).toBe('LINK');
    expect(component.youtubeNotice()).toBeNull();
    component.onExternalUrlFocusout();
    fixture.detectChanges();
    expect(component.youtubeNotice()).toEqual({ kind: 'not-a-video' });
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Ese enlace de YouTube no es un video',
    );

    component.submitExternal();

    expect(emitted).toEqual([]);
  });

  it('keeps a link to another site unchanged and without a notice', () => {
    const component = fixture.componentInstance;
    const emitted: unknown[] = [];
    component.externalSubmitted.subscribe(value => emitted.push(value));

    component.setSelectedType('LINK');
    component.title.set('Guía');
    component.onExternalUrlChange('https://example.com/guia');
    fixture.detectChanges();

    expect(component.selectedType()).toBe('LINK');
    expect(component.youtubeNotice()).toBeNull();
    component.submitExternal();

    expect(emitted).toEqual([
      { type: 'LINK', title: 'Guía', externalUrl: 'https://example.com/guia' },
    ]);
  });

  it('requires a title before publishing an external resource', () => {
    const component = fixture.componentInstance;
    const emitted: unknown[] = [];
    component.externalSubmitted.subscribe(value => emitted.push(value));

    component.setSelectedType('LINK');
    component.title.set(' \t ');
    component.onExternalUrlChange('https://example.com/guia');
    component.submitExternal();

    expect(component.titleError()).toContain('título');
    expect(emitted).toEqual([]);
  });

  it('trims an external title at the maximum length and rejects one character beyond it', () => {
    const component = fixture.componentInstance;
    const emitted: unknown[] = [];
    component.externalSubmitted.subscribe(value => emitted.push(value));
    component.setSelectedType('LINK');
    component.title.set(` ${'a'.repeat(component.titleMaxLength)} `);
    component.onExternalUrlChange('https://example.com/guia');
    component.submitExternal();

    expect(emitted).toEqual([
      {
        type: 'LINK',
        title: 'a'.repeat(component.titleMaxLength),
        externalUrl: 'https://example.com/guia',
      },
    ]);

    component.title.set('a'.repeat(component.titleMaxLength + 1));
    component.submitExternal();

    expect(component.titleError()).toContain(String(component.titleMaxLength));
    expect(emitted.length).toBe(1);
  });

  it('keeps the start time of a youtu.be link when it switches the type', () => {
    const component = fixture.componentInstance;
    component.setSelectedType('LINK');
    component.onExternalUrlChange('https://youtu.be/dQw4w9WgXcQ?t=90');

    expect(component.selectedType()).toBe('VIDEO_EXTERNAL');
    expect(component.externalUrl()).toBe('https://youtu.be/dQw4w9WgXcQ?t=90');
  });

  it('rewrites a youtube-nocookie link to the watch format', () => {
    const component = fixture.componentInstance;
    component.setSelectedType('LINK');
    component.onExternalUrlChange('https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ');
    fixture.detectChanges();

    expect(component.selectedType()).toBe('VIDEO_EXTERNAL');
    expect(component.externalUrl()).toBe('https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ');
    expect(component.youtubeNotice()).toEqual({ kind: 'switched', normalized: true });
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('reescribimos el enlace');
  });

  it('reverts an automatic switch when another site is entered and publishes a link', () => {
    const component = fixture.componentInstance;
    const emitted: unknown[] = [];
    component.externalSubmitted.subscribe(value => emitted.push(value));
    component.setSelectedType('LINK');
    component.title.set('Guía');
    component.onExternalUrlChange('https://youtu.be/dQw4w9WgXcQ');
    component.onExternalUrlChange('https://example.com/guide');
    expect(component.selectedType()).toBe('LINK');
    component.submitExternal();
    expect(emitted).toEqual([
      { type: 'LINK', title: 'Guía', externalUrl: 'https://example.com/guide' },
    ]);
  });

  it('preserves an explicit video choice and keeps an explicit link choice selected', () => {
    const component = fixture.componentInstance;
    component.setSelectedType('VIDEO_EXTERNAL');
    component.title.set('Clase en video');
    component.onExternalUrlChange('https://youtu.be/dQw4w9WgXcQ');
    component.onExternalUrlChange('https://example.com/guide');
    expect(component.selectedType()).toBe('VIDEO_EXTERNAL');
    component.onExternalUrlChange('https://youtu.be/dQw4w9WgXcQ');
    component.setSelectedType('LINK');
    expect(component.selectedType()).toBe('LINK');
    expect(component.youtubeNotice()).toEqual({ kind: 'switched', normalized: false });
    const emitted: unknown[] = [];
    component.externalSubmitted.subscribe(value => emitted.push(value));
    component.submitExternal();
    expect(emitted).toEqual([
      {
        type: 'VIDEO_EXTERNAL',
        title: 'Clase en video',
        externalUrl: 'https://youtu.be/dQw4w9WgXcQ',
      },
    ]);
  });

  it('leaves an external video from another site as it was', () => {
    const component = fixture.componentInstance;
    const emitted: unknown[] = [];
    component.externalSubmitted.subscribe(value => emitted.push(value));

    component.setSelectedType('VIDEO_EXTERNAL');
    component.title.set('Video externo');
    component.onExternalUrlChange('https://vimeo.com/76979871');
    fixture.detectChanges();

    expect(component.youtubeNotice()).toBeNull();
    component.submitExternal();

    expect(emitted).toEqual([
      {
        type: 'VIDEO_EXTERNAL',
        title: 'Video externo',
        externalUrl: 'https://vimeo.com/76979871',
      },
    ]);
  });
});
