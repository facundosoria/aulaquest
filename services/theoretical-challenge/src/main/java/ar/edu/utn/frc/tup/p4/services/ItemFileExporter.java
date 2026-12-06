package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportQuestion;
import java.util.List;

/** HU114 - Strategy de salida, simetrica a ItemFileReader: un bean por formato. */
public interface ItemFileExporter {
    /** @return nombre canonico de formato y extension, sin punto */
    String format();

    /** @return tipo MIME del archivo, con codificacion cuando corresponda */
    String contentType();

    /**
     * Genera el archivo completo; rechaza conversiones con perdida antes de devolver una descarga.
     * @param questions contenido autorizado y acotado por el servicio
     * @return archivo en UTF-8
     */
    byte[] export(List<ItemExportQuestion> questions);

    /**
     * Si el formato puede escribir una pregunta sin perder datos. Por defecto la exporta sola; un formato caro de armar
     * (XLSX) lo reemplaza por las mismas reglas sin generar el archivo.
     * @param question pregunta autorizada
     * @throws ar.edu.utn.frc.tup.p4.exceptions.TheoryException {@code THEORY_ITEM_EXPORT_NOT_REPRESENTABLE} con el motivo
     */
    default void requireWritable(final ItemExportQuestion question) {
        export(List.of(question));
    }
}
