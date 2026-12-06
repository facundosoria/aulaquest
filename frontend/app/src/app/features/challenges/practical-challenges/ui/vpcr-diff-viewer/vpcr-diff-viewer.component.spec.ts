import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n, provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { VpcrDiffFile } from '../../data-access/review-challenge.models';
import { VpcrDiffViewerComponent } from './vpcr-diff-viewer.component';

const file: VpcrDiffFile = {
  path: 'src/Main.java',
  status: 'MODIFIED',
  additions: 1,
  deletions: 1,
  hunks: [
    {
      oldStart: 1,
      oldCount: 1,
      newStart: 1,
      newCount: 1,
      lines: [
        { kind: 'DEL', oldLine: 1, newLine: null, content: 'old', noNewlineAtEndOfFile: false },
        { kind: 'ADD', oldLine: null, newLine: 1, content: 'new', noNewlineAtEndOfFile: true },
        { kind: 'CTX', oldLine: 2, newLine: 2, content: 'same', noNewlineAtEndOfFile: false },
      ],
    },
  ],
};

describe('VpcrDiffViewerComponent', () => {
  let fixture: ComponentFixture<VpcrDiffViewerComponent>;
  let component: VpcrDiffViewerComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [VpcrDiffViewerComponent],
      providers: [provideFakeI18n()],
    })
      .overrideComponent(VpcrDiffViewerComponent, { set: { template: '' } })
      .compileComponents();

    fixture = TestBed.createComponent(VpcrDiffViewerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('files', [file]);
    fixture.detectChanges();
  });

  function call<T>(name: string, ...args: unknown[]): T {
    return (component as unknown as Record<string, (...values: unknown[]) => T>)[name](...args);
  }

  afterEach(() => {
    Reflect.deleteProperty(document, 'elementFromPoint');
  });

  it('emits the line side and numbers without inventing missing values', () => {
    const emitted = vi.fn();
    component.lineToggled.subscribe(emitted);

    call('onLineClick', mouseEvent(0, 0), 'src/Main.java', file.hunks[0].lines[1]);

    expect(emitted).toHaveBeenCalledWith({
      filePath: 'src/Main.java',
      kind: 'ADD',
      oldLine: null,
      newLine: 1,
    });
  });

  it('highlights the inclusive selected range on the chosen side', () => {
    fixture.componentRef.setInput('selection', {
      filePath: 'src/Main.java',
      side: 'NEW',
      startLine: 1,
      endLine: 1,
    });
    fixture.detectChanges();

    expect(call('isSelected', 'src/Main.java', file.hunks[0].lines[1])).toBe(true);
    expect(call('isSelected', 'src/Main.java', file.hunks[0].lines[0])).toBe(false);
  });

  it('disables deleted lines when only NEW-side selection is allowed', () => {
    fixture.componentRef.setInput('allowedSides', ['NEW']);

    expect(call('isLinePickable', file.hunks[0].lines[0])).toBe(false);
    expect(call('isLinePickable', file.hunks[0].lines[1])).toBe(true);
    expect(call('isLinePickable', file.hunks[0].lines[2])).toBe(true);
  });

  it('describes every line kind and file status', () => {
    expect(call('signOf', 'ADD')).toBe('+');
    expect(call('signOf', 'DEL')).toBe('-');
    expect(call('signOf', 'CTX')).toBe(' ');
    expect(call('kindKey', 'ADD')).toBe('vpcr.diffLineAdded');
    expect(call('kindKey', 'DEL')).toBe('vpcr.diffLineRemoved');
    expect(call('kindKey', 'CTX')).toBeNull();
    expect(call('statusKey', 'ADDED')).toBe('vpcr.fileStatusAdded');
    expect(call('statusTone', 'DELETED')).toBe('danger');
  });

  it('toggles the pressed line when the composer asks for it', () => {
    fixture.componentRef.setInput('toggleMode', true);
    const toggled = vi.fn();
    component.lineToggled.subscribe(toggled);

    call('onLineClick', mouseEvent(0, 0), 'src/Main.java', file.hunks[0].lines[1]);

    expect(toggled).toHaveBeenCalledWith({
      filePath: 'src/Main.java',
      kind: 'ADD',
      oldLine: null,
      newLine: 1,
    });
  });

  it('sends the exact range a drag covers, from the pressed line to the hovered one', () => {
    fixture.componentRef.setInput('toggleMode', true);
    const ranges = vi.fn();
    component.rangePicked.subscribe(ranges);

    stubElementFromPoint(rowAt('src/Main.java', 2));
    const row = lineRow();
    call('beginDrag', mouseEvent(0, 0, row), 'src/Main.java', file.hunks[0].lines[1]);
    call('onDragMove', mouseEvent(0, 30));

    expect(ranges).toHaveBeenCalledWith({
      filePath: 'src/Main.java',
      startLine: 1,
      endLine: 2,
    });
    call('onDragEnd', mouseEvent(0, 30, row));
  });

  it('swallows the click that ends a drag on its own row, so the line is not toggled twice', () => {
    fixture.componentRef.setInput('toggleMode', true);
    const toggled = vi.fn();
    component.lineToggled.subscribe(toggled);

    stubElementFromPoint(rowAt('src/Main.java', 2));
    const row = lineRow();
    call('beginDrag', mouseEvent(0, 0, row), 'src/Main.java', file.hunks[0].lines[1]);
    call('onDragMove', mouseEvent(0, 30));
    call('onDragEnd', mouseEvent(0, 30, row));
    call('onLineClick', mouseEvent(0, 0), 'src/Main.java', file.hunks[0].lines[1]);

    expect(toggled).not.toHaveBeenCalled();
  });

  it('still toggles on the keyboard right after a drag, which no pointer click ends', () => {
    fixture.componentRef.setInput('toggleMode', true);
    const toggled = vi.fn();
    component.lineToggled.subscribe(toggled);

    // The drag ends over another row, so no click reaches the pressed line: nothing is armed,
    // and the next activation, which comes from the keyboard (detail 0), goes through.
    stubElementFromPoint(rowAt('src/Main.java', 2));
    const row = lineRow();
    call('beginDrag', mouseEvent(0, 0, row), 'src/Main.java', file.hunks[0].lines[1]);
    call('onDragMove', mouseEvent(0, 30));
    call('onDragEnd', mouseEvent(0, 30, row, 1, lineRow()));
    call('onLineClick', mouseEvent(0, 0, undefined, 0), 'src/Main.java', file.hunks[0].lines[1]);

    expect(toggled).toHaveBeenCalledTimes(1);
  });

  it('takes the first pointer click after a drag that ended over another row', () => {
    fixture.componentRef.setInput('toggleMode', true);
    const toggled = vi.fn();
    component.lineToggled.subscribe(toggled);

    // That release closed on the container, not on a line: there is no tail click to swallow,
    // so the next pointer click on any line is a fresh toggle, not a wasted one.
    stubElementFromPoint(rowAt('src/Main.java', 2));
    const row = lineRow();
    call('beginDrag', mouseEvent(0, 0, row), 'src/Main.java', file.hunks[0].lines[1]);
    call('onDragMove', mouseEvent(0, 30));
    call('onDragEnd', mouseEvent(0, 30, row, 1, lineRow()));
    call('onLineClick', mouseEvent(0, 0), 'src/Main.java', file.hunks[0].lines[1]);

    expect(toggled).toHaveBeenCalledTimes(1);
  });

  it('stays a click while the pointer barely moves', () => {
    fixture.componentRef.setInput('toggleMode', true);
    const ranges = vi.fn();
    const toggled = vi.fn();
    component.rangePicked.subscribe(ranges);
    component.lineToggled.subscribe(toggled);

    stubElementFromPoint(rowAt('src/Main.java', 2));
    const row = lineRow();
    call('beginDrag', mouseEvent(0, 0, row), 'src/Main.java', file.hunks[0].lines[1]);
    call('onDragMove', mouseEvent(1, 1));
    call('onDragEnd', mouseEvent(1, 1, row));
    call('onLineClick', mouseEvent(0, 0), 'src/Main.java', file.hunks[0].lines[1]);

    expect(ranges).not.toHaveBeenCalled();
    expect(toggled).toHaveBeenCalledTimes(1);
  });

  it('stops the drag when no button is down, after a release outside the window', () => {
    fixture.componentRef.setInput('toggleMode', true);
    const ranges = vi.fn();
    component.rangePicked.subscribe(ranges);

    stubElementFromPoint(rowAt('src/Main.java', 2));
    const row = lineRow();
    call('beginDrag', mouseEvent(0, 0, row), 'src/Main.java', file.hunks[0].lines[1]);
    call('onDragMove', mouseEvent(0, 30));
    expect(ranges).toHaveBeenCalledTimes(1);

    // The release happened outside the window, so no mouseup reaches the document: the next move
    // arrives with no button down and must not keep moving the range on hover.
    call('onDragMove', { ...mouseEvent(0, 60), buttons: 0 });
    call('onDragMove', mouseEvent(0, 90));

    expect(ranges).toHaveBeenCalledTimes(1);
  });
});

