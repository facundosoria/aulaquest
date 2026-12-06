package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.RankingDtos.PageInfo;
import com.utn.tpi.roadmap.dtos.RankingDtos.RankingRow;
import com.utn.tpi.roadmap.dtos.RankingDtos.StaffRankingView;
import com.utn.tpi.roadmap.dtos.RankingDtos.StudentRankingView;
import com.utn.tpi.roadmap.models.RankingZone;

import java.text.Collator;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Recorta a una ventana el ranking ya armado. Va después de armar la vista
 * completa (caché de respaldo incluida), así que {@code position}, {@code percentile}
 * y {@code zone} de cada fila, los cortes y la comparación del curso son los de toda
 * la cohorte o comisión, nunca los de la página. Lo que ahorra es la respuesta y el
 * trabajo del cliente; el armado del ranking en el servidor es el mismo.
 */
@SuppressWarnings("PMD.CommentSize")
final class RankingPaging {

    /** Idioma del orden por nombre y de la búsqueda. */
    private static final Locale ES = Locale.forLanguageTag("es");

    /** Marcas diacríticas que deja la descomposición NFD. */
    private static final Pattern MARKS = Pattern.compile("\\p{M}");

    /** Ceros a la izquierda de un número de seudónimo (#01 = #1). */
    private static final Pattern PSEUDONYM_ZEROS = Pattern.compile("#0+(?=\\d)");

    /** Separador de las palabras de la búsqueda. */
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private RankingPaging() {
    }

    /**
     * Ventana de la vista del profesor: filtra por zona y texto, ordena y recorta.
     * Con el orden oficial y sin filtros, cada fila lleva {@code cut} y
     * {@code gap_before} contra la fila previa, aunque esté en la página anterior;
     * con otro orden o filtro esas marcas no tienen sentido y se omiten.
     * @param full vista completa, con perfiles
     * @param request ventana pedida
     * @return la misma vista con solo las filas de la página y sus metadatos
     */
    static StaffRankingView staff(StaffRankingView full, RankingPageRequest request) {
        List<RankingRow> matching = new ArrayList<>(full.rows().stream()
                .filter(row -> request.zone() == null || row.zone() == request.zone())
                .filter(matches(request.query()))
                .toList());
        matching.sort(comparatorOf(request.sort()));
        int total = matching.size();
        int from = (int) Math.min((long) request.page() * request.size(), total);
        int to = Math.min(from + request.size(), total);
        boolean official = request.sort().equals(RankingPageRequest.Sort.OFFICIAL)
                && request.query().isEmpty() && request.zone() == null;
        List<RankingRow> window = new ArrayList<>(to - from);
        for (int i = from; i < to; i++) {
            RankingRow row = matching.get(i);
            boolean startsRisk = full.cutoffs() != null && i + 1 == full.cutoffs().p10();
            window.add(official ? marked(row, i == 0 ? null : matching.get(i - 1), startsRisk) : row);
        }
        return new StaffRankingView(List.copyOf(window), full.cutoffs(), full.totalEnrolled(), full.dataStatus(),
                full.generatedAt(), full.availableGroups(), full.rankingOrder(), full.roadmapId(), full.comparison(),
                paging(request, total), full.rules());
    }

    /**
     * Ventana de la vista del alumno: solo recorta {@code list} por puesto. No
     * filtra ni cambia el orden oficial; {@code me}, {@code top3},
     * {@code bottom3} y {@code cutoffs} no cambian.
     * @param full vista completa
     * @param request ventana pedida; solo cuentan {@code page} y {@code size}
     * @return la misma vista con solo las filas de la página en {@code list}
     */
    static StudentRankingView student(StudentRankingView full, RankingPageRequest request) {
        int total = full.list().size();
        int from = (int) Math.min((long) request.page() * request.size(), total);
        int to = Math.min(from + request.size(), total);
        return new StudentRankingView(full.me(), full.top3(), full.bottom3(), full.cutoffs(),
                List.copyOf(full.list().subList(from, to)), full.totalEnrolled(), full.dataStatus(),
                full.generatedAt(), full.availableGroups(), full.rankingOrder(), full.roadmapId(),
                full.comparison(), paging(request, total), full.visibility(), full.rules());
    }

    private static PageInfo paging(RankingPageRequest request, int total) {
        return new PageInfo(request.page(), request.size(), total,
                (int) Math.ceil(total / (double) request.size()));
    }

    /**
     * Marca de corte y de salto contra la fila previa, como las dibuja el front: el
     * corte p90 abre la primera fila que ya no es P90; el p10, la primera que lo es.
     * @param row fila de la página
     * @param previous fila previa del conjunto ordenado, o null si es la primera
     * @param firstRiskRow si la fila abre el tramo de riesgo
     * @return la fila con sus marcas
     */
    private static RankingRow marked(RankingRow row, RankingRow previous, boolean firstRiskRow) {
        if (previous == null) {
            return row.withMarks(null, false);
        }
        RankingZone cut = null;
        if (previous.zone() == RankingZone.P90 && row.zone() != RankingZone.P90) {
            cut = RankingZone.P90;
        } else if (firstRiskRow && row.zone() == RankingZone.P10) {
            cut = RankingZone.P10;
        }
        return row.withMarks(cut, row.position() - previous.position() > 1);
    }

