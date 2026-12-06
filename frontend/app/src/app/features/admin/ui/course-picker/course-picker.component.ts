import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  LOCALE_ID,
  computed,
  effect,
  inject,
  input,
  output,
  untracked,
} from '@angular/core';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort } from '../../../../core/i18n';
import {
  AdminCourseCatalogService,
  CourseCatalogEntry,
} from '../../data-access/admin-course-catalog.service';
import { CourseLookupService } from '../../data-access/course-lookup.service';
import { cohortStatusAndDates } from '../../slices/16-teacher-panel/data-access/teacher-panel.view';
import {
  SearchableSelectComponent,
  SearchableSelectOption,
} from '../../../../shared/ui/searchable-select/searchable-select.component';

/** Value of the "all courses" option: no course at all. */
export const ALL_COURSES = '';

/** A course the picker offers, with what it needs to be named and told apart from another. */
interface PickerCourse {
  id: string;
  name: string;
  /** Empty for a course the catalog does not have, which has no dates to show. */
  startDate: string;
  entry: CourseCatalogEntry | null;
}

/**
 * Picks a course by its name, the way the Backoffice overview does: a list that opens on click and
 * narrows as the user types (case and accents ignored), always in alphabetical order. The value is
 * the id of the course; nobody ever types or reads an identifier.
 *
 * The courses come from the course catalog. `restrictTo` narrows them to the ones a screen has data
 * for, and `extraIds` adds courses the screen knows that the catalog does not list (they are named
 * by the page's `CourseLookupService` when it has one, and offered as "unnamed course" otherwise).
 * With `allowAll` a first option stands for all courses and has an empty value.
 *
 * Two courses with the same name are told apart by their status and dates; a course without dates
 * (one the catalog does not list) by its place among them, "(2)", never by an id.
 */
@Component({
  selector: 'app-course-picker',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [SearchableSelectComponent],
  template: `
    <app-searchable-select
      [label]="label()"
      [labelHidden]="labelHidden()"
      [placeholder]="texts().placeholder"
      [noResultsLabel]="texts().noResults"
      [options]="options()"
      [value]="value()"
      [disabled]="isDisabled()"
      [disabledHint]="effectiveDisabledHint()"
      [hint]="hint()"
      [error]="error()"
      [required]="required()"
      [requiredLabel]="texts().required"
      [selectOnTab]="selectOnTab()"
      [appearance]="appearance()"
      [inline]="inline()"
      (valueChange)="valueChange.emit($event)"
    />
  `,
  styleUrl: './course-picker.component.css',
})
export class CoursePickerComponent {
  private readonly catalog = inject(AdminCourseCatalogService);
  private readonly lookup = inject(CourseLookupService, { optional: true });
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly locale = inject(LOCALE_ID);

  /** Visible name of the field. */
  readonly label = input.required<string>();
  /** Hides the name visually (the screen head already says what the picker is); it still names the control. */
  readonly labelHidden = input(false);
  /** Id of the course picked; empty for none (or for the whole platform with `allowAll`). */
  readonly value = input('');
  /** Offers "all courses" first, for a field where no course is a valid answer. */
  readonly allowAll = input(false);
  /**
   * Keeps the field searchable while the course catalog is still loading, instead of reading as
   * "no courses yet"; once the catalog answers with no course, the field says so.
   */
  readonly allowEmptyOptions = input(false);
  /** Text of that option; all courses when empty. */
  readonly allLabel = input('');
  /** Ids to offer instead of every course of the catalog. */
  readonly restrictTo = input<readonly string[] | null>(null);
  /** Ids the screen knows besides the catalog's. */
  readonly extraIds = input<readonly string[]>([]);
  /** Optional fallback names for `extraIds` when the picker lives outside the page's CourseLookupService injector. */
  readonly extraNames = input<ReadonlyMap<string, string> | null>(null);
  /**
   * Choices that are not a course (e.g. "only the platform"), listed right after the whole-platform
   * option. Their value is theirs to define; it is never taken for a course id.
   */
  readonly specialOptions = input<readonly SearchableSelectOption[]>([]);
  readonly required = input(false);
  readonly hint = input('');
  readonly error = input('');
  readonly disabled = input(false);
  readonly disabledHint = input('');
  readonly selectOnTab = input(false);
  readonly appearance = input<'default' | 'pill'>('default');
  readonly inline = input(false);

  /** Emits the id of the course the user picks, or an empty value for all courses. */
  readonly valueChange = output<string>();

