import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  HostListener,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericBadge, GenericButtonStyle, GenericEmptyState } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import {
  VpcrDiffFile,
  VpcrDiffLine,
  VpcrDiffLineKind,
  VpcrFileStatus,
  VpcrSide,
} from '../../data-access/review-challenge.models';

/** A line the reviewer picked in the structured diff. */
export interface VpcrDiffLinePick {
  readonly filePath: string;
  readonly kind: VpcrDiffLineKind;
  readonly oldLine: number | null;
  readonly newLine: number | null;
}

/** A selected inclusive range, as the authoring anchor composer shows it. */
export interface VpcrDiffSelection {
  readonly filePath: string;
  readonly side: VpcrSide;
  readonly startLine: number;
  readonly endLine: number;
}

/** Pointer travel, in pixels, before a press on a line counts as a drag. */
const DRAG_THRESHOLD_PX = 4;

/** Renders the backend's structured diff and lets a reviewer select a line. */
@Component({
  selector: 'app-vpcr-diff-viewer',
  standalone: true,
  imports: [GenericBadge, GenericButtonStyle, GenericEmptyState, TPipe],
  template: `
    <div
      class="vpcr-diff"
      role="group"
      [attr.aria-label]="'vpcr.codeChanges' | t"
      (keydown)="moveFocus($event)"
    >
      @for (file of files(); track file.path) {
        <section class="file">
          <header class="file-header">
            <span class="file-path">{{ file.path }}</span>
            <generic-badge size="sm" [tone]="statusTone(file.status)">
              {{ statusKey(file.status) | t }}
            </generic-badge>
            <span class="file-stats">
              <span class="additions">+{{ file.additions }}</span>
              <span class="deletions">-{{ file.deletions }}</span>
            </span>
          </header>
          <div class="hunks">
            @for (hunk of file.hunks; track $index; let hunkIndex = $index) {
              <div class="hunk-header">
                @@ -{{ hunk.oldStart }},{{ hunk.oldCount }} +{{ hunk.newStart }},{{ hunk.newCount }}
                @@
              </div>
              @for (line of hunk.lines; track $index; let lineIndex = $index) {
                <button
                  #lineButton
                  type="button"
                  genericButton
                  variant="quiet"
                  size="sm"
                  class="line"
                  [class.mode-toggle]="toggleMode()"
                  [class.line-added]="line.kind === 'ADD'"
                  [class.line-deleted]="line.kind === 'DEL'"
                  [class.line-context]="line.kind === 'CTX'"
                  [class.line-selected]="isSelected(file.path, line)"
                  [attr.aria-pressed]="isSelected(file.path, line)"
                  [attr.tabindex]="isTabStop(file.path, hunkIndex, lineIndex) ? 0 : -1"
                  [attr.data-line-key]="lineKey(file.path, hunkIndex, lineIndex)"
                  [attr.data-file-path]="file.path"
                  [attr.data-new-line]="line.newLine ?? ''"
                  [disabled]="!interactive() || !isLinePickable(line)"
                  (focus)="rememberLine(file.path, hunkIndex, lineIndex)"
                  (mousedown)="beginDrag($event, file.path, line)"
                  (click)="onLineClick($event, file.path, line)"
                >
                  @if (toggleMode()) {
                    <!-- The +/− says what a click does here; the row's aria-pressed carries it. -->
                    <span class="line-toggle" aria-hidden="true">
                      {{ toggleMark(file.path, line) }}
                    </span>
                  }
                  <span class="line-number">{{ line.oldLine ?? '' }}</span>
                  <span class="line-number">{{ line.newLine ?? '' }}</span>
                  <span class="line-sign" aria-hidden="true">{{ signOf(line.kind) }}</span>
                  @if (kindKey(line.kind); as kind) {
                    <!-- The colour says added or removed; this says it to a screen reader. -->
                    <span class="line-kind-word">{{ kind | t }}</span>
                  }
                  <span class="line-content">{{ line.content || ' ' }}</span>
                  @if (line.noNewlineAtEndOfFile) {
                    <span class="line-eof">{{ 'vpcr.noNewlineAtEnd' | t }}</span>
                  }
                </button>
              }
            }
          </div>
        </section>
      } @empty {
        <generic-empty-state
          appearance="plain"
          [title]="'vpcr.noFilesToDisplay' | t"
          [description]="'vpcr.previewRequired' | t"
        />
      }
    </div>
  `,
  styles: `
    .vpcr-diff {
      display: flex;
      flex-direction: column;
      gap: 1rem;
    }
    .file {
      border: 1px solid var(--border-subtle);
      border-radius: var(--radius-card);
      overflow: hidden;
      background: var(--bg-surface);
    }
    .file-header {
      display: flex;
      align-items: center;
      gap: 0.75rem;
      padding: 0.5rem 0.75rem;
      background: var(--bg-surface-alt);
      border-bottom: 1px solid var(--border-subtle);
    }
    .file-path {
      font-family: var(--font-mono);
      font-size: var(--fs-small);
      color: var(--text-primary);
      overflow-wrap: anywhere;
      flex: 1;
    }
    .file-stats {
      display: inline-flex;
      gap: 0.5rem;
      font-family: var(--font-mono);
      font-size: var(--fs-micro);
    }
    .additions {
      color: var(--accent-success);
    }
    .deletions {
      color: var(--accent-danger);
    }
    .hunks {
      overflow-x: auto;
    }
    .hunk-header {
      padding: 0.25rem 0.75rem;
      background: var(--bg-surface-alt);
      color: var(--text-secondary);
      font-family: var(--font-mono);
      font-size: var(--fs-micro);
      border-top: 1px solid var(--border-subtle);
    }
    .line {
      position: relative;
      display: grid;
      grid-template-columns: 3.5rem 3.5rem 1.25rem minmax(0, 1fr) auto;
      width: 100%;
      align-items: baseline;
      gap: 0;
      margin: 0;
      padding: 0;
      border: 0;
      border-radius: 0;
      background: transparent;
      color: var(--text-primary);
      font-family: var(--font-mono);
      font-size: var(--fs-small);
      text-align: left;
      white-space: pre;
      /* A row of code, not a button: the kit metrics would draw it 32px tall and bold. */
      height: auto;
      font-weight: 400;
    }
    .line.mode-toggle {
      /* +/− mark first, then the two numbers, the sign, the content and the eof note. */
      grid-template-columns: auto 3.5rem 3.5rem 1.25rem minmax(0, 1fr) auto;
    }
    .line-toggle {
      /* A fixed gutter: every row keeps its numbers aligned even when the mark is empty. */
      display: inline-block;
      width: 1.15ch;
      padding: 0 0.35rem;
      color: var(--text-secondary);
      text-align: center;
      user-select: none;
      font-weight: 600;
    }
    .line:not(:disabled):hover {
      background: var(--bg-surface-alt);
    }
    .line-added {
      box-shadow: inset 3px 0 0 var(--accent-success);
    }
    .line-deleted {
      box-shadow: inset 3px 0 0 var(--accent-danger);
    }
    .line-selected {
      background: var(--bg-surface-alt);
      outline: 2px solid var(--accent-primary);
      outline-offset: -2px;
    }
    .line-number {
      padding: 0 0.35rem;
      color: var(--text-secondary);
      text-align: right;
      border-right: 1px solid var(--border-subtle);
      user-select: none;
    }
    .line-sign {
      padding: 0 0.35rem;
      text-align: center;
      user-select: none;
    }
    .line-content {
      padding: 0 0.5rem;
      overflow-wrap: anywhere;
    }
    .line-eof {
      padding: 0 0.5rem;
      color: var(--text-secondary);
      font-size: var(--fs-micro);
      white-space: nowrap;
    }
    /* Out of the grid columns: the words a screen reader reads, invisible on screen. */
    .line-kind-word {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class VpcrDiffViewerComponent {
  readonly files = input<readonly VpcrDiffFile[]>([]);
  readonly interactive = input(true);
  readonly allowedSides = input<readonly VpcrSide[]>(['OLD', 'NEW']);
  readonly selection = input<VpcrDiffSelection | null>(null);
  /**
   * The selection style of both review screens: every line carries a visible +/− mark, a click
   * toggles it and a press-and-drag selects a range. A read-only diff leaves it off, so no line
   * shows a mark that does nothing.
   */
  readonly toggleMode = input(false);
  /** A line toggled in `toggleMode`: the parent decides whether it joins or leaves the range. */
  readonly lineToggled = output<VpcrDiffLinePick>();
  /** A range selected by dragging, always on the modified side. */
  readonly rangePicked = output<{
    readonly filePath: string;
    readonly startLine: number;
    readonly endLine: number;
  }>();

  /**
   * The line that owns the Tab stop of the diff. Every line used to be a stop, so a review of a
   * couple of hundred lines took a couple of hundred Tab presses to get past.
   */
  private readonly activeLine = signal<string | null>(null);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** The press a drag started on, null while no drag is in progress. */
  private dragStart: {
    filePath: string;
    number: number;
    x: number;
    y: number;
    element: HTMLElement;
  } | null = null;
  /** Whether the pointer travelled far enough during the press to count as a drag. */
  private dragMoved = false;
  /** Swallows the click that ends a drag on its own row, so it does not toggle the line twice. */
  private clickAfterDrag = false;

  constructor() {
    // A new diff leaves the line that held the Tab stop behind.
    effect(() => {
      this.files();
      this.activeLine.set(null);
    });
  }

  /** Position of a line in the diff: file, hunk and line. */
  protected lineKey(filePath: string, hunkIndex: number, lineIndex: number): string {
    return `${filePath}|${hunkIndex}|${lineIndex}`;
  }

  protected isTabStop(filePath: string, hunkIndex: number, lineIndex: number): boolean {
    const key = this.lineKey(filePath, hunkIndex, lineIndex);
    const active = this.activeLine();
    return active !== null ? active === key : this.firstPickableKey() === key;
  }

  /** The first line a reviewer can pick: where the Tab stop starts before anything is focused. */
  private firstPickableKey(): string | null {
    if (!this.interactive()) return null;
    for (const file of this.files()) {
      for (const [hunkIndex, hunk] of file.hunks.entries()) {
        for (const [lineIndex, line] of hunk.lines.entries()) {
          if (this.isLinePickable(line)) return this.lineKey(file.path, hunkIndex, lineIndex);
        }
      }
    }
    return null;
  }

  protected rememberLine(filePath: string, hunkIndex: number, lineIndex: number): void {
    this.activeLine.set(this.lineKey(filePath, hunkIndex, lineIndex));
  }

  /** The arrow keys walk the lines of the diff: the whole review is one Tab stop. */
  protected moveFocus(event: KeyboardEvent): void {
    if (!['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key)) return;
    const buttons = Array.from(
      this.host.nativeElement.querySelectorAll<HTMLButtonElement>('button.line:not(:disabled)'),
    );
    if (!buttons.length) return;
    const current = buttons.indexOf(document.activeElement as HTMLButtonElement);
    const target =
      event.key === 'Home'
        ? 0
        : event.key === 'End'
          ? buttons.length - 1
          : current < 0
            ? 0
            : event.key === 'ArrowDown'
              ? Math.min(current + 1, buttons.length - 1)
              : Math.max(current - 1, 0);
    // The keys belong to the list even at its ends: the page must not scroll instead.
    event.preventDefault();
    if (target === current) return;
    buttons[target].focus();
  }

  /** The words that say what the colour of the line says; a context line says nothing extra. */
  protected kindKey(kind: VpcrDiffLineKind): string | null {
    if (kind === 'ADD') return 'vpcr.diffLineAdded';
    if (kind === 'DEL') return 'vpcr.diffLineRemoved';
    return null;
  }

  protected signOf(kind: VpcrDiffLineKind): string {
    if (kind === 'ADD') return '+';
    if (kind === 'DEL') return '-';
    return ' ';
  }

  protected statusKey(status: VpcrFileStatus): string {
    const keys: Record<string, string> = {
      ADDED: 'vpcr.fileStatusAdded',
      DELETED: 'vpcr.fileStatusRemoved',
      MODIFIED: 'vpcr.fileStatusModified',
      UNCHANGED: 'vpcr.fileStatusUnchanged',
    };
    return keys[status] ?? 'vpcr.fileStatusUnknown';
  }

  protected statusTone(status: VpcrFileStatus): 'success' | 'danger' | 'primary' | 'neutral' {
    if (status === 'ADDED') return 'success';
    if (status === 'DELETED') return 'danger';
    if (status === 'MODIFIED') return 'primary';
    return 'neutral';
  }

  protected isSelected(filePath: string, line: VpcrDiffLine): boolean {
    const selection = this.selection();
    if (selection?.filePath !== filePath) return false;
    const number = selection.side === 'OLD' ? line.oldLine : line.newLine;
    return number !== null && number >= selection.startLine && number <= selection.endLine;
  }

  protected isLinePickable(line: VpcrDiffLine): boolean {
    if (line.kind === 'DEL') return this.allowedSides().includes('OLD');
    if (line.kind === 'ADD') return this.allowedSides().includes('NEW');
    return this.allowedSides().length > 0;
  }

  /** The +/− a line shows in toggle mode: what its click would do, empty when it cannot. */
  protected toggleMark(filePath: string, line: VpcrDiffLine): string {
    if (!this.toggleMode() || !this.interactive() || !this.isLinePickable(line)) return '';
    return this.isSelected(filePath, line) ? '−' : '+';
  }

  /** A press on a line in `toggleMode` may become a click or a drag; the move decides which. */
  protected beginDrag(event: MouseEvent, filePath: string, line: VpcrDiffLine): void {
    if (!this.toggleMode()) return;
    // Keep the text of the code from selecting while the pointer travels, but focus the row so
    // the arrow-key walk still starts from the pressed line.
    event.preventDefault();
    (event.currentTarget as HTMLElement).focus();
    if (!this.interactive() || !this.isLinePickable(line) || line.newLine === null) return;
    this.dragStart = {
      filePath,
      number: line.newLine,
      x: event.clientX,
      y: event.clientY,
      element: event.currentTarget as HTMLElement,
    };
    this.dragMoved = false;
    this.clickAfterDrag = false;
  }

  /** While a press travels, every hovered line of the same file re-anchors the live range. */
  @HostListener('document:mousemove', ['$event'])
  protected onDragMove(event: MouseEvent): void {
    const start = this.dragStart;
    if (!start) return;
    // A release outside the window never reaches the document: with no button down the press is
    // over, so hovering a line must not keep moving the range on its own.
    if (event.buttons === 0) {
      this.dragStart = null;
      return;
    }
    if (!this.dragMoved) {
      const distance = Math.hypot(event.clientX - start.x, event.clientY - start.y);
      if (distance < DRAG_THRESHOLD_PX) return;
      this.dragMoved = true;
    }
    const hovered = this.lineAt(event.clientX, event.clientY);
    if (hovered?.filePath !== start.filePath) return;
    const line = this.lineWithNumber(hovered.filePath, hovered.number);
    if (!line || !this.isLinePickable(line)) return;
    this.rangePicked.emit({
      filePath: start.filePath,
      startLine: Math.min(start.number, hovered.number),
      endLine: Math.max(start.number, hovered.number),
    });
  }

  /** The release ends the drag; a press that never travelled still counts as a click. */
  /**
   * Only a release over the pressed row closes with a click on that row: a drag that ends over
   * another row closes on their common container, where there is no click to swallow — arming
   * anyway would eat the next pointer click on any line.
   */
  @HostListener('document:mouseup', ['$event'])
  protected onDragEnd(event: MouseEvent): void {
    const start = this.dragStart;
    if (!start) return;
    const releasedOn = event.target instanceof Element ? event.target.closest('button.line') : null;
    this.clickAfterDrag = this.dragMoved && releasedOn === start.element;
    this.dragStart = null;
  }

  /** A click toggles the line; the parent decides whether it joins or leaves the range. */
  protected onLineClick(event: MouseEvent, filePath: string, line: VpcrDiffLine): void {
    // Only a pointer click can be the tail of a drag: a keyboard activation (detail 0) never is,
    // and swallowing it would leave the first Enter after a drag doing nothing.
    const endsDrag = this.clickAfterDrag && event.detail > 0;
    this.clickAfterDrag = false;
    this.dragMoved = false;
    if (endsDrag) return;
    this.lineToggled.emit({
      filePath,
      kind: line.kind,
      oldLine: line.oldLine,
      newLine: line.newLine,
    });
  }

  /** The row under the pointer, by its file and modified-side number. */
  private lineAt(x: number, y: number): { filePath: string; number: number } | null {
    const element = document.elementFromPoint(x, y)?.closest<HTMLElement>('[data-file-path]');
    if (!element) return null;
    const filePath = element.dataset['filePath'];
    const raw = element.dataset['newLine'];
    if (!filePath || !raw) return null;
    return { filePath, number: Number(raw) };
  }

  /** The line of a file that carries a modified-side number: each number appears once. */
  private lineWithNumber(filePath: string, number: number): VpcrDiffLine | null {
    const file = this.files().find(entry => entry.path === filePath);
    if (!file) return null;
    for (const hunk of file.hunks) {
      for (const line of hunk.lines) {
        if (line.newLine === number) return line;
      }
    }
    return null;
  }
}
