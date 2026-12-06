import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  NgZone,
  afterNextRender,
  computed,
  inject,
  input,
  signal,
  viewChild,
  viewChildren,
} from '@angular/core';
import { GenericIcon, GenericIconButton } from '@2026-p4-fe/ui';
import { I18nPort, TPipe } from '../../../../core/i18n';
import type { WorldLayout } from '../../domain/world-gen/world-gen';
import type { MinimapPoint, WorldMinimapSnapshot } from '../../domain/world-minimap';
import { WorldMinimapRenderer } from '../../engine/world-minimap-renderer';
import {
  MINIMAP_SYMBOLS,
  MINIMAP_STATUS_SYMBOLS,
  type MinimapSymbolSource,
} from '../../engine/world-minimap-symbols';

@Component({
  selector: 'app-world-minimap',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, GenericIconButton, TPipe],
  templateUrl: './world-minimap.component.html',
  styleUrl: './world-minimap.component.css',
})
export class WorldMinimapComponent implements AfterViewInit {
  readonly layout = input.required<WorldLayout>();
  readonly readFrame = input.required<() => WorldMinimapSnapshot | null>();
  private readonly canvas = viewChild.required<ElementRef<HTMLCanvasElement>>('map');
  private readonly symbolIcons = viewChildren<GenericIcon>('symbolIcon');
  private readonly toggleButton = viewChild.required<ElementRef<HTMLButtonElement>>('toggleButton');
  private readonly collapseButton =
    viewChild.required<ElementRef<HTMLButtonElement>>('collapseButton');
  private readonly injector = inject(Injector);
  private readonly i18n = inject(I18nPort);
  private readonly zone = inject(NgZone);
  private readonly destroy = inject(DestroyRef);
  private renderer: WorldMinimapRenderer | null = null;
  private builtLayout: WorldLayout | null = null;
  private frame: WorldMinimapSnapshot | null = null;
  private animationFrame: number | null = null;
  private pointsSignature = '';
  private dragging: { id: number; x: number; y: number } | null = null;
  protected readonly expanded = signal(false);
  protected readonly points = signal<readonly MinimapPoint[]>([]);
  protected readonly labels = computed(() => this.points().map(p => this.pointLabel(p)));
  protected readonly legend = MINIMAP_SYMBOLS;
  protected readonly statusSymbols = MINIMAP_STATUS_SYMBOLS;
  private readonly symbolSources = computed((): readonly MinimapSymbolSource[] => {
    const icons = this.symbolIcons();
    return [...MINIMAP_SYMBOLS, ...MINIMAP_STATUS_SYMBOLS].flatMap(symbol => {
      const icon = icons.find(item => item.name() === symbol.icon);
      if (!icon) return [];
      const line = icon.useLine();
      return [
        {
          kind: symbol.kind,
          color: symbol.color,
          stroked: line,
          filled: !line || icon.lineFilled(),
          nodes: line ? icon.lineNodes() : ([['path', { d: icon.pixelPath() }]] as const),
          interiorNodes: icon.lineNodes(),
        },
      ];
    });
  });

  ngAfterViewInit(): void {
    const document = this.canvas().nativeElement.ownerDocument;
    const visibility = (): void => {
      if (document.hidden) this.stop();
      else this.start();
    };
    const shortcut = (event: KeyboardEvent): void => {
      if (
        event.key.toLowerCase() !== 'm' ||
        event.repeat ||
        event.defaultPrevented ||
        event.ctrlKey ||
        event.metaKey ||
        event.altKey ||
        event.isComposing ||
        document.hidden
      )
        return;
      if (
        event.target instanceof Element &&
        event.target.closest(
          'input, textarea, select, [role="textbox"], [role="dialog"], [contenteditable]:not([contenteditable="false"])',
        )
      )
        return;
      event.preventDefault();
      event.stopPropagation();
      this.toggle();
    };
    document.addEventListener('visibilitychange', visibility);
    document.addEventListener('keydown', shortcut);
    this.destroy.onDestroy(() => {
      document.removeEventListener('visibilitychange', visibility);
      document.removeEventListener('keydown', shortcut);
      this.stop();
      this.renderer?.dispose();
      this.renderer = null;
    });
  }

  protected toggle(): void {
    if (this.expanded()) {
      this.close();
      return;
    }
    this.expanded.set(true);
    // Wait for layout before measuring the canvas or moving focus into the panel.
    afterNextRender(
      () => {
        this.start();
        if (this.expanded()) this.collapseButton().nativeElement.focus();
      },
      { injector: this.injector },
    );
  }

