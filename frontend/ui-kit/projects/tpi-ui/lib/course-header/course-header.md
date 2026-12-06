# generic-course-header

Encabezado del curso para docentes o alumnos:

- **Docente (`variant="teacher"`, default):** nombre del curso, badge de estado, línea secundaria con fechas, modalidad y equipo docente, acciones proyectadas (por ejemplo «Ver como alumno») y pestañas de navegación del curso.
- **Alumno (`variant="student"`):** banda de portada con color de acento (`accentColor`), título centrado con contraste automático, slot `[aside]` sobre la portada (por ejemplo para `generic-course-pill` o `generic-level-badge`) y fila de pestañas de navegación.

Es presentacional: los botones proyectados en `[actions]`, el contenido de `[aside]` y las rutas de `tabs` los resuelve el consumidor.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Arriba de las pantallas de gestión de un curso para docentes (Contenido, Alumnos, Calificaciones, Tienda, Comunidad, Ajustes), usando `variant="teacher"`.
- Arriba de las pantallas de un curso para alumnos (General, Mi progreso, Comunidad, Ranking, Mercado, Inventario, Mis créditos de IA), usando `variant="student"`.

## Alternativas

- [`generic-page-header`](../page-header/page-header.md): encabezado genérico de pantalla (volver, título, subtítulo y acciones).
- [`generic-lesson-header`](../lesson-header/lesson-header.md): cabecera de una lección con barra de progreso.
- [`generic-profile-header`](../profile-header/profile-header.md): portada de la página de perfil.

## API

| Nombre        | Tipo                                 | Default     |
| ------------- | ------------------------------------ | ----------- |
| `title`       | `string` (requerido)                 | —           |
| `variant`     | `'teacher' \| 'student'`             | `'teacher'` |
| `accentColor` | `string`                             | `''`        |
| `statusLabel` | `string`                             | `''`        |
| `statusTone`  | `ArcadeTone` (`Tone \| LegacyTone`)  | `'success'` |
| `meta`        | `string`                             | `''`        |
| `tabs`        | `GenericNavTabItem[]`                | `[]`        |
| `activeTab`   | `string`                             | `''`        |
| `level`       | `1 \| 2`                             | `1`         |
| `labels`      | `Partial<GenericCourseHeaderLabels>` | `{}`        |

Slots proyectados:

- `[actions]` (solo en `variant="teacher"`): en la fila superior, a la derecha del título (por ejemplo `<generic-button actions variant="secondary" size="sm">Ver como alumno</generic-button>`). Si no se proyecta contenido, `.actions` se oculta automáticamente; si se proyecta con `variant="student"`, no se renderiza y se avisa en desarrollo.
- `[aside]` (solo en `variant="student"`): sobre la banda de portada, reservado para la pastilla o insignia de nivel del alumno (por ejemplo `<generic-course-pill aside ... />` o `<generic-level-badge aside ... />`). Si se proyecta contenido con `variant="teacher"`, no se renderiza y se avisa en desarrollo.

Comportamiento por variante y entradas:

