import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  afterEveryRender,
  computed,
  inject,
  input,
  output,
} from '@angular/core';

import { MonacoTreeElement, NgxMonacoTreeComponent } from 'ngx-monaco-tree';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { RiskyPathMatch } from '../../data-access/risky-paths';

export interface WorktreeContext {
  readonly directory: string;
  readonly target?: { readonly path: string; readonly isFolder: boolean };
  readonly x: number;
  readonly y: number;
  readonly origin: HTMLElement;
}

/** Status a worktree row shows against the saved baseline or the pending proposal. */
export type AuthoringWorktreeStatusKind = 'new' | 'modified' | 'deleted';

/** One row status; `proposed` marks a change waiting for the professor decision. */
export interface AuthoringWorktreeStatus {
  readonly path: string;
  readonly kind: AuthoringWorktreeStatusKind;
  readonly proposed?: boolean;
}

/** Keep the library's nested tree and folder expansion, adding keyboard and context integration. */
@Component({
  selector: 'app-authoring-worktree',
  imports: [NgxMonacoTreeComponent, TPipe],
  host: { '(keydown)': 'onKeydown($event)' },
  template: `
    <div role="tree" [attr.aria-label]="'practicalAuthoringV2.projectFiles' | t">
      <monaco-tree
        [tree]="tree()"
        [currentFile]="selectedPath()"
        (currentFileChange)="onSelection($event)"
        [theme]="theme()"
        width="100%"
        height="100%"
      />
    </div>
  `,
  styleUrls: ['./authoring-worktree.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuthoringWorktreeComponent {
  readonly tree = input.required<MonacoTreeElement[]>();
  readonly selectedPath = input<string | null>(null);
  readonly theme = input<'vs-dark' | 'vs-light'>('vs-dark');
  /** File statuses against the saved baseline and the pending proposal. */
  readonly statuses = input<readonly AuthoringWorktreeStatus[]>([]);
  /** Paths the professor can include in or exclude from the current proposal. */
  readonly selectableChangePaths = input<readonly string[]>([]);
  /** Proposal paths currently included in the ACCEPT subset. */
  readonly selectedChangePaths = input<readonly string[]>([]);
  /** Risky files by repo-relative path; each one gets a warning icon whose tone follows its level. */
  readonly risks = input<ReadonlyMap<string, RiskyPathMatch>>(new Map());
  readonly selected = output<string>();
  readonly changeToggled = output<string>();
  readonly contextRequested = output<WorktreeContext>();
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly i18n = inject(I18nPort);
  private readonly statusByPath = computed(
    () => new Map(this.statuses().map(status => [status.path, status])),
  );
  private readonly selectablePaths = computed(() => new Set(this.selectableChangePaths()));
  private readonly includedPaths = computed(() => new Set(this.selectedChangePaths()));

  constructor() {
    const element = this.host.nativeElement;
    const contextListener = (event: MouseEvent): void => {
      const row = this.elementFromEvent<HTMLElement>(event, '.monaco-tree-row');
      if (!row) return;
      event.preventDefault();
      event.stopPropagation();
      event.stopImmediatePropagation();
      const segment = this.elementFromEvent<HTMLButtonElement>(event, '[data-tree-segment-path]');
      const path = segment?.dataset['treeSegmentPath'] ?? this.pathOf(row);
      const isFolder = !!segment || !!row.querySelector('.monaco-tree-arrow');
      this.contextRequested.emit({
        directory: isFolder ? path : path.slice(0, Math.max(0, path.lastIndexOf('/'))),
        target: { path, isFolder },
        x: event.clientX,
        y: event.clientY,
        origin: segment ?? row,
      });
    };
    const selectionListener = (event: MouseEvent): void => {
      const segment = this.elementFromEvent<HTMLButtonElement>(event, '[data-tree-segment-path]');
      if (!segment) return;
      event.preventDefault();
      event.stopPropagation();
      const path = segment.dataset['treeSegmentPath'];
      if (path) this.selected.emit(path);
    };
    element.addEventListener('contextmenu', contextListener, { capture: true });
    element.addEventListener('click', selectionListener, { capture: true });
    inject(DestroyRef).onDestroy(() => {
      element.removeEventListener('contextmenu', contextListener, { capture: true });
      element.removeEventListener('click', selectionListener, { capture: true });
    });
    afterEveryRender(() => this.decorateRows());
  }

  onSelection(path: string | null): void {
    if (path) this.selected.emit(path);
  }
  private rows(): HTMLElement[] {
    return Array.from(this.host.nativeElement.querySelectorAll<HTMLElement>('.monaco-tree-row'));
  }
  private elementFromEvent<T extends HTMLElement>(event: Event, selector: string): T | null {
    for (const target of event.composedPath()) {
      if (target instanceof HTMLElement) {
        const match = target.closest<T>(selector);
        if (match && this.host.nativeElement.contains(match)) return match;
      }
    }
    return null;
  }
  private pathOf(row: HTMLElement): string {
    const parts: string[] = [];
    let element: HTMLElement | null = row.parentElement;
    while (element && element !== this.host.nativeElement) {
      if (element.tagName.toLowerCase() === 'monaco-tree-file') {
        const name = element.querySelector<HTMLElement>(
          ':scope > .monaco-tree-row .monaco-tree-name',
        );
        if (name) {
          const treePath = name.dataset['treePath'] ?? name.textContent ?? '';
          parts.unshift(...treePath.split('/').filter(Boolean));
        }
      }
      element = element.parentElement;
    }
    return parts.join('/');
  }
  private decorateRows(): void {
    const rows = this.rows();
    const focused = rows.find(row => row.contains(document.activeElement));
    const active = rows.find(row => this.pathOf(row) === this.selectedPath());
    for (const row of rows) {
      const path = this.pathOf(row);
      const file = !row.querySelector('.monaco-tree-arrow');
      const status = file ? this.statusByPath().get(path) : undefined;
      const selectable = file && this.selectablePaths().has(path);
      const included = selectable && this.includedPaths().has(path);
      const hiddenTests = this.isRootTestsFolder(row, path);
      const risk = file ? this.risks().get(path) : undefined;
      row.setAttribute('role', 'treeitem');
      row.setAttribute(
        'aria-label',
        [
          path,
          hiddenTests ? this.i18n.t('practicalAuthoringV2.status.hiddenTestsAria') : '',
          risk ? this.riskLevelLabel(risk) : '',
          status ? this.statusLabel(status.kind) : '',
          status?.proposed ? this.i18n.t('practicalAuthoringV2.status.proposed') : '',
          selectable
            ? this.i18n.t(
                included
                  ? 'practicalAuthoringV2.status.included'
                  : 'practicalAuthoringV2.status.excluded',
              )
            : '',
        ]
          .filter(Boolean)
          .join(', '),
      );
      row.setAttribute('aria-level', String(path.split('/').length));
      const selectedPath = this.selectedPath();
      row.setAttribute(
        'aria-selected',
        String(
          path === selectedPath ||
            (!!selectedPath &&
              (path.startsWith(`${selectedPath}/`) || selectedPath.startsWith(`${path}/`))),
        ),
      );
      row.tabIndex = row === (focused ?? active ?? rows[0]) ? 0 : -1;
      const arrow = row.querySelector('.monaco-tree-arrow');
      if (arrow) row.setAttribute('aria-expanded', String(arrow.classList.contains('open')));
      row.querySelector('img')?.setAttribute('alt', '');
      row.classList.toggle('worktree-file-new', status?.kind === 'new');
      row.classList.toggle('worktree-file-modified', status?.kind === 'modified');
      row.classList.toggle('worktree-file-deleted', status?.kind === 'deleted');
      this.decoratePathSegments(row, path, selectedPath);
      this.decorateStatus(row, path, status, selectable, included);
      this.decorateHiddenTests(row, hiddenTests);
      this.decorateRisk(row, risk);
    }
  }
  private statusLabel(kind: AuthoringWorktreeStatusKind): string {
    return this.i18n.t(`practicalAuthoringV2.status.${kind}`);
  }
  private decorateStatus(
    row: HTMLElement,
    path: string,
    status: AuthoringWorktreeStatus | undefined,
    selectable: boolean,
    included: boolean,
  ): void {
    const name = row.querySelector<HTMLElement>('.monaco-tree-name');
    if (!name) return;
    let marker = name.querySelector<HTMLElement>('[data-worktree-status]');
    if (!status) {
      marker?.remove();
    } else {
      if (!marker) {
        marker = document.createElement('span');
        marker.className = 'worktree-status';
        marker.dataset['worktreeStatus'] = '';
        marker.setAttribute('aria-hidden', 'true');
        name.append(marker);
      }
      marker.textContent = this.i18n.t(
        status.proposed
          ? 'practicalAuthoringV2.status.proposed'
          : `practicalAuthoringV2.status.${status.kind}`,
      );
    }
    let includeState = name.querySelector<HTMLElement>('[data-worktree-include-state]');
    if (!selectable) {
      includeState?.remove();
      return;
    }
    if (!includeState) {
      includeState = document.createElement('span');
      includeState.className = 'worktree-status';
      includeState.dataset['worktreeIncludeState'] = '';
      includeState.setAttribute('aria-hidden', 'true');
      name.append(includeState);
    }
    includeState.textContent = this.i18n.t(
      included ? 'practicalAuthoringV2.status.included' : 'practicalAuthoringV2.status.excluded',
    );
  }
  /**
   * Marks the root tests/ folder, including a compressed chain such as
   * tests/src/test/java. A nested folder below it and an unrelated
   * src/tests folder are not marked.
   */
  private isRootTestsFolder(row: HTMLElement, path: string): boolean {
    if (!row.querySelector('.monaco-tree-arrow')) return false;
    if (path !== 'tests' && !path.startsWith('tests/')) return false;
    const parent = this.parentFolderPath(row);
    return parent !== 'tests' && !parent.startsWith('tests/');
  }
  private parentFolderPath(row: HTMLElement): string {
    const own = row.closest('monaco-tree-file');
    const parent = own?.parentElement?.closest('monaco-tree-file');
    const parentRow = parent?.querySelector<HTMLElement>(':scope > .monaco-tree-row');
    return parentRow ? this.pathOf(parentRow) : '';
  }
  private riskLevelLabel(risk: RiskyPathMatch): string {
    return this.i18n.t(`practicalAuthoringV2.risk.level.${risk.level}`);
  }
  /** Warns on a file that breaks running or grading when edited by hand, toned by its risk level. */
  private decorateRisk(row: HTMLElement, risk: RiskyPathMatch | undefined): void {
    const name = row.querySelector<HTMLElement>('.monaco-tree-name');
    if (!name) return;
    let marker = name.querySelector<HTMLElement>('[data-worktree-risk]');
    if (!risk) {
      marker?.remove();
      return;
    }
    const label = `${this.riskLevelLabel(risk)} ${this.i18n.t(risk.messageKey)}`;
    if (!marker) {
      marker = document.createElement('i');
      marker.dataset['worktreeRisk'] = '';
      marker.setAttribute('role', 'img');
      name.append(marker);
    }
    marker.className = `codicon codicon-warning worktree-risk worktree-risk-${risk.level}`;
    marker.setAttribute('aria-label', label);
    marker.title = label;
  }
  private decorateHiddenTests(row: HTMLElement, hiddenTests: boolean): void {
    const name = row.querySelector<HTMLElement>('.monaco-tree-name');
    if (!name) return;
    let marker = name.querySelector<HTMLElement>('[data-worktree-hidden-tests]');
    if (!hiddenTests) {
      marker?.remove();
      return;
    }
    if (!marker) {
      marker = document.createElement('span');
      marker.className = 'worktree-status worktree-hidden-tests';
      marker.dataset['worktreeHiddenTests'] = '';
      marker.setAttribute('aria-hidden', 'true');
      name.append(marker);
    }
    marker.textContent = this.i18n.t('practicalAuthoringV2.status.hiddenTests');
  }
  private decoratePathSegments(row: HTMLElement, path: string, selectedPath: string | null): void {
    const name = row.querySelector<HTMLElement>('.monaco-tree-name');
    if (!name) return;
    const treePath = name.dataset['treePath'] ?? name.textContent?.trim() ?? '';
    name.dataset['treePath'] = treePath;
    if (name.dataset['segmentsDecorated'] === 'true') {
      name.querySelectorAll<HTMLButtonElement>('[data-tree-segment-path]').forEach(segment => {
        segment.setAttribute(
          'aria-current',
          String(segment.dataset['treeSegmentPath'] === selectedPath),
        );
      });
      return;
    }
    if (!treePath.includes('/')) return;
    name.dataset['segmentsDecorated'] = 'true';
    const segments = treePath.split('/');
    const fragment = document.createDocumentFragment();
    const suffix = `/${treePath}`;
    const ancestorPath = path.endsWith(suffix) ? path.slice(0, -suffix.length) : '';
    let segmentPath = ancestorPath;
    segments.forEach((segment, index) => {
      segmentPath = segmentPath ? `${segmentPath}/${segment}` : segment;
      if (index > 0) {
        const separator = document.createElement('span');
        separator.className = 'worktree-path-separator';
        separator.setAttribute('aria-hidden', 'true');
        separator.textContent = '/';
        fragment.append(separator);
      }
      const button = document.createElement('button');
      button.type = 'button';
      button.tabIndex = -1;
      button.className = 'worktree-path-segment';
      button.dataset['treeSegmentPath'] = segmentPath;
      button.setAttribute('aria-label', `/${segmentPath}`);
      button.setAttribute('aria-current', String(selectedPath === segmentPath));
      button.textContent = segment;
      fragment.append(button);
    });
    name.replaceChildren(fragment);
  }
  onKeydown(event: KeyboardEvent): void {
    const segment =
      event.target instanceof HTMLElement
        ? event.target.closest<HTMLElement>('[data-tree-segment-path]')
        : null;
    if (segment && (event.key === 'Enter' || event.key === ' ')) return;
    const row =
      event.target instanceof HTMLElement
        ? event.target.closest<HTMLElement>('.monaco-tree-row')
        : null;
    if (!row) return;
    const rows = this.rows();
    const index = rows.indexOf(row);
    const path = this.pathOf(row);
    let target: HTMLElement | undefined;
    if (event.key === 'ArrowDown') target = rows[Math.min(index + 1, rows.length - 1)];
    else if (event.key === 'ArrowUp') target = rows[Math.max(index - 1, 0)];
    else if (event.key === 'Home') target = rows[0];
    else if (event.key === 'End') target = rows.at(-1);
    else if (event.key === ' ' && this.selectablePaths().has(path)) {
      event.preventDefault();
      event.stopPropagation();
      this.changeToggled.emit(path);
      return;
    } else if (event.key === 'Enter' || event.key === ' ') row.click();
    else if (event.key === 'ArrowRight') {
      if (row.getAttribute('aria-expanded') === 'false') row.click();
      else if (row.getAttribute('aria-expanded') === 'true') target = rows[index + 1];
    } else if (event.key === 'ArrowLeft') {
      if (row.getAttribute('aria-expanded') === 'true') row.click();
      else
        target =
          row.parentElement?.parentElement
            ?.closest('monaco-tree-file')
            ?.querySelector<HTMLElement>(':scope > .monaco-tree-row') ?? undefined;
    } else return;
    event.preventDefault();
    event.stopPropagation();
    if (target) {
      rows.forEach(item => (item.tabIndex = item === target ? 0 : -1));
      target.focus();
    }
  }
}
