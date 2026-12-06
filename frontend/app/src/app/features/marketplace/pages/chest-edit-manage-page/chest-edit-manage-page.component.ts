import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { Router } from '@angular/router';

import { GenericCallout, GenericConfirmModal, GenericSkeleton } from '@2026-p4-fe/ui';

import { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { ChestManageService } from '../../data-access/chest-manage.service';
import { ChestEditorSession } from '../../data-access/chest-editor-session';
import { ChestResponse } from '../../data-access/chest.models';
import { currentOfferIcons } from '../../data-access/current-offer-icons';
import { FormLeave } from '../../data-access/form-leave';
import { injectManageMarketLink } from '../../data-access/manage-market-link';
import { chestErrorMessage, isMarketForbidden } from '../../data-access/market-api-error';
import { offerPicker } from '../../data-access/offer-picker';
import { CourseClosedNoticeComponent } from '../../ui/course-closed-notice';
import { ChestEditorComponent } from '../../ui/chest-editor/chest-editor.component';
import { CHEST_PRIZE_PAGE_SIZE } from '../../ui/chest-editor/steps/chest-step-prizes/chest-step-prizes.component';
import { ManageForbiddenStateComponent } from '../../ui/manage-forbidden-state';

/**
 * Container page for editing an existing course chest with the step editor (US-12002,
 * US-14145).
 */
@Component({
  selector: 'app-chest-edit-manage-page',
  standalone: true,
  imports: [
    GenericCallout,
    GenericConfirmModal,
    GenericSkeleton,
    ErrorStateComponent,
    PageComponent,
    CourseClosedNoticeComponent,
    ManageForbiddenStateComponent,
    ChestEditorComponent,
    NgTemplateOutlet,
    TPipe,
  ],
  templateUrl: './chest-edit-manage-page.component.html',
  styleUrl: './chest-edit-manage-page.component.css',
  host: { '[class.is-embedded]': 'embedded()' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChestEditManagePageComponent implements LeaveConfirmable {
  private readonly i18n = inject(I18nPort);
  private readonly chestService = inject(ChestManageService);
  private readonly contextService = inject(CourseMarketContextService);
  private readonly router = inject(Router);
  protected readonly link = injectManageMarketLink();

  readonly courseId = input.required<string>();
  readonly chestId = input.required<string>();
  /** Rendered inside the section's side panel (route data), not as a page of its own. */
  readonly embedded = input(false);
  /** Section to return to after save or close (`chests`, or empty for catalog). */
  readonly returnTo = input<string | undefined>(undefined);

  /** Where a save or a cancel lands: the panel's section, or the chest's detail as a page. */
  protected returnTarget(): (string | number)[] {
    const section = this.returnTo();
    if (section !== undefined) {
      return section ? this.link(this.courseId(), section) : this.link(this.courseId());
    }
    return this.embedded()
      ? this.link(this.courseId(), 'chests')
      : this.link(this.courseId(), 'chests', this.chestId());
  }

  private readonly editor = viewChild(ChestEditorComponent);
  readonly leave = new FormLeave(() => this.editor()?.isDirty() ?? false);

  canLeave(targetUrl: string): boolean {
    return this.leave.canLeave(targetUrl);
  }

  // Course context & permissions
  readonly closed = this.contextService.courseClosed(() => this.courseId());
  readonly professorReadOnly = this.contextService.professorReadOnly(() => this.courseId());

  // Chest resource
  readonly chestResource = this.chestService.chest(
    () => this.courseId(),
    () => this.chestId(),
  );

  /**
   * The offers that can be a prize, one page of the grid at a time (tpi-market#353). The prizes
   * already saved come with the chest (DEC-032), so the editor does not wait for these.
   */
  readonly prizePicker = offerPicker(() => this.courseId(), 'CHEST_PRIZE', CHEST_PRIZE_PAGE_SIZE);

  /** The icon each course offer shows today, so the saved prizes read as the shop shows them. */
  readonly offerIcons = currentOfferIcons(() => this.courseId());

  /** Where the prize picker sends the professor when no offer can be a prize. */
  readonly createOfferLink = computed(() => this.link(this.courseId(), 'publish'));

  /** Saving, publishing and the status commands of the step editor (Taiga #14156). */
  readonly session = new ChestEditorSession({
    courseId: (): string => this.courseId(),
    // A resource in error state throws on `value()`.
    chest: (): ChestResponse | undefined =>
      this.chestResource.error() ? undefined : this.chestResource.value(),
    done: (): void => this.leave.leaveAfterSave(this.afterSaveTarget()),
  });

  readonly forbidden = computed(
    () =>
      isMarketForbidden(this.chestResource.error()) || isMarketForbidden(this.prizePicker.error()),
  );

  /** Why the chest could not be read; the prizes step shows a failure of the offers itself. */
  protected readonly loadErrorMessage = computed(() => {
    const error = this.chestResource.error();
    return error
      ? chestErrorMessage(
          this.i18n,
          error,
          this.i18n.t('marketplace.chests.manage.loadFailedTitle'),
        )
      : null;
  });

  reloadChest(): void {
    this.chestResource.reload();
  }

  /** A page saves back to the section list; the panel closes onto its own section. */
  private afterSaveTarget(): (string | number)[] {
    return this.returnTo() !== undefined
      ? this.returnTarget()
      : this.link(this.courseId(), 'chests');
  }

  goBack(): void {
    void this.router.navigate(this.returnTarget());
  }
}
