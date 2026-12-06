# GenericSlider

`GenericSlider` is a labeled native range control. It supports numeric ranges, decimal steps,
two-way `value` binding, disabled state, semantic tones, zones, marks, and accessible value text.

```html
<generic-slider label="Score" [min]="0" [max]="100" [step]="1" [(value)]="score" tone="success" />
```

Use `zones` to show semantic ranges and `toneFromZones` to color the active fill from the matching zone. `marks` renders numeric reference values below the control. `valueText` is announced through `aria-valuetext`; `showValue` displays it beside the track.

## Cambio de comportamiento: `value` es un `model()`

`value` ahora es un `model()` de Angular. El uso en plantillas (`[value]`, `(valueChange)`, `[(value)]`) no cambia, pero una llamada programática a `value.set()` ahora también emite `valueChange`; antes solo emitía cuando la persona usuaria movía el control.
