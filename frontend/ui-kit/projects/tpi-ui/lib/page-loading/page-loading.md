# generic-page-loading

Estado de carga de página para operaciones sin una estructura útil que anticipar,
como preparar un repositorio. Usa `GenericSpinner`, `GenericTitle` y `GenericText`
del kit, sin tarjeta, borde ni overlay. Se coloca en el área de contenido, sin
cubrir la navegación ni el enlace para volver.

## API

| Input         | Tipo          | Default   | Uso                                                                                |
| ------------- | ------------- | --------- | ---------------------------------------------------------------------------------- |
| `title`       | `string`      | Requerido | Título visible, traducido por la aplicación.                                       |
| `description` | `string`      | `''`      | Contexto adicional opcional.                                                       |
| `loading`     | `boolean`     | `true`    | Muestra el contenido durante la espera; en `false` deja vacía la región accesible. |
| `level`       | `1 \| 2 \| 3` | `1`       | Nivel del título; usá `2` o `3` si la página ya tiene un encabezado principal.     |

## Uso

```typescript
import { GenericPageLoading } from '@2026-p4-fe/ui';
```

```html
<generic-page-loading
  [loading]="preparing()"
  [level]="2"
  [title]="'contentPage.preparingRepository' | t"
  [description]="'contentPage.preparingHint' | t"
/>
@if (!preparing()) {
<!-- Contenido listo o estado de error con su acción de reintento. -->
}
```

Mantené el componente montado y cambiá `loading`; no lo envuelvas en
`@if (preparing())`. Así la región `role="status"` existe vacía antes de recibir
el mensaje y puede anunciar el cambio. Para una operación iniciada por una acción,
inicializá el estado de carga en `false` y activalo al comenzar la operación.
Insertar una región live ya llena puede no producir un anuncio en algunos lectores.
Las cargas activas desde el primer render requieren validación con el lector de
pantalla de destino; los tests de DOM no sustituyen esa prueba.

La aplicación controla el éxito, el error y la navegación. La librería no hace
peticiones, no introduce temporizadores ni calcula progreso. Para contenido con
una estructura conocida, usá `GenericSkeleton`; para una carga pequeña dentro de
una sección, usá `GenericSpinner`.

## Textos y consistencia visual

Usá títulos breves y específicos, como «Cargando tus desafíos…» o «Estamos
preparando tu repositorio». La descripción debe agregar contexto sin prometer un
tiempo de finalización que la operación no garantiza. Los textos y sus traducciones
quedan en los diccionarios español/inglés de la aplicación.

El spinner es el `GenericSpinner` existente en tamaño `lg`, con desplazamiento
superior fijo y centrado horizontal. Los textos se ajustan debajo, incluso cuando
son largos. No se pasa un label al spinner decorativo: el texto de la región
accesible ya comunica el estado.

## Accesibilidad y temas

La región de estado es permanente, `polite` y atómica. Al terminar la espera se
vacía; no retiene espacio para el indicador ni los textos. El spinner anidado está
oculto para lectores de pantalla para evitar anuncios duplicados. El componente
no mueve el foco, no atrapa el teclado ni deshabilita la navegación.

El nivel del encabezado es configurable para respetar la jerarquía de cada página.
La tipografía, los colores y las variantes claro/oscuro y Arcade/Fabio provienen
de los componentes y tokens del kit. Con movimiento reducido, el spinner se hace
más lento (un ciclo cada 3 segundos) en vez de quedar congelado. Ese ajuste es
compartido por todos los usos de `GenericSpinner`.

El showcase incluye ejemplos con y sin descripción. Esta API es aditiva y requiere
una nueva versión menor del paquete antes de integrarla en frontend.