    /**
     * Búsqueda por nombre, apellido o legajo, sin distinguir mayúsculas ni tildes.
     * El texto se parte en palabras y todas deben aparecer, en cualquier orden y
     * campo. Las filas sin perfil (Users no respondió) se buscan por su seudónimo.
     * @param query texto buscado; vacío no filtra
     * @return filtro de filas
     */
    private static Predicate<RankingRow> matches(String query) {
        String folded = fold(query);
        if (folded.isEmpty()) {
            return row -> true;
        }
        String[] words = WHITESPACE.split(folded);
        return row -> {
            String haystack = fold(nameOf(row) + " " + Objects.toString(fileNumberOf(row), ""));
            return Arrays.stream(words).allMatch(haystack::contains);
        };
    }

    private static String nameOf(RankingRow row) {
        if (row.profile() == null) {
            return row.pseudonym() == null ? "" : row.pseudonym();
        }
        return join(row.profile().firstNames(), row.profile().lastNames());
    }

    private static String join(String first, String second) {
        return ((first == null ? "" : first) + " " + (second == null ? "" : second)).strip();
    }

    private static String fold(String text) {
        String plain = MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("");
        return PSEUDONYM_ZEROS.matcher(plain.toLowerCase(ES)).replaceAll("#").strip();
    }

    /**
     * Orden pedido. Los valores nulos van siempre al final, sea cual sea el sentido, y
     * el empate se resuelve por puesto ascendente, como la tabla del front.
     * @param sort campo y sentido
     * @return comparador de filas
     */
    private static Comparator<RankingRow> comparatorOf(RankingPageRequest.Sort sort) {
        Collator collator = Collator.getInstance(ES);
        collator.setStrength(Collator.PRIMARY);
        boolean asc = sort.ascending();
        Comparator<RankingRow> primary = switch (sort.field()) {
            case POS -> ordered(row -> Objects.requireNonNullElse(row.displayPosition(), row.position()),
                    Integer::compare, asc);
            case NAME -> ordered(RankingPaging::nameOf, collator::compare, asc);
            case FILE_NUMBER -> ordered(RankingPaging::fileNumberOf, (a, b) -> compareFileNumbers(a, b, collator), asc);
            case LEVEL -> ordered(row -> row.stats().level(), Integer::compare, asc);
            case XP -> ordered(RankingRow::xpTotal, Long::compare, asc);
            case BADGES -> ordered(row -> row.stats().badges(), Integer::compare, asc);
            case MANDATORY -> ordered(row -> row.stats().mandatoryPassedPct(), Integer::compare, asc);
            case LOST_LIVES -> ordered(row -> row.stats().lostLives(), Integer::compare, asc);
            case PERCENTILE -> ordered(RankingRow::percentile, Integer::compare, asc);
            case ZONE -> ordered(row -> zoneRank(row.zone()), Integer::compare, asc);
            case AVG_SCORE -> ordered(row -> row.stats().avgScore(), Double::compare, asc);
        };
        return primary.thenComparingInt(RankingRow::position);
    }

    private static <T> Comparator<RankingRow> ordered(Function<RankingRow, T> key, Comparator<T> natural,
                                                      boolean ascending) {
        return (a, b) -> {
            T keyA = key.apply(a);
            T keyB = key.apply(b);
            if (keyA == null || keyB == null) {
                return keyA == null ? (keyB == null ? 0 : 1) : -1;
            }
            int cmp = natural.compare(keyA, keyB);
            return ascending ? cmp : -cmp;
        };
    }

    private static String fileNumberOf(RankingRow row) {
        String fileNumber = row.profile() == null ? null : row.profile().fileNumber();
        return fileNumber == null || fileNumber.isBlank() ? null : fileNumber.strip();
    }

    /**
     * Orden total de legajos: primero los que son solo dígitos, por valor y sin
     * límite de largo; después el resto, como texto. Cada legajo cae en un solo grupo,
     * así que el orden es transitivo aunque convivan formatos (2, 10, 10x).
     * @param a un legajo
     * @param b otro legajo
     * @param collator comparador de texto
     * @return negativo, cero o positivo
     */
    private static int compareFileNumbers(String a, String b, Collator collator) {
        boolean numericA = isAsciiNumber(a);
        boolean numericB = isAsciiNumber(b);
        if (numericA != numericB) {
            return numericA ? -1 : 1;
        }
        if (!numericA) {
            return collator.compare(a, b);
        }
        String digitsA = a.replaceFirst("^0+(?=.)", "");
        String digitsB = b.replaceFirst("^0+(?=.)", "");
        return digitsA.length() == digitsB.length()
                ? digitsA.compareTo(digitsB) : Integer.compare(digitsA.length(), digitsB.length());
    }

    private static boolean isAsciiNumber(String text) {
        return text.chars().allMatch(c -> c >= '0' && c <= '9');
    }

    private static int zoneRank(RankingZone zone) {
        return switch (zone) {
            case P90 -> 0;
            case NONE -> 1;
            case P10 -> 2;
        };
    }
}
