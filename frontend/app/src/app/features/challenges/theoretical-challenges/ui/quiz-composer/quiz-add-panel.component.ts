import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  ElementRef,
  inject,
  input,
  model,
  output,
  viewChild,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericDisclosure,
  GenericIcon,
  GenericIconButton,
  GenericTabItem,
  GenericTabs,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

/** The three ways to add questions in the panel. */
export type AddPanelTab = 'write' | 'bank' | 'ai';

/** One question waiting in «Elegidas» to be added to the challenge. */
export interface PickedLine {
  key: string;
  statement: string;
  origin: AddPanelTab;
}

const ADD_PANEL_TABS: readonly AddPanelTab[] = ['write', 'bank', 'ai'];

/**
 * The «Agregar preguntas» panel of the new challenge wizard (Figma 2.11): Escribir, Banco and IA
 * as tabs, the questions picked so far under «Elegidas», and one «Añadir al desafío» for all of
 * them. Presentational: the page projects each tab and owns what is picked.
 */
@Component({
  selector: 'app-quiz-add-panel',
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericDisclosure,
    GenericIcon,
    GenericIconButton,
    GenericTabs,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './quiz-add-panel.component.css',
  template: `
    <section class="add-screen" aria-labelledby="add-screen-title">
      <header class="add-head">
        <button
          #back
          genericButton
          variant="ghost"
          size="sm"
          type="button"
          class="add-back"
          [disabled]="adding()"
          (click)="closed.emit()"
        >
          <generic-icon name="arrow-left" [size]="16" aria-hidden="true" />
          {{ 'myQuiz.wizard.panel.back' | t }}
        </button>
        <h2 id="add-screen-title">{{ 'myQuiz.wizard.panel.title' | t }}</h2>
        <p class="add-subtitle">{{ 'myQuiz.wizard.panel.subtitle' | t }}</p>
      </header>
      <div class="add-panel">
        <generic-tabs
          #strip
          level="secondary"
          [tabs]="tabs()"
          [label]="'myQuiz.wizard.panel.tabsLabel' | t"
          [activeId]="tab()"
          (tabChange)="selectTab($event.id)"
        />
        <!-- The list of picked questions belongs to the bank: it is what the ticks there add up to. -->
        @if (tab() === 'bank') {
          <generic-disclosure
            class="picked"
            density="compact"
            [title]="'myQuiz.wizard.panel.picked' | t: { count: picked().length }"
            [summary]="'myQuiz.wizard.panel.view' | t"
          >
            @if (picked().length === 0) {
              <p class="none">{{ 'myQuiz.wizard.panel.pickedNone' | t }}</p>
            } @else {
              <ul class="picked-list">
                @for (line of picked(); track line.key) {
                  <li class="picked-row">
                    <span class="picked-statement">{{ line.statement }}</span>
                    <span class="picked-origin">
                      {{ 'myQuiz.wizard.panel.origin.' + line.origin | t }}
                    </span>
                    <button
                      genericIconButton
                      type="button"
                      size="sm"
                      [disabled]="adding()"
                      [attr.aria-label]="
                        'myQuiz.wizard.panel.removePicked' | t: { statement: line.statement }
                      "
                      (click)="remove.emit(line.key)"
                    >
                      <generic-icon name="close" [size]="14" />
                    </button>
                  </li>
                }
              </ul>
            }
          </generic-disclosure>
        }
        <!-- Hidden, not removed: what is written or ticked in a tab stays while another one is open. -->
        <div
          role="tabpanel"
          [id]="strip.panelId('write')"
          [attr.aria-labelledby]="strip.tabId('write')"
          [hidden]="tab() !== 'write'"
        >
          <ng-content select="[addWrite]" />
        </div>
        <div
          role="tabpanel"
          [id]="strip.panelId('bank')"
          [attr.aria-labelledby]="strip.tabId('bank')"
          [hidden]="tab() !== 'bank'"
        >
          <ng-content select="[addBank]" />
        </div>
        @if (aiAvailable()) {
          <div
            role="tabpanel"
            [id]="strip.panelId('ai')"
            [attr.aria-labelledby]="strip.tabId('ai')"
            [hidden]="tab() !== 'ai'"
          >
            <ng-content select="[addAi]" />
          </div>
        }
      </div>
      <footer class="add-foot">
        <!-- Why «Añadir al desafío» waits, beside it: the question in «Escribir» has steps ahead. -->
        @if (confirmBlocked()) {
          <p class="add-foot-hint" id="add-confirm-blocked">
            {{ 'myQuiz.wizard.panel.finishSteps' | t }}
          </p>
        }
        <generic-button variant="quiet" [disabled]="adding()" (click)="closed.emit()">
          {{ 'myQuiz.wizard.panel.cancel' | t }}
        </generic-button>
        <generic-button
          variant="primary"
          [disabled]="count() === 0 || adding() || confirmBlocked()"
          [ariaDescribedBy]="confirmBlocked() ? 'add-confirm-blocked' : null"
          (click)="confirm.emit()"
        >
          {{ 'myQuiz.wizard.panel.confirm' | t: { count: count() } }}
        </generic-button>
      </footer>
    </section>
  `,
})
export class QuizAddPanelComponent {
  private readonly i18n = inject(I18nPort);
  private readonly back = viewChild.required<ElementRef<HTMLElement>>('back');
  /** What had the focus when the subscreen opened (the «Agregar preguntas» button): it gets it back. */
  private readonly trigger = document.activeElement as HTMLElement | null;

  constructor() {
    afterNextRender(() => this.back().nativeElement.focus());
    inject(DestroyRef).onDestroy(() => queueMicrotask(() => this.trigger?.focus()));
  }

  readonly tab = model<AddPanelTab>('write');
  /** Whether the course lets this challenge ask the AI for questions: without it, no IA tab. */
  readonly aiAvailable = input(false);
  readonly picked = input<readonly PickedLine[]>([]);
  /** The written questions of this opening, already added or still in the form: all of them count. */
  readonly written = input(0);
  /** The picked questions are being added: nothing else can be done meanwhile. */
  readonly adding = input(false);
  /** The question in «Escribir» still has steps ahead: «Añadir al desafío» waits for the last one. */
  readonly confirmBlocked = input(false);
  /** What «Añadir al desafío» counts: the picks plus the written questions. */
  protected readonly count = computed(() => this.picked().length + this.written());

  /** The way back at the top left, or «Cancelar». */
  readonly closed = output<void>();
  /** «Añadir al desafío». */
  readonly confirm = output<void>();
  /** The ✕ of a picked question, by its key. */
  readonly remove = output<string>();

  protected readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'write', label: this.i18n.t('myQuiz.wizard.add.write'), icon: 'edit' },
      { id: 'bank', label: this.i18n.t('myQuiz.wizard.add.bank'), icon: 'book' },
      ...(this.aiAvailable()
        ? [{ id: 'ai', label: this.i18n.t('myQuiz.wizard.add.ai'), icon: 'bot' as const }]
        : []),
    ];
  });

  protected selectTab(id: string): void {
    const tab = ADD_PANEL_TABS.find(candidate => candidate === id);
    if (tab) this.tab.set(tab);
  }
}
