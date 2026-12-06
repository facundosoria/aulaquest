package ar.edu.utn.frc.tup.p4.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Repositorio base que excluye cualquier operacion de borrado fisico (HU20 CA2).
 *
 * <p>Ninguna entidad de la plataforma puede eliminarse fisicamente de la base de datos:
 * cualquier operacion de baja debe ser logica. Al extender de esta interfaz en vez de
 * {@link org.springframework.data.jpa.repository.JpaRepository}, los repositorios no
 * exponen {@code delete}, {@code deleteById}, {@code deleteAll} ni variantes batch.</p>
 *
 * @param <T>  el tipo de la entidad
 * @param <ID> el tipo del identificador
 */
@NoRepositoryBean
public interface NoDeleteRepository<T, ID> extends Repository<T, ID> {

    /**
     * Guarda una entidad dada.
     *
     * @param entity la entidad a guardar
     * @param <S>    tipo de la entidad
     * @return la entidad guardada
     */
    <S extends T> S save(S entity);

    /**
     * Guarda todas las entidades dadas.
     *
     * @param entities las entidades a guardar
     * @param <S>      tipo de las entidades
     * @return las entidades guardadas
     */
    <S extends T> List<S> saveAll(Iterable<S> entities);

    /**
     * Guarda una entidad y sincroniza los cambios con la base de datos de inmediato.
     *
     * @param entity la entidad a guardar
     * @param <S>    tipo de la entidad
     * @return la entidad guardada
     */
    <S extends T> S saveAndFlush(S entity);

    /**
     * Guarda todas las entidades y sincroniza los cambios de inmediato.
     *
     * @param entities las entidades a guardar
     * @param <S>      tipo de las entidades
     * @return las entidades guardadas
     */
    <S extends T> List<S> saveAllAndFlush(Iterable<S> entities);

    /**
     * Sincroniza todos los cambios pendientes con la base de datos.
     */
    void flush();

    /**
     * Recupera una entidad por su identificador.
     *
     * @param id el identificador
     * @return la entidad si existe, o vacio
     */
    Optional<T> findById(ID id);

    /**
     * Indica si existe una entidad con el identificador dado.
     *
     * @param id el identificador
     * @return {@code true} si existe
     */
    boolean existsById(ID id);

    /**
     * Retorna todas las instancias del tipo.
     *
     * @return todas las entidades
     */
    List<T> findAll();

    /**
     * Retorna todas las entidades ordenadas por las opciones dadas.
     *
     * @param sort el orden
     * @return las entidades ordenadas
     */
    List<T> findAll(Sort sort);

    /**
     * Retorna una pagina de entidades que cumplen las restricciones de paginacion.
     *
     * @param pageable la paginacion pedida
     * @return una pagina de entidades
     */
    Page<T> findAll(Pageable pageable);

    /**
     * Retorna todas las instancias con los identificadores dados.
     *
     * @param ids los identificadores
     * @return las entidades encontradas
     */
    List<T> findAllById(Iterable<ID> ids);

    /**
     * Retorna la cantidad de entidades disponibles.
     *
     * @return la cantidad total
     */
    long count();

    /**
     * Retorna una referencia a la entidad con el identificador dado.
     *
     * @param id el identificador
     * @return la referencia a la entidad
     */
    T getReferenceById(ID id);
}
