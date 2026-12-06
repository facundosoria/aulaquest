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

import { GenericCallout, GenericConfirmModal } from '@2026-p4-fe/ui';

import { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { TPipe } from '../../../../core/i18n';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { MARKETPLACE_HELP_TOPICS } from '../../help-topics';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { ChestEditorSession } from '../../data-access/chest-editor-session';
import { FormLeave } from '../../data-access/form-leave';
import { injectManageMarketLink } from '../../data-access/manage-market-link';
import { isMarketForbidden } from '../../data-access/market-api-error';
import { offerPicker } from '../../data-access/offer-picker';
import { CourseClosedNoticeComponent } from '../../ui/course-closed-notice';
import { ChestEditorComponent } from '../../ui/chest-editor/chest-editor.component';
import { CHEST_PRIZE_PAGE_SIZE } from '../../ui/chest-editor/steps/chest-step-prizes/chest-step-prizes.component';
import { ManageForbiddenStateComponent } from '../../ui/manage-forbidden-state';

/**
 * Container page for creating a new course chest with the step editor (US-12002, US-14145).
 */
@Component({
  selector: 'app-chest-publish-manage-page',
  standalone: true,
  imports: [
    HelpHintComponent,
    GenericCallout,
    GenericConfirmModal,
    PageComponent,
    CourseClosedNoticeComponent,
    ManageForbiddenStateComponent,
    ChestEditorComponent,
    NgTemplateOutlet,
    TPipe,
  ],
  templateUrl: './chest-publish-manage-page.component.html',
  styleUrl: './chest-publish-manage-page.component.css',
  host: { '[class.is-embedded]': 'embedded()' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChestPublishManagePageComponent implements LeaveConfirmable {
  protected readonly helpTopics = MARKETPLACE_HELP_TOPICS;
  private readonly contextService = inject(CourseMarketContextService);
  private readonly router = inject(Router);
  protected readonly link = injectManageMarketLink();

  readonly courseId = input.required<string>();
  /** Rendered inside the catalog's side panel (route data), not as a page of its own. */
  readonly embedded = input(false);
  /** Section to return to after save or close (`chests`, or empty for catalog). */
  readonly returnTo = input<string | undefined>(undefined);

  protected returnTarget(): (string | number)[] {
    const section = this.returnTo();
    if (section !== undefined) {
      return section ? this.link(this.courseId(), section) : this.link(this.courseId());
    }
    return this.embedded() ? this.link(this.courseId()) : this.link(this.courseId(), 'chests');
  }

  private readonly editor = viewChild(ChestEditorComponent);
  readonly leave = new FormLeave(() => this.editor()?.isDirty() ?? false);

  canLeave(targetUrl: string): boolean {
    return this.leave.canLeave(targetUrl);
  }

  // Course context & permissions
  readonly closed = this.contextService.courseClosed(() => this.courseId());
  readonly professorReadOnly = this.contextService.professorReadOnly(() => this.courseId());

  /**
   * The offers that can be a prize, one page of the grid at a time (tpi-market#353). The prizes
   * step shows their loading and their failure, so the other steps can be filled meanwhile.
   */
  readonly prizePicker = offerPicker(() => this.courseId(), 'CHEST_PRIZE', CHEST_PRIZE_PAGE_SIZE);

  /** Where the prize picker sends the professor when no offer can be a prize. */
  readonly createOfferLink = computed(() => this.link(this.courseId(), 'publish'));

  /**
   * Saving, publishing and the status commands of the step editor (Taiga #14156). A draft saved
   * on the way to a failed publication stays in it, so the next try does not create another.
   */
  readonly session = new ChestEditorSession({
    courseId: (): string => this.courseId(),
    chest: (): null => null,
    done: (): void => this.leave.leaveAfterSave(this.returnTarget()),
  });

  readonly forbidden = computed(() => isMarketForbidden(this.prizePicker.error()));

  goBack(): void {
    void this.router.navigate(this.returnTarget());
  }
}