  protected close(event?: Event): void {
    if (!this.expanded()) return;
    event?.preventDefault();
    event?.stopPropagation();
    this.expanded.set(false);
    // The CSS exit keeps the last cached image visible briefly; live work and input stop now.
    this.stop();
    afterNextRender(
      () => {
        if (!this.expanded()) this.toggleButton().nativeElement.focus();
      },
      { injector: this.injector },
    );
  }

  private start(): void {
    if (
      !this.expanded() ||
      this.animationFrame !== null ||
      this.canvas().nativeElement.ownerDocument.hidden
    )
      return;
    this.zone.runOutsideAngular(() => {
      this.paint();
      // The cartography and glyphs stay cached. Only the live overlay follows the screen,
      // capped at 30 Hz so the minimap leaves rendering time for the 3D world.
      const interval = 1000 / 30;
      let lastPaint = performance.now();
      const tick = (now: number): void => {
        const elapsed = now - lastPaint;
        if (elapsed >= interval) {
          lastPaint = now - (elapsed % interval);
          this.paint();
        }
        this.animationFrame = requestAnimationFrame(tick);
      };
      this.animationFrame = requestAnimationFrame(tick);
    });
  }

  private stop(): void {
    if (this.animationFrame !== null) cancelAnimationFrame(this.animationFrame);
    this.animationFrame = null;
    this.dragging = null;
  }

  private paint(): void {
    const frame = this.readFrame()();
    if (!frame) return;
    const layout = this.layout();
    if (!this.renderer || this.builtLayout !== layout) {
      this.renderer?.dispose();
      this.renderer = new WorldMinimapRenderer(
        this.canvas().nativeElement,
        layout,
        frame.sx,
        frame.sz,
      );
      this.builtLayout = layout;
    }
    this.frame = frame;
    this.renderer.setSymbols(this.symbolSources());
    this.renderer.draw(frame);
    const signature = frame.points
      .map(p => `${p.id}:${p.title}:${p.locked}:${p.completed}`)
      .join('|');
    if (signature !== this.pointsSignature) {
      this.pointsSignature = signature;
      this.zone.run(() => this.points.set(frame.points));
    }
  }

  private pointLabel(point: MinimapPoint): string {
    if (point.locked) return this.i18n.t('worldMinimap.locked');
    const title = this.i18n.has(point.title) ? this.i18n.t(point.title) : point.title;
    const status = point.completed ? ` · ${this.i18n.t('worldMinimap.completed')}` : '';
    return `${this.i18n.t(`worldMinimap.${point.kind}`)}: ${title}${status}`;
  }

  protected zoom(factor: number): void {
    this.renderer?.setZoom(factor);
    this.paint();
  }
  protected recenter(): void {
    this.renderer?.recenter();
    this.paint();
  }
  protected pointerDown(event: PointerEvent): void {
    if (event.button !== 0) return;
    event.preventDefault();
    event.stopPropagation();
    (event.currentTarget as HTMLElement).focus();
    (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId);
    this.dragging = { id: event.pointerId, x: event.clientX, y: event.clientY };
  }
  protected pointerMove(event: PointerEvent): void {
    if (this.dragging?.id === event.pointerId) {
      this.renderer?.pan(event.clientX - this.dragging.x, event.clientY - this.dragging.y);
      this.dragging = { id: event.pointerId, x: event.clientX, y: event.clientY };
      this.paint();
    } else if (this.renderer && this.frame) {
      const canvas = this.canvas().nativeElement,
        rect = canvas.getBoundingClientRect();
      const point = this.renderer.hitTest(
        event.clientX - rect.left,
        event.clientY - rect.top,
        this.frame,
      );
      canvas.title = point ? this.pointLabel(point) : this.i18n.t('worldMinimap.help');
    }
  }
  protected pointerUp(event: PointerEvent): void {
    if (this.dragging?.id !== event.pointerId) return;
    this.dragging = null;
    const element = event.currentTarget as HTMLElement;
    if (element.hasPointerCapture(event.pointerId)) element.releasePointerCapture(event.pointerId);
  }
  protected keyboard(event: KeyboardEvent): void {
    const moves: Record<string, [number, number]> = {
      ArrowLeft: [40, 0],
      ArrowRight: [-40, 0],
      ArrowUp: [0, 40],
      ArrowDown: [0, -40],
    };
    if (moves[event.key]) this.renderer?.pan(...moves[event.key]);
    else if (event.key === '+' || event.key === '=') this.renderer?.setZoom(1.35);
    else if (event.key === '-') this.renderer?.setZoom(1 / 1.35);
    else if (event.key === 'Home') this.renderer?.recenter();
    else return;
    event.preventDefault();
    event.stopPropagation();
    this.paint();
  }
}
