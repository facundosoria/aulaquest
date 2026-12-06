package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.templates.BaseTemplateDto;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.mappers.BaseTemplateMapper;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.services.impl.AiCreditsPolicy;
import ar.edu.utn.frc.tup.p4.services.impl.BaseTemplateServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BaseTemplateServiceTest {

    @Mock
    private BaseTemplateRepository baseTemplateRepository;

    @Mock
    private BaseTemplateMapper baseTemplateMapper;

    @Mock
    private AiCreditsPolicy aiCreditsPolicy;

    @InjectMocks
    private BaseTemplateServiceImpl baseTemplateService;

    @Test
    @DisplayName("CA1: devuelve las plantillas activas mapeadas en el orden del repositorio")
    void getActiveTemplatesShouldMapActiveTemplatesInRepositoryOrder() {
        BaseTemplateEntity shield = template("tpl-shield-base", ItemType.SHIELD);
        BaseTemplateEntity life = template("tpl-life-potion", ItemType.LIFE);
        BaseTemplateDto shieldDto = BaseTemplateDto.builder().templateId("tpl-shield-base").build();
        BaseTemplateDto lifeDto = BaseTemplateDto.builder().templateId("tpl-life-potion").build();

        when(baseTemplateRepository.findByActiveTrueAndDeletedFalseOrderByIdAsc()).thenReturn(List.of(shield, life));
        when(baseTemplateMapper.toDto(shield)).thenReturn(shieldDto);
        when(baseTemplateMapper.toDto(life)).thenReturn(lifeDto);

        List<BaseTemplateDto> result = baseTemplateService.getActiveTemplates();

        assertThat(result).containsExactly(shieldDto, lifeDto);
        verify(baseTemplateRepository).findByActiveTrueAndDeletedFalseOrderByIdAsc();
        verifyNoMoreInteractions(baseTemplateRepository);
    }

    @Test
    @DisplayName("CA3: devuelve una lista vacía si no quedan plantillas activas")
    void getActiveTemplatesShouldReturnEmptyListWhenNoTemplateIsActive() {
        when(baseTemplateRepository.findByActiveTrueAndDeletedFalseOrderByIdAsc()).thenReturn(List.of());

        List<BaseTemplateDto> result = baseTemplateService.getActiveTemplates();

        assertThat(result).isEmpty();
        verifyNoInteractions(baseTemplateMapper);
    }

    @Test
    @DisplayName("La plantilla de créditos de IA solo se lista con su flag prendido")
    void getActiveTemplatesShouldHideAiCreditsWhileFlagIsOff() {
        BaseTemplateEntity shield = template("tpl-shield-base", ItemType.SHIELD);
        BaseTemplateEntity credits = template("tpl-ai-credits", ItemType.AI_CREDITS);
        BaseTemplateDto shieldDto = BaseTemplateDto.builder().templateId("tpl-shield-base").build();
        BaseTemplateDto creditsDto = BaseTemplateDto.builder().templateId("tpl-ai-credits").build();
        when(baseTemplateRepository.findByActiveTrueAndDeletedFalseOrderByIdAsc()).thenReturn(List.of(shield, credits));
        when(baseTemplateMapper.toDto(shield)).thenReturn(shieldDto);

        assertThat(baseTemplateService.getActiveTemplates()).containsExactly(shieldDto);

        when(aiCreditsPolicy.isEnabled()).thenReturn(true);
        when(baseTemplateMapper.toDto(credits)).thenReturn(creditsDto);

        assertThat(baseTemplateService.getActiveTemplates()).containsExactly(shieldDto, creditsDto);
    }

    private static BaseTemplateEntity template(String templateId, ItemType itemType) {
        return BaseTemplateEntity.builder()
                .templateId(templateId)
                .itemType(itemType)
                .name(templateId)
                .defaultCoinPrice(100)
                .build();
    }
}