- `variant="teacher"` (default): mantiene el diseño docente completo con `statusLabel`, `meta` y `[actions]`.
- `variant="student"`: muestra una banda de portada rellena con `accentColor`, que acepta únicamente un color hexadecimal `#rrggbb` (también admite el formato corto `#rgb`; cualquier valor que no sea hex o esté vacío se ignora y cae al token neutro del tema como respaldo). Para asegurar legibilidad, el color de la banda puede ajustarse automáticamente (oscureciéndose o aclarándose manteniendo el matiz) para que el título alcance al menos `4.5:1` de contraste. Muestra el título centrado sobre la portada (único encabezado `generic-title`, truncado con puntos suspensivos y atributo `title` cuando se trunca), el slot `[aside]` y la fila de pestañas `generic-nav-tabs`. **No** renderiza el badge `statusLabel`, la línea `meta` ni el slot `[actions]`.
- `statusLabel` y `meta` se recortan con `trim()`. Cuando quedan vacíos (o en `variant="student"`), el badge de estado o la línea secundaria no se renderizan.
- `statusTone` usa el mapeo semántico del kit (`'success'` para activo, `'neutral'` para borrador, `'danger'` para archivado); también acepta tonos legacy a través de `toTone`.
- `title` vacío o solo espacios omite el encabezado (`generic-title`) y deja la `<section>` sin `aria-labelledby`.
- Tanto el título como la línea `meta` (por ejemplo un equipo docente largo) se truncan en una línea con puntos suspensivos (`text-overflow: ellipsis`) sin deformar la fila ni empujar el badge, manteniendo el texto completo en el DOM. El atributo `title` se agrega solo cuando el texto está truncado.
- `tabs` usa `generic-nav-tabs`: son enlaces reales, una ruta por pestaña. Con `activeTab` vacío, la pestaña activa se resuelve desde el router. Sin `tabs`, la fila de pestañas no se muestra. En `variant="student"`, la fila de pestañas no envuelve (`flex-wrap: nowrap`) y se desplaza horizontalmente en una sola línea (`overflow-x: auto`); al cambiar la pestaña activa (tanto por `activeTab` como por navegación del router con `activeTab` vacío) solo se desplaza horizontalmente el contenedor de pestañas (`scrollLeft`), sin provocar scroll vertical de la página.
- **Avisos en desarrollo:** en modo desarrollo (`isDevMode()`), cada instancia avisa una vez por motivo en la consola (`console.warn`, nunca en producción) si se pasa `statusLabel` o `meta` no vacíos con `variant="student"` (se ignoran), si `accentColor` no está vacío pero no es un color hexadecimal válido (se ignora y se usa la portada neutra), o si se proyecta contenido en `[actions]` con `variant="student"` o en `[aside]` con `variant="teacher"` (ese contenido no se muestra).

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable. Los defaults están en español; una app en otro idioma debe pasar `labels`.

| Nombre    | Tipo     | Default                 |
| --------- | -------- | ----------------------- |
| `tabsNav` | `string` | `'Secciones del curso'` |

- El nombre del curso es el encabezado de la sección (`generic-title`), de nivel 1 por defecto. Si la pantalla ya tiene su propio `h1` arriba, pasá `level` 2. Da nombre accesible a `<section>` mediante `aria-labelledby`.
- El truncamiento de títulos y equipos docentes largos conserva el texto completo en el DOM para lectores de pantalla y en el atributo `title` para inspeccionarlo al pasar el cursor.
- Las pestañas conservan la semántica de `generic-nav-tabs`: un `<nav>` con `aria-label` configurable y `aria-current="page"` en la pestaña activa.
- **Contraste en la portada (`variant="student"`):** cuando `accentColor` es un valor hex válido (`#rrggbb` o `#rgb`), se calcula mediante `readableFill` el par de colores (`--cover-fill` y `--cover-on`, `#ffffff` o `#0f172a`) y la banda puede ajustarse automáticamente hacia negro o blanco manteniendo su matiz para garantizar una relación de contraste WCAG AA de al menos `4.5:1` entre ambos, tanto en tema claro como en tema oscuro. La polaridad resultante (`'light'` o `'dark'`) se expone en el atributo `data-ink` sobre la `<section>`. Si `accentColor` está vacío o no es un hex válido, se ignora por completo y la portada conserva los tokens neutros del tema (`--bg-surface-alt` y `--text-primary`).
- Los colores, bordes y espaciados salen de los tokens del kit.

## Uso

### Variante docente (por defecto)

```html
<generic-course-header
  title="Programación IV"
  statusLabel="Activo"
  statusTone="success"
  meta="29/10/26 — 28/2/27 · Virtual · Equipo docente: Ana Gómez, Bruno Díaz"
  [tabs]="courseTabs"
  activeTab="content"
>
  <generic-button actions variant="secondary" size="sm">Ver como alumno</generic-button>
</generic-course-header>
```

### Variante alumno

```html
<generic-course-header
  variant="student"
  title="Programación IV"
  accentColor="#2563eb"
  [tabs]="[
    { id: 'general', label: 'General', href: '/courses/12' },
    { id: 'progress', label: 'Mi progreso', href: '/courses/12/progress' },
    { id: 'community', label: 'Comunidad', href: '/courses/12/community' },
    { id: 'ranking', label: 'Ranking', href: '/courses/12/ranking' },
    { id: 'market', label: 'Mercado', href: '/courses/12/market' },
    { id: 'inventory', label: 'Inventario', href: '/courses/12/inventory' },
    { id: 'ai-credits', label: 'Mis créditos de IA', href: '/courses/12/ai-credits' }
  ]"
  activeTab="general"
>
  <generic-course-pill aside courseName="Programación IV" [level]="6" [lives]="3" [coins]="120" />
</generic-course-header>
```
