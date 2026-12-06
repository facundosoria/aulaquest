import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { DEFAULT_NOTEBOOK_LIMITS } from '../../../data-access/notebook.models';
import {
  NotebookAddSourceModalComponent,
  NotebookNewFile,
  NotebookNewLink,
} from './notebook-add-source-modal.component';

describe('NotebookAddSourceModalComponent', () => {
  let fixture: ComponentFixture<NotebookAddSourceModalComponent>;
  // The template state is protected: the spec drives it the way the template does.
  let modal: {
    tab: { set(value: 'file' | 'link'): void };
    file: { set(value: File | null): void };
    url: { set(value: string): void };
    name: { set(value: string): void };
    canSubmit(): boolean;
    fileProblem(): string | null;
    submit(): void;
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [NotebookAddSourceModalComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(NotebookAddSourceModalComponent);
    fixture.componentRef.setInput('limits', DEFAULT_NOTEBOOK_LIMITS);
    fixture.componentRef.setInput('counts', { total: 0, files: 0, linksAndNotes: 0 });
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    modal = fixture.componentInstance as unknown as typeof modal;
  });

  it('stops a file that is too large or of another type before sending', () => {
    modal.file.set(new File(['x'], 'tabla.exe'));
    expect(modal.fileProblem()).toBe('notAccepted');
    expect(modal.canSubmit()).toBe(false);

    const big = new File(['x'], 'grande.pdf');
    Object.defineProperty(big, 'size', { value: 21 * 1024 * 1024 });
    modal.file.set(big);
    expect(modal.fileProblem()).toBe('tooLarge');
    expect(modal.canSubmit()).toBe(false);
  });

  it('sends a valid file with its name', () => {
    const sent: NotebookNewFile[] = [];
    fixture.componentInstance.addFile.subscribe(request => sent.push(request));
    const file = new File(['hola'], 'apunte.pdf');
    modal.file.set(file);
    modal.name.set('  Apunte 1 ');
    modal.submit();
    expect(sent).toEqual([{ file, name: 'Apunte 1', labelIds: [] }]);
  });

  it('only sends a link that is an http(s) address', () => {
    const sent: NotebookNewLink[] = [];
    fixture.componentInstance.addLink.subscribe(request => sent.push(request));
    modal.tab.set('link');
    modal.url.set('youtu.be/abc');
    expect(modal.canSubmit()).toBe(false);
    modal.url.set(' https://youtu.be/abc ');
    expect(modal.canSubmit()).toBe(true);
    modal.submit();
    expect(sent).toEqual([{ url: 'https://youtu.be/abc', name: '', labelIds: [] }]);
  });

  it('cannot add past the limit of own sources', () => {
    const max = DEFAULT_NOTEBOOK_LIMITS.maxOwnSources;
    fixture.componentRef.setInput('counts', { total: max, files: 0, linksAndNotes: max });
    fixture.detectChanges();
    modal.file.set(new File(['hola'], 'apunte.pdf'));
    expect(modal.canSubmit()).toBe(false);
  });

  const text = (): string =>
    ((fixture.nativeElement as HTMLElement).ownerDocument.body.textContent ?? '').replace(
      /\s+/g,
      ' ',
    );

  it('closes files and links each by its own limit (4.107.0)', () => {
    const limits = {
      ...DEFAULT_NOTEBOOK_LIMITS,
      maxOwnSources: 20,
      maxFiles: 2,
      maxLinksAndNotes: 3,
    };
    fixture.componentRef.setInput('limits', limits);
    fixture.componentRef.setInput('counts', { total: 2, files: 2, linksAndNotes: 0 });
    fixture.detectChanges();
    modal.file.set(new File(['hola'], 'apunte.pdf'));
    expect(modal.canSubmit()).toBe(false);
    modal.tab.set('link');
    modal.url.set('https://example.org');
    expect(modal.canSubmit()).toBe(true);

    fixture.componentRef.setInput('counts', { total: 3, files: 0, linksAndNotes: 3 });
    fixture.detectChanges();
    expect(modal.canSubmit()).toBe(false);
    expect(text()).toContain('Llegaste al máximo de links y notas (3)');
    modal.tab.set('file');
    expect(modal.canSubmit()).toBe(true);
  });

  it('tells a 413 with the MB the backend said, or the course limit', () => {
    fixture.componentRef.setInput('failure', 'tooLarge');
    fixture.componentRef.setInput('failureMb', 24);
    fixture.detectChanges();
    expect(text()).toContain('El archivo pesa más de 24 MB. Probá dividirlo o comprimirlo.');
    fixture.componentRef.setInput('failureMb', null);
    fixture.detectChanges();
    expect(text()).toContain('El archivo pesa más de 20 MB.');
  });

  it('tells each 409 of the limits in its own words', () => {
    fixture.componentRef.setInput('failure', 'fileLimitReached');
    fixture.detectChanges();
    expect(text()).toContain('Ya tenés todos los archivos que permite el curso.');
    fixture.componentRef.setInput('failure', 'linksAndNotesLimitReached');
    fixture.detectChanges();
    expect(text()).toContain('Llegaste al máximo de links y notas. Borrá alguno para sumar otro.');
  });
});
