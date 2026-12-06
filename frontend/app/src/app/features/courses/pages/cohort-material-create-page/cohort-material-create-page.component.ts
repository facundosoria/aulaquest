import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  booleanAttribute,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { Router } from '@angular/router';

import { GenericButton, GenericCallout } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { safeReturnUrl } from '../../../../core/utils/safe-return-url';
import { contentErrorMessage } from '../../data-access/course-content-error';
import { CourseContentService } from '../../data-access/course-content.service';
import {
  CONTENT_URL_MAX_LENGTH,
  type CourseContentDraft,
  validateExternalUrl,
} from '../../data-access/course-content.models';
import { resolveExternalContent } from '../../data-access/youtube-url';
import {
  type ExternalContentFormValue,
  SectionResourcesEditorComponent,
} from '../../ui/section-resources-editor/section-resources-editor.component';

/**
 * Publishes a material: in a section when the URL names one (`?sectionId=`, the «Añadir contenido →
 * Actividad o recurso» of a section), otherwise at cohort level while a teacher creates a reading in
 * an OWN roadmap.
 */
@Component({
  selector: 'app-cohort-material-create-page',
  standalone: true,
  imports: [GenericButton, GenericCallout, SectionResourcesEditorComponent, TPipe],
  templateUrl: './cohort-material-create-page.component.html',
  styleUrl: './cohort-material-create-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortMaterialCreatePageComponent {
  private readonly contentService = inject(CourseContentService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly permissions = inject(PermissionsService);

  readonly cohortId = input<string>();
  readonly returnUrl = input<string>();
  /** The Courses section the material is published in; absent for a cohort-level material. */
  readonly sectionId = input<string>();
  /** A roadmap node draft of the section waits for this material (`?nodeDraft=true`). */
  readonly nodeDraft = input(false, { transform: booleanAttribute });
  readonly uploading = signal(false);
  readonly requestError = signal('');
  readonly canPublishInteractiveHtml = computed(() =>
    this.permissions.can('publishInteractiveHtml'),
  );
  publishFile(file: File): void {
    this.publish({ type: 'FILE', title: file.name, file });
  }

  publishInteractiveHtml(file: File): void {
    if (!this.canPublishInteractiveHtml() || !this.sectionId()) return;
    this.publish({ type: 'HTML_INTERACTIVE', title: file.name, file });
  }

  publishExternal(value: ExternalContentFormValue): void {
    const title = value.title.trim();
    if (!title) {
      this.requestError.set(this.i18n.t('courses.sectionSettings.titleRequired'));
      return;
    }
    const urlError = validateExternalUrl(value.externalUrl);
    if (urlError) {
      this.requestError.set(this.i18n.t(urlError, { maxLength: CONTENT_URL_MAX_LENGTH }));
      return;
    }
    const resolution = resolveExternalContent(value.type, value.externalUrl);
    if (resolution.kind === 'blocked') {
      this.requestError.set(this.i18n.t('courses.content.youtube.notAVideoBody'));
      return;
    }
    this.publish({ type: resolution.type, title, url: resolution.url });
  }

  goBack(): void {
    const returnUrl = safeReturnUrl(this.returnUrl() ?? null);
    const cohortId = this.cohortId();
    void this.router.navigateByUrl(
      returnUrl ?? (cohortId ? `/courses/${cohortId}/general` : '/courses'),
    );
  }

  /** «Código HTML» of a section: its own editor writes the page and comes back where it was asked. */
  openHtmlPageEditor(): void {
    const cohortId = this.cohortId();
    const sectionId = this.sectionId();
    if (!cohortId || !sectionId) return;
    void this.router.navigate(
      ['/courses', cohortId, 'general', 'sections', sectionId, 'html-page'],
      { queryParams: { returnUrl: safeReturnUrl(this.returnUrl() ?? null) ?? undefined } },
    );
  }

  private publish(draft: CourseContentDraft): void {
    const cohortId = this.cohortId();
    if (!cohortId || this.uploading()) return;
    this.uploading.set(true);
    this.requestError.set('');
    const sectionId = this.sectionId();
    const publication = sectionId
      ? this.contentService.publish(cohortId, draft, sectionId)
      : this.contentService.publish(cohortId, draft);
    // The upload is a chain (create, send the bytes, confirm). It is not tied to the page: cutting
    // it off when the person leaves would leave the material created and never confirmed.
    publication.subscribe({
      next: () => {
        if (!this.destroyRef.destroyed) this.goBack();
      },
      error: (error: unknown) => {
        const message = contentErrorMessage(error, this.i18n);
        if (this.destroyRef.destroyed) {
          // The person already left: the form that would show the error is gone, so say it here.
          this.toast.error(message);
          return;
        }
        this.uploading.set(false);
        this.requestError.set(message);
      },
    });
  }
}
