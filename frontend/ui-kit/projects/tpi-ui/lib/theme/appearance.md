# AppearanceService

Controla la piel visual de la librería: `arcade` (pixel / gamer) o `sober` (plano). Escribe `data-appearance` en `<html>` y lo persiste en `localStorage`. Es independiente de `ThemeService` (claro/oscuro).

## Uso

```ts
import { AppearanceService } from '@2026-p4-fe/ui';

constructor(private readonly appearance: AppearanceService) {}

this.appearance.toggle();
this.appearance.set('sober');
this.appearance.appearance(); // 'arcade' | 'sober'
```

El servicio se provee con `providedIn: 'root'`. No hace falta registrar providers extra.
