# generic-footer

Pie de página simple con enlaces y texto de copyright.

## Cuándo usarlo

- Pie de página con enlaces y copyright.

## Alternativas

- [`generic-sidebar`](../sidebar/sidebar.md): la navegación principal.

## API

| Nombre          | Tipo                       | Default |
| --------------- | -------------------------- | ------- |
| `links`         | `GenericFooterLink[]`      | `[]`    |
| `copyrightText` | `string`                   | `''`    |
| `linkClick`     | output `GenericFooterLink` | —       |

## Proyección de contenido

`[brand]` — slot opcional al inicio del footer para logo/marca.

## Modelo

```ts
interface GenericFooterLink {
  id: string;
  label: string;
  href: string;
}
```

## Textos y accesibilidad

Todo texto leído por lectores de pantalla es configurable. El default está en español
para no cambiar el render actual; una app en otro idioma debe pasar este input.

| Nombre     | Tipo     | Default             |
| ---------- | -------- | ------------------- |
| `navLabel` | `string` | `'Enlaces del pie'` |

## Uso

```html
<generic-footer
  [links]="[
    { id: 'terms', label: 'Términos', href: '/terms' },
    { id: 'privacy', label: 'Privacidad', href: '/privacy' }
  ]"
  copyrightText="© 2026 PiposLibrary"
  (linkClick)="onLinkClick($event)"
>
  <span brand>PiposLibrary</span>
</generic-footer>
```
