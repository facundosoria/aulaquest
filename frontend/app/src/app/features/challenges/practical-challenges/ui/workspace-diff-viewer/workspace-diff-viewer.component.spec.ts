import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { WorkspaceFileDto } from '../../data-access/practical-challenges.models';
import { WorkspaceDiffViewerComponent } from './workspace-diff-viewer.component';

describe('WorkspaceDiffViewerComponent', () => {
  let fixture: ComponentFixture<WorkspaceDiffViewerComponent>;

  const nativeText = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  const tabs = (): HTMLButtonElement[] =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('[role="tab"]'));

  const original: WorkspaceFileDto[] = [
    { path: 'src/Main.java', content: 'class Main {}' },
    { path: 'src/Solver.java', content: 'class Solver {}' },
  ];

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [WorkspaceDiffViewerComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(WorkspaceDiffViewerComponent);
  });

  it('reports no differences when both sides match', () => {
    fixture.componentRef.setInput('original', original);
    fixture.componentRef.setInput('modified', original);
    fixture.detectChanges();

    expect(nativeText()).toContain('Sin diferencias');
    expect(tabs().length).toBe(0);
  });

  it('lists only the changed files with their kind', () => {
    fixture.componentRef.setInput('original', original);
    fixture.componentRef.setInput('modified', [
      { path: 'src/Main.java', content: 'class Main { /* edit */ }' },
      original[1],
      { path: 'src/New.java', content: 'class New {}' },
    ]);
    fixture.detectChanges();

    const component = fixture.componentInstance;
    expect(component.changes()).toEqual([
      { path: 'src/Main.java', kind: 'modified' },
      { path: 'src/New.java', kind: 'added' },
    ]);
    expect(nativeText()).toContain('Modificado');
    expect(nativeText()).toContain('Nuevo');
  });

  it('exposes the original and modified content of the active file', () => {
    fixture.componentRef.setInput('original', original);
    fixture.componentRef.setInput('modified', [{ path: 'src/Main.java', content: 'edited' }]);
    fixture.detectChanges();

    const component = fixture.componentInstance;
    expect(component.activePath()).toBe('src/Main.java');
    expect(component.activeOriginal()).toBe('class Main {}');
    expect(component.activeModified()).toBe('edited');
  });

  it('selects another file to compare', () => {
    fixture.componentRef.setInput('original', original);
    fixture.componentRef.setInput('modified', [
      { path: 'src/Main.java', content: 'edited-main' },
      { path: 'src/Solver.java', content: 'edited-solver' },
    ]);
    fixture.detectChanges();

    const component = fixture.componentInstance;
    component.select('src/Solver.java');

    expect(component.activeOriginal()).toBe('class Solver {}');
    expect(component.activeModified()).toBe('edited-solver');
  });

  it('labels difference kinds and resolves basenames', () => {
    const component = fixture.componentInstance;
    expect(component.kindLabel('modified')).toBe('Modificado');
    expect(component.kindLabel('added')).toBe('Nuevo');
    expect(component.kindLabel('removed')).toBe('Quitado');
    expect(component.basename('src/Main.java')).toBe('Main.java');
    expect(component.basename('Main.java')).toBe('Main.java');
  });
});
