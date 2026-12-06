import {
  afterNextRender,
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  ElementRef,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { GenericIcon } from '../icon/icon';
import { GenericWidgetLayout, GenericWidgetSize } from '../widget/widget.models';

/** One course entry shown in {@link GenericBackpackShortcutWidget}. */
export interface GenericBackpackCourse {
  /** Stable course identifier emitted by `(courseChange)` and `(open)`. */
  readonly id: string;
  /** Visible course name. */
  readonly name: string;
  /** Number of items currently in the student's backpack for this course. */
  readonly items: number;
}

function normalizeBackpackSize(value: '1x1' | GenericWidgetLayout | GenericWidgetSize): '1x1' {
  return value ? '1x1' : '1x1';
}

/**
 * Student-home 1×1 bento shortcut to the course backpack (`API_WIDGETS.md` §4).
 *
 * The entire card acts as a direct shortcut to open the selected course's backpack. Uses pure CSS
 * sprite-sheet animation (`steps(60)`) that rotates the 3D backpack on hover/focus (or continuously
 * when `autoRotate` is enabled), pauses automatically when off-screen, and plays a one-shot lid
 * animation with a `"1 nuevo"` badge when `hasNewItem` is true. Includes a custom course dropdown
 * (never a native `<select>`).
 *
 * @example
 * ```html
 * <generic-backpack-shortcut-widget
 *   [courses]="courses()"
 *   [selectedCourseId]="courseId()"
 *   (courseChange)="courseId.set($event)"
 *   (open)="openBackpack($event)"
 * />
 * ```
 */
@Component({
  selector: 'generic-backpack-widget, generic-backpack-shortcut-widget',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon],
  templateUrl: './backpack-widget.html',
  styleUrl: './backpack-widget.css',
  host: {
    '(document:click)': 'onDocumentClick($event)',
    '(keydown.escape)': 'dropdownOpen.set(false)',
  },
})
export class GenericBackpackWidget {
  private readonly hostEl = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly destroyRef = inject(DestroyRef);

  /** Courses the student can switch between. */
  readonly courses = input<readonly GenericBackpackCourse[]>([]);
  /** Active course id. Falls back to the first course when omitted or unmatched. */
  readonly selectedCourseId = input('');
  /** Plays the one-shot lid animation and shows the `"1 nuevo"` pill. */
  readonly hasNewItem = input(false, { transform: booleanAttribute });
  /** Enables continuous slow CSS rotation instead of hover-only rotation. Defaults to `false`. */
  readonly autoRotate = input(false, { transform: booleanAttribute });
  /** Bento footprint — always `'1x1'`. */
  readonly size = input<'1x1', '1x1' | GenericWidgetLayout | GenericWidgetSize>('1x1', {
    transform: normalizeBackpackSize,
  });
  /** Replaces the body with a height-preserving skeleton. */
  readonly loading = input(false, { transform: booleanAttribute });
  /** Shows the ⋮ menu button in the top-right corner. */
  readonly showMenu = input(true, { transform: booleanAttribute });

  /** Emits the chosen course id when the user picks another course from the dropdown. */
  readonly courseChange = output<string>();
  /** Emits the selected course id when the user activates the card shortcut. */
  readonly open = output<string>();
  /** Emits when the user clicks the ⋮ menu button. */
  readonly menu = output<void>();

  protected readonly dropdownOpen = signal(false);
  protected readonly inViewport = signal(true);

  protected readonly selectedCourse = computed<GenericBackpackCourse | null>(() => {
    const list = this.courses();
    if (list.length === 0) return null;
    const id = this.selectedCourseId();
    return list.find(c => c.id === id) ?? list[0];
  });

  protected readonly itemCount = computed(() => Math.max(0, this.selectedCourse()?.items ?? 0));
  protected readonly isEmpty = computed(() => this.itemCount() === 0);
  protected readonly itemUnit = computed(() => (this.itemCount() === 1 ? 'ítem' : 'ítems'));

  protected readonly shortcutAriaLabel = computed(() => {
    const course = this.selectedCourse();
    if (!course) return 'Abrir mochila: todavía vacía';
    if (this.isEmpty()) return `Abrir mochila de ${course.name}: todavía vacía`;
    return `Abrir mochila de ${course.name}: ${this.itemCount()} ${this.itemUnit()}`;
  });

  constructor() {
    afterNextRender(() => {
      if (typeof IntersectionObserver === 'undefined') return;
      const observer = new IntersectionObserver(
        entries => {
          const entry = entries[0];
          if (entry) this.inViewport.set(entry.isIntersecting);
        },
        { threshold: 0.05 },
      );
      observer.observe(this.hostEl.nativeElement);
      this.destroyRef.onDestroy(() => observer.disconnect());
    });
  }

  protected onOpenShortcut(): void {
    const course = this.selectedCourse();
    this.open.emit(course?.id ?? '');
  }

  protected toggleDropdown(event: MouseEvent): void {
    event.stopPropagation();
    if (this.courses().length <= 1) return;
    this.dropdownOpen.update(open => !open);
  }

  protected selectCourse(courseId: string, event: MouseEvent): void {
    event.stopPropagation();
    this.dropdownOpen.set(false);
    this.courseChange.emit(courseId);
  }

  protected onMenuClick(event: MouseEvent): void {
    event.stopPropagation();
    this.dropdownOpen.set(false);
    this.menu.emit();
  }

  protected onDocumentClick(event: MouseEvent): void {
    if (!this.dropdownOpen()) return;
    const target = event.target as Node | null;
    if (target && !this.hostEl.nativeElement.contains(target)) {
      this.dropdownOpen.set(false);
    }
  }
}

/** Alias matching `API_WIDGETS.md` §4 naming. */
export { GenericBackpackWidget as GenericBackpackShortcutWidget };
