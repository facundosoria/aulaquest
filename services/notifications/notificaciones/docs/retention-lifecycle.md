# Ciclo de Vida de Retención Académica (HU 5/2 — RF-CHT-08)

> **Documento Oficial de Arquitectura, Especificación de Dominio y Guía de Operación.**  
> **Módulo:** Chat & Retención Conservada  
> **Servicio:** `notifications-service` / Notificaciones y chat — Social y Notificaciones  
> **Historia de Usuario:** el equipo del módulo HU 5/2 — *Conservación del canal docente por 5 años*  
> **Requisito Funcional:** RF-CHT-08  

---

## 1. Resumen y Propósito de Negocio

El ciclo de retención académica tiene como finalidad dar cumplimiento a la normativa de conservación documental universitaria (acreditación CONEAU y régimen académico institucional):

1. **Custodia Documental:** Al archivarse un curso, los canales de consulta docente-alumno (`STUDENT_TEACHER` con `archiveEffect = RETAIN_UNDER_REGIME`) inician automáticamente un período de retención legal de 5 años (configurado mediante el parámetro global **PAR-16**, por defecto `P5Y`).
2. **Notificación Preventiva:** Con la anticipación definida en **PAR-17** (por defecto 90 días, `P90D`), el sistema notifica al administrador mediante el evento `chat.retention.expiring` consumido por el subsistema de Notificaciones (HU 2/9).
3. **Vencimiento sin Purga (Invariante Crítica):** Al alcanzarse la fecha de vencimiento, el canal cambia de estado a `PENDIENTE_DE_DECISION` y emite `chat.retention.expired`. **Bajo ninguna circunstancia se borran ni anonimizan automáticamente datos o mensajes.**
4. **Silencio del Administrador:** Si la administración no emite una resolución, el canal y todo su historial de mensajes permanecen conservados e inalterados indefinidamente.
5. **Decisiones Administrativas Trazables:** El administrador puede prorrogar la conservación (`EXTENDIDO`) o solicitar la anonimización legal (`ANONIMIZACION_SOLICITADA`). Cada decisión es inmutable, auditada en base de datos y publicada en Kafka mediante el patrón transaccional **Outbox**.

---

## 2. Diagrama de Estados del Ciclo de Retención

```mermaid
stateDiagram-v2
    [*] --> ACTIVO: Creación de canal de curso (STUDENT_TEACHER)
    
    ACTIVO --> VIGENTE: course.archived / Inicio de retención (PAR-16: 5 años)
    note right of VIGENTE
        - Acceso restringido a ADMIN y profesores del curso.
        - Alumnos reciben 403 Forbidden.
        - Cada acceso queda auditado.
    end note

    VIGENTE --> VIGENTE: Ventana de preaviso (PAR-17: 90 días antes)
    note right of VIGENTE
        - Emite chat.retention.expiring (una sola vez)
        - warning_sent = true
    end note

    VIGENTE --> PENDIENTE_DE_DECISION: Fecha de vencimiento alcanzada
    note right of PENDIENTE_DE_DECISION
        - Emite chat.retention.expired
        - ¡NUNCA BORRA NI ANONIMIZA DATOS!
        - Silencio de ADMIN: permanece indefinidamente aquí.
    end note

    PENDIENTE_DE_DECISION --> EXTENDIDO: Decisión ADMIN: Prórroga / Extensión
    note right of EXTENDIDO
        - Auditoría inmutable de decisión
        - Evento Outbox: chat.retention.extended
        - Nuevo vencimiento programado
    end note

    PENDIENTE_DE_DECISION --> ANONIMIZACION_SOLICITADA: Decisión ADMIN: Anonimización
    note right of ANONIMIZACION_SOLICITADA
        - Auditoría inmutable de decisión
        - Evento Outbox: chat.retention.anonymization.requested
        - Delegación a pipeline de anonimización
    end note
```

---

## 3. Matriz de Eventos Kafka Asociados

Todos los eventos de retención se publican en el tópico canónico de dominio **`chat.events`**, particionados por el identificador del canal (`aggregateId` / `roomId`) para garantizar orden causal.

