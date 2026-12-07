# Prueba de interoperabilidad el equipo del módulo → Motor

Esta prueba ejecuta `OutboxEventWriter` y `OutboxEventPublisher` de el equipo del módulo contra un broker Kafka KRaft embebido. Publica texto JSON con `StringSerializer`, lo consume como `String` y entrega cuatro mensajes al `ChallengeEventListener` real de Motor: contenido, entrega, primera nota y `CHALLENGE_GRADE_RECTIFIED` v1. Los efectos de dominio se verifican con mocks.

Requisitos: Java 21, PowerShell, Maven Wrapper disponible para el equipo del módulo, Maven Wrapper o Maven instalado para Motor y dependencias Maven descargadas. Hace falta un checkout Motor limpio en sus archivos versionados y fijado en `5dd652bf7be61490ea3af436c048e05974706c44` (PR #345). El script valida el SHA y la limpieza, compila los módulos sin ejecutar sus suites completas, construye classpaths temporales y elimina el scratch al terminar. No copia código ni artefactos Motor al repositorio el equipo del módulo.

Desde la raíz de este repositorio, ejecutá:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\engine-interop\run.ps1 -MotorCheckout 'C:\ruta\al\checkout\tpi-engine-challenge'
```

Salida esperada:

```text
PASS: el equipo del módulo OutboxEventPublisher -> embedded Kafka String wire -> Motor ChallengeEventListener; 4 events, rectification v1, reason=2000, attempt order verified
```

Se verifica la misma clave del intento y el orden entrega → primera nota → rectificacion, la identidad del evento, los ocho campos, el actor de texto sin UUID y un motivo de 2000 emojis simples (2000 puntos de codigo, 4000 unidades UTF-16) sin truncar. El doble del repositorio usa llamadas tipadas a su interfaz, de modo que un cambio de firma rompe la compilacion. Desempata fechas por el UUID como texto hexadecimal, igual que el orden UUID de PostgreSQL.

La sonda cubre transporte y traduccion del evento. El repositorio en memoria no demuestra la consulta SQL y los casos de uso de Motor son mocks: las consultas se prueban en `OutboxEventRepositoryPostgresTest`, y el calculo academico corresponde a las pruebas de Motor. No prueba el broker compartido, offsets existentes, despliegue coordinado ni el flujo Motor → el equipo del módulo.
