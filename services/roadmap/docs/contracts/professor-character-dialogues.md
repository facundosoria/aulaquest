# Contrato de Personaje y Diálogos del Profesor en el Mapa 3D

## 1. Contexto y Propósito
Permite a cada profesor configurar un avatar modular 3D y hasta tres frases de diálogo personalizadas que luego se proyectan como NPCs autónomos en el mapa 3D (Hex World) para los estudiantes de sus cohortes asignadas.

## 2. Modelo de Datos y Migración Flyway
- **Migración**: `V96__professor_character.sql`
- **Tabla**: `professor_character`
  - `id UUID PRIMARY KEY` (Generado por la aplicación en BaseEntity vía JPA)
  - `organization_id UUID NOT NULL` (Aislamiento multi-organización)
  - `professor_id UUID NOT NULL` (Identificador del profesor)
  - `avatar VARCHAR(2000) NOT NULL` (JSON con selección de partes 3D)
  - `dialogues VARCHAR(2000) NOT NULL` (JSON con lista de hasta 3 frases)
  - `created_at TIMESTAMP WITH TIME ZONE NOT NULL` (Auditoría de alta)
  - `updated_at TIMESTAMP WITH TIME ZONE NOT NULL`
  - `deleted_at TIMESTAMP WITH TIME ZONE` (Baja lógica)
  - Restricción única: `CONSTRAINT uq_professor_character_professor UNIQUE (organization_id, professor_id)`

## 3. Endpoints REST

### 3.1 Obtener configuración propia
- **GET** `/api/roadmap/professors/me/character`
- **Permiso requerido**: `roadmap.mentor.write` (Roles: `COURSE_PROFESSOR`, `ADMIN`, `GESTOR`. Excluye a `STUDENT`).
- **Respuesta 200 OK**:
```json
{
  "professor_id": "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
  "professor_name": "Juan Pérez",
  "avatar": {
    "characterClass": "Knight",
    "headStyle": "Knight"
  },
  "dialogues": [
    "¡Hola! Bienvenidos a la materia.",
    "No olviden repasar los desafíos."
  ]
}
```
Si el profesor aún no configuró nada, devuelve `avatar: null` y `dialogues: []`.

### 3.2 Guardar / Actualizar configuración propia
- **PUT** `/api/roadmap/professors/me/character`
- **Permiso requerido**: `roadmap.mentor.write` (Roles: `COURSE_PROFESSOR`, `ADMIN`, `GESTOR`)
- **Cuerpo**:
```json
{
  "avatar": {
    "characterClass": "Knight",
    "headStyle": "Knight"
  },
  "dialogues": [
    "¡Hola! Bienvenidos a la materia.",
    "No olviden repasar los desafíos."
  ]
}
```
- **Validaciones**:
  - `avatar`: mapa no nulo.
  - `dialogues`: lista no nula de hasta 3 elementos no nulos ni vacíos (`@NotBlank`).
  - Cada elemento: hasta 200 caracteres.
  - Tamaño máximo serializado: 2000 caracteres para `avatar` y 2000 para `dialogues` (`ProfessorCharacterEntity.JSON_MAX_LENGTH`).
- **Errores** (Problem Details; `ProfessorCharacterService`): `400 avatar.too-large`, `400 dialogues.too-large`,
  `400 character.invalid-json` (el mapa no se puede serializar) y `400` de validación de Bean Validation si falta
  `avatar`/`dialogues`, hay más de 3 frases, una frase vacía o de más de 200 caracteres (`ProfessorCharacterDtos`).
- **Respuesta 200**: la `ProfessorCharacterView` guardada (mismo formato que el `GET`), dentro del envelope de plataforma
  (`data`, `message`, `success`, `timestamp`). Las claves del `avatar` se guardan tal cual las manda el front
  (el ejemplo usa camelCase porque es una estructura opaca del cliente; Roadmap no la interpreta).
- Una sola fila por profesor y organización (`uq_professor_character_professor`): el `PUT` es un upsert; ver `docs/MIGRACIONES.md` (V96).

### 3.3 Listar personajes de profesores de una cohorte
- **GET** `/api/roadmap/cohorts/{cohortId}/professors/characters` (y alias retrocompatible `/api/roadmap/courses/{cohortId}/professors/characters`)
- **Permiso requerido**: `roadmap.mentor.read` (Roles: `COURSE_PROFESSOR`, `ADMIN`, `GESTOR`, `STUDENT`).
- **Control de acceso**:
  - La cohorte debe ser visible para la organización (`CourseOrganizationGuard.requireVisible`).
  - Si quien consulta es alumno (`STUDENT`), debe estar matriculado activamente en la cohorte (`EnrollmentResolver.requireEnrolled`).
- **Respuesta 200 OK**: lista (dentro del envelope de plataforma) con los objetos `ProfessorCharacterView` (`professor_id`, `professor_name`, `avatar`, `dialogues`) de los profesores asignados a la cohorte. En caso de no tener avatar configurado, retorna `avatar: null` y `dialogues: []`, permitiendo al frontend aplicar los valores visuales y de texto localizados por defecto.
