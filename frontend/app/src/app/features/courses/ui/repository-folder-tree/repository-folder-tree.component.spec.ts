import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseContentService } from '../../data-access/course-content.service';
import { RepositoryEntry } from '../../data-access/repository-browser.models';
import { RepositoryFolderTreeComponent } from './repository-folder-tree.component';

const FOLDERS: Record<string, RepositoryEntry[]> = {
  '': [
    { name: 'src', path: 'src', type: 'DIRECTORY', size: null },
    { name: 'README.md', path: 'README.md', type: 'FILE', size: 2048 },
  ],
  src: [{ name: 'Main.java', path: 'src/Main.java', type: 'FILE', size: 30 }],
};

describe('RepositoryFolderTreeComponent', () => {
  let fixture: ComponentFixture<RepositoryFolderTreeComponent>;
  const failing = signal(false);
  const reload = vi.fn();

  beforeEach(async () => {
    failing.set(false);
    await TestBed.configureTestingModule({
      imports: [RepositoryFolderTreeComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: CourseContentService,
          useValue: {
            // Like the real resource, the folder is read from the path when the view asks for it.
            repositoryFolder: (_id: () => string, path: () => string): unknown => ({
              error: () => (failing() ? new Error('down') : undefined),
              isLoading: () => false,
              value: () => ({ entries: FOLDERS[path()] ?? [] }),
              reload,
            }),
          },
        },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(RepositoryFolderTreeComponent);
    fixture.componentRef.setInput('contentId', 'repo-1');
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.componentRef.setInput('sectionId', 'section-1');
    fixture.componentRef.setInput('label', 'Carpetas y archivos de TP');
  });

  function host(): HTMLElement {
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('lists the root closed, without sizes, and reads a folder only when it is opened', () => {
    const element = host();

    expect(element.querySelector('ul')?.getAttribute('aria-label')).toBe(
      'Carpetas y archivos de TP',
    );
    expect(element.textContent).toContain('README.md');
    expect(element.textContent).not.toContain('KB');
    expect(element.textContent).not.toContain('Main.java');

    const folder = element.querySelector<HTMLButtonElement>('button[aria-expanded]');
    expect(folder?.getAttribute('aria-expanded')).toBe('false');
    folder?.click();

    const opened = host();
    expect(opened.textContent).toContain('Main.java');
    expect(folder?.getAttribute('aria-expanded')).toBe('true');
  });

  it('opens any file in the viewer of the materials, with the way back', () => {
    host().querySelector<HTMLButtonElement>('button[aria-expanded]')?.click();
    const links = Array.from(host().querySelectorAll<HTMLAnchorElement>('a'));

    const nested = links.find(link => link.textContent?.includes('Main.java'));
    const href = nested?.getAttribute('href') ?? '';
    expect(href).toContain('/courses/cohort-1/repositories/repo-1/file?');
    expect(href).toContain('path=src%2FMain.java');
    expect(href).toContain('sectionId=section-1');
    expect(href).toContain('returnUrl=');
    expect(links.some(link => link.getAttribute('href')?.includes('path=README.md'))).toBe(true);
  });

  it('omits the section query for a course-level repository', () => {
    fixture.componentRef.setInput('sectionId', null);

    const link = host().querySelector<HTMLAnchorElement>('a');

    expect(link?.getAttribute('href')).toContain('path=README.md');
    expect(link?.getAttribute('href')).not.toContain('sectionId=');
  });

  it('offers to retry a folder that could not be read', () => {
    failing.set(true);
    const element = host();

    expect(element.textContent).toContain('No se pudo abrir la carpeta');
    element.querySelector<HTMLButtonElement>('generic-button button')?.click();
    expect(reload).toHaveBeenCalled();
  });
});
