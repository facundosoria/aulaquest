import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCard,
  GenericTable,
  GenericTableCell,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  type CourseRoadmap,
  isForSomeGroups,
} from '../../data-access/course-roadmaps/course-roadmaps.models';

/** Layout of the list: the same roadmaps and actions as a table or as cards. */
export type RoadmapsViewMode = 'cards' | 'list';

/**
 * Roadmaps of a course with their actions (HU-57, T-57.3), as a `generic-table` or as cards.
 * Presentational: it only emits what the teacher asked for. Each row renders only the actions
 * that apply to it (only non-primary roadmaps can be made primary), and a read-only course
 * renders no edit or primary action. Keep the action order in `rowActions` consistent in both views.
 */
@Component({
  selector: 'app-course-roadmaps-list',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    NgTemplateOutlet,
    RouterLink,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCard,
    GenericTable,
    GenericTableCell,
    TPipe,
  ],
  templateUrl: './course-roadmaps-list.component.html',
  styleUrl: './course-roadmaps-list.component.css',
})
export class CourseRoadmapsListComponent {
  private readonly i18n = inject(I18nPort);

  readonly roadmaps = input.required<readonly CourseRoadmap[]>();
  /** Course of the roadmaps, for the "Open map" links. */
  readonly courseId = input.required<string>();
  readonly viewMode = input<RoadmapsViewMode>('list');
  /** Course archived in Courses: nothing can change, the map can still be opened. */
  readonly readOnly = input(false);
  /** Names of the groups of the course by id, to say who sees each roadmap (HU-61). */
  readonly groupNames = input<ReadonlyMap<string, string>>(new Map());
  /** Courses answered with the groups: an id missing from `groupNames` is a deleted group. */
  readonly groupsLoaded = input(false);

  readonly edit = output<CourseRoadmap>();
  readonly makePrimary = output<CourseRoadmap>();
  readonly archive = output<CourseRoadmap>();
  readonly toggleHidden = output<CourseRoadmap>();
  /** Clone it into another course; allowed even when this course is archived. */
  readonly clone = output<CourseRoadmap>();

  readonly columns = computed<GenericTableColumn[]>(() => [
    { key: 'name', header: this.i18n.t('courseRoadmaps.columns.name') },
    { key: 'primary', header: this.i18n.t('courseRoadmaps.columns.primary') },
    { key: 'progressScope', header: this.i18n.t('courseRoadmaps.columns.xp') },
    { key: 'audience', header: this.i18n.t('courseRoadmaps.columns.audience') },
    { key: 'actions', header: this.i18n.t('courseRoadmaps.columns.actions'), align: 'right' },
  ]);

  readonly rows = computed<GenericTableRow[]>(() =>
    this.roadmaps().map(roadmap => ({
      roadmapId: roadmap.roadmapId,
      name: roadmap.name,
      primary: roadmap.isPrimary,
      hidden: !!roadmap.isHidden,
      progressScope: roadmap.progressScope,
      audience: this.audienceOf(roadmap),
      actions: '',
    })),
  );

  /**
   * Who sees the roadmap, in words: everyone, or the names of its groups plus how many of them
   * were deleted in Courses. While Courses did not answer, only the number of groups.
   */
  audienceOf(roadmap: CourseRoadmap): string {
    if (roadmap.isHidden) return this.i18n.t('courseRoadmaps.audience.hidden');
    if (!isForSomeGroups(roadmap)) return this.i18n.t('courseRoadmaps.audience.all');
    const groupIds = roadmap.groupIds ?? [];
    if (!this.groupsLoaded()) {
      return this.i18n.t('courseRoadmaps.audience.someGroups', { count: groupIds.length });
    }
    const names = groupIds.flatMap(id => this.groupNames().get(id) ?? []);
    const deleted = groupIds.length - names.length;
    if (deleted === 0) return names.join(', ');
    if (names.length === 0) {
      return this.i18n.t('courseRoadmaps.audience.onlyDeleted', { count: deleted });
    }
    return this.i18n.t('courseRoadmaps.audience.withDeleted', {
      names: names.join(', '),
      count: deleted,
    });
  }

  private readonly byId = computed(
    () => new Map(this.roadmaps().map(roadmap => [roadmap.roadmapId, roadmap])),
  );

  /** Roadmap of a table row (the table only carries plain values). */
  roadmapOf(row: GenericTableRow): CourseRoadmap | undefined {
    return this.byId().get(String(row['roadmapId']));
  }

  /** Teacher map of one roadmap of the course (`?roadmap=<id>`). */
  mapLink(): string[] {
    return ['/roadmap', 'teacher', 'course', this.courseId(), 'map'];
  }
}