| Event Type (`eventType`) | Productor | Desencadenante | Clave (`message_key`) | Payload de Negocio | Propósito y Consumidores |
|---|---|---|---|---|---|
| `chat.retention.started` | `RetentionStartService` | Recepción de `course.archived` o inicio manual | `channelId` | `channelId`, `courseId`, `retentionStartedAt`, `retentionExpiresAt`, `retentionPeriod`, `retentionClass` | Notifica que el canal entró en régimen de conservación de 5 años. |
| `chat.retention.expiring` | `RetentionExpirationJob` | Tarea programada: fecha actual dentro de ventana de preaviso (`expiresAt - PAR17`) | `channelId` | `channelId`, `courseId`, `retentionExpiresAt`, `daysUntilExpiration` | Preaviso al ADMIN. Consumido por servicio de notificaciones (HU 2/9, #73). Se emite una sola vez. |
| `chat.retention.expired` | `RetentionExpirationJob` | Tarea programada: fecha actual $\ge$ `retentionExpiresAt` | `channelId` | `channelId`, `courseId`, `retentionExpiresAt`, `status: PENDIENTE_DE_DECISION` | Aviso de vencimiento y cambio de estado a PENDIENTE_DE_DECISION. No purga datos. |
| `chat.retention.extended` | `RetentionDecisionAuditService` (Outbox) | Decisión administrativa de extensión de plazo | `channelId` | `decisionId`, `channelId`, `courseId`, `decisionBy`, `decisionAt`, `newRetentionExpiresAt`, `newRetentionPeriod`, `reason` | Publicado atómicamente vía Outbox. Notifica a auditoría y reportes. |
| `chat.retention.anonymization.requested` | `RetentionDecisionAuditService` (Outbox) | Decisión administrativa de solicitar anonimización | `channelId` | `decisionId`, `channelId`, `courseId`, `decisionBy`, `decisionAt`, `reason` | Publicado atómicamente vía Outbox. Notifica al servicio encargado de la anonimización de identidades. |

> **Garantía de Privacidad de Datos:** Ningún evento de retención transporta el texto ni el contenido de los mensajes de chat.

---

## 4. Endpoints HTTP y Matriz de Autorización

### A. Consulta de Historial Conservado: `GET /api/chat/channels/{channelId}/messages`

Aplica las reglas de acceso estricto al historial cuando un canal está retenido (`retention_status IN ('VIGENTE', 'PENDIENTE_DE_DECISION', 'EXTENDIDO')`):

| Rol Solicitante | Relación con el Curso | Resultado HTTP | Registro de Auditoría (`chat_channel_retention_access_audit`) | Justificación de Negocio |
|---|---|---|---|---|
| **ADMIN** | Administrativo global | `200 OK` | Sí (`userId`, `role: ADMIN`, timestamp) | Custodia, inspección académica y respuesta ante auditorías externas. |
| **PROFESSOR** | Profesor asignado al curso | `200 OK` | Sí (`userId`, `role: PROFESSOR`, timestamp) | Consulta académica de antecedentes y reclamos de evaluación. |
| **PROFESSOR** | Profesor ajeno al curso | `403 Forbidden` | No | Principio de mínimo privilegio; no revela existencia de canales ajenos. |
| **STUDENT** | Alumno (incluso si fue participante) | `403 Forbidden` | No | El alumno pierde acceso al material privado docente al archivarse el curso. |
| **USER / Anónimo** | Sin autenticación | `401 Unauthorized` | No | No autenticado. |

### B. Consulta de Estado de Retención: `GET /api/chat/retention/channels/{channelId}`

Permite a los administradores y profesores autorizados inspeccionar el estado actual del régimen de conservación del canal.

- **Respuesta 200 OK (`ChannelRetentionResponse`):**
  ```json
  {
    "channelId": "a1b2c3d4-...",
    "courseId": "f5e6d7c8-...",
    "channelType": "STUDENT_TEACHER",
    "retentionStatus": "PENDIENTE_DE_DECISION",
    "retentionStartedAt": "2026-10-17T12:00:00Z",
    "retentionExpiresAt": "2031-10-17T12:00:00Z",
    "retentionPeriod": "P5Y",
    "warningSent": true,
    "warningSentAt": "2031-07-20T12:00:00Z",
    "decisionBy": null,
    "decisionAt": null
  }
  ```
- **Respuesta 403 Forbidden:** Si el solicitante no es ADMIN ni profesor asignado al curso correspondiente.

---

## 5. Arquitectura de Concurrencia y Resiliencia

### Tarea Programada (`RetentionExpirationJob`)
- **Frecuencia:** Diaria a las 02:00 AM (configurable vía propiedad `chat.retention.expiration-job.cron`).
- **Seguridad Multinstancia:** Las consultas SQL utilizan `SELECT ... FOR UPDATE SKIP LOCKED` sobre la tabla `chat_channel_retention`. Esto permite que múltiples instancias del microservicio corran concurrentemente sin duplicar procesamiento ni generar deadlocks.
- **Lotes Acotados:** Cada corrida procesa como máximo `chat.retention.expiration-job.batch-size` registros (por defecto 100), evitando saturar memoria o mantener transacciones largas en la base de datos.
- **Idempotencia:**
  - El preaviso marca `warning_sent = true` en la base de datos; ejecuciones subsiguientes omiten canales con bandera activa.
  - La expiración solo selecciona canales en estado `VIGENTE`; reintentos o transiciones concurrentes son inocuos.

### Patrón Outbox Transaccional
Para garantizar que ninguna decisión administrativa se pierda ante fallas temporales de la red o del broker Kafka:
1. En una única transacción de base de datos (`@Transactional`), se actualiza `chat_channel_retention`, se inserta la auditoría inmutable en `chat_channel_retention_decision_audit`, y se almacena el evento en `outbox_event` con estado `PENDING`.
2. El proceso de despacho Outbox (`OutboxPublisher`) toma los eventos pendientes y los envía a Kafka.
3. Si el broker no está disponible, el evento permanece en la tabla Outbox y se reintenta automáticamente sin comprometer la decisión tomada.

---

## 6. Modelo de Datos y Tablas Relacionales

- **`chat_channel_retention` (Migración V51):** Almacena el estado principal de retención por canal, fechas de ciclo, banderas de preaviso y resoluciones.
- **`chat_channel_retention_access_audit` (Migración V53):** Registro inmutable de cada lectura del historial por administradores y docentes autorizados.
- **`chat_channel_retention_decision_audit` (Migración V54):** Registro inmutable de resoluciones tomadas por el ADMIN (prórroga o solicitud de anonimización), con motivo, usuario responsable y estado previo/posterior.
- **`outbox_event`:** Tabla transaccional para el patrón de bandeja de salida hacia Apache Kafka.
