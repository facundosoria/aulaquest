import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { RiskyPathMatch } from '../../data-access/risky-paths';

import { AuthoringWorktreeComponent } from './authoring-worktree.component';

describe('AuthoringWorktreeComponent', () => {
  let fixture: ComponentFixture<AuthoringWorktreeComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AuthoringWorktreeComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(AuthoringWorktreeComponent);
    fixture.componentRef.setInput('tree', []);
    fixture.detectChanges();
  });

  it('keeps the full repository path on segments nested below a branching parent', () => {
    const host = fixture.nativeElement as HTMLElement;
    host.insertAdjacentHTML(
      'beforeend',
      `<monaco-tree-file>
        <div class="monaco-tree-row"><div class="monaco-tree-name">src</div></div>
        <monaco-tree-file>
          <div class="monaco-tree-row"><div class="monaco-tree-name">main/java/ar</div></div>
        </monaco-tree-file>
      </monaco-tree-file>`,
    );

    const component = fixture.componentInstance as unknown as { decorateRows(): void };
    component.decorateRows();

    const paths = Array.from(
      host.querySelectorAll<HTMLButtonElement>('[data-tree-segment-path]'),
      button => button.dataset['treeSegmentPath'],
    );
    expect(paths).toEqual(['src/main', 'src/main/java', 'src/main/java/ar']);
  });

  it('moves from a compressed folder segment to files and back with arrows', () => {
    const host = fixture.nativeElement as HTMLElement;
    host.insertAdjacentHTML(
      'beforeend',
      `<monaco-tree-file>
        <div class="monaco-tree-row"><i class="monaco-tree-arrow open"></i><div class="monaco-tree-name">src/main</div></div>
        <monaco-tree-file><div class="monaco-tree-row"><div class="monaco-tree-name">Main.java</div></div></monaco-tree-file>
        <monaco-tree-file><div class="monaco-tree-row"><div class="monaco-tree-name">Other.java</div></div></monaco-tree-file>
      </monaco-tree-file>`,
    );
    (fixture.componentInstance as unknown as { decorateRows(): void }).decorateRows();
    const rows = Array.from(host.querySelectorAll<HTMLElement>('.monaco-tree-row'));
    const segment = host.querySelector<HTMLButtonElement>('[data-tree-segment-path]')!;
    const key = (element: HTMLElement, value: string): void => {
      element.dispatchEvent(
        new KeyboardEvent('keydown', { key: value, bubbles: true, cancelable: true }),
      );
    };
    segment.focus();
    key(segment, 'ArrowDown');
    expect(document.activeElement).toBe(rows[1]);
    key(rows[1], 'ArrowDown');
    expect(document.activeElement).toBe(rows[2]);
    key(rows[2], 'ArrowUp');
    expect(document.activeElement).toBe(rows[1]);
    key(rows[1], 'ArrowLeft');
    expect(document.activeElement).toBe(rows[0]);
    key(rows[0], 'ArrowRight');
    expect(document.activeElement).toBe(rows[1]);
    expect(segment.tabIndex).toBe(-1);
    expect(rows.filter(row => row.tabIndex === 0)).toEqual([rows[1]]);
  });

  it('shows a text and color status for a nested full path', () => {
    const host = fixture.nativeElement as HTMLElement;
    host.insertAdjacentHTML(
      'beforeend',
      `<monaco-tree-file>
        <div class="monaco-tree-row"><div class="monaco-tree-name">src</div></div>
        <monaco-tree-file>
          <div class="monaco-tree-row"><div class="monaco-tree-name">main/Java</div></div>
          <monaco-tree-file>
            <div class="monaco-tree-row"><div class="monaco-tree-name">Main.java</div></div>
          </monaco-tree-file>
        </monaco-tree-file>
      </monaco-tree-file>`,
    );
    fixture.componentRef.setInput('statuses', [
      { path: 'src/main/Java/Main.java', kind: 'modified' },
    ]);
    (fixture.componentInstance as unknown as { decorateRows(): void }).decorateRows();

    const rows = Array.from(host.querySelectorAll<HTMLElement>('.monaco-tree-row'));
    const file = rows[2];
    expect(file.classList.contains('worktree-file-modified')).toBe(true);
    expect(file.getAttribute('aria-label')).toBe('src/main/Java/Main.java, Modificado');
    expect(file.querySelector('.worktree-status')?.textContent).toBe('Modificado');
  });

  it('marks proposed files as new or deleted with a non-color marker', () => {
    const host = fixture.nativeElement as HTMLElement;
    host.insertAdjacentHTML(
      'beforeend',
      `<monaco-tree-file><div class="monaco-tree-row"><div class="monaco-tree-name">New.java</div></div></monaco-tree-file>
       <monaco-tree-file><div class="monaco-tree-row"><div class="monaco-tree-name">Old.java</div></div></monaco-tree-file>`,
    );
    fixture.componentRef.setInput('statuses', [
      { path: 'New.java', kind: 'new', proposed: true },
      { path: 'Old.java', kind: 'deleted', proposed: true },
    ]);
    (fixture.componentInstance as unknown as { decorateRows(): void }).decorateRows();

    const rows = Array.from(host.querySelectorAll<HTMLElement>('.monaco-tree-row'));
    expect(rows[0].classList.contains('worktree-file-new')).toBe(true);
    expect(rows[1].classList.contains('worktree-file-deleted')).toBe(true);
    expect(rows[0].querySelector('.worktree-status')?.textContent).toBe('Propuesto');
    expect(rows[1].querySelector('.worktree-status')?.textContent).toBe('Propuesto');
    expect(rows[0].getAttribute('aria-label')).toBe('New.java, Nuevo, Propuesto');
    expect(rows[1].getAttribute('aria-label')).toBe('Old.java, Eliminado, Propuesto');
  });

  it('shows the inclusion state as text and toggles it with Space', () => {
    const host = fixture.nativeElement as HTMLElement;
    host.insertAdjacentHTML(
      'beforeend',
      `<monaco-tree-file><div class="monaco-tree-row"><div class="monaco-tree-name">Main.java</div></div></monaco-tree-file>`,
    );
    fixture.componentRef.setInput('statuses', [{ path: 'Main.java', kind: 'modified' }]);
    fixture.componentRef.setInput('selectableChangePaths', ['Main.java']);
    fixture.componentRef.setInput('selectedChangePaths', []);
    (fixture.componentInstance as unknown as { decorateRows(): void }).decorateRows();
    const toggled: string[] = [];
    fixture.componentInstance.changeToggled.subscribe(path => toggled.push(path));

    const row = host.querySelector<HTMLElement>('.monaco-tree-row')!;
    expect(row.getAttribute('aria-label')).toBe('Main.java, Modificado, Excluido');
    expect(row.querySelector('[data-worktree-include-state]')?.textContent).toBe('Excluido');
    expect(row.querySelector('[role="checkbox"]')).toBeNull();

    row.focus();
    row.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', bubbles: true, cancelable: true }));
    expect(toggled).toEqual(['Main.java']);

    fixture.componentRef.setInput('selectedChangePaths', ['Main.java']);
    (fixture.componentInstance as unknown as { decorateRows(): void }).decorateRows();
    expect(row.getAttribute('aria-label')).toBe('Main.java, Modificado, Incluido');
    expect(row.querySelector('[data-worktree-include-state]')?.textContent).toBe('Incluido');
  });

  it('tags only the root tests folder, including a compressed chain, with text and an aria label', () => {
    const host = fixture.nativeElement as HTMLElement;
    host.insertAdjacentHTML(
      'beforeend',
      `<monaco-tree-file>
        <div class="monaco-tree-row"><i class="monaco-tree-arrow open"></i><div class="monaco-tree-name">tests/src/test/java</div></div>
        <monaco-tree-file>
          <div class="monaco-tree-row"><i class="monaco-tree-arrow open"></i><div class="monaco-tree-name">ar/edu/utn/hidden</div></div>
          <monaco-tree-file><div class="monaco-tree-row"><div class="monaco-tree-name">HiddenTest.java</div></div></monaco-tree-file>
        </monaco-tree-file>
      </monaco-tree-file>
      <monaco-tree-file>
        <div class="monaco-tree-row"><i class="monaco-tree-arrow open"></i><div class="monaco-tree-name">src</div></div>
        <monaco-tree-file>
          <div class="monaco-tree-row"><i class="monaco-tree-arrow open"></i><div class="monaco-tree-name">tests</div></div>
        </monaco-tree-file>
      </monaco-tree-file>`,
    );
    fixture.componentRef.setInput('statuses', [
      { path: 'tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java', kind: 'modified' },
    ]);
    (fixture.componentInstance as unknown as { decorateRows(): void }).decorateRows();

    const rows = Array.from(host.querySelectorAll<HTMLElement>('.monaco-tree-row'));
    const rootTests = rows[0];
    const nested = rows[1];
    const sourceTests = rows[4];
    expect(rootTests.querySelector('[data-worktree-hidden-tests]')?.textContent).toBe('Ocultos');
    expect(rootTests.getAttribute('aria-label')).toBe(
      'tests/src/test/java, Contiene tests ocultos',
    );
    expect(nested.querySelector('[data-worktree-hidden-tests]')).toBeNull();
    expect(sourceTests.querySelector('[data-worktree-hidden-tests]')).toBeNull();
    expect(rows[2].querySelector('.worktree-status')?.textContent).toBe('Modificado');
  });

  it('flags risky files with a warning icon toned by level and a labelled row', () => {
    const host = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput(
      'risks',
      new Map<string, RiskyPathMatch>([
        [
          '.tpi/composition.json',
          {
            ruleId: 'compositionJson',
            level: 'critical',
            messageKey: 'practicalAuthoringV2.risk.rules.compositionJson',
          },
        ],
        [
          'pom.xml',
          { ruleId: 'pom', level: 'caution', messageKey: 'practicalAuthoringV2.risk.rules.pom' },
        ],
      ]),
    );
    host.insertAdjacentHTML(
      'beforeend',
      `<monaco-tree-file>
        <div class="monaco-tree-row"><div class="monaco-tree-name">.tpi/composition.json</div></div>
      </monaco-tree-file>
      <monaco-tree-file>
        <div class="monaco-tree-row"><div class="monaco-tree-name">pom.xml</div></div>
      </monaco-tree-file>
      <monaco-tree-file>
        <div class="monaco-tree-row"><div class="monaco-tree-name">README.md</div></div>
      </monaco-tree-file>`,
    );
    (fixture.componentInstance as unknown as { decorateRows(): void }).decorateRows();

    const rows = host.querySelectorAll<HTMLElement>('.monaco-tree-row');
    const critical = rows[0].querySelector<HTMLElement>('.codicon-warning[data-worktree-risk]');
    expect(critical?.classList.contains('worktree-risk-critical')).toBe(true);
    expect(critical?.getAttribute('role')).toBe('img');
    expect(critical?.getAttribute('aria-label')).toContain('Archivo crítico');
    expect(critical?.title).toBe(critical?.getAttribute('aria-label') ?? undefined);
    expect(rows[0].getAttribute('aria-label')).toContain('Archivo crítico');
    const caution = rows[1].querySelector<HTMLElement>('[data-worktree-risk]');
    expect(caution?.classList.contains('worktree-risk-caution')).toBe(true);
    expect(rows[1].getAttribute('aria-label')).toContain('Archivo sensible');
    expect(rows[2].querySelector('[data-worktree-risk]')).toBeNull();
  });
});
