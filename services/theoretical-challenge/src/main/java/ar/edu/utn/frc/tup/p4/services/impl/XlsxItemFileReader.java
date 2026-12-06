package ar.edu.utn.frc.tup.p4.services.impl;

import org.apache.poi.ooxml.POIXMLException;
import org.apache.poi.openxml4j.exceptions.OpenXML4JException;
import org.apache.poi.openxml4j.exceptions.OpenXML4JRuntimeException;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.util.XMLHelper;
import org.apache.poi.xssf.eventusermodel.ReadOnlySharedStringsTable;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;

import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.Set;

/**
 * HU108 - Lee un XLSX de preguntas: la primera hoja, con las mismas columnas que el CSV.
 *
 * <p>Es la solucion de fondo para Excel: un XLSX guarda el texto en Unicode, asi que el profesor no tiene que
 * acordarse de guardar como "CSV UTF-8", y las celdas numericas traen su tipo, sin separador de miles que
 * adivinar. Se lee el <b>valor</b> de cada celda y nunca la formula: de una celda con formula se toma el
 * resultado que Excel dejo guardado.</p>
 *
 * <p>La hoja se recorre en streaming con SAX ({@link XlsxSheetHandler}) y no con el modelo en memoria de POI,
 * que arma un objeto por celda: un archivo de 1 MiB comprimido puede expandirse mucho mas. Contra un archivo
 * comprimido malicioso ("zip bomb"), POI rechaza las entradas que se expanden mas de {@link #MIN_INFLATE_RATIO}
 * veces o que pasan {@link #MAX_ENTRY_BYTES}, y la lectura corta apenas pasa el tope de preguntas.</p>
 */
@Component
public class XlsxItemFileReader extends TabularItemFileReader {

    /** La extension del formato. */
    static final String EXTENSION = "xlsx";

    /**
     * Cuanto se puede expandir una entrada del zip: 0,01 es cien veces. Es el valor por defecto de POI, fijado
     * aca para que no dependa de otra parte de la aplicacion.
     */
    static final double MIN_INFLATE_RATIO = 0.01;

    /**
     * Lo maximo que puede ocupar una entrada del zip ya descomprimida (16 MiB). Una hoja de 200 preguntas ocupa
     * mucho menos; POI admite por defecto hasta 4 GiB.
     */
    static final long MAX_ENTRY_BYTES = 16L * 1024 * 1024;

    /** Cuantas preguntas admite un archivo: la lectura corta ahi, sin recorrer el resto de la hoja. */
    private final int maxQuestions;

    /**
     * Crea el lector y fija los limites de POI contra los zip bomb.
     *
     * <p>Los limites de {@link ZipSecureFile} son de toda la JVM; la aplicacion solo lee XLSX aca.</p>
     *
     * @param maxRows el tope de preguntas por archivo, {@code app.import.max-questions}
     */
    public XlsxItemFileReader(@Value("${app.import.max-questions}") final int maxRows) {
        super();
        this.maxQuestions = maxRows;
        // Ojo: estos limites valen para toda la JVM, no solo para este lector. Cualquier lectura de un archivo OOXML
        // con POI en la aplicacion los hereda; si otra feature lee XLSX, tiene que convivir con ellos.
        ZipSecureFile.setMinInflateRatio(MIN_INFLATE_RATIO);
        ZipSecureFile.setMaxEntrySize(MAX_ENTRY_BYTES);
    }

    /**
     * Lee archivos {@code .xlsx}. El {@code .xls} de Excel 97-2003 es otro formato y no se admite.
     *
     * @return {@code xlsx}
     */
    @Override
    public Set<String> extensions() {
        return Set.of(EXTENSION);
    }

    /**
     * Lee la primera hoja del libro.
     *
     * <p>Las celdas numericas llegan sin separador de miles y con punto decimal, asi que la convencion es
     * {@code DECIMAL_POINT}. Un numero escrito como texto se resuelve en {@link XlsxSheetHandler}.</p>
     *
     * <p>El paquete no se cierra con try-with-resources: {@code close()} guarda un paquete abierto desde memoria,
     * y lo que corresponde es {@code revert()}. Un rechazo armado al recorrer la hoja se relanza tal cual.</p>
     *
     * @param content el contenido del archivo
     * @return la planilla
     * @throws ResponseStatusException 400 {@code item_import.file.malformed} si no es un XLSX que se pueda leer
     */
    @Override
    @SuppressWarnings({"PMD.CloseResource", "PMD.PreserveStackTrace"})
    protected Sheet sheetOf(final byte[] content) {
        OPCPackage workbook = null;
        try {
            workbook = OPCPackage.open(new ByteArrayInputStream(content));
            final XSSFReader reader = new XSSFReader(workbook);
            final Iterator<InputStream> sheets = reader.getSheetsData();
            if (!sheets.hasNext()) {
                throw FileRejections.of(FileRejections.EMPTY, "");
            }
            final XlsxSheetHandler handler = new XlsxSheetHandler(new ReadOnlySharedStringsTable(workbook), maxQuestions);
            try (InputStream sheet = sheets.next()) {
                final XMLReader parser = XMLHelper.newXMLReader();
                parser.setContentHandler(handler);
                parser.parse(new InputSource(sheet));
            }
            return handler.sheet();
        } catch (SAXException failed) {
            // Un rechazo armado al recorrer la hoja (demasiadas filas, encabezado) puede llegar envuelto.
            if (failed.getException() instanceof ResponseStatusException rejection) {
                throw rejection;
            }
            throw FileRejections.of(FileRejections.MALFORMED, failed);
        } catch (IOException | OpenXML4JException | OpenXML4JRuntimeException | POIXMLException
                 | ParserConfigurationException | IllegalArgumentException malformed) {
            // Un CSV o un .xls renombrado, un zip roto o un zip bomb: POI avisa con cualquiera de estas.
            throw FileRejections.of(FileRejections.MALFORMED, malformed);
        } finally {
            if (workbook != null) {
                // revert y no close: cerrar un paquete abierto desde memoria intenta guardarlo.
                workbook.revert();
            }
        }
    }
}
