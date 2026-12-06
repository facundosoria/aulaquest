# generic-xp-bar

Barra de experiencia (XP) para el nivel actual o desglose interactivo por criterios y bonificaciones (boosts). En modo estándar reutiliza `<generic-progress>` internamente; en modo segmentado presenta una barra dividida proporcionalmente con navegación interactiva mediante etiqueta flotante anclada.

## Modos de uso

### 1. Barra de nivel estándar (backward compatible)

`currentXp` es la experiencia acumulada en el nivel actual y `levelXp` es la experiencia necesaria para completarlo (se usan como `value`/`max` de `<generic-progress>`). Si `level` tiene un valor, se muestra una etiqueta "Nivel N" junto a la barra. Si `levelXp <= 0`, la escala máxima visual (`singleMax`) cae a `100` como fallback para evitar denominadores inválidos (en lugar de mostrar `/ 0`).

`caption` es una etiqueta corta y visible (sin números) que se muestra junto al valor numérico (`{{value}}/{{max}}`).

### 2. Desglose interactivo por segmentos (`segments`)

Cuando se provee la lista de `segments`, el componente renderiza una barra de progreso segmentada proporcionalmente. Cada segmento representa un criterio evaluado o una bonificación (boost):

- **Proporción visual**: Cada segmento ocupa un ancho relativo a su valor de XP (`value`).
- **Escala y track**: Si se provee `fillPercent`, la barra se llena hasta dicho porcentaje (ej. 76% para 190/250 XP). `fillPercent` se limita a 0–100 (un valor no finito cuenta como 0); con 0 el track se muestra vacío. Si el máximo no está disponible, llena el 100% del track como fallback honesto sin inventar denominadores ni mostrar `NaN`.
- **Foco y teclado**: solo los segmentos con valor mayor que 0 y con `interactive` en `true` son botones enfocables; los demás se dibujan como elementos decorativos (`aria-hidden`). El nombre accesible de la barra enumera todos los segmentos.
- **Estilo de boosts**: Los segmentos con `striped: true` muestran un patrón rayado distintivo.
- **Etiqueta activa interactiva**: Al hacer hover o enfocar un segmento por teclado, se muestra una etiqueta flotante centrada (`bar-active`). Si `interactive` es `true`, la etiqueta es un botón de navegación accionable que emite `segmentActivated`.
- **Acción proyectada**: Permite personalizar la acción de la etiqueta mediante el template `activeActionTemplate`.
- **Grupos y cabeceras**: Puede recibir `groups` (`XpBarGroup[]`) para mostrar subtotales encima de la barra (ej. Criterios · 120 XP, Boosts · +70 XP).
- **Leyenda opcional**: Puede habilitar `showLegend` para renderizar chips informativos al pie.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Experiencia del nivel actual.
- Resumen y revisión de intentos prácticos con desglose de XP por rúbrica/criterio y bonificaciones activadas.

## Alternativas

- [`generic-progress`](../progress/progress.md): cualquier otro avance continuo general.
- [`generic-stacked-bar`](../stacked-bar/stacked-bar.md): barras acumuladas para aprobación académica con umbrales mínimos.

## API

### Inputs

