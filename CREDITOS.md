# Créditos

AulaQuest es un trabajo de varios equipos de la UTN FRC (Tecnicatura Universitaria en Programación, Programación IV). Cada microservicio lo hizo un equipo; la aplicación web es un solo proyecto que construyeron entre todos. Los créditos van por equipo (por función), sin nombres de personas.

| Módulo | Equipo | Carpeta en este repo | Repo original |
|---|---|---|---|
| Servicio de IA (AI Gateway, evaluador, tutor con RAG, moderación) | Servicio de LLM / Inteligencia Artificial | `services/llm-service` | `tpi-llm` |
| Cuentas, ingreso, roles y permisos | Identidad | `services/users` | `tpi-users` |
| Librería de permisos | Identidad | `libs/authz-starter` | `tpi-users` (carpeta `authz-starter`) |
| API Gateway | Identidad y Gateway | `services/api-gateway` | `tpi-api-gateway` |
| Cursos y matrícula | Cursos | `services/course` | `tpi-course` |
| Motor de desafíos | Motor de desafíos | `services/engine-challenge` | `tpi-engine-challenge` |
| Desafíos teóricos | Desafíos teóricos | `services/theoretical-challenge` | `tpi-theoristcal-challenge` |
| Desafíos prácticos | Desafíos prácticos | `services/practical-challenge` | `tpi-practical-challenge` |
| Cliente de escritorio del desafío práctico | equipo a confirmar | `clients/practical-challenge-desktop` | `tpi-practical-challenge-desktop` |
| Sandbox de ejecución | Sandbox de ejecución | `services/sandbox` | `tpi-sandbox` |
| Contabilidad | Contabilidad | `services/accounting` | `tpi-accounting` |
| Mercado | Mercado | `services/market` | `tpi-market` |
| Hoja de ruta | Hoja de ruta | `services/roadmap` | `tpi-roadmap` |
| Notificaciones y chat | Notificaciones y chat | `services/notifications` | `tpi-notifications` |
| Comunidad (foros y moderación) | equipo a confirmar | `services/community` | `tpi-community` |
| Backoffice | Backoffice | `services/backoffice` | `tpi-backoffice` |
| Compose del sistema y registro de servicios | equipo a confirmar | `platform` | `tpi-system-compose` |
| Aplicación web | Todos los equipos (proyecto compartido) | `frontend/app` | `2026-PIV-TPI-FE` |
| Librería visual | equipo a confirmar | `frontend/ui-kit` | `2026-PIV-TPI-UI-KIT` |

Los módulos marcados "equipo a confirmar" se completan cuando cada equipo confirme su autoría. Si un equipo quiere que figuren nombres de personas, lo agrega por su cuenta.

El equipo de Servicio de LLM / Inteligencia Artificial, además de su servicio, dio apoyo a los otros equipos con contratos de API y eventos, integración, revisión de código y despliegues, y se ocupó de la infraestructura de producción de todo el proyecto.

Las pantallas de IA del front (modelos, proveedores, consumo, calibración, créditos de IA, cuaderno del alumno, claves, manuales de ayuda) las hizo el equipo de Servicio de LLM / Inteligencia Artificial; el resto de las pantallas, cada equipo la de su módulo.

Material de terceros: el front incluye modelos 3D e íconos con sus propios avisos (`frontend/app/THIRD_PARTY_ICONS.md` y los archivos de licencia junto a los modelos); `services/llm-service/THIRD_PARTY_NOTICES.md` lista las dependencias de terceros del servicio de IA. Se conservan tal cual.
