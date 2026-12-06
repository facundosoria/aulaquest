import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCheckbox,
  GenericIcon,
  GenericSpinner,
  GenericStatusLabel,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';

import { contentPreviewKindOf } from '../../data-access/content-preview';
import {
  CourseContent,
  isPrivateRepository,
  repositoryName,
} from '../../data-access/course-content.models';
import {
  type PrerequisiteChip,
  PrerequisiteChipsComponent,
} from '../../../roadmap/ui/prerequisite-chips/prerequisite-chips.component';
import { RepositoryFolderTreeComponent } from '../repository-folder-tree/repository-folder-tree.component';

/** Part a row plays while a node of the unit is marked: the node, one it needs, or neither. */
export type DependencyRole = 'focus' | 'prerequisite' | 'dimmed' | null;

/** What the student's roadmap says about the reading node behind a listed row. */
export interface ResourceNodeInfo {
  /** Name of the reading node: the teacher's title, which may differ from the file's. */
  readonly name: string;
  readonly description?: string;
  readonly state: 'resolved' | 'available' | 'blocked' | 'loading';
  readonly chips: readonly PrerequisiteChip[];
  readonly modeKey: string | null;
  readonly availability?: { readonly label: string; readonly tone: 'neutral' | 'gold' | 'danger' };
}

/**
 * A listed row. Two reading nodes may point to the same file, so a row is a node when the file has
 * one (the key is the node's id) and the plain file otherwise (the key is the content's id).
 */
export interface ResourceEntry {
  readonly key: string;
  readonly content: CourseContent;
  readonly info?: ResourceNodeInfo;
}