| Nombre                  | Tipo                                | Default   | Descripción                                                                         |
| ----------------------- | ----------------------------------- | --------- | ----------------------------------------------------------------------------------- |
| `currentXp`             | `number`                            | requerido | Experiencia acumulada (en modo segmentado, el total mostrado en el texto).          |
| `levelXp`               | `number`                            | requerido | Experiencia requerida (en modo segmentado, la escala máxima).                       |
| `level`                 | `number \| null`                    | `null`    | Nivel mostrado junto a la barra. `null` oculta el chip.                             |
| `tone`                  | `Tone \| ArcadeTone`                | `'gold'`  | Tono semántico en modo estándar.                                                    |
| `caption`               | `string`                            | `'XP'`    | Unidad mostrada junto a los valores.                                                |
| `levelLabel`            | `string`                            | `'Nivel'` | Prefijo visual del chip de nivel.                                                   |
| `animated`              | `boolean`                           | `false`   | Activa animación visual en cambios. Respeta reducción de movimiento.                |
| `animationKey`          | `string \| null`                    | `null`    | Clave para reiniciar la animación escalonada.                                       |
| `segments`              | `readonly XpBarSegment[]`           | `[]`      | Lista de segmentos para el desglose interactivo.                                    |
| `groups`                | `readonly XpBarGroup[]`             | `[]`      | Encabezados y subtotales por grupo sobre la barra.                                  |
| `fillPercent`           | `number \| null`                    | `null`    | Porcentaje de llenado del track (0 a 100).                                          |
| `interactive`           | `boolean`                           | `true`    | Habilita la interacción por click y teclado en los segmentos y la etiqueta activa.  |
| `disabled`              | `boolean`                           | `false`   | Deshabilita la barra y todas sus acciones.                                          |
| `loading`               | `boolean`                           | `false`   | Estado de carga con shimmer accesible.                                              |
| `size`                  | `'sm' \| 'md' \| 'lg'`              | `'md'`    | Altura y tamaño de la barra.                                                        |
| `showLegend`            | `boolean`                           | `false`   | Renderiza la lista de chips informativos debajo.                                    |
| `ariaLabelOverride`     | `string`                            | `''`      | Nombre accesible explícito; reemplaza al calculado (`ariaLabel`, signal computado). |
| `xpLabel`               | `(current, required) => string`     | (función) | Constructor del nombre accesible en modo estándar.                                  |
| `segmentAriaLabel`      | `(segment: XpBarSegment) => string` | (función) | Constructor del nombre accesible por segmento.                                      |
| `activeActionAriaLabel` | `(segment: XpBarSegment) => string` | (función) | Constructor del nombre accesible de la acción de navegación en la etiqueta activa.  |
| `activeActionTemplate`  | `TemplateRef`                       | `null`    | Template personalizado proyectado para la acción flotante activa.                   |

### Two-way Binding

| Nombre     | Tipo             | Default | Descripción                        |
| ---------- | ---------------- | ------- | ---------------------------------- |
| `activeId` | `string \| null` | `null`  | Identificador del segmento activo. |

### Outputs

| Nombre             | Tipo                                            | Descripción                                                                   |
| ------------------ | ----------------------------------------------- | ----------------------------------------------------------------------------- |
| `segmentActivated` | `OutputEmitterRef<XpBarSegment>`                | Emitido al activar un segmento o su etiqueta flotante (click, Enter o Space). |
| `segmentHover`     | `OutputEmitterRef<DisplayXpBarSegment \| null>` | Emitido al pasar el cursor sobre un segmento.                                 |
| `segmentFocus`     | `OutputEmitterRef<DisplayXpBarSegment \| null>` | Emitido al enfocar un segmento con el teclado.                                |

## Accesibilidad y estados

- **Navegación por teclado**: Los segmentos interactivos son elementos `<button>` accesibles vía <kbd>Tab</kbd>, <kbd>Enter</kbd> y <kbd>Espacio</kbd>.
- **Foco visible y persistente**: El foco se preserva si el usuario navega con <kbd>Tab</kbd> desde el segmento a la acción flotante de la etiqueta activa.
- **Reducción de movimiento**: Respeta `prefers-reduced-motion: reduce` y `data-a11y-motion="reduce"`. Las animaciones y transiciones se desactivan instantáneamente sin demorar los anuncios accesibles.
- **Valores cero y extremos**: Los segmentos con valor 0 se procesan sin errores aritméticos (`NaN`), manteniéndose legibles y seleccionables.
- **Pantallas angostas**: La etiqueta flotante anclada usa `clamp(8%, ..., 92%)` y centrado en pantallas pequeñas para evitar recortes fuera del viewport.

## Ejemplos

### Modo estándar

```html
<generic-xp-bar [currentXp]="320" [levelXp]="500" [level]="4" />
```

### Modo interactivo segmentado

```html
<generic-xp-bar
  [currentXp]="190"
  [levelXp]="250"
  [segments]="[
    { id: 'c1', label: 'Correctitud', value: 120, color: 'var(--accent-primary)' },
    { id: 'c2', label: 'Patrones', value: 30, color: 'var(--category-2)' },
    { id: 'b1', label: 'Boost de racha', value: 40, color: 'var(--accent-gold)', striped: true }
  ]"
  [groups]="[
    { key: 'criteria', label: 'Criterios', value: 150, valueText: '150' },
    { key: 'boosts', label: 'Boosts', value: 40, valueText: '+40' }
  ]"
  [fillPercent]="76"
  [(activeId)]="selectedCriterionId"
  (segmentActivated)="onNavigateToCriterion($event)"
/>
```