  /** Moves focus to the input of the picker, e.g. to point at a missing required choice. */
  focus(): void {
    this.host.nativeElement.querySelector('input')?.focus();
  }

  /** Texts that follow the active language. */
  protected readonly texts = computed(() => {
    this.i18n.lang();
    return {
      placeholder: this.i18n.t(
        this.hasNothingToPick() ? 'admin.courseCatalog.none' : 'admin.courseCatalog.search',
      ),
      noResults: this.i18n.t('admin.courseCatalog.noResults'),
      noneHint: this.i18n.t('admin.courseCatalog.noneHint'),
      required: this.i18n.t('admin.courseCatalog.required'),
    };
  });

  /** Every course the picker offers, alphabetical. */
  private readonly courses = computed<PickerCourse[]>(() => {
    const inCatalog = new Map(this.catalog.entries().map(entry => [entry.id, entry]));
    const restrictTo = this.restrictTo();
    const ids = new Set<string>(restrictTo ?? inCatalog.keys());
    for (const id of this.extraIds()) {
      ids.add(id);
    }
    // A course picked through a link that the list does not hold still shows by its name.
    const isSpecial = this.specialOptions().some(option => option.value === this.value());
    if (this.value() !== '' && !isSpecial) {
      ids.add(this.value());
    }
    return [...ids]
      .map(id => {
        const entry = inCatalog.get(id) ?? null;
        return {
          id,
          name: entry?.name ?? this.lookup?.names().get(id) ?? this.extraNames()?.get(id) ?? '',
          startDate: entry?.startDate ?? '',
          entry,
        };
      })
      .sort((a, b) => this.compare(a, b));
  });

  /** Ids the catalog cannot name, which the page's lookup is asked for. */
  private readonly idsToLookUp = computed(() => {
    const known = new Set(this.catalog.entries().map(entry => entry.id));
    return this.courses()
      .filter(course => !known.has(course.id))
      .map(course => course.id);
  });

  readonly options = computed<SearchableSelectOption[]>(() => {
    this.i18n.lang();
    const unnamed = this.i18n.t('admin.courseCatalog.unnamed');
    const labels = this.courses().map(course => course.name || unnamed);
    const repeated = new Set(
      labels
        .filter(
          (label, index) =>
            labels.findIndex(other => other.toLowerCase() === label.toLowerCase()) !== index,
        )
        .map(label => label.toLowerCase()),
    );
    // Courses of the same name without dates are numbered in the order they are listed.
    const places = new Map<string, number>();
    const options = this.courses().map((course, index) => {
      const key = labels[index].toLowerCase();
      if (!repeated.has(key)) {
        return { value: course.id, label: labels[index] };
      }
      if (course.entry) {
        const dates = cohortStatusAndDates(course.entry, this.locale, this.i18n, this.format);
        return { value: course.id, label: `${labels[index]} · ${dates}` };
      }
      const place = (places.get(key) ?? 0) + 1;
      places.set(key, place);
      return { value: course.id, label: `${labels[index]} (${place})` };
    });
    const special = [...this.specialOptions()];
    return this.allowAll()
      ? [
          {
            value: ALL_COURSES,
            label: this.allLabel() || this.i18n.t('admin.courseCatalog.allCourses'),
          },
          ...special,
          ...options,
        ]
      : [...special, ...options];
  });

  /** No course to offer, and the catalog is not on its way with some (see `allowEmptyOptions`). */
  private readonly hasNothingToPick = computed(
    () =>
      this.courses().length === 0 &&
      !this.allowAll() &&
      !(this.allowEmptyOptions() && this.catalogPending()),
  );

  private readonly catalogPending = computed(() => {
    const state = this.catalog.state();
    return state === 'idle' || state === 'loading';
  });

  protected readonly isDisabled = computed(() => this.disabled() || this.hasNothingToPick());

  protected readonly effectiveDisabledHint = computed(
    () => this.disabledHint() || (this.hasNothingToPick() ? this.texts().noneHint : ''),
  );

  constructor() {
    this.catalog.ensureLoaded();
    effect(() => {
      const ids = this.idsToLookUp();
      if (ids.length > 0) {
        untracked(() => this.lookup?.request(ids));
      }
    });
  }

  private compare(a: PickerCourse, b: PickerCourse): number {
    // A course with no name goes last, instead of among the names that start like the fallback text.
    if ((a.name === '') !== (b.name === '')) {
      return a.name === '' ? 1 : -1;
    }
    return (
      a.name.localeCompare(b.name, this.locale, { sensitivity: 'base' }) ||
      b.startDate.localeCompare(a.startDate)
    );
  }
}
