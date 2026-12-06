# generic-section-card

Titled GenericCard composition for a reusable section surface.

| Input        | Default   | Meaning                                                   |
| ------------ | --------- | --------------------------------------------------------- |
| title        | required  | Section heading                                           |
| headingLevel | 3         | Heading level from 2 to 6                                 |
| icon         | undefined | Optional decorative GenericIconName                       |
| status       | empty     | Optional localized availability badge                     |
| statusTone   | neutral   | Tone of the status badge; the text still says the status  |
| description  | empty     | Supporting text                                           |
| fill         | false     | Stretches the card to the height of its grid or flex cell |

Use `fill` when several section cards sit side by side in a grid or a flex row and must be as tall as the tallest one:

```html
<div class="panels">
  <generic-section-card title="Ítems disponibles" fill>…</generic-section-card>
  <generic-section-card title="Ítem seleccionado" fill>…</generic-section-card>
</div>
```

Con `stack` el contenido se apila en columna; junto con `fill`, un `generic-empty-state appearance="plain"` ocupa el alto libre de la tarjeta y queda centrado. `stack` es opt-in porque cambia cómo fluye el contenido.

Content marked `headerEnd` is projected at the right end of the header (a badge, a button):

```html
<generic-section-card title="1. Pedir" status="Completa" statusTone="success">
  <generic-button headerEnd size="sm" variant="ghost">Editar</generic-button>
</generic-section-card>
```

Additional content is projected below the description. Pass localized availability text such as Coming soon; there are no domain defaults, routes or data-loading behaviors.
