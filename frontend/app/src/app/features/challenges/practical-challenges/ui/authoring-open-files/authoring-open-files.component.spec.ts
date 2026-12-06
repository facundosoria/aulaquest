import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { WorkspaceFileDto } from '../../data-access/practical-challenges.models';

import { AuthoringOpenFilesComponent } from './authoring-open-files.component';

const FILES: readonly WorkspaceFileDto[] = [
  { path: 'src/main/Main.java', content: 'class Main {}' },
  { path: 'src/main/Helper.java', content: 'class Helper {}' },
];

describe('AuthoringOpenFilesComponent', () => {
  let fixture: ComponentFixture<AuthoringOpenFilesComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AuthoringOpenFilesComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(AuthoringOpenFilesComponent);
    fixture.componentRef.setInput('files', FILES);
    fixture.detectChanges();
  });

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function tabs(): HTMLElement[] {
    return Array.from(host().querySelectorAll<HTMLElement>('.open-file'));
  }

  function selectButton(index: number): HTMLButtonElement {
    return tabs()[index].querySelectorAll<HTMLButtonElement>('button')[0];
  }

  function closeButton(index: number): HTMLButtonElement {
    return tabs()[index].querySelectorAll<HTMLButtonElement>('button')[1];
  }

  it('renders one tab per open file with its basename', () => {
    expect(tabs().length).toBe(2);
    expect(tabs().map(tab => selectButton(tabs().indexOf(tab)).textContent?.trim())).toEqual([
      'Main.java',
      'Helper.java',
    ]);
    // The close control is an icon button: no visible text, the name comes from its aria-label.
    expect(closeButton(0).textContent?.trim()).toBe('');
    expect(closeButton(0).querySelector('.codicon-close')).not.toBeNull();
    expect(closeButton(0).getAttribute('aria-label')).toContain('Main.java');
  });

  it('marks the selected file as the active tab', () => {
    fixture.componentRef.setInput('selectedPath', 'src/main/Helper.java');
    fixture.detectChanges();

    expect(selectButton(0).getAttribute('aria-pressed')).toBe('false');
    expect(selectButton(1).getAttribute('aria-pressed')).toBe('true');
    expect(tabs()[1].classList.contains('open-file-active')).toBe(true);
    expect(tabs()[0].classList.contains('open-file-active')).toBe(false);
  });

  it('flags only the files carried by modifiedPaths', () => {
    fixture.componentRef.setInput('modifiedPaths', ['src/main/Main.java']);
    fixture.detectChanges();

    const modified = tabs()[0].querySelector('.modified');
    expect(modified).not.toBeNull();
    expect(modified?.getAttribute('aria-label')).toBe('Modificado');
    expect(tabs()[1].querySelector('.modified')).toBeNull();
  });

  it('emits the selected path when a tab is clicked', () => {
    const selected: string[] = [];
    fixture.componentInstance.selected.subscribe(path => selected.push(path));

    selectButton(1).click();

    expect(selected).toEqual(['src/main/Helper.java']);
  });

  it('emits the closed path from the tab close control', () => {
    const closed: string[] = [];
    fixture.componentInstance.closed.subscribe(path => closed.push(path));

    expect(closeButton(0).getAttribute('aria-label')).toBe('Cerrar src/main/Main.java');
    closeButton(0).click();

    expect(closed).toEqual(['src/main/Main.java']);
  });

  it('shows the explorer toggle only when the explorer is collapsed', () => {
    expect(host().querySelector('.explorer-toggle')).toBeNull();

    fixture.componentRef.setInput('explorerCollapsed', true);
    fixture.detectChanges();

    const toggle = host().querySelector<HTMLButtonElement>('.explorer-toggle');
    expect(toggle).not.toBeNull();
    expect(toggle?.textContent?.trim()).toBe('Mostrar explorador');
    expect(toggle?.getAttribute('title')).toBe('Expandir explorador de archivos');
    expect(toggle?.getAttribute('aria-controls')).toBe('authoring-explorer');
    expect(toggle?.getAttribute('aria-expanded')).toBe('false');

    const toggled: number[] = [];
    fixture.componentInstance.explorerToggled.subscribe(() => toggled.push(1));
    toggle?.click();

    expect(toggled.length).toBe(1);
  });
});
