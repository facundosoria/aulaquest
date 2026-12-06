package ar.edu.utn.frc.tup.p4.configs;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Los datos generales del contrato OpenAPI (HU30).
 *
 * <p>El server es relativo a proposito: el spec se sirve detras del gateway, y un
 * {@code http://localhost:8088} haria que el "Try it out" de Swagger le pegue a la
 * maquina de quien lo mira. Los paths ya traen el prefijo completo
 * ({@code /api/theoretical-challenge/...}), asi que el server es la raiz del host
 * desde el que se abrio la documentacion.</p>
 */
@Configuration
public class SpringDocConfig {

    /** La raiz contra la que resuelve Swagger UI, {@code app.url}. */
    @Value("${app.url}")
    private String url;

    /** Quien mantiene el servicio, {@code app.dev-name}. */
    @Value("${app.dev-name}")
    private String devName;

    /** Como contactarlo, {@code app.dev-email}; vacio si no se publica. */
    @Value("${app.dev-email}")
    private String devEmail;

    /**
     * El bean de OpenAPI con el titulo, la version, el contacto y el server.
     *
     * @param appName        el nombre del proyecto, desde el pom
     * @param appDescription la descripcion del proyecto, desde el pom
     * @param appVersion     la version del proyecto, desde el pom
     * @return la configuracion de OpenAPI
     */
    @Bean
    public OpenAPI openApi(@Value("${app.name}") final String appName,
                           @Value("${app.desc}") final String appDescription,
                           @Value("${app.version}") final String appVersion) {
        final Contact contact = new Contact().name(devName);
        if (devEmail != null && !devEmail.isBlank()) {
            contact.email(devEmail);
        }
        final Info info = new Info()
                .title(appName)
                .version(appVersion)
                .description(String.join("\n\n", appDescription, scope(), authorizationMatrix(),
                        commonErrors(), expectedCases()))
                .contact(contact);

        final Server server = new Server()
                .url(url)
                .description(appDescription);

        return new OpenAPI()
                .components(new Components())
                .info(info)
                .addServersItem(server);
    }

    /**
     * HU30-CA1: que modulos cubre este contrato y donde esta el resto.
     *
     * <p>La HU habla de "ambos modulos (Desafios Teoricos y Encuestas)", pero Encuestas no vive en este
     * servicio: se desacoplo en el Sprint 0 y quedo en el tema Cursos (D9, S11 ratificado en la sesion
     * de integracion de HU31). Se dice en el propio contrato para que otro grupo no busque aca los
     * endpoints de encuestas ni de sus indicadores, y no los tome como faltantes.</p>
     *
     * @return el alcance del contrato
     */
    private String scope() {
        return """
                ### Alcance (HU30)
                Este contrato cubre todo el modulo Desafios Teoricos (Tema 04): banco de preguntas, composicion,
                borrador, entrega, correccion y la anonimizacion administrativa. Las Encuestas de satisfaccion y sus
                indicadores (KPI) no son de este servicio: pertenecen al tema Cursos (D9, S11) y se documentan en su
                contrato. Este servicio no publica ni consume eventos de encuestas.

                El archivo publicado (docs/api_doc/swagger.json) se compara con el que genera el servicio en cada
                build: si no coinciden, el build falla.
                """;
    }

    /**
     * HU30, tarea 5: las respuestas de error comunes, en una tabla para leer de corrido.
     *
     * <p>El detalle de cada una (esquema y ejemplo) esta en {@code components.responses}, que arma
     * {@link CommonErrorResponses}; esta tabla es para quien lee la documentacion y no el JSON.</p>
     *
     * @return la tabla de errores comunes
     */
    private String commonErrors() {
        return """
                ### Respuestas de error comunes (HU30)
                Todas devuelven ErrorApi: timestamp, status, error y message.
                | Codigo | Cuando | Ejemplo de message |
                |---|---|---|
                | 400 | El cuerpo, la ruta o un parametro no son validos | grade_scale: content.grade_scale.invalid |
                | 401 | Falta la identidad del gateway | Falta la identidad de quien llama |
                | 403 | Rol, scope o propietario no autorizados | No tenes permiso para esta operacion |
                | 404 | No existe el recurso; en el banco, tambien si es ajeno (D8) | no existe el intento |
                | 409 | El pedido choca con el estado actual del recurso | la entrega ya fue cerrada |
                | 422 | Tipo de pregunta diferido o pregunta calculada sin sorteo posible | type: item.type.deferred |

                Un intento inexistente o de otra organizacion responde 404 con code THEORY_ATTEMPT_NOT_FOUND
                (issue #189); el motor lo distingue asi de 'todavia no hay nota', que es code NOT_FOUND.

                El message de validacion tiene la forma 'campo: codigo; dato: valor', con el campo en snake_case
                como viaja en el wire. Conviene comparar el codigo, no el texto.
                """;
    }

    /**
     * HU30-CA2: lo que parece un error pero es el uso normal del servicio.
     *
     * <p>La regla de negocio de la HU pide que estos casos "no se confundan con un error". Se listan
     * juntos en la cabecera del contrato porque quien integra lee esto antes que el detalle de cada
     * endpoint.</p>
     *
     * @return los casos esperados
     */
    private String expectedCases() {
        return """
                ### Casos esperados que no son errores (HU30)
                - Correccion pendiente: un intento con preguntas que corrige un profesor queda PENDING (HU33). El
                  alumno lo ve en /attempts/{attemptId}/result con status UNDER_REVIEW y grade null, con respuesta 200.
                  Las preguntas sin corregir traen points_obtained null.
                - Respaldo del motor: /attempts/{attemptId}/correction responde 404 'el intento no tiene nota' mientras
                  la correccion esta pendiente. Quiere decir "todavia nada": la nota llega con CHALLENGE_CORRECTED.
                - Acuse de cierre: POST /evaluations responde FINAL aunque la nota este pendiente (CI-40). Es un acuse
                  de cierre, no la disponibilidad de la nota.
                """;
    }

    /**
     * Matriz del backend; las rutas Angular no son endpoints de esta API.
     * @return las reglas de acceso y el alcance de las metricas del backend
     */
    private String authorizationMatrix() {
        return """
                ### Autorizacion (HU18)
                | Recurso | Rol y pertenencia | Rechazo |
                |---|---|---|
                | Banco de items | PROFESSOR, autor del item | 403 por rol; 404 si no existe o es ajeno |
                | Composicion y lista de contenidos | PROFESSOR, contenido y preguntas propios | 403 |
                | Vista de profesor | PROFESSOR, autor del contenido | 403 |
                | Vista, borrador, entrega y resultado del intento | STUDENT, alumno del intento | 403 |
                | Apelar y ver las apelaciones del intento (HU122) | STUDENT, alumno del intento | 403 |
                | Bandeja y resolucion de apelaciones (HU122) | PROFESSOR, autor del contenido | 403 por rol; 404 si es ajena |
                | Lecturas y cierre del motor | Servicio autorizado y scopes del contrato | 403 |

                Sin identidad se responde 401. Los rechazos HTTP usan ErrorApi.
                La regla D3 usa contents.author_id; no presume pertenencia remota a una cohorte.
                La metrica teoricos.access.denied no incluye ids: role cuenta rechazos de rol o scope;
                caller cuenta servicio no autorizado o firma invalida; ownership cuenta recursos ajenos,
                incluidos los 404 del banco. Los 404 por recursos inexistentes no cuentan como ownership.
                """;
    }
}
