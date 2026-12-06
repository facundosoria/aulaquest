import { provideSystemSettingsTesting } from '../../../../../core/config/system-settings/system-settings.testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';

import { SubmissionDiff, SubmissionFile } from '../../data-access/attempt-feedback.models';
import { AuthoringWorktreeComponent } from '../../../practical-challenges/ui/authoring-worktree/authoring-worktree.component';
import { CODE_TOKENIZER, SubmissionCodeViewerComponent } from './submission-code-viewer.component';

const CALCULATOR_PATCH = [
  '@@ -3,2 +3,3 @@ public class Calculator {',
  ' int a;',
  '-int b;',
  '+int b = 1;',
  '+int c;',
  '\\ No newline at end of file',
].join('\n');

const diff: SubmissionDiff = {
  attemptId: 'a1',
  baseSha: 'a'.repeat(40),
  submittedSha: 'b'.repeat(40),
  truncated: false,
  files: [
    {
      path: 'src/Calculator.java',
      previousPath: null,
      status: 'MODIFIED',
      additions: 2,
      deletions: 1,
      patch: CALCULATOR_PATCH,
    },
    {
      path: 'src/Stats.java',
      previousPath: null,
      status: 'ADDED',
      additions: 1,
      deletions: 0,
      patch: '@@ -0,0 +1 @@\n+class Stats {}',
    },
    {
      path: 'img/logo.png',
      previousPath: null,
      status: 'ADDED',
      additions: 0,
      deletions: 0,
      patch: null,
    },
  ],
};

const sources: SubmissionFile[] = [
  { path: 'src/Main.java', content: 'class Main {\n  int x;\n}\n' },
];

