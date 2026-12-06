import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { GenericFileTree, GenericTreeNode } from './file-tree';

const MOCK_NODES: GenericTreeNode[] = [
  {
    id: 'src',
    label: 'src',
    kind: 'folder',
    children: [
      {
        id: 'app',
        label: 'app',
        kind: 'folder',
        children: [
          { id: 'main.ts', label: 'main.ts', kind: 'file' },
          { id: 'app.css', label: 'app.css', kind: 'file' },
        ],
      },
      { id: 'index.html', label: 'index.html', kind: 'file' },
    ],
  },
  {
    id: 'package.json',
    label: 'package.json',
    kind: 'file',
    badge: 'npm',
  },
];

describe('GenericFileTree', () => {
  let fixture: ComponentFixture<GenericFileTree>;
  let component: GenericFileTree;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GenericFileTree],
    }).compileComponents();

    fixture = TestBed.createComponent(GenericFileTree);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('nodes', MOCK_NODES);
    fixture.componentRef.setInput('ariaLabel', 'Árbol de archivos del proyecto');
    fixture.detectChanges();
  });

  it('moves focus between nodes whose ids hold quotes and backslashes', () => {
    fixture.componentRef.setInput('nodes', [
      { id: 'src\\app"old', label: 'old', kind: 'file' },
      { id: 'src\\app"new', label: 'new', kind: 'file' },
    ]);
    fixture.detectChanges();
    document.body.appendChild(fixture.nativeElement);
    const [first, second] = fixture.nativeElement.querySelectorAll('[role="treeitem"]');

    first.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', cancelable: true }));

    expect(document.activeElement).toBe(second);
    fixture.nativeElement.remove();
  });

  it('renders tree root with role="tree" and accessible label', () => {
    const tree = fixture.nativeElement.querySelector('ul.tpi-file-tree');
    expect(tree).toBeTruthy();
    expect(tree.getAttribute('role')).toBe('tree');
    expect(tree.getAttribute('aria-label')).toBe('Árbol de archivos del proyecto');
  });

  it('renders root items with role="treeitem" and initial closed states', () => {
    const items = fixture.nativeElement.querySelectorAll('li.tpi-tree-item');
    expect(items.length).toBe(2);

    const folder = items[0];
    expect(folder.getAttribute('data-kind')).toBe('folder');
    expect(folder.getAttribute('aria-expanded')).toBe('false');

    const file = items[1];
    expect(file.getAttribute('data-kind')).toBe('file');
    expect(file.getAttribute('aria-expanded')).toBeNull();
  });

  it('toggles folder on click and emits nodeToggle and nodeSelect', () => {
    let toggled: { node: GenericTreeNode; expanded: boolean } | undefined;
    let selected: GenericTreeNode | undefined;
    component.nodeToggle.subscribe(t => (toggled = t));
    component.nodeSelect.subscribe(s => (selected = s));

    const folder = fixture.nativeElement.querySelector('li[data-node-id="src"]') as HTMLElement;
    folder.click();
    fixture.detectChanges();

    expect(component.isExpanded('src')).toBe(true);
    expect(folder.getAttribute('aria-expanded')).toBe('true');
    expect(toggled).toEqual({ node: MOCK_NODES[0], expanded: true });
    expect(selected).toEqual(MOCK_NODES[0]);

    // Subtree is now visible
    const group = fixture.nativeElement.querySelector('ul.tpi-tree-group');
    expect(group).toBeTruthy();
    expect(group.getAttribute('role')).toBe('group');
  });

  it('marks selected node with aria-selected="true" and class', () => {
    fixture.componentRef.setInput('selectedId', 'package.json');
    fixture.detectChanges();

    const selectedItem = fixture.nativeElement.querySelector('li[data-node-id="package.json"]');
    expect(selectedItem.getAttribute('aria-selected')).toBe('true');
    expect(selectedItem.classList.contains('is-selected')).toBe(true);
  });

  it('navigates through visible nodes using arrow keys and keyboard shortcuts', () => {
    let selected: GenericTreeNode | undefined;
    component.nodeSelect.subscribe(s => (selected = s));

    const folder = fixture.nativeElement.querySelector('li[data-node-id="src"]') as HTMLElement;

    // ArrowRight on closed folder opens it
    folder.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', cancelable: true }));
    fixture.detectChanges();
    expect(component.isExpanded('src')).toBe(true);

    // ArrowDown navigates to app folder
    folder.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', cancelable: true }));
    expect(component.focusedId()).toBe('app');

    // ArrowLeft on app (closed folder with parent) navigates to parent 'src'
    const appFolder = fixture.nativeElement.querySelector('li[data-node-id="app"]') as HTMLElement;
    appFolder.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', cancelable: true }));
    expect(component.focusedId()).toBe('src');

    // End navigates to last visible node (package.json)
    folder.dispatchEvent(new KeyboardEvent('keydown', { key: 'End', cancelable: true }));
    expect(component.focusedId()).toBe('package.json');

    // Home navigates to first node (src)
    const packageItem = fixture.nativeElement.querySelector(
      'li[data-node-id="package.json"]',
    ) as HTMLElement;
    packageItem.dispatchEvent(new KeyboardEvent('keydown', { key: 'Home', cancelable: true }));
    expect(component.focusedId()).toBe('src');

    // Enter selects active node
    folder.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', cancelable: true }));
    expect(selected).toEqual(MOCK_NODES[0]);
  });

  it('keeps one tabbable item after the parent of the focused node collapses', () => {
    fixture.componentRef.setInput('expandedIds', new Set(['src']));
    fixture.detectChanges();
    const items = () =>
      Array.from(fixture.nativeElement.querySelectorAll('li[tabindex="0"]')) as HTMLElement[];
    const child = fixture.nativeElement.querySelector('ul.tpi-tree-group li') as HTMLElement;
    child.click();
    fixture.detectChanges();
    expect(items()).toEqual([child]);

    (fixture.nativeElement.querySelector('li[data-node-id="src"]') as HTMLElement).click();
    fixture.detectChanges();
    expect(items().length).toBe(1);
  });
});
