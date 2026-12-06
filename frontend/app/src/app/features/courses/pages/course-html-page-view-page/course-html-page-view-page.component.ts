import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import { GenericSkeleton } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { BackLinkComponent } from '../../../../shared/ui/back-link/back-link.component';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseContentService } from '../../data-access/course-content.service';
import { CourseHtmlPageService } from '../../data-access/course-html-page.service';
import { isHtmlPage, isInteractiveHtml } from '../../data-access/html-page';
import { HtmlPageFrameComponent } from '../../ui/html-page-frame/html-page-frame.component';
import { InteractiveHtmlFrameComponent } from '../../ui/interactive-html-frame/interactive-html-frame.component';
import { MarkContentReadComponent } from '../mark-content-read/mark-content-read.component';

/**
 * An HTML page of the course as the students see it: a web page inside a sandboxed frame, with no
 * way to its source. Professors land here too when they open it from the course.
 */
@Component({
  selector: 'app-course-html-page-view-page',
  standalone: true,
  imports: [
    BackLinkComponent,
    ErrorStateComponent,
    GenericSkeleton,
    HtmlPageFrameComponent,
    InteractiveHtmlFrameComponent,
    MarkContentReadComponent,
    TPipe,
  ],
  template: `
    <section class="page" [class.reading]="!interactive()" aria-labelledby="html-page-view-title">
      @if (cohortId(); as cohort) {
        <app-back-link
          [to]="['/courses', cohort, 'general']"
          [label]="'courses.htmlPage.back' | t"
        />
      }
      @if (page.hasValue() && content(); as current) {
        <header class="header">
          <h1 id="html-page-view-title" class="title">{{ current.title }}</h1>
          <app-mark-content-read [courseCohortId]="cohortId()" [contentId]="current.id" />
        </header>
        @if (isInteractive(current)) {
          <app-interactive-html-frame [document]="page.value()" [label]="current.title" />
        } @else {
          <app-html-page-frame [document]="page.value()" [label]="current.title" bare />
        }
      } @else if (failed()) {
        <h1 id="html-page-view-title" class="tpi-sr-only">
          {{ 'courses.htmlPage.viewTitle' | t }}
        </h1>
        <app-error-state
          [title]="'courses.htmlPage.viewErrorTitle' | t"
          [description]="'courses.htmlPage.viewErrorBody' | t"
          [retryLabel]="'courses.common.retry' | t"
          (retry)="retry()"
        />
      } @else {
        <h1 id="html-page-view-title" class="tpi-sr-only">
          {{ 'courses.htmlPage.viewTitle' | t }}
        </h1>
        <div class="loading" aria-busy="true">
          <p class="tpi-sr-only" role="status">{{ 'courses.htmlPage.viewLoading' | t }}</p>
          <generic-skeleton variant="title" aria-hidden="true" />
          <generic-skeleton variant="text" [lines]="8" aria-hidden="true" />
        </div>
      }
    </section>
  `,
  styles: `
    .page,
    .loading {
      display: flex;
      flex-direction: column;
      gap: var(--space-4);
      min-width: 0;
    }

    /* A page to read sits in a centered column of 720 px; the course header above stays full
       width. An interactive page is an app of its own and keeps the whole width. */
    .reading,
    .loading {
      max-inline-size: 45rem;
      margin-inline: auto;
    }

    .header {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-3);
      padding-block-end: var(--space-4);
      border-block-end: var(--border-width) solid var(--tpi-border);
    }

    .title {
      margin: 0;
      color: var(--tpi-text);
      overflow-wrap: anywhere;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseHtmlPageViewPageComponent {
  private readonly facade = inject(CohortContextFacade);
  private readonly contents = inject(CourseContentService);
  private readonly pages = inject(CourseHtmlPageService);
  private readonly i18n = inject(I18nPort);

  readonly contentId = input<string>();
  /**
   * Section that holds the page, from the query: the page is then looked up in that section's list,
   * the same one the course showed it from. Without it, every material of the course is listed.
   */
  readonly sectionId = input<string>();

  readonly cohortId = computed<string | undefined>(() => {
    const id = this.facade.cohort()?.id?.trim();
    return id?.length ? id : undefined;
  });

  /** The materials to find this page and its title in: its section's, or the whole course's. */
  private readonly list = this.contents.listContents(
    () => this.cohortId(),
    () => this.sectionId(),
    () => !this.sectionId(),
    { quiet: true },
  );

  readonly content = computed(() => {
    const id = this.contentId();
    const items = this.list.hasValue() ? (this.list.value() ?? []) : [];
    const match = items.find(item => item.id === id);
    return match && (isHtmlPage(match) || isInteractiveHtml(match)) && match.status === 'READY'
      ? match
      : null;
  });

  readonly isInteractive = isInteractiveHtml;

  /** The page is an interactive app, which keeps the whole width instead of the reading column. */
  protected readonly interactive = computed(() => {
    const content = this.content();
    return content ? isInteractiveHtml(content) : false;
  });

  readonly page = rxResource({
    params: () => {
      const content = this.content();
      return content
        ? {
            id: content.id,
            title: content.title,
            interactive: isInteractiveHtml(content),
            lang: this.i18n.lang(),
          }
        : undefined;
    },
    stream: ({ params }) =>
      params.interactive
        ? this.pages.renderInteractive(params.id)
        : this.pages.render(params.id, params.title),
  });

  /** The list failed, the page is not among it, or the page could not be read. */
  readonly failed = computed(
    () =>
      this.list.status() === 'error' ||
      (this.list.hasValue() && !this.content()) ||
      this.page.status() === 'error',
  );

  retry(): void {
    this.list.reload();
    this.page.reload();
  }
}
