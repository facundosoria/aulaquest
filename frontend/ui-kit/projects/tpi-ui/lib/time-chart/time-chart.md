# GenericTimeChart

`GenericTimeChart` renders domain-provided Apache ECharts options as SVG. It owns the
renderer lifecycle, resize observation, theme-token resolution and point-selection
output; it does not fetch data, classify records or interpret evidence.

```typescript
import { GenericTimeChart, GenericTimeChartSelection } from '@2026-p4-fe/ui';
```

| API             | Purpose                                                                        |
| --------------- | ------------------------------------------------------------------------------ |
| `options`       | Required `EChartsOption`; registered series are bar, line, scatter and custom. |
| `caption`       | Required translated visible figure caption.                                    |
| `description`   | Required translated accessible summary and location of equivalent controls.    |
| `syncGroup`     | Optional stable group for shared time-axis pointer/zoom context.               |
| `pointSelected` | Emits `{seriesId,dataIndex,data}` only for an actual selected series item.     |

The consumer must provide equivalent keyboard actions and a text/data alternative;
pointer selection alone is not accessible. Labels and arbitrary record text must not
be interpreted as HTML. Animation is disabled, tooltips use rich text, CSS token
references are resolved without mutating caller options, and destroying the component
disposes its chart and observers. Theme attributes/custom properties belong on the
document root, following the kit's theme services.

## Engine loading

ECharts is not part of the consumer's initial chunk. The component downloads its engine
chunk the first time a chart is rendered, so the first chart on a page draws once that
chunk arrives; later charts reuse it. Rendering is what triggers the download, not
visibility: a chart below the fold loads the engine too.

If the download fails (offline, or a stale hashed chunk after a deploy), the error is
reported to `ErrorHandler`, the surface stays empty and the instance does not retry. The
caption and the projected text/data alternative remain, so the content is still
available until the component is created again or the page reloads.

## Local verification

Run the colocated spec through the library test runner, then lint and formatting checks.
The evidence integration uses a compiled local package; raw Angular decorators in a
dependency are not a valid distributable. The user authorized a local packaging build
as an exception for this integration only. Nothing has been published.
