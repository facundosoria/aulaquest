# generic-profile-header

Portada de la página de perfil: banner, foto, nombre con rol, correo, descripción, «Miembro desde» y las pestañas del perfil. Corresponde a `Perfil/Encabezado` en la página «Sistema» de Figma.

Es presentacional: las acciones de edición solo emiten. El consumidor abre su propio selector de archivo, menú o formulario y le pasa las URLs nuevas.

## Cuándo usarlo

> Componente de dominio TPI. Ver el [catálogo](../../README.md#componentes-de-dominio-tpi).

- Arriba de «Mi perfil», con `editable` para el perfil propio.
- Arriba del perfil de otra persona, de solo lectura.

## Alternativas

- [`generic-user-mini-profile`](../user-mini-profile/user-mini-profile.md): resumen de una persona en tarjeta, popover o fila.
- [`generic-page-header`](../page-header/page-header.md): encabezado de cualquier otra pantalla (volver, título, subtítulo y acciones).

## API

| Nombre             | Tipo                                  | Default |
| ------------------ | ------------------------------------- | ------- |
| `name`             | `string` (requerido)                  | —       |
| `roleLabel`        | `string`                              | `''`    |
| `email`            | `string`                              | `''`    |
| `description`      | `string \| null \| undefined`         | `''`    |
| `memberSinceLabel` | `string`                              | `''`    |
| `avatarUrl`        | `string \| null \| undefined`         | `null`  |
| `bannerUrl`        | `string \| null \| undefined`         | `null`  |
| `tabs`             | `GenericNavTabItem[]`                 | `[]`    |
| `activeTab`        | `string`                              | `''`    |
| `editable`         | `boolean` (acepta el atributo suelto) | `false` |
| `labels`           | `Partial<GenericProfileHeaderLabels>` | `{}`    |
| `level`            | `1 \| 2`                              | `1`     |

| Salida            | Payload | Cuándo                                                   |
| ----------------- | ------- | -------------------------------------------------------- |
| `changeBanner`    | `void`  | Al activar «Cambiar banner».                             |
| `changePhoto`     | `void`  | Al activar «Cambiar foto».                               |
| `editDescription` | `void`  | Al activar «Agregar descripción» o «Editar descripción». |

- `roleLabel`, `email` y `memberSinceLabel` vacíos ocultan su parte. `memberSinceLabel` llega ya escrito (por ejemplo «Miembro desde 29/10/26»): el componente no formatea fechas.
- `description` se recorta. Vacía y con `editable`, muestra «Todavía no escribiste una descripción.» y la acción «Agregar descripción». Con texto y `editable`, la acción pasa a «Editar descripción». Vacía y sin `editable`, la fila no se muestra.
- El banner pinta siempre el color de acento debajo de la imagen: sin `bannerUrl`, mientras carga o si no carga, se ve ese color, sin pasar antes por gris. Cada vez que `bannerUrl` cambia se vuelve a intentar, también si vuelve a una URL que ya falló. Para reintentar la misma URL sin cambiarla, pasá `null` y después la URL otra vez, o agregale un parámetro de versión (`?v=2`).
- Sin `avatarUrl`, o si la foto no carga, se muestran las iniciales de `name` (`generic-avatar` en tamaño `2xl`).
- `name` tiene que llegar con texto. Mientras el perfil carga, no muestres el encabezado (o mostrá un esqueleto): con `name` vacío no se dibuja el título y la sección queda sin nombre accesible.
- La descripción respeta los saltos de línea que escribió la persona. El texto de reemplazo («Todavía no escribiste una descripción.») va en cursiva, para que no parezca una descripción real.
- `tabs` usa `generic-nav-tabs`, centrado: son enlaces reales, una ruta por pestaña. Con `activeTab` vacío, la pestaña actual sale del router. Sin `tabs`, la fila de pestañas no se muestra.
- Las tres acciones son botones `secondary` chicos (con borde), para que se reconozcan como botones. Coincide con `Perfil/Encabezado` en Figma.
- `editable` muestra las tres acciones y acepta el atributo suelto (`<generic-profile-header editable />`). Sin `editable`, el encabezado no tiene ningún botón.
- El contenido proyectado (`<ng-content>`) va debajo de «Miembro desde», para datos extra del perfil.
- Cuando el encabezado mide menos de 40rem de ancho, la foto y los datos se apilan y se centran. Depende del ancho del propio encabezado (container query), así que también pasa dentro de un panel angosto en escritorio.
- El anillo que separa la foto del banner sigue la forma del avatar: redondo en el estilo sobrio y con esquinas en arcade.

## Textos y accesibilidad

Todo texto visible o leído por lectores de pantalla es configurable. Los defaults están en
español; una app en otro idioma debe pasar `labels`.

| Nombre             | Tipo     | Default                                    |
| ------------------ | -------- | ------------------------------------------ |
| `changeBanner`     | `string` | `'Cambiar banner'`                         |
| `changeBannerAria` | `string` | `'Cambiar banner del perfil'`              |
| `changePhoto`      | `string` | `'Cambiar foto'`                           |
| `changePhotoAria`  | `string` | `'Cambiar foto de perfil'`                 |
| `emptyDescription` | `string` | `'Todavía no escribiste una descripción.'` |
| `addDescription`   | `string` | `'Agregar descripción'`                    |
| `editDescription`  | `string` | `'Editar descripción'`                     |
| `tabsNav`          | `string` | `'Secciones del perfil'`                   |

- El nombre es el encabezado de la portada, de nivel 1 por defecto. Si la pantalla ya tiene su propio `h1` (un shell o un `generic-page-header` arriba), pasá `level` 2. Es el único encabezado de la portada (`generic-title`) y da nombre a la `section`.
- Las acciones de foto y banner tienen un nombre accesible explícito que empieza con el texto visible (WCAG 2.5.3): «Cambiar foto» se lee «Cambiar foto de perfil». Si cambiás `changePhotoAria` o `changeBannerAria`, mantené el texto visible adentro, para que los comandos de voz sigan funcionando.
- La imagen del banner es decorativa (`alt=""`). La foto también está oculta para los lectores de pantalla, porque el nombre ya se lee en el título.
- Las pestañas conservan la semántica de `generic-nav-tabs`: un `nav` con nombre y `aria-current="page"` en la actual.
- Los colores salen de los tokens.

## Uso

```html
<generic-profile-header
  [name]="me.fullName"
  [roleLabel]="me.roleLabel"
  [email]="me.email"
  [description]="me.bio"
  [memberSinceLabel]="memberSince"
  [avatarUrl]="me.avatarUrl"
  [bannerUrl]="me.bannerUrl"
  [tabs]="profileTabs"
  [editable]="true"
  (changeBanner)="bannerPicker.open()"
  (changePhoto)="photoMenu.open()"
  (editDescription)="editingBio.set(true)"
/>
```
