package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportDocument;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportQuestion;
import ar.edu.utn.frc.tup.p4.services.ItemFileExporter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import java.util.List;

/** HU114 - Respaldo completo de cualquier tipo del banco, sin convertir sus criterios. */
@Component
@RequiredArgsConstructor
public class JsonItemFileExporter implements ItemFileExporter {
    /** Mapper Jackson 3 de la aplicacion. */
    private final ObjectMapper mapper;

    /** @return extension JSON */
    @Override
    public String format() {
        return "json";
    }

    /** @return MIME JSON */
    @Override
    public String contentType() {
        return "application/json";
    }

    /**
     * @param questions preguntas autorizadas
     * @return documento con schema_version y contenido completo
     */
    @Override
    public byte[] export(final List<ItemExportQuestion> questions) {
        return mapper.writerWithDefaultPrettyPrinter()
                .writeValueAsBytes(new ItemExportDocument(ItemExportDocument.SCHEMA_VERSION, questions));
    }
}
