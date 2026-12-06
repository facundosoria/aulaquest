import { LineChart, ScatterChart } from 'echarts/charts';
import { AriaComponent, GridComponent, TooltipComponent } from 'echarts/components';
import { use } from 'echarts/core';
import { SVGRenderer } from 'echarts/renderers';

/*
 * The ECharts pieces the work profile chart draws with, registered on the same `echarts/core` that
 * `generic-time-chart` initialises. `@2026-p4-fe/ui` 0.21.0 lists only its CSS as `sideEffects`, so the
 * bundler drops the `use([...])` of its time-chart engine and the chart throws "Renderer 'undefined' is
 * not imported".
 * TODO(ui-kit): drop the renderer and the series once the kit keeps its engine's side effects.
 */
use([LineChart, ScatterChart, AriaComponent, GridComponent, TooltipComponent, SVGRenderer]);
