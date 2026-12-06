import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';
import { GenericButton } from '../button/button';
import { GenericIcon } from '../icon/icon';
import { categoryVar } from '../styles/category-colors';
import {
  GenericCourseOutlineLabels,
  GenericOutlineActivityEvent,
  GenericOutlineLesson,
  GenericOutlineModule,
  GenericOutlineSubsection,
} from './course-outline.models';

const DEFAULT_LABELS: GenericCourseOutlineLabels = {
  read: '✓ Leído',
  markAsRead: 'Marcar como leído',
  start: 'Empezar',
  locked: 'Bloqueado',
  pending: 'Pendiente',
};

@Component({
  selector: 'generic-course-outline',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgTemplateOutlet, GenericButton, GenericIcon],
  templateUrl: './course-outline.html',
  styleUrl: './course-outline.css',
})
export class GenericCourseOutline {
  readonly modules = input<GenericOutlineModule[]>([]);
  readonly activeLessonId = input<string | null>(null);
  /** Texts of the activity statuses and buttons; each activity can override its own. */
  readonly labels = input<Partial<GenericCourseOutlineLabels>>({});
  readonly lessonClick = output<{ module: GenericOutlineModule; lesson: GenericOutlineLesson }>();
  /** «Marcar como leído» was pressed on an activity. */
  readonly markAsRead = output<GenericOutlineActivityEvent>();
  /** «Empezar» was pressed on the section's next step. */
  readonly start = output<GenericOutlineActivityEvent>();

  protected readonly text = computed(() => ({ ...DEFAULT_LABELS, ...this.labels() }));

  /**
   * Open or closed choices the user made, by group. A group without a choice follows its default:
   * plain modules and subsections start open, sections with a `state` only when `current`. Storing
   * the choice (not a flip of the default) keeps it when the section state changes later.
   */
  private readonly openChoices = signal<ReadonlyMap<string, boolean>>(new Map());

  isExpanded(module: GenericOutlineModule): boolean {
    if (module.state === 'locked') return false;
    const openByDefault = module.state === undefined || module.state === 'current';
    return this.openChoices().get(module.id) ?? openByDefault;
  }

  isSubsectionExpanded(subsection: GenericOutlineSubsection): boolean {
    return this.openChoices().get(this.subsectionKey(subsection)) ?? true;
  }

  toggleModule(module: GenericOutlineModule): void {
    if (module.state === 'locked') return;
    this.choose(module.id, !this.isExpanded(module));
  }

  toggleSubsection(subsection: GenericOutlineSubsection): void {
    this.choose(this.subsectionKey(subsection), !this.isSubsectionExpanded(subsection));
  }

  /** Completed lessons in a module, its subsections included, for the progress tag. */
  doneCount(module: GenericOutlineModule): number {
    return this.allLessons(module).filter(lesson => lesson.completed).length;
  }

  /** Lessons in a module, its subsections included, for the progress tag. */
  totalCount(module: GenericOutlineModule): number {
    return this.allLessons(module).length;
  }

  /** Whether a lesson uses the activity layout (type icon, meta line and right-side status). */
  isActivity(lesson: GenericOutlineLesson): boolean {
    return lesson.action !== undefined || lesson.icon !== undefined || lesson.meta !== undefined;
  }

  isLocked(lesson: GenericOutlineLesson): boolean {
    return !!lesson.locked || lesson.action === 'locked';
  }

  /** Whether the right side is written status (not a button), so the row can reference it. */
  hasState(lesson: GenericOutlineLesson): boolean {
    return lesson.action === 'read' || lesson.action === 'locked' || lesson.action === 'pending';
  }

  actionText(lesson: GenericOutlineLesson): string {
    if (lesson.actionLabel) return lesson.actionLabel;
    return lesson.action ? this.text()[lesson.action] : '';
  }

  iconColor(lesson: GenericOutlineLesson): string | null {
    return categoryVar(lesson.category);
  }

  onLessonClick(module: GenericOutlineModule, lesson: GenericOutlineLesson): void {
    if (this.isLocked(lesson)) return;
    this.lessonClick.emit({ module, lesson });
  }

  onMarkAsRead(
    module: GenericOutlineModule,
    subsection: GenericOutlineSubsection | null,
    lesson: GenericOutlineLesson,
  ): void {
    if (this.isLocked(lesson)) return;
    this.markAsRead.emit({ module, subsection, lesson });
  }

  onStart(
    module: GenericOutlineModule,
    subsection: GenericOutlineSubsection | null,
    lesson: GenericOutlineLesson,
  ): void {
    if (this.isLocked(lesson)) return;
    this.start.emit({ module, subsection, lesson });
  }

  protected subsectionKey(subsection: GenericOutlineSubsection): string {
    return `sub:${subsection.id}`;
  }

  private choose(key: string, open: boolean): void {
    const next = new Map(this.openChoices());
    next.set(key, open);
    this.openChoices.set(next);
  }

  private allLessons(module: GenericOutlineModule): GenericOutlineLesson[] {
    return [...(module.subsections ?? []).flatMap(sub => sub.lessons), ...module.lessons];
  }
}
