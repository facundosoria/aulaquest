# generic-curriculum-graph

Mapa 2D e interactivo de un curso: nodos por unidad, aristas dirigidas con flecha (prerrequisitos), detección de ciclos, modo conexión para agregar aristas, zoom, desplazamiento y minimapa. Es presentacional: el host es dueño de `nodes` y `edges` y agrega la arista cuando se emite `connect`.

## Cuándo usarlo

- Ver y editar el orden de unidades y sus dependencias en un mapa.

## Alternativas

- [`generic-course-outline`](../course-outline/course-outline.md): módulos de un curso en lista.

## API

| Nombre            | Tipo                               | Default                                 |
| ----------------- | ---------------------------------- | --------------------------------------- |
| `nodes`           | `GenericCurriculumNode[]`          | `[]`                                    |
| `edges`           | `GenericCurriculumEdge[]`          | `[]`                                    |
| `connectMode`     | `boolean`                          | `false`                                 |
| `caption`         | `string`                           | `'Mapa del curso'`                      |
| `minimap`         | `boolean`                          | `true`                                  |
| `labels`          | `Partial<GenericCurriculumLabels>` | `{}` (español)                          |
| `selectedId`      | `string \| null` (model)           | `null`                                  |
| `zoom`            | `number` (model, 0.4 a 2.5)        | `1`                                     |
| `connect`         | output `{ from, to }`              | arista nueva y válida                   |
| `connectRejected` | output `{ from, to, reason }`      | `reason`: `self`, `duplicate` o `cycle` |
| `selectNode`      | output `GenericCurriculumNode`     | —                                       |

`GenericCurriculumNode` es `{ id, label, subtitle?, x, y }` (centro en unidades del plano) y `GenericCurriculumEdge` `{ from, to }`, donde `from` va antes que `to`. Se exportan también `wouldCreateCycle`, `connectionProblem` y `findCycleNodes` para validar del lado del host.

**Ciclos.** Una conexión que cerraría un ciclo (o repetida, o de un nodo consigo mismo) se rechaza: no se emite `connect`, se emite `connectRejected` y se anuncia el motivo. Si los datos ya traen un ciclo, sus nodos y aristas se marcan (línea punteada, ícono ⟲ y "Forma parte de un ciclo" en la descripción), no solo en rojo.

**Modo conexión.** Con `connectMode`, el primer clic (o Enter/Espacio) elige el origen y el segundo el destino; elegir el mismo nodo o `Escape` cancela. Fuera de ese modo, clic/Enter seleccionan (`selectNode`).

**Fuera de alcance.** La API propuesta cubre agregar aristas; quitarlas o mover nodos queda a cargo del host (que cambia `edges` / las coordenadas).

## Accesibilidad

- Los nodos son `role="button"` con el nombre completo (`label`) dentro de un grupo con nombre (`caption`); `aria-pressed` marca el seleccionado o el origen de la conexión. El texto dibujado se acorta con "…", pero el nombre accesible no.
- Cada nodo se describe con `aria-describedby`: subtítulo, "Requiere: …", "Habilita: …" y, si corresponde, "Forma parte de un ciclo" u "Origen de la conexión". Las aristas son decorativas para lectores de pantalla.
- Un solo tab stop; las flechas llevan al nodo más cercano en esa dirección (y desplazan la vista si hace falta), `Inicio`/`Fin` saltan al primero/último, Enter/Espacio activan, `Escape` cancela, `+`/`-`/`0` hacen zoom. Los botones Acercar, Alejar y Restablecer son botones nativos; Ctrl/Cmd + rueda también hace zoom y arrastrar el fondo desplaza.
- Una región `role="status"` anuncia selección, origen elegido, conexión creada, rechazo (con el motivo) y cancelación.
- El minimapa es decorativo (`aria-hidden`); el foco se ve con un trazo grueso y el origen de una conexión se distingue por un borde discontinuo, no solo por color.

## Uso

```html
<generic-curriculum-graph
  caption="Mapa de Programación IV"
  [nodes]="units()"
  [edges]="links()"
  [connectMode]="editing()"
  (connect)="links.update(l => [...l, $event])"
  (connectRejected)="toast($event.reason)"
  (selectNode)="open($event.id)"
/>
```
