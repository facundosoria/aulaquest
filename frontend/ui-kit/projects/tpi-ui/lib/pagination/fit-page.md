# genericFitPage

ResizeObserver directive for a bounded result area. Reports capacity without changing pages or loading data.

| Input/output   | Default                 | Meaning                                                       |
| -------------- | ----------------------- | ------------------------------------------------------------- |
| itemWidth      | required                | Measured minimum item width in px                             |
| itemHeight     | required                | Measured item height in px                                    |
| gap            | 16                      | Space between columns/rows                                    |
| footerHeight   | 64                      | Reserved pager space, including when the pager is absent      |
| maxColumns     | Number.MAX_SAFE_INTEGER | Column cap; use 1 for lists                                   |
| capacity       | null                    | Readonly signal: columns, rows and pageSize after measurement |
| capacityChange | output                  | Emits when measured columns or rows change                    |

Use exportAs=genericFitPage to read capacity in a template. Hidden/zero-size areas return null. SSR and browsers without ResizeObserver retain null. Observers disconnect on destroy. Capacity is at least one item; keep a scroll fallback when a single item cannot fit. Supply a bounded height independent of rendered item count and remeasure items when content/fonts/zoom change.

[Consumer responsibilities and example](../../../../docs/marketplace-ui-capabilities.md#deadline-and-pagination-measurement).