/** Accessible list of ready resources assigned to one course section node. */
@Component({
  selector: 'app-section-resource-list',
  standalone: true,
  imports: [
    GenericButton,
    GenericCheckbox,
    GenericIcon,
    GenericSpinner,
    GenericStatusLabel,
    PrerequisiteChipsComponent,
    RepositoryFolderTreeComponent,
    TPipe,
  ],
  template: `
    @if (isLoading()) {
      <div class="resource-loading">
        <generic-spinner [label]="'courses.resourceList.loading' | t" />
      </div>
    } @else if (rows().length > 0 || showCompletion()) {
      <section
        class="resources"
        [attr.aria-label]="showHeading() ? ('courses.resourceList.aria' | t) : null"
      >
        @if (showHeading()) {
          <h4>{{ 'courses.resourceList.title' | t }}</h4>
        }
        <ul (mouseleave)="rowFocused.emit(null)">
          @for (row of rows(); track row.key; let isFirst = $first) {
            @let content = row.content;
            @let info = row.info;
            <li
              [id]="'course-resource-' + row.key"
              tabindex="-1"
              [class.resource-blocked]="info?.state === 'blocked'"
              [class.dep-focus]="resourceRoles().get(row.key) === 'focus'"
              [class.dep-prerequisite]="resourceRoles().get(row.key) === 'prerequisite'"
              [class.dep-dimmed]="resourceRoles().get(row.key) === 'dimmed'"
              (mouseenter)="rowFocused.emit(row.key)"
              (focusin)="rowFocused.emit(row.key)"
              (focusout)="onRowFocusOut($event)"
            >
              <span class="resource-icon" aria-hidden="true">
                <generic-icon [name]="iconName(content)" [size]="20" />
              </span>
              <span class="resource-copy">
                <span class="resource-heading">
                  @if (info?.state === 'blocked') {
                    <generic-icon name="lock" [size]="16" aria-hidden="true" />
                  }
                  @if (info?.state === 'blocked') {
                    <span class="resource-title resource-title-blocked">{{ titleOf(row) }}</span>
                  } @else if (info?.state === 'loading') {
                    <span class="resource-title">{{ titleOf(row) }}</span>
                  } @else if (content.type === 'GITHUB_REPO') {
                    <!-- A repository opens its folders under its row, without leaving the page. -->
                    <generic-button
                      class="resource-title-link"
                      variant="link"
                      size="sm"
                      [ariaExpanded]="isExpanded(row)"
                      (click)="toggleExpanded(row)"
                    >
                      {{ titleOf(row) }}
                    </generic-button>
                  } @else if (opensInViewer(content)) {
                    <generic-button
                      class="resource-title-link"
                      variant="link"
                      size="sm"
                      [ariaLabel]="openAriaKey(content) | t: { title: titleOf(row) }"
                      (click)="openFileRequested.emit(content)"
                    >
                      {{ titleOf(row) }}
                    </generic-button>
                  } @else if (content.externalUrl; as url) {
                    <a
                      class="resource-title-link"
                      [href]="url"
                      target="_blank"
                      rel="noopener noreferrer"
                    >
                      {{ titleOf(row) }}
                      <span class="sr-only">{{ 'courses.resourceList.newTab' | t }}</span>
                    </a>
                  } @else {
                    <span class="resource-title">{{ titleOf(row) }}</span>
                  }
                </span>
                <span class="resource-details">{{ detailsOf(row) }}</span>
                @if (showIndexingNotice() && unavailableToTutor(content)) {
                  <span class="resource-indexing">
                    <generic-icon name="bot" [size]="14" aria-hidden="true" />
                    {{ 'courses.indexing.student.unavailable' | t }}
                  </span>
                }
                @if (info?.availability; as availability) {
                  <span
                    class="resource-availability"
                    [class.resource-availability-warning]="availability.tone === 'gold'"
                    [class.resource-availability-danger]="availability.tone === 'danger'"
                  >
                    <generic-icon name="clock" [size]="14" aria-hidden="true" />
                    {{ availability.label }}
                  </span>
                }
                @if (info?.description; as description) {
                  <p class="resource-description">{{ description }}</p>
                }
                @if (info && info.chips.length) {
                  <app-prerequisite-chips
                    [prerequisites]="info.chips"
                    [modeKey]="info.modeKey"
                    (chosen)="prerequisiteChosen.emit($event)"
                  />
                }
              </span>
              <span class="resource-side">
                @if (info?.state === 'blocked') {
                  <generic-status-label
                    tone="warning"
                    [label]="'courses.resourceList.blocked' | t"
                  />
                } @else if (info?.state === 'resolved') {
                  <generic-status-label tone="success" [label]="'studentNodeStatus.read' | t" />
                } @else if (info?.state === 'available') {
                  <generic-status-label
                    tone="neutral"
                    [label]="'studentNodeStatus.pendingReading' | t"
                  />
                  @if (canMarkRead()) {
                    <!-- Same reading the 3D world registers when the student finishes a chest. -->
                    <generic-button
                      variant="ghost"
                      size="sm"
                      [disabled]="markingKeys().has(row.key)"
                      [ariaLabel]="'courses.resourceList.markReadAria' | t: { title: titleOf(row) }"
                      (click)="markReadRequested.emit(row.key)"
                    >
                      {{ 'courses.resourceList.markRead' | t }}
                    </generic-button>
                  }
                } @else if (info?.state === 'loading') {
                  <generic-status-label
                    tone="neutral"
                    [label]="'roadmapNodes.studentStatus.loading' | t"
                  />
                }
                @if (isFirst && showCompletion()) {
                  <generic-checkbox
                    class="completion-control"
                    [label]="completionLabel()"
                    [description]="completionDescription()"
                    [checked]="completionChecked()"
                    [disabled]="completionDisabled()"
                    (checkedChange)="completionRequested.emit()"
                  />
                }
              </span>
              @if (
                content.type === 'GITHUB_REPO' &&
                info?.state !== 'blocked' &&
                info?.state !== 'loading' &&
                isExpanded(row)
              ) {
                <app-repository-folder-tree
                  class="repository-contents"
                  [contentId]="content.id"
                  [cohortId]="content.courseCohortId"
                  [sectionId]="content.courseSectionId"
                  [label]="'courses.repositoryTree.aria' | t: { title: titleOf(row) }"
                />
              }
            </li>
          }
          @if (showCompletion() && rows().length === 0) {
            <li class="completion-only">
              <generic-checkbox
                class="completion-control"
                [label]="completionLabel()"
                [description]="completionDescription()"
                [checked]="completionChecked()"
                [disabled]="completionDisabled()"
                (checkedChange)="completionRequested.emit()"
              />
            </li>
          }
        </ul>
      </section>
    }
  `,
  styles: `
    .resource-loading {
      display: flex;
      justify-content: flex-start;
      padding-block: 0.75rem;
    }
    h4 {
      margin: 0 0 var(--space-1);
      color: var(--tpi-text);
      font-size: var(--fs-small);
      font-weight: 600;
    }
    .completion-control {
      justify-self: end;
    }
    .repository-contents {
      grid-column: 1 / -1;
    }
    ul {
      display: grid;
      margin: 0;
      padding: 0;
      list-style: none;
    }
    ul:has(.dep-prerequisite) li.dep-focus:not(.resource-blocked),
    li[data-jump='true'] {
      border-radius: var(--radius-control);
      background: color-mix(in srgb, var(--tpi-primary) 8%, transparent);
    }
    li.dep-prerequisite {
      border-radius: var(--radius-control);
      background: var(--bg-surface-alt);
    }
    /* The rest only fades when there is a dependency to point at. */
    ul:has(.dep-prerequisite) li.dep-dimmed {
      opacity: 0.7;
    }
    li {
      display: grid;
      grid-template-columns: auto minmax(0, 1fr) auto;
      align-items: center;
      gap: var(--space-3);
      padding: var(--space-3);
      border-radius: var(--radius-control);
      transition: background-color 140ms var(--ease-out);
    }
    li + li {
      border-block-start: var(--border-width) solid var(--border-subtle);
    }
    .resource-icon {
      display: grid;
      place-items: center;
      width: 34px;
      height: 34px;
      border-radius: var(--radius-control);
      background: var(--tpi-primary);
      color: var(--bg-surface);
    }
    .resource-blocked .resource-icon {
      background: var(--tpi-border);
      color: var(--tpi-text-secondary);
    }
    .resource-side {
      display: flex;
      font-size: var(--fs-small);
      flex-wrap: wrap;
      align-items: center;
      justify-content: flex-end;
      gap: var(--space-3);
    }
    .resource-copy {
      display: grid;
      min-width: 0;
      gap: var(--space-1);
    }
    .resource-title,
    .resource-title-link {
      overflow: hidden;
      color: var(--tpi-text);
      font-weight: 600;
      text-overflow: ellipsis;
      white-space: nowrap;
    }
    .resource-title-link {
      display: inline-flex;
      max-width: 100%;
      color: var(--tpi-primary);
      text-decoration: none;
    }
    .resource-title-link ::ng-deep .tpi-linkbtn {
      color: var(--tpi-primary);
      font-weight: 600;
      text-decoration: none;
    }
    .resource-heading {
      display: flex;
      min-width: 0;
      align-items: center;
      gap: var(--space-2);
    }
    .resource-title,
    .resource-title-link {
      flex: 1 1 auto;
      min-width: 0;
    }
    .resource-state-label.resource-state-read {
      color: var(--tpi-success);
    }
    .resource-title-blocked {
      display: inline-flex;
      align-items: center;
      gap: var(--space-1);
      color: var(--tpi-text-secondary);
    }
    .resource-state-label {
      color: var(--tpi-text-secondary);
      font-size: var(--fs-micro);
      font-weight: 600;
    }
    .resource-details {
      color: var(--tpi-text-secondary);
      font-size: 0.75rem;
    }
    .resource-indexing {
      display: inline-flex;
      align-items: center;
      gap: var(--space-1);
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }
    .resource-availability {
      display: inline-flex;
      align-items: center;
      gap: var(--space-1);
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
      font-weight: 600;
    }
    /* Semantic gold: --tpi-warning is dark slate in the light theme and would read as plain text. */
    .resource-availability-warning {
      color: var(--accent-gold-semantic);
    }
    .resource-availability-danger {
      color: var(--tpi-danger);
    }
    .resource-description {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
      line-height: 1.5;
      overflow-wrap: anywhere;
    }
    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip: rect(0, 0, 0, 0);
      white-space: nowrap;
    }
    @media (max-width: 560px) {
      li {
        grid-template-columns: auto minmax(0, 1fr);
      }
      .completion-control {
        grid-column: 2;
        justify-self: start;
      }
      .resource-copy {
        min-width: 0;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SectionResourceListComponent {
  readonly contents = input.required<readonly CourseContent[]>();
  readonly isLoading = input(false);
  /** Whether the list names itself «Recursos»; off when it is part of a longer list of nodes. */
  readonly showHeading = input(true);
  /** The rows to show, one per reading node; without it, one row per content. */
  readonly entries = input<readonly ResourceEntry[] | null>(null);
  protected readonly rows = computed<readonly ResourceEntry[]>(
    () => this.entries() ?? this.contents().map(content => ({ key: content.id, content })),
  );
  /** Id of the prerequisite node the student chose to go to. */
  readonly prerequisiteChosen = output<string>();
  /** Role of each row, by its key, while a node's prerequisites are marked; null at rest. */
  readonly resourceRoles = input<ReadonlyMap<string, DependencyRole>>(new Map());
  /** Key of the row under the pointer or the focus, or null when it leaves the list. */
  readonly rowFocused = output<string | null>();

  onRowFocusOut(event: FocusEvent): void {
    const row = event.currentTarget as HTMLElement;
    if (!row.contains(event.relatedTarget as Node | null)) this.rowFocused.emit(null);
  }
  /**
   * Whether a row says the AI tutor cannot use its material yet (only when it failed, without the
   * reason). Off by default: the list is shared, and only the general view of a course turns it on.
   */
  readonly showIndexingNotice = input(false);
  readonly showCompletion = input(false);
  readonly completionLabel = input('');
  readonly completionDescription = input('');
  readonly completionChecked = input(false);
  readonly completionDisabled = input(false);
  /** Extra detail line for each resource (e.g. roadmap obligatoriedad and requirements). */
  readonly extraDetails = input<ReadonlyMap<string, string> | null>(null);
  /** A file, or a YouTube or Vimeo video, to show in the viewer page. */
  readonly openFileRequested = output<CourseContent>();
  readonly completionRequested = output<void>();
  /** Whether a pending reading node offers «Marcar como leído» (only a student registers readings). */
  readonly canMarkRead = input(false);
  readonly markingKeys = input<ReadonlySet<string>>(new Set());
  /** Id of the reading node the student marked as read. */
  readonly markReadRequested = output<string>();

  private readonly i18n = inject(I18nPort);

  /** Keys of the repository rows open under their title; all start closed. */
  private readonly expanded = signal<ReadonlySet<string>>(new Set());

  protected isExpanded(row: ResourceEntry): boolean {
    return this.expanded().has(row.key);
  }

  protected toggleExpanded(row: ResourceEntry): void {
    const next = new Set(this.expanded());
    if (next.has(row.key)) next.delete(row.key);
    else next.add(row.key);
    this.expanded.set(next);
  }

  /**
   * Files, YouTube or Vimeo videos and GitHub repositories open in their viewer; any other address
   * opens in a new tab.
   */
  protected opensInViewer(content: CourseContent): boolean {
    return (
      content.type === 'FILE' ||
      content.type === 'HTML_INTERACTIVE' ||
      content.type === 'GITHUB_REPO' ||
      contentPreviewKindOf(content) === 'video'
    );
  }

  /** The student is told only when the AI tutor could not use the material, not while it is prepared. */
  protected unavailableToTutor(content: CourseContent): boolean {
    return content.indexingStatus === 'FAILED';
  }

  /** Accessible name of the open action: what kind of thing it opens. */
  protected openAriaKey(content: CourseContent): string {
    if (content.type === 'HTML_INTERACTIVE') return 'courses.resourceList.openInteractiveHtmlAria';
    if (content.type === 'FILE') return 'courses.resourceList.openFileAria';
    if (content.type === 'GITHUB_REPO') return 'courses.resourceList.openRepositoryAria';
    return 'courses.resourceList.openVideoAria';
  }

  protected iconName(content: CourseContent): ContentIconName {
    return contentIconName(content);
  }

  protected resourceDetails(content: CourseContent): string {
    const base = contentDetails(this.i18n, content);
    const extra = this.extraDetails()?.get(content.id);
    return extra ? `${base} · ${extra}` : base;
  }

  /** The node's name when the row is a node, the file's title otherwise. */
  protected titleOf(row: ResourceEntry): string {
    return row.info?.name ?? row.content.title;
  }

  /** The file's own title joins the details when the node is called something else. */
  protected detailsOf(row: ResourceEntry): string {
    const details = this.resourceDetails(row.content);
    return row.info?.name && row.info.name !== row.content.title
      ? `${row.content.title} · ${details}`
      : details;
  }
}

/** Icon of a section resource: what kind of file or link it is. */
export type ContentIconName = 'pdf' | 'folder' | 'link' | 'video';

export function contentIconName(content: CourseContent): ContentIconName {
  if (content.type === 'LINK') return 'link';
  if (content.type === 'VIDEO_EXTERNAL') return 'video';
  // The kit has no repository icon: a repository reads as a folder of files.
  if (content.type === 'GITHUB_REPO') return 'folder';
  return content.contentType === 'application/pdf' ? 'pdf' : 'folder';
}

/** Second line of a section resource. */
export function contentDetails(i18n: I18nPort, content: CourseContent): string {
  if (content.type === 'HTML_INTERACTIVE') return i18n.t('courses.interactiveHtml.kind');
  if (content.type === 'LINK') return i18n.t('courses.resourceList.externalLink');
  if (content.type === 'VIDEO_EXTERNAL') return i18n.t('courses.resourceList.externalVideo');
  if (content.type === 'GITHUB_REPO') {
    const name = repositoryName(content);
    if (name && isPrivateRepository(content)) {
      return i18n.t('courses.resourceList.repositoryPrivate', { name });
    }
    return name
      ? i18n.t('courses.resourceList.repository', { name })
      : i18n.t('courses.resourceList.repositoryUnnamed');
  }
  return i18n.t('courses.resourceList.file', { size: fileSize(i18n, content.size) });
}

function fileSize(i18n: I18nPort, size: number | null): string {
  if (size === null) return i18n.t('courses.resourceList.sizeUnavailable');
  // Under a kilobyte the bytes say it: a small file must not read as «0 KB» or as a bigger one.
  if (size < 1024) return `${size} B`;
  if (size < 1024 * 1024) return `${Math.round(size / 1024)} KB`;
  return String((size / (1024 * 1024)).toFixed(1) + ' MB');
}
