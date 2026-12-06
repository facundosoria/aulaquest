import { NgTemplateOutlet } from '@angular/common';
import {
  AfterViewChecked,
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  TemplateRef,
  afterNextRender,
  afterRenderEffect,
  computed,
  effect,
  inject,
  input,
  isDevMode,
  signal,
  viewChild,
} from '@angular/core';
import { uniqueId } from '../a11y/ids';
import { GenericBadge } from '../badge/badge';
import { mergeLabels } from '../labels';
import { GenericNavTabItem, GenericNavTabs } from '../nav-tabs/nav-tabs';
import { normalizeHex, readableFill } from '../theme/accent-color';
import { GenericTitle } from '../title/title';
import { ArcadeTone, Tone, toTone } from '../types';

/** Texts of the course header. Every visible or announced text can be overridden. */
export interface GenericCourseHeaderLabels {
  /** Accessible name of the tabs navigation landmark. */
  tabsNav: string;
}

const DEFAULT_COURSE_HEADER_LABELS: GenericCourseHeaderLabels = {
  tabsNav: 'Secciones del curso',
};

type CourseHeaderWarnCause =
  | 'student-ignored-fields'
  | 'student-dropped-actions'
  | 'teacher-dropped-aside'
  | 'invalid-accent-color';

/**
 * Course header supporting teacher and student layouts:
 * - `'teacher'` (default): course title, status badge, secondary metadata line, projected
 *   `[actions]` slot, and course section tabs.
 * - `'student'`: cover band filled with `accentColor` (adjusted when needed via `readableFill` so
 *   the title reaches 4.5:1 WCAG contrast), centred course title, projected `[aside]` slot on the
 *   cover, and horizontally scrollable section tabs.
 *
 * In development mode (`isDevMode()`), logs a `console.warn` once per cause per instance when
 * `[actions]` content is projected in `'student'` variant, `[aside]` content is projected in
 * `'teacher'` variant, `statusLabel`/`meta` are passed in `'student'` variant, or `accentColor`
 * is a non-empty invalid hex value.
 */
@Component({
  selector: 'generic-course-header',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericBadge, GenericNavTabs, GenericTitle, NgTemplateOutlet],
  templateUrl: './course-header.html',
  styleUrl: './course-header.css',
})
export class GenericCourseHeader implements AfterViewChecked {
  /** Course name, rendered as the section heading. */
  readonly title = input.required<string>();
  /** Visual variant of the header: `'teacher'` (default) or `'student'`. */
  readonly variant = input<'teacher' | 'student'>('teacher');
  /**
   * Hex colour (`#rrggbb`, or `#rgb` shorthand) of the student cover band; non-hex values and
   * empty strings are ignored and fall back to a neutral surface token. The fill may be adjusted
   * slightly when needed so the title reaches at least 4.5:1 WCAG AA contrast.
   */
  readonly accentColor = input('');
  /** Status text shown in `generic-badge` (e.g. `'Activo'`, `'Borrador'`, `'Archivado'`); empty hides it. */
  readonly statusLabel = input('');
  /** Semantic tone for the status badge (active = `'success'`, draft = `'neutral'`, archived = `'danger'`). */
  readonly statusTone = input<Tone, ArcadeTone>('success', { transform: toTone });
  /** Secondary line with dates, modality, and teaching team; empty hides it. */
  readonly meta = input('');
  /** Course navigation tabs rendered with `generic-nav-tabs`; an empty list hides the tab row. */
  readonly tabs = input<GenericNavTabItem[]>([]);
  /** Alignment of the tabs. Defaults to `'center'` in the `student` variant, `'start'` otherwise. */
  readonly tabAlign = input<'start' | 'center'>();
  protected readonly resolvedTabAlign = computed(
    () => this.tabAlign() ?? (this.variant() === 'student' ? 'center' : 'start'),
  );
  /** Identifier of the active tab; empty lets `generic-nav-tabs` derive it from the router. */
  readonly activeTab = input('');
  /** Heading level of the title: 1 for the main screen heading, 2 when nested under another h1. */
  readonly level = input<1 | 2>(1);
  /** Overrides for the default Spanish texts. */
  readonly labels = input<Partial<GenericCourseHeaderLabels>>({});

  protected readonly titleId = uniqueId('generic-course-header-title');

  /** Defaults merged with the overrides; keys set to `undefined` keep their default. */
  protected readonly text = computed(() =>
    mergeLabels(DEFAULT_COURSE_HEADER_LABELS, this.labels()),
  );

  protected readonly trimmedTitle = computed(() => this.title().trim());

  /** Whether there is a title to read: an empty one leaves the section without an accessible name. */
  protected readonly hasTitle = computed(() => !!this.trimmedTitle());

