import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';

import { GenericBadge, GenericButton, GenericCard, GenericIcon } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import { SqlTable, SqlTableColumn } from '../../data-access/sql-attempt.models';
import { baseTypeOf } from '../../data-access/sql-schema-diagram';

/** Smallest and largest zoom, and how much a button or a key changes it. */
const MIN_ZOOM = 0.25;
const MAX_ZOOM = 2.5;
const ZOOM_STEP = 0.15;

/** Largest zoom "Ajustar" picks, so a single small table is not blown up. */
const MAX_FIT_ZOOM = 1.5;

/** Room left around the tables when they are fitted, in pixels. */
const FIT_MARGIN = 40;

/** Pixels an arrow key moves the tables. */
const PAN_STEP = 25;

const clamp = (value: number, min: number, max: number): number =>
  Math.min(max, Math.max(min, value));

/** A drag in progress: where the pointer started and where the tables were. */
interface Drag {
  readonly x: number;
  readonly y: number;
  readonly offsetX: number;
  readonly offsetY: number;
}

/**
 * The tables of the exercise on a board the student explores, as the mock draws them: one card per
 * table with its name, a "Tabla" badge and a row per column (a key on the primary key, the base
 * type and PK or FK). Drag to move the board, the zoom buttons (or the + and − keys) to bring it
 * closer or further, 0 or "Ajustar" to fit every table, and the arrow keys to move it with the
 * keyboard. The board starts fitted and fits again when its size changes.
 */
