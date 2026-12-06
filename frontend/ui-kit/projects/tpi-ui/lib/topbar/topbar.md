# generic-topbar

Barra fina sobre el contenido de la página, para usar junto a `generic-sidebar`: a la izquierda el contexto de la página (un `generic-breadcrumb`) y a la derecha los mensajes, la campana y el menú de cuenta. No lleva marca, links ni toggles de tema, así que ocupa una sola fila de 44 px, sin fondo ni borde.

## Cuándo usarlo

- Mostrar avisos sin leer y la cuenta en todas las páginas, con la navegación en el sidebar.

## Alternativas

- [`generic-sidebar`](../sidebar/sidebar.md): la navegación principal. La barra superior no navega.
- [`generic-breadcrumb`](../breadcrumb/breadcrumb.md): dónde está el usuario; va en el slot izquierdo.
- [`generic-navbar`](../navbar/navbar.md): deprecado. Era una barra completa con marca y links.

## API

| Nombre               | Tipo                                                                            | Default            |
| -------------------- | ------------------------------------------------------------------------------- | ------------------ |
| `notifications`      | `number \| null` (sin leer; `null` oculta la campana, `0` la muestra sin cifra) | `null`             |
| `messages`           | `number \| null` (igual, para mensajes)                                         | `null`             |
| `notificationsLabel` | `string` (nombre accesible de la campana)                                       | `'Notificaciones'` |
| `messagesLabel`      | `string` (nombre accesible del botón de mensajes)                               | `'Mensajes'`       |
| `unreadLabel`        | `string` (se suma al nombre cuando hay sin leer)                                | `'sin leer'`       |
| `notificationsClick` | output `void`                                                                   | —                  |
| `messagesClick`      | output `void`                                                                   | —                  |

Contenido proyectado: lo que no tiene atributo va a la izquierda; `[end]` va a la derecha, después de los botones.

## Notas de diseño

- Orden de izquierda a derecha: mensajes, campana y lo que se proyecte en `[end]`; la cuenta queda siempre en el borde y la campana junto a ella. El tema y el estilo (arcade o sobrio) no van en la barra: son filas con texto dentro del menú de la cuenta.
- El contador se muestra como "99+" a partir de 100. Es solo visual: el botón anuncia "Notificaciones, 3 sin leer".
- El avatar va con `generic-account-menu` en `compact`, que muestra solo la foto (o las iniciales) y deja el nombre y el rol para lectores de pantalla.
- No es fija al hacer scroll: se va con la página para no quitar espacio. Si hace falta fija, envolvela en un contenedor con `position: sticky`.
- En celular los botones y el avatar se mantienen; el breadcrumb se recorta por la izquierda, así que la página actual siempre se ve.
- Renderiza un `div`, no un `header`: no suma un landmark `banner` si la página ya tiene uno.

## Uso

```html
<generic-topbar
  [notifications]="unreadNotifications()"
  [messages]="unreadMessages()"
  (notificationsClick)="openNotifications()"
  (messagesClick)="openMessages()"
>
  <generic-breadcrumb [items]="trail" />
  <generic-account-menu end compact [user]="user" [(open)]="accountOpen">
    <button type="button">Perfil</button>
    <button type="button">Salir</button>
  </generic-account-menu>
</generic-topbar>
```
