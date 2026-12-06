# generic-back-link

Enlace "Volver" arriba del título de una pantalla de detalle. Sigue el patrón habitual y se ve como un paso de `generic-breadcrumb`: flecha a la izquierda, color secundario que se aclara al pasar el mouse, foco visible y un área de click de 32 px.

## Cuándo usarlo

- Volver a la lista desde una pantalla de detalle.

## Alternativas

- [`generic-breadcrumb`](../breadcrumb/breadcrumb.md): jerarquías de más de un nivel.

## API

| Nombre  | Tipo                           | Default |
| ------- | ------------------------------ | ------- |
| `href`  | `string`                       | —       |
| `link`  | `string \| readonly unknown[]` | —       |
| `label` | `string` (requerido)           | —       |

- `link`: navegación dentro de la app, con los mismos valores que `routerLink` (una ruta o un arreglo de comandos). No recarga la página y exige que la app provea el router.
- `href`: URL plana, con navegación de página completa. No necesita proveedores de router, pero el paquete `@angular/router` es un peer dependency obligatorio.
- Si faltan `link` y `href`, renderiza el `<a>` sin `href` (no es un enlace navegable): pasá siempre un destino. `link=""`, cadenas con solo espacios y arreglos vacíos se consideran ausentes y usan `href`. Un arreglo no vacío como `['']` conserva la semántica de `routerLink`.
- Si se pasan ambos y `link` no está vacío, gana `link`. El ícono de flecha es `arrow-left` de `generic-icon` y es decorativo (`aria-hidden`).

## Buenas prácticas

- Escribí el destino en el texto: "Volver a Cursos", no solo "Volver". Así el enlace se entiende solo, también para un lector de pantalla.
- Va arriba del título, alineado a la izquierda. Para jerarquías de más de un nivel usá `generic-breadcrumb`.
- Es un enlace común: funciona con el teclado y se puede abrir en otra pestaña.

## Uso

```html
<generic-back-link href="/vitrinas" label="Volver a Vitrinas" />
<generic-back-link [link]="['/marketplace/manage', courseId()]" label="Volver a Gestión" />
```
