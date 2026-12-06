# GenericColorField

Colour field: the native colour picker (a swatch) plus its hex value as text, with label, hint and
error — the same shape as `generic-input` / `generic-select`. Use it when the teacher picks a
colour (e.g. the colour of a roadmap section) instead of a bespoke `<input type="color">`.

```html
<generic-color-field label="Color" [(value)]="sectionColor" />
```

- `label`, `hint`, `error`, `required`, `disabled`, `name` — same meaning as the other fields.
- `value` — hex colour (`#rrggbb`), two-way bindable. The swatch falls back to black when the text
  is not a valid hex, so the OS picker always has something to show.
- `swatchLabel` — accessible name of the swatch (a colour swatch has no visible text).

Accessibility: the label points at the hex control; the swatch carries `aria-label`; the error and
hint are linked with `aria-describedby` and the control is marked `aria-invalid` on error.
