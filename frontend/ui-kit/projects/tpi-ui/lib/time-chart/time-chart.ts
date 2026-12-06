import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  ErrorHandler,
  afterNextRender,
  effect,
  inject,
  input,
  output,
  viewChild,
} from '@angular/core';

import type { EChartsType } from 'echarts/core';
import type { EChartsOption } from 'echarts';

import { TIME_CHART_ENGINE_LOADER, type TimeChartEngineModule } from './time-chart-engine-loader';

/** A selected data item, with the consumer's stable series identifier and original metadata. */
export interface GenericTimeChartSelection {
  readonly seriesId: string;
  readonly dataIndex: number;
  readonly data: unknown;
}

/**
 * Presentational ECharts surface. Consumers own data and translated descriptions, and must
 * project equivalent keyboard actions and a text/data alternative beside the visualization.
 * CSS token references in options are resolved on theme changes; no business contracts enter the kit.
 *
 * The chart engine downloads the first time a chart is rendered. If that download fails (offline,
 * or a stale chunk after a deploy), the error goes to `ErrorHandler`, no chart is drawn and the
 * instance does not retry: the figure keeps its caption and the text/data alternative the consumer
 * projects, until the component is created again or the page reloads.
 */
@Component({
  selector: 'generic-time-chart',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <figure>
      @if (caption()) {
        <figcaption>{{ caption() }}</figcaption>
      }
      <div #surface class="time-chart__surface" role="img" [attr.aria-label]="description()"></div>
      <ng-content />
    </figure>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
      font-size: var(--fs-small);
      color: var(--tpi-text);
    }
    figure {
      margin: 0;
      min-width: 0;
    }
    figcaption {
      font-weight: 600;
      margin-block-end: 0.5rem;
    }
    .time-chart__surface {
      width: 100%;
      min-height: 14rem;
      height: var(--chart-height, 16rem);
      overflow: hidden;
    }
  `,
})
export class GenericTimeChart {
  /** ECharts options; only registered chart/component types are supported. */
  readonly options = input.required<EChartsOption>();
  /** Visible, translated figure caption. */
  readonly caption = input.required<string>();
  /** Translated chart summary, including where the equivalent keyboard controls are. */
  readonly description = input.required<string>();
  /** Optional stable group for shared time-axis pointer and zoom interaction. */
  readonly syncGroup = input('');
  /** Emitted only for an actual series item, never for blank chart space or a legend. */
  readonly pointSelected = output<GenericTimeChartSelection>();

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly surface = viewChild.required<ElementRef<HTMLElement>>('surface');
  private readonly loadEngine = inject(TIME_CHART_ENGINE_LOADER);
  private readonly errorHandler = inject(ErrorHandler);
  /** The chart and the engine's `connect`, set together once the engine chunk has loaded. */
  private live: { chart: EChartsType; connect: (group: string) => void } | undefined;

  constructor() {
    effect(() => {
      this.options();
      this.syncGroup();
      this.render();
    });
    const destroy = inject(DestroyRef);
    let resize: ResizeObserver | undefined;
    let theme: MutationObserver | undefined;
    // Registered up front, so a component destroyed while the engine loads never registers late.
    destroy.onDestroy(() => {
      resize?.disconnect();
      theme?.disconnect();
      this.live?.chart.dispose();
      this.live = undefined;
    });
    afterNextRender(async () => {
      // The renderer is a chunk of its own: it downloads the first time a chart is rendered.
      let engine: TimeChartEngineModule;
      try {
        engine = await this.loadEngine();
      } catch (error) {
        // Offline or a stale hashed chunk: report it and leave the projected text/data alternative.
        if (!destroy.destroyed) this.errorHandler.handleError(error);
        return;
      }
      if (destroy.destroyed) return;
      const element = this.surface().nativeElement;
      const chart = engine.init(element, null, { renderer: 'svg' });
      this.live = { chart, connect: engine.connect };
      chart.on('click', params => {
        if (params.componentType !== 'series' || typeof params.dataIndex !== 'number') return;
        this.pointSelected.emit({
          seriesId: String(params.seriesId ?? ''),
          dataIndex: params.dataIndex,
          data: params.data,
        });
      });
      this.render();
      resize = new ResizeObserver(() => chart.resize());
      resize.observe(element);
      theme = new MutationObserver(() => this.render());
      // Theme, appearance and accent services set attributes/custom properties on the root.
      theme.observe(document.documentElement, { attributes: true });
    });
  }

  private render(): void {
    if (!this.live) return;
    const { chart, connect } = this.live;
    const style = getComputedStyle(this.host.nativeElement);
    const options = resolveChartTokens(this.options(), style) as EChartsOption;
    const group = this.syncGroup();
    chart.group = group;
    if (group) connect(group);
    chart.setOption(
      {
        ...options,
        animation: false,
        textStyle: {
          fontFamily: style.fontFamily,
          fontSize: Number.parseFloat(style.fontSize),
          color: style.getPropertyValue('--tpi-text').trim(),
          ...options.textStyle,
        },
        // Rich text stays in the renderer: never interpret event labels or payloads as HTML.
        tooltip: { renderMode: 'richText', confine: true, ...options.tooltip },
      },
      { notMerge: true },
    );
  }
}

/** Resolves CSS variable strings without mutating the consumer's options or callbacks. */
export function resolveChartTokens(
  value: unknown,
  style: Pick<CSSStyleDeclaration, 'getPropertyValue'>,
): unknown {
  if (typeof value === 'string') {
    return value.replace(
      /var\((--[\w-]+)\)/g,
      (match, token: string) => style.getPropertyValue(token).trim() || match,
    );
  }
  if (Array.isArray(value)) return value.map(item => resolveChartTokens(item, style));
  if (value && typeof value === 'object' && Object.getPrototypeOf(value) === Object.prototype) {
    return Object.fromEntries(
      Object.entries(value).map(([key, item]) => [key, resolveChartTokens(item, style)]),
    );
  }
  return value;
}
