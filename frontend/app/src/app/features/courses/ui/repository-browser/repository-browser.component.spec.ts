import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { RepositoryFile, RepositoryFolder } from '../../data-access/repository-browser.models';
import { RepositoryBrowserComponent } from './repository-browser.component';

const FOLDER: RepositoryFolder = {
  path: 'src',
  readmePath: 'src/README.md',
  repository: {
    owner: 'utn',
    name: 'tp',
    ref: 'main',
    commitSha: '0123456789abcdef',
    description: null,
    treeTruncated: false,
  },
  entries: [
    { name: 'app', path: 'src/app', type: 'DIRECTORY', size: null },
    { name: 'main.ts', path: 'src/main.ts', type: 'FILE', size: 2048 },
  ],
};

const TEXT_FILE: RepositoryFile = {
  path: 'src/main.ts',
  size: 2048,
  previewable: true,
  reason: null,
  content: 'console.log("hola");',
  htmlUrl: 'https://github.com/utn/tp/blob/0123456/src/main.ts',
};

const README_FILE: RepositoryFile = {
  path: 'src/README.md',
  size: 120,
  previewable: true,
  reason: null,
  content: ['# TP final', '', 'Ver [la guía](docs/guia.md).'].join('\n'),
  htmlUrl: 'https://github.com/utn/tp/blob/0123456/src/README.md',
};

describe('RepositoryBrowserComponent', () => {
  let fixture: ComponentFixture<RepositoryBrowserComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [RepositoryBrowserComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(RepositoryBrowserComponent);
    fixture.componentRef.setInput('rootLabel', 'utn/tp');
    fixture.componentRef.setInput('folderPath', 'src');
    fixture.componentRef.setInput('folder', FOLDER);
  });

  function host(): HTMLElement {
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('lists the folder, folders first, with the trail from the root', () => {
    const element = host();

    expect(element.textContent).toContain('utn/tp');
    const rows = Array.from(element.querySelectorAll('generic-list-item')).map(row =>
      row.textContent?.trim(),
    );
    expect(rows[0]).toContain('app');
    expect(rows[0]).toContain('Carpeta');
    expect(rows[1]).toContain('main.ts');
    expect(rows[1]).toContain('2,0 KB');
  });

  it('asks for a folder or a file depending on the row', () => {
    const folders: string[] = [];
    const files: string[] = [];
    fixture.componentInstance.folderRequested.subscribe(path => folders.push(path));
    fixture.componentInstance.fileRequested.subscribe(path => files.push(path));
    const buttons = host().querySelectorAll<HTMLButtonElement>('generic-list-item button');

    buttons[0].click();
    buttons[1].click();

    expect(folders).toEqual(['src/app']);
    expect(files).toEqual(['src/main.ts']);
  });

  it('shows a text file as code, with the way to open it on GitHub', () => {
    fixture.componentRef.setInput('shownPath', 'src/main.ts');
    fixture.componentRef.setInput('file', TEXT_FILE);
    const element = host();

    expect(element.querySelector('generic-code-block')?.textContent).toContain(
      'console.log("hola");',
    );
    expect(element.querySelector('a.github-link')?.getAttribute('href')).toBe(TEXT_FILE.htmlUrl);
    expect(element.textContent).toContain('Abierto · 2,0 KB');
  });

  it('sends a file that cannot be shown to GitHub, saying why', () => {
    fixture.componentRef.setInput('shownPath', 'logo.png');
    fixture.componentRef.setInput('file', {
      ...TEXT_FILE,
      path: 'logo.png',
      previewable: false,
      reason: 'BINARY',
      content: null,
    });
    const element = host();

    expect(element.querySelector('generic-code-block')).toBeNull();
    expect(element.textContent).toContain('Este archivo no es de texto');
    expect(element.querySelector('a.github-link')).not.toBeNull();
  });

  it('asks to choose a file when the folder has no README', () => {
    expect(host().textContent).toContain('Elegí un archivo');
  });

  it('shows the error of a folder with a way to retry', () => {
    fixture.componentRef.setInput('folderError', 'No pudimos comunicarnos con GitHub.');
    let retried = false;
    fixture.componentInstance.folderRetry.subscribe(() => (retried = true));
    const element = host();

    expect(element.textContent).toContain('No pudimos comunicarnos con GitHub.');
    element.querySelector<HTMLButtonElement>('.folder generic-callout button')?.click();
    expect(retried).toBe(true);
  });

  it('puts the kind or size at the end of each row, apart from the name', () => {
    const rows = Array.from(host().querySelectorAll('generic-list-item'));

    expect(rows[0].querySelector('.entry-meta')?.textContent?.trim()).toBe('Carpeta');
    expect(rows[1].querySelector('.entry-meta')?.textContent?.trim()).toBe('2,0 KB');
  });

  it('highlights the file the person opened, and none while the README is shown', () => {
    fixture.componentRef.setInput('shownPath', 'src/main.ts');
    fixture.componentRef.setInput('file', TEXT_FILE);
    const active = (): string[] =>
      Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('.row.active')).map(
        row => row.closest('generic-list-item')?.textContent?.trim() ?? '',
      );
    host();

    expect(active()).toHaveLength(1);
    expect(active()[0]).toContain('main.ts');
    expect(active()[0]).toContain('Abierto');

    fixture.componentRef.setInput('shownPath', 'src/README.md');
    fixture.componentRef.setInput('isReadme', true);
    fixture.componentRef.setInput('file', README_FILE);
    fixture.detectChanges();

    expect(active()).toHaveLength(0);
  });

  it('reads a README as rendered Markdown, with the way to copy a code file', () => {
    fixture.componentRef.setInput('shownPath', 'src/README.md');
    fixture.componentRef.setInput('isReadme', true);
    fixture.componentRef.setInput('file', README_FILE);
    const element = host();

    expect(
      element.querySelector('app-content-preview .markdown-html h1, .markdown-html h2'),
    ).not.toBeNull();
    expect(element.querySelector('generic-code-block')).toBeNull();

    fixture.componentRef.setInput('shownPath', 'src/main.ts');
    fixture.componentRef.setInput('isReadme', false);
    fixture.componentRef.setInput('file', TEXT_FILE);
    fixture.detectChanges();

    expect(element.querySelector('generic-code-block')?.textContent).toContain('Copiar');
  });

  it('opens a relative link of the README on GitHub, not on a route of the app', () => {
    fixture.componentRef.setInput('shownPath', 'src/README.md');
    fixture.componentRef.setInput('isReadme', true);
    fixture.componentRef.setInput('file', README_FILE);

    const link = host().querySelector('.markdown-html a');

    expect(link?.getAttribute('href')).toBe(
      'https://github.com/utn/tp/blob/0123456/src/docs/guia.md',
    );
    expect(link?.getAttribute('target')).toBe('_blank');
  });

  it('prepares the viewer of a file once, not on every render', () => {
    fixture.componentRef.setInput('shownPath', 'src/README.md');
    fixture.componentRef.setInput('file', README_FILE);
    host();
    const viewer = fixture.componentInstance as unknown as { filePreview: () => unknown };

    expect(viewer.filePreview()).toBe(viewer.filePreview());
    expect(viewer.filePreview()).toMatchObject({ kind: 'markdown' });
  });
});
