package ar.edu.utn.frc.tup.p4.dtos.accounting;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AccountingEquipSummaryDtoTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    @DisplayName("Reads camelCase fields and ignores unknown ones")
    void readsCamelCase() throws Exception {
        AccountingEquipSummaryDto dto = mapper.readValue(
                "{\"currentLives\":2,\"reservedLives\":1,\"equippedItems\":[]}", AccountingEquipSummaryDto.class);

        assertThat(dto).isEqualTo(new AccountingEquipSummaryDto(2, 1));
    }

    @Test
    @DisplayName("Reads snake_case fields")
    void readsSnakeCase() throws Exception {
        AccountingEquipSummaryDto dto = mapper.readValue(
                "{\"current_lives\":3,\"reserved_lives\":0}", AccountingEquipSummaryDto.class);

        assertThat(dto).isEqualTo(new AccountingEquipSummaryDto(3, 0));
    }

    @Test
    @DisplayName("Missing fields stay null so the client can reject them instead of assuming 0 lives")
    void missingFieldsStayNull() throws Exception {
        AccountingEquipSummaryDto dto = mapper.readValue("{}", AccountingEquipSummaryDto.class);

        assertThat(dto.currentLives()).isNull();
        assertThat(dto.reservedLives()).isNull();
    }
}