@Component({
  selector: 'app-sql-schema-explorer',
  imports: [GenericBadge, GenericButton, GenericCard, GenericIcon, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './sql-schema-explorer.component.css',
  template: `
    <div class="toolbar">
      <span class="intro">{{ 'sqlAttempt.explorer.intro' | t }}</span>
      <!-- TODO(ui-kit#262): minus and plus icon buttons once GenericIcon has minus. -->
      <div class="zoom" role="group" [attr.aria-label]="'sqlAttempt.explorer.zoomGroup' | t">
        <generic-button
          variant="secondary"
          size="sm"
          [disabled]="zoom() <= minZoom"
          (click)="zoomBy(-zoomStep)"
        >
          {{ 'sqlAttempt.explorer.zoomOut' | t }}
        </generic-button>
        <generic-button
          variant="secondary"
          size="sm"
          [ariaLabel]="'sqlAttempt.explorer.zoomReset' | t: { percent: percent() }"
          (click)="reset()"
        >
          {{ 'sqlAttempt.explorer.percent' | t: { percent: percent() } }}
        </generic-button>
        <generic-button
          variant="secondary"
          size="sm"
          [disabled]="zoom() >= maxZoom"
          (click)="zoomBy(zoomStep)"
        >
          {{ 'sqlAttempt.explorer.zoomIn' | t }}
        </generic-button>
        <generic-button variant="secondary" size="sm" (click)="fit()">
          {{ 'sqlAttempt.explorer.fit' | t }}
        </generic-button>
      </div>
    </div>
    <div
      #viewport
      class="viewport"
      role="group"
      tabindex="0"
      [class.dragging]="dragging()"
      [attr.aria-label]="'sqlAttempt.explorer.viewport' | t"
      (pointerdown)="startDrag($event)"
      (pointermove)="moveDrag($event)"
      (pointerup)="endDrag()"
      (pointercancel)="endDrag()"
      (keydown)="onKey($event)"
    >
      <div #canvas class="canvas" [style.transform]="transform()">
        @for (table of tables(); track table.name) {
          <generic-card class="node" padding="none">
            <div class="node-head">
              <span class="node-name">{{ table.name }}</span>
              <generic-badge tone="success" size="sm">
                {{ 'sqlAttempt.explorer.table' | t }}
              </generic-badge>
            </div>
            <ul class="node-fields">
              @for (column of table.columns; track column.name) {
                <li class="node-row">
                  <span class="node-column">
                    @if (column.primaryKey) {
                      <generic-icon
                        name="key"
                        [size]="14"
                        [label]="'sqlAttempt.explorer.primaryKey' | t"
                      />
                    }
                    {{ column.name }}
                  </span>
                  <span class="node-type">{{ typeOf(column) }}</span>
                </li>
              }
            </ul>
          </generic-card>
        }
      </div>
    </div>
    <p class="hint">{{ 'sqlAttempt.explorer.hint' | t }}</p>
  `,
})
export class SqlSchemaExplorerComponent implements AfterViewInit {
  /** Tables of the visible dataset. */
  readonly tables = input.required<readonly SqlTable[]>();

  private readonly i18n = inject(I18nPort);

  protected readonly minZoom = MIN_ZOOM;
  protected readonly maxZoom = MAX_ZOOM;
  protected readonly zoomStep = ZOOM_STEP;

  protected readonly zoom = signal(1);
  private readonly offsetX = signal(0);
  private readonly offsetY = signal(0);
  private drag: Drag | null = null;
  protected readonly dragging = signal(false);

  protected readonly percent = computed(() => Math.round(this.zoom() * 100));
  protected readonly transform = computed(
    () => `translate(${this.offsetX()}px, ${this.offsetY()}px) scale(${this.zoom()})`,
  );

  private readonly viewport = viewChild.required<ElementRef<HTMLElement>>('viewport');
  private readonly canvas = viewChild.required<ElementRef<HTMLElement>>('canvas');

  private readonly destroyRef = inject(DestroyRef);

  ngAfterViewInit(): void {
    this.fit();
    if (typeof ResizeObserver === 'undefined') return;
    // The cards of the tables get their size once they are laid out, and the board changes size
    // with the window: either way the tables fit again, as in the mock. The first report comes
    // with the real sizes, so it also does the first fit.
    const observer = new ResizeObserver(() => this.fit());
    observer.observe(this.viewport().nativeElement);
    observer.observe(this.canvas().nativeElement);
    this.destroyRef.onDestroy(() => observer.disconnect());
  }

  /**
   * Type of a column as the mock shows it: the base type, then PK, or FK and the column it points to.
   * @param column the column
   * @returns the text of the type
   */
  protected typeOf(column: SqlTableColumn): string {
    const parts = [baseTypeOf(column.type)];
    if (column.primaryKey) parts.push('PK');
    if (column.references) {
      parts.push(
        this.i18n.t('sqlAttempt.explorer.foreignKey', {
          table: column.references.table,
          column: column.references.column,
        }),
      );
    }
    return parts.join(' · ');
  }

  /**
   * Brings the tables closer or further, keeping the middle of the board where it is.
   * @param delta how much the zoom changes
   */
  protected zoomBy(delta: number): void {
    const next = clamp(this.zoom() + delta, MIN_ZOOM, MAX_ZOOM);
    const board = this.viewport().nativeElement;
    const centerX = board.clientWidth / 2;
    const centerY = board.clientHeight / 2;
    const ratio = next / this.zoom();
    this.offsetX.set(centerX - (centerX - this.offsetX()) * ratio);
    this.offsetY.set(centerY - (centerY - this.offsetY()) * ratio);
    this.zoom.set(next);
  }

  /** Back to 100 %, centered. */
  protected reset(): void {
    this.place(1);
  }

  /** Fits every table in the board, centered. */
  protected fit(): void {
    const board = this.viewport().nativeElement;
    const content = this.canvas().nativeElement;
    if (!board.clientWidth || !content.offsetWidth || !content.offsetHeight) return;
    const zoom = Math.min(
      (board.clientWidth - FIT_MARGIN) / content.offsetWidth,
      (board.clientHeight - FIT_MARGIN) / content.offsetHeight,
    );
    this.place(clamp(Math.min(MAX_FIT_ZOOM, zoom), MIN_ZOOM, MAX_ZOOM));
  }

  protected startDrag(event: PointerEvent): void {
    if (event.button !== 0) return;
    this.drag = {
      x: event.clientX,
      y: event.clientY,
      offsetX: this.offsetX(),
      offsetY: this.offsetY(),
    };
    this.viewport().nativeElement.setPointerCapture?.(event.pointerId);
    this.dragging.set(true);
  }

  protected moveDrag(event: PointerEvent): void {
    if (!this.drag) return;
    this.offsetX.set(this.drag.offsetX + event.clientX - this.drag.x);
    this.offsetY.set(this.drag.offsetY + event.clientY - this.drag.y);
  }

  protected endDrag(): void {
    this.drag = null;
    this.dragging.set(false);
  }

  /**
   * The keyboard of the board: + and − zoom, 0 fits, the arrows move the tables.
   * @param event the key pressed on the board
   */
  protected onKey(event: KeyboardEvent): void {
    const moves: Readonly<Record<string, readonly [number, number]>> = {
      ArrowLeft: [PAN_STEP, 0],
      ArrowRight: [-PAN_STEP, 0],
      ArrowUp: [0, PAN_STEP],
      ArrowDown: [0, -PAN_STEP],
    };
    if (event.key === '+' || event.key === '=') this.zoomBy(ZOOM_STEP);
    else if (event.key === '-') this.zoomBy(-ZOOM_STEP);
    else if (event.key === '0') this.fit();
    else if (moves[event.key]) {
      const [x, y] = moves[event.key];
      this.offsetX.update(value => value + x);
      this.offsetY.update(value => value + y);
    } else return;
    event.preventDefault();
  }

  /**
   * Sets a zoom and centers the tables in the board.
   * @param zoom the zoom
   */
  private place(zoom: number): void {
    const board = this.viewport().nativeElement;
    const content = this.canvas().nativeElement;
    this.zoom.set(zoom);
    this.offsetX.set((board.clientWidth - content.offsetWidth * zoom) / 2);
    this.offsetY.set((board.clientHeight - content.offsetHeight * zoom) / 2);
  }
}