/** A detached row-shaped element: `closest('button.line')` must resolve it, as on screen. */
function lineRow(): HTMLElement {
  const row = document.createElement('button');
  row.className = 'line';
  return row;
}

/** A detached row with the attributes the drag reads, standing in for the one under the pointer. */
function rowAt(filePath: string, newLine: number): HTMLElement {
  const row = document.createElement('button');
  row.dataset['filePath'] = filePath;
  row.dataset['newLine'] = String(newLine);
  return row;
}

/**
 * The mouse event shape beginDrag, onDragMove, onDragEnd and onLineClick read. `detail` is 1 for
 * a pointer click and 0 for the click a keyboard activation produces; `target` is what the
 * pointer released over, the pressed row itself when it stays on it.
 */
function mouseEvent(
  clientX: number,
  clientY: number,
  currentTarget?: HTMLElement,
  detail = 1,
  target?: HTMLElement,
): MouseEvent {
  const element = currentTarget ?? document.createElement('button');
  return {
    clientX,
    clientY,
    detail,
    currentTarget: element,
    target: target ?? element,
    preventDefault: () => undefined,
  } as unknown as MouseEvent;
}

/**
 * jsdom has no elementFromPoint, so the drag's hover lookup is pointed at a known row for the
 * duration of the test.
 */
