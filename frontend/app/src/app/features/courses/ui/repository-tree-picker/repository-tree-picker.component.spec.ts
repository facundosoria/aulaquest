import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

import { RepositoryEntry } from '../../data-access/repository-browser.models';
import { repositoryTree } from '../../data-access/repository-selection.models';
import { RepositoryTreePickerComponent } from './repository-tree-picker.component';

const ENTRIES: RepositoryEntry[] = [
  { name: 'README.md', path: 'README.md', type: 'FILE', size: 100 },
  { name: 'src', path: 'src', type: 'DIRECTORY', size: null },
  { name: 'Main.java', path: 'src/Main.java', type: 'FILE', size: 30 },
  { name: 'Util.java', path: 'src/Util.java', type: 'FILE', size: 20 },
];

describe('RepositoryTreePickerComponent', () => {
  let fixture: ComponentFixture<RepositoryTreePickerComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [RepositoryTreePickerComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(RepositoryTreePickerComponent);
    fixture.componentRef.setInput('nodes', repositoryTree(ENTRIES));
    fixture.componentRef.setInput('label', 'Archivos del repositorio');
    fixture.componentRef.setInput('selected', new Set(['src/Main.java']));
  });

  function host(): HTMLElement {
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('starts closed and says in text how much of a folder is chosen', () => {
    const element = host();

    expect(element.querySelector('[role="group"]')?.getAttribute('aria-label')).toBe(
      'Archivos del repositorio',
    );
    expect(element.textContent).toContain('1 de 2 archivos');
    expect(element.textContent).not.toContain('Main.java');
    const toggle = element.querySelector<HTMLButtonElement>('button[aria-expanded]');
    expect(toggle?.getAttribute('aria-expanded')).toBe('false');
    expect(toggle?.getAttribute('aria-label')).toBe('Abrir la carpeta src');
  });

  it('opens a folder with its own button', () => {
    host().querySelector<HTMLButtonElement>('button[aria-expanded]')?.click();

    const element = host();
    expect(element.textContent).toContain('Main.java');
    expect(element.querySelector('button[aria-expanded]')?.getAttribute('aria-expanded')).toBe(
      'true',
    );
  });

  it('checks every file of a folder at once', () => {
    let emitted: Set<string> | undefined;
    fixture.componentInstance.selectedChange.subscribe(value => (emitted = value));
    const [src] = repositoryTree(ENTRIES);

    fixture.componentInstance.check(src, true);

    expect([...(emitted ?? [])].sort()).toEqual(['src/Main.java', 'src/Util.java']);
  });

  it('only lists the tree, without checks, as students will see it', () => {
    fixture.componentRef.setInput('readonly', true);

    const element = host();
    expect(element.querySelector('generic-checkbox')).toBeNull();
    expect(element.textContent).toContain('2 archivos');
  });
});
