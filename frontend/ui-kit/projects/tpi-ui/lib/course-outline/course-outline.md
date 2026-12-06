# generic-course-outline

Lista jerárquica de módulos y lecciones de un curso, con expand/collapse por módulo. Con `state` en el módulo se dibuja como las secciones del curso del alumno: estado de la sección, subsecciones opcionales y, en cada actividad, su tipo, una línea de datos y un estado o una acción a la derecha.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Módulos y lecciones de un curso.
- La portada «General» del curso del alumno: secciones con estado, subsecciones y actividades con «Marcar como leído» o «Empezar».

## Alternativas

- [`generic-disclosure`](../disclosure/disclosure.md): secciones plegables genéricas.
- [`generic-stepper`](../stepper/stepper.md): pasos de un flujo.

## API

| Nombre           | Tipo                                                                    | Default |
| ---------------- | ----------------------------------------------------------------------- | ------- |
| `modules`        | `GenericOutlineModule[]`                                                | `[]`    |
| `activeLessonId` | `string \| null`                                                        | `null`  |
| `labels`         | `Partial<GenericCourseOutlineLabels>`                                   | `{}`    |
| `lessonClick`    | output `{ module: GenericOutlineModule; lesson: GenericOutlineLesson }` | —       |
| `markAsRead`     | output `GenericOutlineActivityEvent`                                    | —       |
| `start`          | output `GenericOutlineActivityEvent`                                    | —       |

## Modelo

```ts
type GenericOutlineSectionState = 'completed' | 'pending' | 'locked' | 'current';
type GenericOutlineActivityAction = 'read' | 'markAsRead' | 'start' | 'locked' | 'pending';

interface GenericOutlineLesson {
  id: string;
  label: string;
  completed?: boolean;
  locked?: boolean;
  icon?: GenericIconName; // ícono del tipo de actividad
  category?: ThemeCategory; // color fijo del tipo (--category-N), nunca el acento
  meta?: string; // «Archivo · 205 KB · Obligatorio»
  note?: string; // «Disponible hasta el 12/11/26 23:36»
  action?: GenericOutlineActivityAction;
  actionLabel?: string; // reemplaza el texto por defecto («Bloqueado · sin vidas»)
}

interface GenericOutlineSubsection {
  id: string;
  label: string;
  statusLabel?: string; // «5 actividades»
  lessons: GenericOutlineLesson[];
}

interface GenericOutlineModule {
  id: string;
  label: string;
  lessons: GenericOutlineLesson[];
  state?: GenericOutlineSectionState;
  statusLabel?: string; // «✓ Completada», «4 actividades», «Se abre al completar la anterior»
  subsections?: GenericOutlineSubsection[];
}

interface GenericOutlineActivityEvent {
  module: GenericOutlineModule;
  subsection: GenericOutlineSubsection | null;
  lesson: GenericOutlineLesson;
}
```

## Comportamiento

- Cada módulo es un grupo expandible/colapsable: el header es un `<button>` con `aria-expanded` y `aria-controls` apuntando a la lista de lecciones (`<ul>` con `id="{moduleId}-lessons"`).
- **Decisión de diseño**: todos los módulos arrancan expandidos por default. El estado de expansión es puramente interno (un `Set` de ids colapsados, no expuesto como input/output) — se eligió el criterio más simple y predecible en vez de auto-expandir solo el módulo del `activeLessonId`, ya que igualmente arranca visible al estar todo expandido.
- El indicador de expansión es un chevron dibujado en CSS (mismo truco de `border-right`/`border-bottom` rotado que usa `dropdown.css`), no un ícono.
- Lecciones completadas muestran el ícono `check`; lecciones bloqueadas muestran el ícono `lock` y quedan deshabilitadas (`disabled`, `aria-disabled="true"`, sin click handler); el resto muestra un punto neutro.
- La lección activa (`activeLessonId()`) se resalta con el acento y lleva `aria-current="true"`.
- Clickear una lección no bloqueada emite `lessonClick` con el módulo y la lección.

## Secciones (módulos con `state`)

