# generic-filter-chips

Wrapping filter buttons with optional counts and single or multiple selection.

| Input/model | Default  | Meaning                                       |
| ----------- | -------- | --------------------------------------------- |
| label       | required | Accessible group name                         |
| options     | []       | value, label, optional count and disabled     |
| value       | []       | Selected string values; two-way model         |
| multiple    | false    | Allow adding and removing multiple selections |
| disabled    | false    | Disable the whole group                       |
| appearance  | filter   | `filter` or `pill` (round form-field chips)   |
| size        | md       | `sm` (24px) or `md` (28px); only for `pill`   |

Single mode normalizes incoming arrays to their first value. Single activation replaces selection; clicking the selected option retains it. Multiple activation toggles membership. Use an explicit All option for a single-select reset. Counts include zero. Buttons expose aria-pressed and native keyboard activation; disabled options cannot change the model. The consumer owns filtering and result counts.

## Pill appearance

`appearance="pill"` draws 28px round chips (24px with `size="sm"`) with 13px/600 text for forms, for example independent options such as "Tutor" and "Evaluador" in `multiple` mode. Unselected chips use `--bg-surface-alt` with muted text; selected ones use the primary fill with its on-accent text and add a check icon, so the state does not rely on colour alone. The host is a flex box at least 40px tall, so it sits inside a form-control row without an extra wrapper. Behaviour, `aria-pressed` and keyboard handling are the same as in the default appearance; the focus ring is the kit's 2px ring with offset, and the chips keep a 24px minimum target.

```html
<generic-filter-chips
  label="Uso de IA"
  appearance="pill"
  [multiple]="true"
  [options]="aiUses"
  [(value)]="selected"
/>
```
