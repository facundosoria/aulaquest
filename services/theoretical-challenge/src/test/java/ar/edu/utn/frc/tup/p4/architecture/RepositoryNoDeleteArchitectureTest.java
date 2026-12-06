package ar.edu.utn.frc.tup.p4.architecture;

import ar.edu.utn.frc.tup.p4.repositories.NoDeleteRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU20 - Baja logica verificada en todas las entidades.
 *
 * <p>CA2 / Escenario 2 y 4: Ningun repositorio de acceso a datos expone operaciones
 * de borrado fisico (delete*, remove* o sentencias DELETE en queries). Si alguien agrega
 * a futuro un borrado fisico en algun repositorio, este test falla y senala en que
 * repositorio aparecio dicha operacion.</p>
 */
public class RepositoryNoDeleteArchitectureTest {

    private static final String BASE_PACKAGE = "ar.edu.utn.frc.tup.p4.repositories";

    @Test
    @DisplayName("CA2 / Escenario 2: Ningun repositorio del modelo expone borrado fisico")
    void noRepositoryExposesPhysicalDelete() {
        Set<Class<?>> repositories = findAllRepositoryInterfaces(BASE_PACKAGE);

        assertFalse(repositories.isEmpty(), "No se encontro ningun repositorio en " + BASE_PACKAGE);
        assertTrue(repositories.size() >= 12,
                "Se esperaban al menos 12 repositorios pero se encontraron " + repositories.size());

        for (Class<?> repositoryClass : repositories) {
            verifyRepositoryHasNoDelete(repositoryClass);
            assertTrue(NoDeleteRepository.class.isAssignableFrom(repositoryClass),
                    "El repositorio " + repositoryClass.getName()
                            + " debe extender de NoDeleteRepository para prevenir borrados heredados.");
        }
    }

    /**
     * Verifica que un repositorio individual no exponga operaciones de borrado fisico (CA2 / Escenario 4).
     *
     * @param repositoryInterface interfaz de repositorio a verificar
     */
    public static void verifyRepositoryHasNoDelete(Class<?> repositoryInterface) {
        List<String> offending = findOffendingDeleteMethods(repositoryInterface);
        assertTrue(offending.isEmpty(),
                "El repositorio " + repositoryInterface.getName()
                        + " expone operaciones de borrado fisico no permitidas (CA2): "
                        + String.join(", ", offending));
    }

    /**
     * Busca metodos de borrado fisico en una interfaz de repositorio y sus superinterfaces.
     *
     * @param repositoryInterface interfaz a inspeccionar
     * @return lista descriptiva de metodos que violan la regla
     */
    public static List<String> findOffendingDeleteMethods(Class<?> repositoryInterface) {
        List<String> offending = new ArrayList<>();
        Set<Method> allMethods = new LinkedHashSet<>();
        // Revisa metodos propios y heredados
        Collections.addAll(allMethods, repositoryInterface.getDeclaredMethods());
        Collections.addAll(allMethods, repositoryInterface.getMethods());

        for (Method method : allMethods) {
            String name = method.getName().toLowerCase(Locale.ROOT);
            if (name.startsWith("delete") || name.startsWith("remove")) {
                offending.add(method.getName() + "()");
                continue;
            }
            Query query = method.getAnnotation(Query.class);
            if (query != null && query.value().toLowerCase(Locale.ROOT).matches("(?s).*\\bdelete(\\s+.*|$)")) {
                Modifying modifying = method.getAnnotation(Modifying.class);
                String tag = modifying != null ? "@Modifying @Query" : "@Query";
                offending.add(method.getName() + "() [con " + tag + ": " + query.value() + "]");
            }
        }
        return offending;
    }

    /**
     * Escanea el classpath en busca de todas las interfaces de repositorio que extienden {@link Repository}.
     *
     * @param basePackage paquete raiz a escanear
     * @return conjunto de interfaces de repositorio encontradas
     */
    public static Set<Class<?>> findAllRepositoryInterfaces(String basePackage) {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false) {
                    @Override
                    protected boolean isCandidateComponent(AnnotatedBeanDefinition beanDefinition) {
                        return beanDefinition.getMetadata().isIndependent();
                    }
                };
        scanner.addIncludeFilter(new AssignableTypeFilter(Repository.class));

        Set<Class<?>> repositoryClasses = new HashSet<>();
        for (BeanDefinition beanDefinition : scanner.findCandidateComponents(basePackage)) {
            try {
                Class<?> clazz = Class.forName(beanDefinition.getBeanClassName());
                if (clazz.isInterface() && Repository.class.isAssignableFrom(clazz)) {
                    repositoryClasses.add(clazz);
                }
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException("No se pudo cargar el repositorio: "
                        + beanDefinition.getBeanClassName(), e);
            }
        }
        return repositoryClasses;
    }
}
