# Implementación frontend: subsecciones de contenidos

## Objetivo

Permitir que una sección tenga subsecciones y que tanto la sección como cada
subsección puedan contener archivos, enlaces o videos externos.

Una subsección **no es un recurso nuevo**: es una `CourseSection` con
`parent_section_id`. Esto mantiene un único tipo de contenedor y permite
asociar los contenidos existentes sin modificar el flujo de subida.

La API admite un único nivel:

```text
Sección
├── recursos de la sección
├── Subsección A
│   └── recursos de la subsección
└── Subsección B
    └── recursos de la subsección
```

No se debe ofrecer crear una subsección dentro de otra subsección.

## Contrato que usa el frontend

### Sección recibida

`GET /api/course/course-cohorts/{courseCohortId}/sections?page=0&size=50`

Cada elemento de `content` incluye el campo opcional:

```ts
interface CourseSection {
  id: string;
  course_cohort_id: string;
  parent_section_id?: string | null;
  title: string;
  description?: string | null;
  order_index: number;
  is_visible: boolean;
  is_active: boolean;
}
```

- `parent_section_id === null` o ausente: sección raíz.
- `parent_section_id` con UUID: subsección de esa sección raíz.

El endpoint devuelve secciones y subsecciones en la misma lista. El frontend
debe agruparlas en memoria; no debe inferir la jerarquía por `order_index`.

### Crear una sección raíz

`POST /api/course/course-cohorts/{courseCohortId}/sections`

```json
{
  "title": "Material teórico",
  "description": "Unidad 1",
  "is_visible": false
}
```

### Crear una subsección

Se usa el mismo endpoint agregando el UUID de la sección padre:

```json
{
  "title": "Unidad 1",
  "description": "Introducción",
  "parent_section_id": "UUID_DE_LA_SECCION_PADRE",
  "is_visible": false
}
```

Al recibir `201`, incorporar la respuesta al estado local bajo la sección cuyo
`id` coincide con `parent_section_id`, o volver a cargar las secciones.

### Cargar y listar recursos

No existe `course_subsection_id`. Para una subsección se usa su propio `id`
en el campo existente `course_section_id`.

Listar recursos de una sección o subsección:

```text
GET /api/course/course-cohorts/{courseCohortId}/contents?course_section_id={sectionOrSubsectionId}
```

Crear un recurso en una subsección:

```json
{
  "type": "FILE",
  "title": "Guía de ejercicios",
  "course_section_id": "UUID_DE_LA_SUBSECCION",
  "file_name": "guia.pdf",
  "content_type": "application/pdf",
  "size": 123456
}
```

Para `FILE`, conservar el flujo existente: crear el contenido, subir el
archivo al `upload_url` recibido y confirmar con
`POST /api/course/course-contents/{courseContentId}/confirm`.

Para `LINK` o `VIDEO_EXTERNAL`, usar el mismo `course_section_id` y el flujo
actual de publicación.

## Modelo de pantalla recomendado

Adaptar la lista plana que devuelve la API a un modelo de vista:

```ts
interface SectionTreeNode {
  section: CourseSection;
  contents: CourseContent[];
  subsections: Array<{
    section: CourseSection;
    contents: CourseContent[];
  }>;
}
```

Algoritmo:

1. Separar las secciones con `parent_section_id` vacío como raíces.
2. Indexar las raíces por `id`.
3. Insertar cada sección con `parent_section_id` dentro de
   `rootById.get(parent_section_id).subsections`.
4. Ordenar raíces y subsecciones por `order_index` por separado.
5. Consultar los contenidos usando el `id` de cada nodo que esté expandido.

Si una subsección tiene un padre que no llegó en la página actual, no debe
mostrarse como raíz: volver a solicitar las secciones con un tamaño/paginación
que cubra toda la cohorte y registrar el caso para diagnóstico.

## Acciones de la interfaz

Para usuarios con permiso de escritura:

- En la sección raíz: mostrar “Añadir actividad o recurso” y “Añadir
  subsección”.
- En la subsección: mostrar “Añadir actividad o recurso”, pero **no** “Añadir
  subsección”.
- Al abrir el formulario de recurso desde una subsección, asignar su `id` a
  `course_section_id`; no pedirlo manualmente al usuario.
- Mantener las reglas actuales de visibilidad y permisos para cada nodo.

Para estudiantes, representar la misma jerarquía, pero respetar los nodos que
la API devuelve según visibilidad y restricciones.

## Estados y errores

- `400`: mostrar el detalle de validación. Puede indicar que se intentó crear
  una subsección de otra subsección.
- `403`: el usuario puede ver el curso, pero no tiene permiso de edición.
- `404`: la sección padre no existe, está inactiva o pertenece a otra cohorte.
- Tras crear o borrar una subsección, invalidar/refrescar la consulta de
  secciones y los contenidos del nodo afectado.

## Alcance actual de ordenamiento

La creación asigna el `order_index` dentro de sus hermanos: las secciones raíz
se ordenan entre sí y las subsecciones se ordenan dentro de su padre.

No habilitar todavía drag-and-drop de subsecciones usando
`PUT /sections/order`: ese endpoint existente ordena la lista completa de la
cohorte y aún no expresa el padre de cada elemento. Para reordenamiento
jerárquico se necesita un endpoint específico o extender ese contrato.

## Casos de aceptación

1. Se crea una sección raíz y aparece como tal.
2. Desde esa sección se crea una subsección y queda visualmente anidada.
3. Se carga un PDF en la subsección y sólo se lista al pedir contenidos con el
   UUID de esa subsección.
4. Se puede cargar un recurso directamente en la sección padre sin afectar los
   recursos de sus subsecciones.
5. No aparece la acción para crear una tercera profundidad.
6. Una respuesta `404` al crear una subsección no deja un nodo optimista en la
   pantalla.