function stubElementFromPoint(row: HTMLElement | null): void {
  Object.defineProperty(document, 'elementFromPoint', {
    configurable: true,
    value: () => row,
  });
}

describe('VpcrDiffViewerComponent focus', () => {
  let fixture: ComponentFixture<VpcrDiffViewerComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [VpcrDiffViewerComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(VpcrDiffViewerComponent);
    fixture.componentRef.setInput('files', [file]);
    fixture.detectChanges();
  });

  const buttons = (): HTMLButtonElement[] =>
    Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button.line'),
    );

  it('offers the whole diff as one Tab stop and walks it with the arrow keys', () => {
    expect(buttons()).toHaveLength(3);
    const stops = buttons().filter(button => button.getAttribute('tabindex') === '0');
    expect(stops).toHaveLength(1);

    stops[0].focus();
    fixture.detectChanges();
    stops[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    fixture.detectChanges();

    const after = buttons().filter(button => button.getAttribute('tabindex') === '0');
    expect(after).toHaveLength(1);
    expect(after[0]).not.toBe(stops[0]);
    expect(document.activeElement).toBe(after[0]);
  });

  it('says what the colour of the line says, for a screen reader', () => {
    const [deleted, added] = buttons();

    expect(deleted.textContent).toContain('Eliminada');
    expect(added.textContent).toContain('Agregada');
    // The sign stays out of the name: the word carries the meaning.
    expect(deleted.querySelector('[aria-hidden="true"]')?.textContent).toBe('-');
  });

  it('marks each line with the + or − of its click, in toggle mode', () => {
    fixture.componentRef.setInput('toggleMode', true);
    fixture.componentRef.setInput('allowedSides', ['NEW']);
    fixture.detectChanges();

    const [deleted, added, context] = buttons();
    const mark = (line: HTMLButtonElement): string | null | undefined =>
      line.querySelector('.line-toggle')?.textContent?.trim();
    // The deleted line is not pickable on the modified side: its mark stays empty, not a lie.
    expect(mark(deleted)).toBe('');
    expect(mark(added)).toBe('+');
    expect(mark(context)).toBe('+');

    fixture.componentRef.setInput('selection', {
      filePath: 'src/Main.java',
      side: 'NEW',
      startLine: 1,
      endLine: 1,
    });
    fixture.detectChanges();
    expect(mark(added)).toBe('−');
  });
});
