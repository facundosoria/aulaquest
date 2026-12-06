package ar.edu.utn.frc.tup.p4.administration.repositories;

import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Tests unitarios para GlobalParameterRepository")
class GlobalParameterRepositoryTest {

    @Mock
    private GlobalParameterRepository globalParameterRepository;

    @Test
    @DisplayName("findByParamKey debe retornar el parámetro si existe")
    void findByParamKey_claveExistente_retornaOptionalConEntidad() {
        // GIVEN
        String key = "PAR-01";
        GlobalParameter parameter = GlobalParameter.builder()
                .id(UUID.randomUUID())
                .paramKey(key)
                .name("XP base por dificultad")
                .version(1)
                .updatedAt(LocalDateTime.now())
                .build();

        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.of(parameter));

        // WHEN
        Optional<GlobalParameter> result = globalParameterRepository.findByParamKey(key);

        // THEN
        assertTrue(result.isPresent());
        assertEquals(key, result.get().getParamKey());
        verify(globalParameterRepository).findByParamKey(key);
    }

    @Test
    @DisplayName("findByParamKey debe retornar Optional vacío si no existe")
    void findByParamKey_claveInexistente_retornaOptionalVacio() {
        // GIVEN
        String key = "PAR-99";
        when(globalParameterRepository.findByParamKey(key)).thenReturn(Optional.empty());

        // WHEN
        Optional<GlobalParameter> result = globalParameterRepository.findByParamKey(key);

        // THEN
        assertFalse(result.isPresent());
        verify(globalParameterRepository).findByParamKey(key);
    }

    @Test
    @DisplayName("existsByParamKey debe retornar true si la clave existe")
    void existsByParamKey_claveExistente_retornaTrue() {
        // GIVEN
        String key = "PAR-04";
        when(globalParameterRepository.existsByParamKey(key)).thenReturn(true);

        // WHEN
        boolean exists = globalParameterRepository.existsByParamKey(key);

        // THEN
        assertTrue(exists);
        verify(globalParameterRepository).existsByParamKey(key);
    }

    @Test
    @DisplayName("existsByParamKey debe retornar false si la clave no existe")
    void existsByParamKey_claveInexistente_retornaFalse() {
        // GIVEN
        String key = "PAR-99";
        when(globalParameterRepository.existsByParamKey(key)).thenReturn(false);

        // WHEN
        boolean exists = globalParameterRepository.existsByParamKey(key);

        // THEN
        assertFalse(exists);
        verify(globalParameterRepository).existsByParamKey(key);
    }
}
