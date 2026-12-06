import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericCard } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { AssistantKeyCourseRow } from '../../data-access/assistant-key.facade';
import { AssistanceLevel } from '../../data-access/assistant-key.models';

const ROOT = 'profile.assistantKey.courses';
const LEVELS: readonly AssistanceLevel[] = ['SOCRATIC_TUTOR', 'ASSISTED', 'AGENT'];

/** One line of a course: the levels it covers and which key they use, or why none. */
export interface CourseKeyLine {
  /** `null` when the three levels agree and the line covers all of them. */
  readonly level: AssistanceLevel | null;
  readonly text: string;
  /** Why each of the student's keys was left out, if any. */
  readonly reasons: readonly string[];
}

/**
 * "En tus cursos": for each course of the student, which of their keys the assistant will use,
 * or that none of them is used and why. If the three assistance levels give the same answer the
 * course has one line; if they differ, one line per level.
 */
@Component({
  selector: 'app-assistant-key-courses',
  imports: [GenericCard, TPipe],
  templateUrl: './assistant-key-courses.component.html',
  styleUrl: './assistant-key-courses.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AssistantKeyCoursesComponent {
  private readonly i18n = inject(I18nPort);

  readonly courses = input.required<readonly AssistantKeyCourseRow[]>();
  /** Name of a provider, from the catalog the page already has. */
  readonly labelOf = input<(provider: string) => string>(provider => provider);

  protected readonly rows = computed(() =>
    this.courses().map(course => ({
      id: course.courseId,
      name: course.name ?? this.i18n.t(`${ROOT}.unnamed`),
      lines: this.linesOf(course),
    })),
  );

  protected levelName(level: AssistanceLevel): string {
    return this.i18n.t(`${ROOT}.levels.${level}`);
  }

  private linesOf(course: AssistantKeyCourseRow): CourseKeyLine[] {
    if (course.byokAvailable === false) return this.unavailableLines(course);
    const byLevel = LEVELS.map(assistance => {
      const level = course.levels.find(item => item.assistance === assistance);
      return { assistance, ...this.describe(course, level) };
    });
    const first = byLevel[0];
    const allEqual = byLevel.every(
      item => item.text === first.text && item.reasons.join('|') === first.reasons.join('|'),
    );
    return allEqual
      ? [{ level: null, text: first.text, reasons: first.reasons }]
      : byLevel.map(item => ({ level: item.assistance, text: item.text, reasons: item.reasons }));
  }

  /**
   * A course where no key of the student can be used: one line that says so, why (what the teacher
   * configured or what each level lacks) and, if the mode in force differs from the configured one,
   * which one rules today.
   */
  private unavailableLines(course: AssistantKeyCourseRow): CourseKeyLine[] {
    const configured = course.configuredPracticeMode ?? course.practiceMode;
    const reasons: string[] = [];
    if (configured === 'SYSTEM_ONLY') {
      reasons.push(this.i18n.t(`${ROOT}.unavailable.configuredSystemOnly`));
    } else {
      const motives = new Set(
        course.levels.flatMap(level => (level.unavailableReason ? [level.unavailableReason] : [])),
      );
      for (const motive of motives) reasons.push(this.i18n.t(`${ROOT}.none.${motive}`));
    }
    if (configured !== course.practiceMode) {
      reasons.push(
        this.i18n.t(`${ROOT}.unavailable.modeOverridden`, {
          configured: this.i18n.t(`${ROOT}.modes.${configured}`),
          effective: this.i18n.t(`${ROOT}.modes.${course.practiceMode}`),
        }),
      );
    }
    return [{ level: null, text: this.i18n.t(`${ROOT}.unavailable.text`), reasons }];
  }

  private describe(
    course: AssistantKeyCourseRow,
    level: AssistantKeyCourseRow['levels'][number] | undefined,
  ): { text: string; reasons: string[] } {
    if (!level) return { text: this.i18n.t(`${ROOT}.none.UNKNOWN`), reasons: [] };
    const label = this.labelOf();
    const reasons = level.skippedKeys.map(skipped =>
      this.i18n.t(`${ROOT}.skipped.${skipped.reason}`, { provider: label(skipped.provider) }),
    );
    if (level.byokApplicable === false && level.source !== 'NONE' && level.unavailableReason) {
      reasons.push(this.i18n.t(`${ROOT}.none.${level.unavailableReason}`));
    }
    switch (level.source) {
      case 'STUDENT_PRIMARY':
        return {
          text: this.i18n.t(`${ROOT}.used.primary`, { provider: label(level.provider ?? '') }),
          reasons,
        };
      case 'STUDENT_BACKUP':
        return {
          text: this.i18n.t(`${ROOT}.used.backup`, { provider: label(level.provider ?? '') }),
          reasons,
        };
      case 'SYSTEM': {
        if (course.practiceMode === 'SYSTEM_ONLY') {
          return { text: this.i18n.t(`${ROOT}.system.systemOnly`), reasons };
        }
        if (reasons.length > 0) return { text: this.i18n.t(`${ROOT}.system.skipped`), reasons };
        return {
          text: this.i18n.t(`${ROOT}.system.noKey`, {
            providers: course.admittedProviders.map(label).join(', '),
          }),
          reasons,
        };
      }
      default: {
        const known = level.unavailableReason;
        return {
          text: this.i18n.t(`${ROOT}.none.${known ?? 'UNKNOWN'}`),
          reasons,
        };
      }
    }
  }
}