describe('SubmissionCodeViewerComponent', () => {
  let fixture: ComponentFixture<SubmissionCodeViewerComponent>;
  let root: HTMLElement;

  const component = (): SubmissionCodeViewerComponent => fixture.componentInstance;
  const text = (): string => root.textContent ?? '';
  const rows = (path: string): HTMLElement[] =>
    Array.from(root.querySelectorAll<HTMLElement>(`.row[data-file="${path}"]`));
  const box = (path: string): HTMLElement | null =>
    root.querySelector<HTMLElement>(`article[data-file="${path}"]`);
  const flush = (): void => {
    TestBed.tick();
    fixture.detectChanges();
  };

  beforeEach(() => {
    // The worktree tree scrolls its current file into view; jsdom does not implement it.
    Element.prototype.scrollIntoView = vi.fn();
    TestBed.configureTestingModule({
      imports: [SubmissionCodeViewerComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideFakeI18n({ 'practicalReview.code.review.publishedOn': 'Published {{ date }}' }),
        {
          provide: CODE_TOKENIZER,
          useValue: (): Promise<() => never[][]> => Promise.resolve(() => []),
        },
      ],
    });
    fixture = TestBed.createComponent(SubmissionCodeViewerComponent);
    root = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('changesState', 'ready');
    fixture.componentRef.setInput('filesState', 'ready');
    fixture.componentRef.setInput('languageCode', 'JAVA');
  });

  it('uses the regional day for publication labels and tolerates missing or invalid timestamps', () => {
    expect(component().publishedLabel('2026-10-20T01:30:00Z')).toBe('Published 19/10/2026');
    expect(component().publishedLabel(null)).toBe('');
    expect(component().publishedLabel('invalid-date')).toBe('');
  });

  it('renders each hunk and each row with its old and new line numbers', () => {
    fixture.componentRef.setInput('diff', diff);
    flush();

    const calculator = rows('src/Calculator.java');
    expect(calculator.map(row => row.className)).toEqual([
      'row',
      'row row-del',
      'row row-add',
      'row row-add',
    ]);
    expect(calculator[0].getAttribute('data-old-line')).toBe('3');
    expect(calculator[0].getAttribute('data-new-line')).toBe('3');
    expect(calculator[1].getAttribute('data-old-line')).toBe('4');
    expect(calculator[1].hasAttribute('data-new-line')).toBe(false);
    expect(calculator[2].hasAttribute('data-old-line')).toBe(false);
    expect(calculator[2].getAttribute('data-new-line')).toBe('4');
    expect(calculator[3].getAttribute('data-new-line')).toBe('5');
    expect(calculator[2].textContent).toContain('int b = 1;');

    const hunks = box('src/Calculator.java')?.querySelectorAll('.hunk') ?? [];
    expect(hunks).toHaveLength(1);
    expect(hunks[0].textContent).toContain('@@ -3,2 +3,3 @@ public class Calculator {');
    expect(text()).toContain('practicalReview.code.row.added');
    expect(text()).toContain('practicalReview.code.row.removed');
  });

  it('shows the change counts and one box per changed file, in the tree too', () => {
    fixture.componentRef.setInput('diff', diff);
    flush();

    expect(text()).toContain('practicalReview.code.summary');
    expect(box('src/Calculator.java')).not.toBeNull();
    expect(box('src/Stats.java')).not.toBeNull();
    expect(root.querySelector('app-authoring-worktree')).not.toBeNull();
    expect(component().treePaths()).toHaveLength(3);
    expect(box('src/Calculator.java')?.querySelector('.stat-add')?.textContent).toContain('2');
    expect(box('src/Calculator.java')?.querySelector('.stat-del')?.textContent).toContain('1');
  });

  it('shows the message instead of rows when a patch is null', () => {
    fixture.componentRef.setInput('diff', diff);
    flush();

    const logo = box('img/logo.png');
    expect(logo?.querySelectorAll('.row')).toHaveLength(0);
    expect(logo?.textContent).toContain('practicalReview.code.diffUnavailable');
  });

  it('warns that not every file is shown when the diff is truncated', () => {
    fixture.componentRef.setInput('diff', { ...diff, truncated: true });
    flush();

    expect(root.querySelector('generic-callout')).not.toBeNull();
    expect(text()).toContain('practicalReview.code.truncated');
  });

  it('folds a box with the Visto check and unfolds it again', () => {
    fixture.componentRef.setInput('diff', diff);
    flush();
    expect(rows('src/Calculator.java').length).toBe(4);

    component().setFolded('src/Calculator.java', true);
    flush();
    expect(rows('src/Calculator.java').length).toBe(0);
    expect(box('src/Calculator.java')?.querySelector('.box-body')).toBeNull();

    component().toggleFolded('src/Calculator.java');
    flush();
    expect(rows('src/Calculator.java').length).toBe(4);
  });

  it('switches to the files view, which shows the whole selected file with one number column', () => {
    fixture.componentRef.setInput('diff', diff);
    fixture.componentRef.setInput('files', sources);
    flush();

    component().setView('files');
    flush();

    expect(component().view()).toBe('files');
    const file = box('src/Main.java');
    expect(file?.getAttribute('data-view')).toBe('files');
    const lines = Array.from(file?.querySelectorAll<HTMLElement>('.row') ?? []);
    expect(lines.map(line => line.getAttribute('data-new-line'))).toEqual(['1', '2', '3']);
    expect(lines[1].textContent).toContain('int x;');
    expect(file?.querySelectorAll('.ln')).toHaveLength(lines.length);
    expect(box('src/Calculator.java')).toBeNull();
  });

  it('ignores a folder picked in the tree and keeps the file on screen', () => {
    fixture.componentRef.setInput('files', [
      { path: 'src/a/One.java', content: 'class One {}\n' },
      { path: 'src/b/Two.java', content: 'class Two {}\n' },
    ]);
    fixture.componentRef.setInput('selectedPath', 'src/b/Two.java');
    component().setView('files');
    flush();
    const picked: string[] = [];
    component().selected.subscribe(path => picked.push(path));
    const tree = fixture.debugElement.query(By.directive(AuthoringWorktreeComponent))
      .componentInstance as AuthoringWorktreeComponent;

    // Folding a folder, or a segment of a compressed chain, reports the folder path.
    tree.selected.emit('src');
    tree.selected.emit('src/a');
    flush();

    expect(picked).toEqual([]);
    expect(box('src/b/Two.java')).not.toBeNull();
    expect(box('src/a/One.java')).toBeNull();

    tree.selected.emit('src/a/One.java');
    expect(picked).toEqual(['src/a/One.java']);
  });

  it('ignores unknown view values', () => {
    component().setView('comments');
    expect(component().view()).toBe('changes');
  });

  it('filters the tree and the boxes by path', () => {
    fixture.componentRef.setInput('diff', diff);
    flush();

    component().filter.set('stats');
    flush();

    expect(box('src/Stats.java')).not.toBeNull();
    expect(box('src/Calculator.java')).toBeNull();
    expect(
      component()
        .treePaths()
        .map(file => file.path),
    ).toEqual(['src/Stats.java']);
  });

  it('shows the state message and retries the changes when they fail', () => {
    fixture.componentRef.setInput('changesState', 'failed');
    fixture.componentRef.setInput('changesFailure', 'generic');
    flush();

    expect(text()).toContain('practicalReview.code.failed');
    let retried = 0;
    component().retryChanges.subscribe(() => (retried += 1));
    const retry = root.querySelector<HTMLElement>('generic-empty-state generic-button');
    retry?.click();
    expect(retried).toBe(1);
  });

  it('shows its own message for a missing submission and does not offer a retry', () => {
    fixture.componentRef.setInput('changesState', 'unavailable');
    fixture.componentRef.setInput('changesFailure', 'conflict');
    flush();

    expect(text()).toContain('practicalReview.code.noSubmission');
    expect(root.querySelector('generic-empty-state generic-button')).toBeNull();
  });

  it('shows the loading state of the view it is in', () => {
    fixture.componentRef.setInput('changesState', 'loading');
    flush();
    expect(text()).toContain('practicalReview.code.loadingChanges');

    component().setView('files');
    fixture.componentRef.setInput('filesState', 'loading');
    flush();
    expect(text()).toContain('practicalReview.code.loading');
  });

  it('says there are no changes when the submission equals the template', () => {
    fixture.componentRef.setInput('diff', { ...diff, files: [] });
    flush();

    expect(text()).toContain('practicalReview.code.noChanges');
    expect(root.querySelector('article')).toBeNull();
  });

  it('keeps the code as text, never as markup', () => {
    fixture.componentRef.setInput('diff', {
      ...diff,
      files: [
        {
          ...diff.files[1],
          patch: '@@ -0,0 +1 @@\n+<img src=x onerror=alert(1)>',
        },
      ],
    });
    flush();

    const row = rows('src/Stats.java')[0];
    expect(row.querySelector('img')).toBeNull();
    expect(row.textContent).toContain('<img src=x onerror=alert(1)>');
  });
});
