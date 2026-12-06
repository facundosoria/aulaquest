import { ChangeDetectionStrategy, Component, inject, input, output } from '@angular/core';

import { GenericBadge, GenericButton, ViewMode } from '@2026-p4-fe/ui';

import { LocalDateTimePipe } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';

import {
  GenerationMaterialDocument,
  GenerationRequest,
} from '../../data-access/question-generator.models';
import {
  GenerationRequestStage,
  failureMessage,
  requestStageOf,
} from '../../data-access/question-generator.rules';

/** Translation key of each request stage; always shown as text, never by color alone. */
export const GENERATION_STATUS_LABELS: Record<GenerationRequestStage, string> = {
  PENDING: 'theoretical.generator.status.PENDING',
  GENERATING: 'theoretical.generator.status.GENERATING',
  READY: 'theoretical.generator.status.READY',
  IN_REVIEW: 'theoretical.generator.status.IN_REVIEW',
  APPROVED: 'theoretical.generator.status.APPROVED',
  FAILED: 'theoretical.generator.status.FAILED',
};

/** Badge tone of each request stage, on top of its label. */
export const GENERATION_STATUS_TONES: Record<
  GenerationRequestStage,
  'neutral' | 'primary' | 'success' | 'danger'
> = {
  PENDING: 'neutral',
  GENERATING: 'primary',
  READY: 'success',
  IN_REVIEW: 'primary',
  APPROVED: 'success',
  FAILED: 'danger',
};

/**
 * The professor's generation requests of a cohort, newest first (HU85 CA5).
 * Presentational: the page loads them and decides what "Ver" does.
 */
@Component({
  selector: 'app-generation-request-list',
  imports: [GenericBadge, GenericButton, LocalDateTimePipe, TPipe],
  template: `
    <ul
      class="requests"
      [class.cards]="view() === 'cards'"
      [attr.aria-label]="'theoretical.generator.list.label' | t"
    >
      @for (request of requests(); track request.id) {
        <li
          class="request"
          [class.followed]="request.id === followedId()"
          [class.just-created]="request.id === highlightId()"
        >
          <!-- ui-review: a variable of the template, not a text. -->
          @let about = aboutOf(request);
          @if (about.title) {
            <p class="reference">{{ about.title }}</p>
          }
          <div class="summary">
            <span class="title">
              {{
                (request.totalQuestions === 1
                  ? 'theoretical.generator.list.oneQuestion'
                  : 'theoretical.generator.list.count'
                ) | t: { count: request.totalQuestions }
              }}
            </span>
            <span class="date">
              {{
                'theoretical.generator.list.date' | t: { date: request.createdAt | localDateTime }
              }}
            </span>
            <!-- ui-review: a variable of the template, not a text. -->
            @let stage = stageOf(request);
            <generic-badge [tone]="tones[stage]" appearance="outline" size="sm">
              {{ labels[stage] | t }}
            </generic-badge>
          </div>
          @if (about.material) {
            <p class="material">
              {{ 'theoretical.generator.list.material' | t: { names: about.material } }}
            </p>
          }
          @if (request.status === 'FAILED') {
            <p class="failure" [attr.tabindex]="view() === 'cards' ? 0 : null">
              {{ failure(request.failureCode) }}
            </p>
          }
          <div class="actions">
            @if (request.status === 'READY') {
              <generic-button variant="primary" size="sm" (click)="reviewed.emit(request)">
                {{ 'theoretical.generator.list.review' | t }}
              </generic-button>
            }
            <generic-button
              variant="ghost"
              size="sm"
              [ariaLabel]="
                'theoretical.generator.list.follow' | t: { date: request.createdAt | localDateTime }
              "
              (click)="followed.emit(request)"
            >
              {{
                (request.id === followedId()
                  ? 'theoretical.generator.list.following'
                  : 'theoretical.generator.list.showStatus'
                ) | t
              }}
            </generic-button>
          </div>
        </li>
      }
    </ul>
  `,
  styleUrls: ['./generation-request-list.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GenerationRequestListComponent {
  private readonly i18n = inject(I18nPort);

  /** The professor's requests, newest first. */
  readonly requests = input.required<GenerationRequest[]>();
  /** The material of the course, which names the documents of a request. */
  readonly documents = input<GenerationMaterialDocument[]>([]);
  /** As rows or as a grid of cards. */
  readonly view = input<ViewMode>('list');
  /** The request whose status the page is following, if any. */
  readonly followedId = input<string | undefined>(undefined);
  /** The request just sent: its card comes in with a short animation so the eye finds it. */
  readonly highlightId = input<string | undefined>(undefined);
  /** The professor wants to follow a request. */
  readonly followed = output<GenerationRequest>();
  /** The professor wants to review the draft of a ready request (HU86). */
  readonly reviewed = output<GenerationRequest>();

  protected readonly labels = GENERATION_STATUS_LABELS;
  protected readonly tones = GENERATION_STATUS_TONES;
  protected readonly stageOf = requestStageOf;

  /**
   * What a request was about: the topic asked for and otherwise its documents, the ones the
   * material still has. Nothing when the service does not return what was asked for.
   */
  protected aboutOf(request: GenerationRequest): { title?: string; material?: string } {
    const names = (request.parameters?.documents ?? []).flatMap(({ documentId }) =>
      this.documents()
        .filter(document => document.id === documentId)
        .map(document => document.name),
    );
    const material =
      names.length > 1
        ? this.i18n.t('theoretical.generator.list.moreDocuments', {
            name: names[0],
            count: names.length - 1,
          })
        : names[0];
    const topic = request.parameters?.focusTopic?.trim();
    return topic ? { title: topic, material } : { title: material };
  }

  protected failure(code: string | undefined): string {
    return failureMessage(code, (key, params) => this.i18n.t(key, params));
  }
}
