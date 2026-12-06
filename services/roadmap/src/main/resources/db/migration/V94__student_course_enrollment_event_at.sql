-- Momento del último evento de matrícula aplicado. Una reinscripción crea otra
-- matrícula en Courses, con otra clave Kafka: sin este dato, una baja atrasada
-- pisaría el alta nueva. Nulo en las filas previas: su primer evento se aplica.
ALTER TABLE student_course ADD COLUMN enrollment_event_at TIMESTAMP WITH TIME ZONE;
