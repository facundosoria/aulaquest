package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * Hace fallar el arranque si nadie eligio un perfil.
 *
 * <p>Sin esto, un despliegue que se olvide de <code>SPRING_PROFILES_ACTIVE</code>
 * arranca igual: h2 tiene scope <code>runtime</code>, asi que viaja en el jar y
 * Spring Boot le autoconfigura una base embebida en memoria. El servicio queda
 * andando, contestando <code>UP</code> y registrado en Eureka, <strong>sin la
 * base real y sin que Flyway haya corrido</strong>. Los datos se pierden en cada
 * reinicio y nadie se entera hasta que alguien los busca.</p>
 *
 * <p>Un arranque que falla con un mensaje claro es mucho mas barato que un
 * servicio que miente sobre su estado.</p>
 */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class RequiredProfile implements BeanFactoryPostProcessor, EnvironmentAware {

    /** Desde donde se leen los perfiles activos. */
    private Environment environment;

    /**
     * Recibe el entorno antes de crear los beans de la aplicacion.
     *
     * @param env el Environment de la aplicacion
     */
    @Override
    public void setEnvironment(final Environment env) {
        this.environment = env;
    }

    /**
     * Valida antes de crear el datasource: una configuracion incompleta no debe migrar la base.
     *
     * @param beanFactory fabrica del contexto, aun sin instanciar los clientes
     */
    @Override
    public void postProcessBeanFactory(final ConfigurableListableBeanFactory beanFactory) {
        if (this.environment.acceptsProfiles(Profiles.of("prod"))
                && this.environment.acceptsProfiles(Profiles.of("dev", "test"))) {
            throw new IllegalStateException("El perfil prod no puede combinarse con dev ni test (issue #94)");
        }
        if (this.environment.getActiveProfiles().length == 0) {
            throw new IllegalStateException(
                    "No hay ningun perfil activo. Elegi uno con SPRING_PROFILES_ACTIVE "
                            + "(prod para la base real, dev para H2 en memoria). Sin perfil el "
                            + "servicio arrancaria con una base embebida y sin migraciones.");
        }
        if (this.environment.acceptsProfiles(Profiles.of("prod"))) {
            Binder.get(this.environment).bind("app.production", ProductionProperties.class)
                    .orElseThrow(() -> new IllegalStateException("Falta la configuracion obligatoria de prod (issue #94)"));
        }
    }
}