  protected readonly accentHex = computed(() => normalizeHex(this.accentColor()));

  /**
   * Clamped `{ fill, on }` colour pair for the student cover band so the title reaches at least
   * 4.5:1 WCAG contrast against `fill`, or `null` when `accentColor` is empty or non-hex.
   */
  protected readonly coverColors = computed<{ fill: string; on: string } | null>(() => {
    const hex = this.accentHex();
    return hex ? readableFill(hex) : null;
  });

  /**
   * Title text polarity (`'light'` or `'dark'`) derived from `coverColors().on`, falling back
   * to `'dark'` for the neutral cover band.
   */
  protected readonly coverInk = computed<'light' | 'dark'>(() => {
    const colors = this.coverColors();
    if (!colors) return 'dark';
    return colors.on === '#ffffff' ? 'light' : 'dark';
  });

  protected readonly trimmedStatusLabel = computed(() => this.statusLabel().trim());

  protected readonly trimmedMeta = computed(() => this.meta().trim());

  protected readonly titleTruncated = signal(false);
  protected readonly metaTruncated = signal(false);

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly titleEl = viewChild('titleEl', { read: ElementRef });
  private readonly metaEl = viewChild<ElementRef<HTMLElement>>('metaEl');
  private readonly tabsEl = viewChild('tabsEl', { read: ElementRef });
  private readonly actionsSlot = viewChild<TemplateRef<unknown>>('actionsSlot');
  private readonly asideSlot = viewChild<TemplateRef<unknown>>('asideSlot');
  private lastScrolledActiveTabId: string | null = null;
  private readonly warnedCauses = new Set<CourseHeaderWarnCause>();

  constructor() {
    const destroyRef = inject(DestroyRef);
    // When activeTab is empty, router navigation updates aria-current only inside GenericNavTabs,
    // so watch the student tab strip to keep the newly active tab horizontally visible.
    const tabMutationObserver =
      typeof MutationObserver === 'undefined'
        ? null
        : new MutationObserver(() => this.keepActiveTabVisible());

    if (isDevMode()) {
      effect(() => this.checkDevWarnings());
    }

    afterNextRender(() => {
      if (typeof ResizeObserver === 'undefined') return;
      const observer = new ResizeObserver(() => this.measureTruncation());
      observer.observe(this.host.nativeElement);
      destroyRef.onDestroy(() => observer.disconnect());
    });

    destroyRef.onDestroy(() => tabMutationObserver?.disconnect());

    afterRenderEffect(() => {
      this.variant();
      this.trimmedTitle();
      this.trimmedMeta();
      this.tabs();
      this.activeTab();
      const tabsContainer = this.getTabsScrollContainer();
      tabMutationObserver?.disconnect();
      if (this.variant() === 'student' && tabsContainer) {
        tabMutationObserver?.observe(tabsContainer, {
          attributes: true,
          attributeFilter: ['aria-current'],
          childList: true,
          subtree: true,
        });
      }
      this.measureTruncation();
      this.keepActiveTabVisible();
    });
  }

  /**
   * Re-checks dropped projected slots in development mode. View hooks run when the parent view
   * (which owns the projected content) is refreshed, after this view has been refreshed, so
   * unrelated app renders never trigger the check.
   */
  ngAfterViewChecked(): void {
    if (!isDevMode() || this.allSlotWarningsEmitted()) return;
    this.checkDroppedSlotWarning();
  }

  private allSlotWarningsEmitted(): boolean {
    return (
      this.warnedCauses.has('student-dropped-actions') &&
      this.warnedCauses.has('teacher-dropped-aside')
    );
  }

  private measureTruncation(): void {
    const titleHost = this.titleEl()?.nativeElement as HTMLElement | undefined;
    const titleNode = (titleHost?.querySelector('.tpi-t-title') as HTMLElement | null) ?? titleHost;
    this.titleTruncated.set(!!titleNode && titleNode.scrollWidth > titleNode.clientWidth);

    const metaNode = this.metaEl()?.nativeElement;
    this.metaTruncated.set(!!metaNode && metaNode.scrollWidth > metaNode.clientWidth);
  }

  private getTabsScrollContainer(): HTMLElement | null {
    const tabsHost = this.tabsEl()?.nativeElement as HTMLElement | undefined;
    return tabsHost?.querySelector<HTMLElement>('.tpi-tabs') ?? null;
  }

  private keepActiveTabVisible(): void {
    if (this.variant() !== 'student') {
      this.lastScrolledActiveTabId = null;
      return;
    }
    const container = this.getTabsScrollContainer();
    if (!container) {
      this.lastScrolledActiveTabId = null;
      return;
    }
    const activeEl = container.querySelector<HTMLElement>('[aria-current="page"]');
    if (!activeEl) {
      this.lastScrolledActiveTabId = null;
      return;
    }
    const activeId = this.resolveActiveTabId(container, activeEl);
    if (activeId === this.lastScrolledActiveTabId) return;
    this.lastScrolledActiveTabId = activeId;
    this.scrollTabIntoViewHorizontally(container, activeEl);
  }

