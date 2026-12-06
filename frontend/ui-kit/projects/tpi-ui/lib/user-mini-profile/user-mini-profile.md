# generic-user-mini-profile

Tarjeta de resumen de perfil de usuario con avatar, identificadores de red, estadísticas gamificadas (nivel, racha, insignias) y acciones principales. Soporta modos de visualización como tarjeta (`card`), overlay flotante (`popover`) y fila densa (`compact`).

## Cuándo usarlo

- Al hacer clic o hover sobre un usuario en hilos de foro, tablas de ranking o participantes de canales de chat.
- Tarjeta de vista previa de perfil en cualquier sección de la plataforma.

## API

| Input         | Tipo                                 | Default                          | Descripción                                             |
| ------------- | ------------------------------------ | -------------------------------- | ------------------------------------------------------- |
| `user`        | `GenericUserProfileData` (requerido) | —                                | Datos de identidad y gamificación del usuario.          |
| `mode`        | `'card' \| 'popover' \| 'compact'`   | `'card'`                         | Disposición de la tarjeta.                              |
| `closeLabel`  | `string`                             | `'Cerrar perfil'`                | Nombre accesible del botón de cerrar (popover).         |
| `statsLabel`  | `string`                             | `'Estadísticas de gamificación'` | Nombre accesible del grupo de estadísticas.             |
| `actionLabel` | `string`                             | `''`                             | Texto del botón de acción principal (e.g. 'Ver perfil') |

| Output        | Tipo                     | Descripción                                            |
| ------------- | ------------------------ | ------------------------------------------------------ |
| `actionClick` | `GenericUserProfileData` | Emite al pulsar el botón de acción principal.          |
| `dismiss`     | `void`                   | Emite al cerrar el popover (botón de cerrar o Escape). |

### Modelo `GenericUserProfileData`

```typescript
export interface GenericUserProfileData {
  readonly id: string;
  readonly name: string;
  readonly username?: string;
  readonly avatarUrl?: string;
  readonly role?: string;
  readonly level?: number;
  readonly streak?: number;
  readonly insignia?: string;
  readonly statusText?: string;
  readonly bio?: string;
  readonly location?: string;
  readonly githubUsername?: string;
}
```

## Uso

```html
<generic-user-mini-profile
  [user]="userData"
  mode="card"
  actionLabel="Ver perfil completo"
  (actionClick)="navigateToProfile($event)"
/>

<generic-user-mini-profile [user]="userData" mode="popover" (dismiss)="closePopover()" />
```