Pensado para la portada «General» del curso del alumno (Figma, página «Sistema»: `Curso/Sección`, `Curso/Subsección` y `Curso/Actividad`). Sin `state`, `statusLabel` ni campos de actividad el componente se ve exactamente como antes.

- **Estado de la sección.** Solo `current` usa el acento (tinte de 15 % y borde izquierdo) y lleva `aria-current="step"`. `completed` y `pending` son neutras. `locked` es gris, muestra un candado, tiene `aria-disabled="true"` y no se abre.
- **Qué arranca abierto.** Una sección con `state` arranca abierta solo si es `current`; las demás se abren al tocarlas. Los módulos sin `state` y las subsecciones arrancan abiertos, como antes. Si la persona abre o cierra un grupo, esa elección se mantiene aunque después cambie el `state` de la sección.
- **`statusLabel`.** Texto a la derecha del encabezado (y de cada subsección). Reemplaza la etiqueta `hechas/total`. Sin `statusLabel`, la etiqueta cuenta también las lecciones de las subsecciones y no se muestra si el módulo no tiene ninguna. El estado se escribe, no se marca solo con color.
- **Subsecciones.** Van antes de las lecciones propias del módulo, sin fondo, con una línea inferior fina y sangría. Cada una se pliega con su propio botón (`aria-expanded`).
- **Actividades.** Una lección con `icon`, `meta` o `action` se dibuja como actividad: ícono del tipo (color fijo con `category`), nombre, `meta` y `note`, y a la derecha el estado o la acción. El nombre es un botón que emite `lessonClick`.
- **Acciones.** `markAsRead` y `start` son botones (`generic-button` secundario y primario) con el nombre de la actividad en su nombre accesible («Marcar como leído: abcdario»). Emiten `markAsRead` o `start` con la sección, la subsección (o `null`) y la actividad. Debería haber un solo `start` por sección: el próximo paso, que además pinta la fila con un tinte de 8 %.
- **Estados escritos.** `read`, `locked` y `pending` son texto, enlazado al botón de la fila con `aria-describedby`. Una actividad bloqueada (`locked: true` o `action: 'locked'`) queda deshabilitada, incluidos sus botones, y no emite `lessonClick`, `markAsRead` ni `start`; `actionLabel` dice por qué («Bloqueado · sin vidas»).
- **Textos.** Los textos por defecto (`✓ Leído`, `Marcar como leído`, `Empezar`, `Bloqueado`, `Pendiente`) se cambian con `labels`; `actionLabel` los reemplaza en una actividad.

## Uso

```html
<generic-course-outline
  [modules]="courseModules"
  [activeLessonId]="'l2'"
  (lessonClick)="onLessonClick($event)"
/>
```

Secciones del curso del alumno:

```html
<generic-course-outline
  [modules]="sections"
  (lessonClick)="open($event.lesson)"
  (markAsRead)="markAsRead($event.lesson)"
  (start)="start($event.lesson)"
/>
```

```ts
sections: GenericOutlineModule[] = [
  { id: 's1', label: 'Introducción', state: 'completed', statusLabel: '✓ Completada', lessons: [] },
  {
    id: 's2',
    label: 'Spring Boot',
    state: 'current',
    statusLabel: '1 subsección · 3 actividades',
    lessons: [],
    subsections: [
      {
        id: 's2-1',
        label: '3.1 Teoría',
        statusLabel: '3 actividades',
        lessons: [
          { id: 'a1', label: 'Apunte', icon: 'pdf', category: 1, meta: 'Archivo · Obligatorio', action: 'read' },
          { id: 'a2', label: 'Guía', icon: 'pdf', category: 1, meta: 'Archivo · Obligatorio', action: 'markAsRead' },
          {
            id: 'a3',
            label: 'API REST',
            icon: 'terminal',
            category: 4,
            meta: 'Desafío práctico · Obligatorio · Tu próximo paso',
            action: 'start',
          },
        ],
      },
    ],
  },
  { id: 's3', label: 'Cierre', state: 'locked', statusLabel: 'Se abre al completar la anterior', lessons: [] },
];
```
