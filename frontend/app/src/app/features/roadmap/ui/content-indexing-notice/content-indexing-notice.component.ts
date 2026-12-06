import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericButtonStyle, GenericCallout } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import type { TeacherIndexingNotice } from '../../../courses/data-access/course-content-indexing';
import { MAX_CONTENT_FILE_MB } from '../../../courses/data-access/course-content.models';

/** Where «Edit selection» takes the teacher to fix a repository. */
export interface IndexingRepositoryLink {
  readonly commands: readonly string[];
  readonly queryParams: Readonly<Record<string, string>>;
}

/**
 * Tells the teacher that the AI tutor cannot use a material: an inline notice with the reason and
 * the fix. Only a failed material gets one; a pending one needs nothing from the teacher.
 *
 * The texts follow the kind of material: a file explains the reason with its own fix, a link or a
 * repository only says what to change, and a platform problem names the reason and asks for support.
 */
@Component({
  selector: 'app-content-indexing-notice',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButtonStyle, GenericCallout, RouterLink, TPipe],
  templateUrl: './content-indexing-notice.component.html',
  styleUrl: './content-indexing-notice.component.css',
})
export class ContentIndexingNoticeComponent {
  readonly notice = input.required<TeacherIndexingNotice>();
  /** Link to edit a repository's file selection; only drawn with the repository action. */
  readonly repositoryLink = input<IndexingRepositoryLink | null>(null);

  /** The size limit of a file, for the reasons that name it. */
  protected readonly maxMb = MAX_CONTENT_FILE_MB;

  /** A file's reason already says how to fix it; a link or a repository only needs the fix. */
  readonly reasonKey = computed(() => {
    const { action, reasonKey } = this.notice();
    return action === 'changeLink' || action === 'changeRepositorySelection' ? null : reasonKey;
  });

  readonly actionKey = computed(() => {
    const { action } = this.notice();
    return action === 'reupload' ? null : `roadmapNodes.indexing.action.${action}`;
  });

  readonly link = computed(() =>
    this.notice().action === 'changeRepositorySelection' ? this.repositoryLink() : null,
  );
}
