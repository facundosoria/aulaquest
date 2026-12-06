import {
  CdkDrag,
  CdkDragDrop,
  CdkDragHandle,
  CdkDropList,
  moveItemInArray,
} from '@angular/cdk/drag-drop';
import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  effect,
  inject,
  Injector,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericButton, GenericIcon } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';

import { SectionResponse } from '../../data-access/section.models';

/** Reorder intent emitted when the user moves a section. */
export interface SectionReorderEvent {
  orderedIds: string[];
  movedId: string;
  message: string;
}

/**
 * Accessible reorder list for cohort sections (US #2197 — T4).
 *
 * Mandatory up/down buttons (keyboard-first) plus complementary drag-and-drop via
 * the Angular CDK. Renders from the `sections` input (single source of truth owned
 * by the parent); each move emits the full ordered id set. Announces every move to
 * screen readers and keeps focus on the moved item after the view updates.
 */
@Component({
  selector: 'app-section-reorder-list',
  standalone: true,
  imports: [CdkDropList, CdkDrag, CdkDragHandle, GenericButton, GenericIcon, TPipe],
  template: `
    <p class="sr-only" role="status" aria-live="assertive">{{ announcement() }}</p>

    <ul
      class="reorder-list"
      cdkDropList
      [cdkDropListDisabled]="busy()"
      (cdkDropListDropped)="onDrop($event)"
      [attr.aria-label]="'courses.reorder.listAria' | t"
    >
      @for (section of sections(); track section.id; let i = $index) {
        <li
          class="reorder-item"
          cdkDrag
          [cdkDragDisabled]="busy()"
          tabindex="-1"
          [attr.data-move-focus]="section.id"
          [attr.aria-label]="itemLabel(section, i)"
        >
          <button
            type="button"
            class="drag-handle"
            cdkDragHandle
            [disabled]="busy()"
            [attr.aria-label]="'courses.reorder.dragAria' | t"
          >
            <generic-icon name="scroll" [size]="16" />
          </button>

          <span class="position" aria-hidden="true">{{ i + 1 }}</span>
          <span class="title">{{ section.title }}</span>

          <div class="move-controls">
            <generic-button
              variant="ghost"
              size="sm"
              [disabled]="busy() || i === 0"
              [attr.aria-label]="'courses.reorder.upAria' | t: { title: section.title }"
              (click)="moveUp(i)"
            >
              {{ 'courses.reorder.up' | t }}
            </generic-button>
            <generic-button
              variant="ghost"
              size="sm"
              [disabled]="busy() || i === sections().length - 1"
              [attr.aria-label]="'courses.reorder.downAria' | t: { title: section.title }"
              (click)="moveDown(i)"
            >
              {{ 'courses.reorder.down' | t }}
            </generic-button>
          </div>
        </li>
      }
    </ul>
  `,
  styles: `
    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      padding: 0;
      margin: -1px;
      overflow: hidden;
      clip: rect(0, 0, 0, 0);
      white-space: nowrap;
      border: 0;
    }

    .reorder-list {
      display: grid;
      gap: 0.5rem;
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .reorder-item {
      display: flex;
      align-items: center;
      gap: 0.75rem;
      padding: 0.75rem 1rem;
      background: var(--bg-surface);
      border: 1px solid var(--border-subtle);
      border-radius: 10px;
    }

    .reorder-item:focus-visible {
      outline: 2px solid var(--accent-primary);
      outline-offset: 2px;
    }

    .drag-handle {
      display: inline-flex;
      align-items: center;
      padding: 0.25rem;
      background: transparent;
      border: 0;
      color: var(--text-muted);
      cursor: grab;
    }

    .drag-handle:disabled {
      cursor: default;
      opacity: 0.5;
    }

    .position {
      font-family: var(--font-retro), monospace;
      font-weight: 700;
      color: var(--text-muted);
      min-width: 1.5rem;
      text-align: center;
    }

    .title {
      flex: 1;
      min-width: 0;
      overflow-wrap: anywhere;
      color: var(--text-primary);
    }

    .move-controls {
      display: flex;
      gap: 0.25rem;
    }

    .cdk-drag-preview {
      box-shadow: 0 4px 12px rgb(0 0 0 / 0.25);
    }

    .cdk-drag-placeholder {
      opacity: 0.4;
    }

    .cdk-drop-list-dragging .reorder-item:not(.cdk-drag-placeholder) {
      transition: transform 0.15s ease;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SectionReorderListComponent {
  readonly sections = input.required<SectionResponse[]>();
  /** Disables all controls while a persist request is in flight. */
  readonly busy = input<boolean>(false);

  readonly reorder = output<SectionReorderEvent>();

  readonly announcement = signal('');

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly i18n = inject(I18nPort);
  private lastMovedId: string | null = null;

  constructor() {
    // After the parent applies a new order, keep focus on the moved item.
    effect(() => {
      this.sections();
      const movedId = this.lastMovedId;
      if (!movedId) return;
      afterNextRender(
        () => {
          const el = this.host.nativeElement.querySelector<HTMLElement>(
            `[data-move-focus="${movedId}"]`,
          );
          el?.focus();
        },
        { injector: this.injector },
      );
    });
  }

  itemLabel(section: SectionResponse, index: number): string {
    return this.i18n.t('courses.reorder.itemAria', {
      title: section.title,
      position: index + 1,
      total: this.sections().length,
    });
  }

  moveUp(index: number): void {
    if (this.busy() || index <= 0) return;
    this.emitMove(index, index - 1);
  }

  moveDown(index: number): void {
    if (this.busy() || index >= this.sections().length - 1) return;
    this.emitMove(index, index + 1);
  }

  onDrop(event: CdkDragDrop<SectionResponse[]>): void {
    if (this.busy() || event.previousIndex === event.currentIndex) return;
    this.emitMove(event.previousIndex, event.currentIndex);
  }

  private emitMove(from: number, to: number): void {
    const current = this.sections();
    const moved = current[from];
    const next = [...current];
    moveItemInArray(next, from, to);

    const message = this.i18n.t('courses.reorder.moved', {
      title: moved.title,
      position: to + 1,
      total: current.length,
    });
    this.lastMovedId = moved.id;
    this.announcement.set(message);
    this.reorder.emit({ orderedIds: next.map(s => s.id), movedId: moved.id, message });
  }
}