  private resolveActiveTabId(container: HTMLElement, activeEl: HTMLElement): string {
    const explicitId = this.activeTab();
    if (explicitId) return explicitId;
    const tabNodes = Array.from(container.querySelectorAll<HTMLElement>('.tpi-tab'));
    const index = tabNodes.indexOf(activeEl);
    const itemId = index >= 0 ? this.tabs()[index]?.id : undefined;
    if (itemId) return itemId;
    return `${index}:${activeEl.getAttribute('href') ?? ''}:${activeEl.textContent?.trim() ?? ''}`;
  }

  private scrollTabIntoViewHorizontally(container: HTMLElement, activeEl: HTMLElement): void {
    const containerRect = container.getBoundingClientRect();
    const activeRect = activeEl.getBoundingClientRect();
    const visibleWidth = container.clientWidth || containerRect.width;
    if (visibleWidth <= 0 || activeRect.width <= 0) return;
    if (container.scrollWidth > 0 && container.scrollWidth <= visibleWidth) return;

    const isRtl = getComputedStyle(container).direction === 'rtl';
    const currentLeft = container.scrollLeft;
    const tabLeft = currentLeft + (activeRect.left - containerRect.left);
    const tabWidth = activeRect.width;
    const tabRight = tabLeft + tabWidth;

    let nextLeft: number | null = null;
    if (tabLeft < currentLeft) {
      nextLeft = tabWidth >= visibleWidth && isRtl ? tabRight - visibleWidth : tabLeft;
    } else if (tabRight > currentLeft + visibleWidth) {
      nextLeft = tabWidth >= visibleWidth && !isRtl ? tabLeft : tabRight - visibleWidth;
    }
    if (nextLeft === null) return;

    const maxScroll =
      container.scrollWidth > visibleWidth ? container.scrollWidth - visibleWidth : Infinity;
    const clampedLeft = isRtl
      ? Math.min(0, Math.max(-maxScroll, nextLeft))
      : Math.min(maxScroll, Math.max(0, nextLeft));
    if (clampedLeft !== currentLeft) {
      container.scrollLeft = clampedLeft;
    }
  }

  private checkDevWarnings(): void {
    if (!isDevMode()) return;

    if (this.variant() === 'student') {
      const ignoredFields: string[] = [];
      if (this.trimmedStatusLabel()) ignoredFields.push('statusLabel');
      if (this.trimmedMeta()) ignoredFields.push('meta');
      if (ignoredFields.length > 0) {
        this.warnOnce(
          'student-ignored-fields',
          `generic-course-header: ${ignoredFields.join(' and ')} ${ignoredFields.length > 1 ? 'are' : 'is'} ignored when variant="student".`,
        );
      }
    }

    const rawAccent = this.accentColor().trim();
    if (rawAccent && !this.accentHex()) {
      this.warnOnce(
        'invalid-accent-color',
        `generic-course-header: accentColor "${rawAccent}" is not a valid hex colour (#rgb or #rrggbb) and falls back to the neutral band.`,
      );
    }
  }

  private checkDroppedSlotWarning(): void {
    const variant = this.variant();
    const cause: CourseHeaderWarnCause =
      variant === 'student' ? 'student-dropped-actions' : 'teacher-dropped-aside';
    if (this.warnedCauses.has(cause)) return;

    const slotTemplate = variant === 'student' ? this.actionsSlot() : this.asideSlot();
    if (!slotTemplate) return;

    // Inspect the inactive slot in a detached embedded view so dropped nodes never enter the DOM.
    const view = slotTemplate.createEmbeddedView(null);
    try {
      if (this.hasMeaningfulNodes(view.rootNodes)) {
        this.warnOnce(
          cause,
          variant === 'student'
            ? 'generic-course-header: content projected into [actions] is ignored when variant="student".'
            : 'generic-course-header: content projected into [aside] is ignored when variant="teacher".',
        );
      }
    } finally {
      view.destroy();
    }
  }

  private hasMeaningfulNodes(nodes: readonly Node[]): boolean {
    return nodes.some(
      node =>
        node.nodeType === Node.ELEMENT_NODE ||
        (node.nodeType === Node.TEXT_NODE && (node.textContent?.trim().length ?? 0) > 0),
    );
  }

  private warnOnce(cause: CourseHeaderWarnCause, message: string): void {
    if (this.warnedCauses.has(cause)) return;
    this.warnedCauses.add(cause);
    console.warn(message);
  }
}
