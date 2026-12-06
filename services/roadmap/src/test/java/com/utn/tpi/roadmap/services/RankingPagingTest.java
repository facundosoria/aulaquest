package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.RankingDtos.RankingRow;
import com.utn.tpi.roadmap.dtos.RankingDtos.RowProfile;
import com.utn.tpi.roadmap.dtos.RankingDtos.RowStats;
import com.utn.tpi.roadmap.dtos.RankingDtos.StaffCutoffs;
import com.utn.tpi.roadmap.dtos.RankingDtos.StaffRankingView;
import com.utn.tpi.roadmap.dtos.RankingDtos.StudentRankingView;
import com.utn.tpi.roadmap.models.RankingDataStatus;
import com.utn.tpi.roadmap.models.RankingEntry.Standing;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.models.RankingZone;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Recorte del ranking ya armado: la página nunca recalcula puesto, percentil, zona ni
 * cortes, y las marcas {@code cut} y {@code gap_before} se calculan contra la fila
 * previa del conjunto ordenado aunque esté en la página anterior.
 */
class RankingPagingTest {

    /** Inscriptos de la cohorte de prueba: con 12 el decil es de 1 fila (P90 = puesto 1, P10 = puesto 12). */
    private static final int TOTAL = 12;

    @Test
    @DisplayName("La página conserva puesto, percentil y zona de la cohorte, y los cortes siguen siendo los de toda ella")
    void pageKeepsTheStandingsOfTheWholeCohort() {
        StaffRankingView full = staffView(cohort(TOTAL));

        StaffRankingView page = RankingPaging.staff(full, request(1, 5, null, "", null));

        assertEquals(List.of(6, 7, 8, 9, 10), positions(page));
        assertEquals(List.of(58, 50, 42, 33, 25), page.rows().stream().map(RankingRow::percentile).toList());
        assertTrue(page.rows().stream().allMatch(row -> row.zone() == RankingZone.NONE));
        assertEquals(TOTAL, page.totalEnrolled());
        assertEquals(full.cutoffs(), page.cutoffs());
        assertEquals(12, page.paging().totalElements());
        assertEquals(3, page.paging().totalPages());
        assertEquals(1, page.paging().page());
        assertEquals(5, page.paging().size());
    }

    @Test
    @DisplayName("El número de fila del empate se conserva al paginar, buscar y ordenar")
    void tiedRowsKeepTheirDisplayPosition() {
        RankingRow first = row(UUID.randomUUID(), 1, 3, "Ana", "Paz", "1", 100).withDisplayPosition(1);
        RankingRow second = row(UUID.randomUUID(), 1, 3, "Beto", "Gil", "2", 100).withDisplayPosition(2);
        RankingRow last = row(UUID.randomUUID(), 3, 3, "Clara", "Luz", "3", 50).withDisplayPosition(3);
        StaffRankingView full = staffView(List.of(first, second, last));

        RankingRow paged = RankingPaging.staff(full, request(1, 1, null, "", null)).rows().getFirst();
        RankingRow found = RankingPaging.staff(full, request(0, 1, null, "Beto", null)).rows().getFirst();
        StaffRankingView reverse = RankingPaging.staff(full, request(0, 3, "pos,desc", "", null));

        assertEquals(2, paged.displayPosition());
        assertEquals(2, found.displayPosition());
        assertEquals(first.standing(), paged.standing());
        assertEquals(first.standing(), found.standing());
        assertEquals(List.of(3, 2, 1), reverse.rows().stream().map(RankingRow::displayPosition).toList());
    }

    @Test
    @DisplayName("El corte P90 se marca en la primera fila fuera de P90 aunque la fila previa esté en otra página")
    void cutMarksLookAtThePreviousRowAcrossPages() {
        StaffRankingView full = staffView(cohort(TOTAL));

        RankingRow second = RankingPaging.staff(full, request(1, 1, null, "", null)).rows().get(0);
        RankingRow last = RankingPaging.staff(full, request(2, 5, null, "", null)).rows().get(1);
        RankingRow first = RankingPaging.staff(full, request(0, 1, null, "", null)).rows().get(0);

        assertEquals(2, second.position());
        assertEquals(RankingZone.P90, second.cut());
        assertEquals(12, last.position());
        assertEquals(RankingZone.P10, last.cut());
        assertNull(first.cut());
        assertEquals(false, first.gapBefore());
    }

    @Test
    @DisplayName("Un empate no es un salto de puesto, pero el puesto que sigue sí")
    void gapBeforeSeesTheSkippedPlaces() {
        List<RankingRow> rows = new ArrayList<>(cohort(TOTAL));
        rows.set(1, row(rows.get(1).studentId(), 1, TOTAL, "Ana", "Paz", "L2", 100));
        rows.set(2, row(rows.get(2).studentId(), 3, TOTAL, "Beto", "Gil", "L3", 90));

        List<RankingRow> window = RankingPaging.staff(staffView(rows), request(0, 4, null, "", null)).rows();

        assertEquals(List.of(1, 1, 3, 4), window.stream().map(RankingRow::position).toList());
        assertEquals(List.of(false, false, true, false), window.stream().map(RankingRow::gapBefore).toList());
    }

    @Test
    @DisplayName("Ordenar por XP ascendente o pedir una página que no existe no rompe: la lista queda vacía con los totales")
    void sortAndPageBeyondTheEnd() {
        StaffRankingView full = staffView(cohort(TOTAL));

        StaffRankingView ascending = RankingPaging.staff(full, request(0, 3, "xp,asc", "", null));
        StaffRankingView beyond = RankingPaging.staff(full, request(50, 5, null, "", null));

        assertEquals(List.of(12, 11, 10), positions(ascending));
        assertTrue(beyond.rows().isEmpty());
        assertEquals(12, beyond.paging().totalElements());
        assertEquals(3, beyond.paging().totalPages());
    }

    @Test
    @DisplayName("Los valores nulos van al final en los dos sentidos y el empate se resuelve por puesto")
    void nullsGoLastAndTiesFollowThePosition() {
        List<RankingRow> rows = new ArrayList<>();
        for (int position = 1; position <= 4; position++) {
            Integer lost = position == 2 ? null : (position % 2 == 0 ? 1 : 0);
            rows.add(withLostLives(row(UUID.randomUUID(), position, 4, "N" + position, "A", "L" + position, 10),
                    lost));
        }

        List<Integer> asc = positions(RankingPaging.staff(staffView(rows), request(0, 10, "lost_lives,asc", "", null)));
        List<Integer> desc = positions(RankingPaging.staff(staffView(rows), request(0, 10, "lost_lives,desc", "", null)));

        assertEquals(List.of(1, 3, 4, 2), asc);
        assertEquals(List.of(4, 1, 3, 2), desc);
    }

    @Test
    @DisplayName("El nombre se ordena sin distinguir tildes ni mayúsculas, y el legajo como número")
    void nameAndFileNumberOrder() {
        List<RankingRow> rows = List.of(
                row(UUID.randomUUID(), 1, 4, "Zoe", "Perez", "100", 10),
                row(UUID.randomUUID(), 2, 4, "álvaro", "Ruiz", "9", 10),
                row(UUID.randomUUID(), 3, 4, "Alvaro", "Gil", "20", 10),
                row(UUID.randomUUID(), 4, 4, "Bruno", "Paz", null, 10));

        assertEquals(List.of(3, 2, 4, 1), positions(RankingPaging.staff(staffView(rows),
                request(0, 10, "name", "", null))));
        assertEquals(List.of(2, 3, 1, 4), positions(RankingPaging.staff(staffView(rows),
                request(0, 10, "file_number", "", null))));
    }

    @Test
    @DisplayName("Legajos numéricos y alfanuméricos mezclados se ordenan con un orden transitivo: números primero")
    void mixedFileNumbersHaveATransitiveOrder() {
        List<RankingRow> rows = List.of(
                row(UUID.randomUUID(), 1, 5, "A", "A", "2", 10),
                row(UUID.randomUUID(), 2, 5, "B", "B", "10x", 10),
                row(UUID.randomUUID(), 3, 5, "C", "C", "10", 10),
                row(UUID.randomUUID(), 4, 5, "D", "D", "007", 10),
                row(UUID.randomUUID(), 5, 5, "E", "E", "A1", 10));

        assertEquals(List.of(1, 4, 3, 2, 5), positions(RankingPaging.staff(staffView(rows),
                request(0, 10, "file_number,asc", "", null))));
        assertEquals(List.of(5, 2, 3, 4, 1), positions(RankingPaging.staff(staffView(rows),
                request(0, 10, "file_number,desc", "", null))));
    }

    @Test
    @DisplayName("Ordenar por legajo un lote grande y mezclado no viola el contrato del comparador")
    void sortingManyMixedFileNumbersNeverBreaksTheComparatorContract() {
        String[] samples = {"2", "10", "10x", "9", "x9", "007", "7", "1000000000000000000000", "A1", "a1", "b", "0"};
        List<RankingRow> rows = new ArrayList<>();
        for (int position = 1; position <= 120; position++) {
            rows.add(row(UUID.randomUUID(), position, 120, "N" + position, "A", samples[(position * 7) % samples.length],
                    10));
        }

        List<Integer> asc = positions(RankingPaging.staff(staffView(rows), request(0, 100, "file_number,asc", "", null)));
        List<Integer> desc = positions(RankingPaging.staff(staffView(rows), request(0, 100, "file_number,desc", "", null)));

        assertEquals(100, asc.size());
        assertEquals(100, desc.size());
        // Todos los numéricos van antes que todos los alfanuméricos.
        boolean seenText = false;
        for (int position : asc) {
            String file = rows.get(position - 1).profile().fileNumber();
            boolean numeric = file.chars().allMatch(c -> c >= '0' && c <= '9');
            assertTrue(!(seenText && numeric), "un legajo numérico quedó después de uno alfanumérico");
            seenText |= !numeric;
        }
    }

    @Test
    @DisplayName("La búsqueda ignora tildes y mayúsculas, prueba los dos órdenes del nombre, el legajo y el seudónimo")
    void searchMatchesNamesFileNumberAndPseudonym() {
        RankingRow sosa = row(UUID.randomUUID(), 1, 4, "Camila", "Sosa", "404909", 10);
        RankingRow perez = row(UUID.randomUUID(), 2, 4, "José María", "Pérez", "404910", 10);
        RankingRow unknown = new RankingRow(UUID.randomUUID(), "Estudiante #03", 10,
                new Standing(3, 40, RankingZone.NONE), stats(0, null));
        StaffRankingView full = staffView(List.of(sosa, perez, unknown));

        assertEquals(List.of(1), positions(RankingPaging.staff(full, request(0, 10, null, "SOSÁ", null))));
        assertEquals(List.of(2), positions(RankingPaging.staff(full, request(0, 10, null, "jose maria", null))));
        assertEquals(List.of(2), positions(RankingPaging.staff(full, request(0, 10, null, "perez jose", null))));
        assertEquals(List.of(1, 2), positions(RankingPaging.staff(full, request(0, 10, null, "4049", null))));
        assertEquals(List.of(3), positions(RankingPaging.staff(full, request(0, 10, null, "estudiante #03", null))));
        StaffRankingView none = RankingPaging.staff(full, request(0, 10, null, "nadie", null));
        assertTrue(none.rows().isEmpty());
        assertEquals(0, none.paging().totalElements());
        assertEquals(0, none.paging().totalPages());
        assertEquals(3, none.totalEnrolled());
    }

    @Test
    @DisplayName("cut y gap_before solo se calculan con el orden oficial y sin filtros; si no, se omiten")
    void marksAreOmittedOutsideTheOfficialUnfilteredOrder() {
        StaffRankingView full = staffView(cohort(TOTAL));

        List<RankingRow> official = RankingPaging.staff(full, request(0, 3, "pos,asc", "", null)).rows();
        List<List<RankingRow>> others = List.of(
                RankingPaging.staff(full, request(0, 3, "pos,desc", "", null)).rows(),
                RankingPaging.staff(full, request(0, 3, "xp,desc", "", null)).rows(),
                RankingPaging.staff(full, request(0, 3, null, "nombre", null)).rows(),
                RankingPaging.staff(full, request(0, 3, null, "", RankingZone.NONE)).rows());

        assertTrue(official.stream().allMatch(row -> row.gapBefore() != null));
        for (List<RankingRow> rows : others) {
            assertEquals(3, rows.size());
            assertTrue(rows.stream().allMatch(row -> row.cut() == null && row.gapBefore() == null));
        }
    }

    @Test
    @DisplayName("La búsqueda parte el texto en palabras: todas deben estar, en cualquier orden")
    void searchRequiresEveryWord() {
        RankingRow ana = row(UUID.randomUUID(), 1, 3, "Ana María", "Sosa", "404909", 10);
        RankingRow luis = row(UUID.randomUUID(), 2, 3, "Luis", "Sosa", "404910", 10);
        RankingRow pseudonym = new RankingRow(UUID.randomUUID(), "Estudiante #01", 10,
                new Standing(3, 0, RankingZone.NONE), stats(0, null));
        StaffRankingView full = staffView(List.of(ana, luis, pseudonym));

        assertEquals(List.of(1), positions(RankingPaging.staff(full, request(0, 10, null, "ana sosa", null))));
        assertEquals(List.of(1), positions(RankingPaging.staff(full, request(0, 10, null, "SOSA  maria", null))));
        assertEquals(List.of(2), positions(RankingPaging.staff(full, request(0, 10, null, "luis 404910", null))));
        assertEquals(List.of(1, 2), positions(RankingPaging.staff(full, request(0, 10, null, "sosa", null))));
        assertEquals(List.of(), positions(RankingPaging.staff(full, request(0, 10, null, "ana luis", null))));
        assertEquals(List.of(3), positions(RankingPaging.staff(full, request(0, 10, null, "estudiante #1", null))));
        assertEquals(List.of(3), positions(RankingPaging.staff(full, request(0, 10, null, "#01", null))));
    }

    @Test
    @DisplayName("El filtro de zona deja solo esa zona y total_elements cuenta el conjunto filtrado")
    void zoneFilter() {
        StaffRankingView full = staffView(cohort(TOTAL));

        StaffRankingView top = RankingPaging.staff(full, request(0, 10, null, "", RankingZone.P90));
        StaffRankingView middle = RankingPaging.staff(full, request(0, 4, null, "", RankingZone.NONE));

        assertEquals(List.of(1), positions(top));
        assertEquals(1, top.paging().totalElements());
        assertEquals(10, middle.paging().totalElements());
        assertEquals(3, middle.paging().totalPages());
        assertEquals(TOTAL, middle.totalEnrolled());
    }

    @Test
    @DisplayName("El alumno pagina solo la lista: su fila, el top 3, los últimos 3 y los cortes no cambian")
    void studentWindowOnlyTrimsTheList() {
        List<RankingRow> anonymous = new ArrayList<>();
        for (int position = 1; position <= TOTAL; position++) {
            anonymous.add(new RankingRow(null, "Estudiante #" + position, 100L - position,
                    new Standing(position, 50, RankingZone.NONE), stats(0, null)));
        }
        RankingRow me = anonymous.get(7);
        StudentRankingView full = new StudentRankingView(me, anonymous.subList(0, 3), anonymous.subList(9, 12), null,
                anonymous, TOTAL, RankingDataStatus.FRESH, Instant.parse("2026-10-15T12:00:00Z"), List.of(),
                RankingOrder.XP, null, null, null, null, null);

        StudentRankingView page = RankingPaging.student(full, request(2, 5, "xp,asc", "ignored", RankingZone.P10));

        assertEquals(List.of(11, 12), page.list().stream().map(RankingRow::position).toList());
        assertSame(me, page.me());
        assertEquals(full.top3(), page.top3());
        assertEquals(full.bottom3(), page.bottom3());
        assertEquals(TOTAL, page.totalEnrolled());
        assertEquals(12, page.paging().totalElements());
        assertEquals(3, page.paging().totalPages());
        assertTrue(page.list().stream().allMatch(row -> row.studentId() == null && row.cut() == null));
    }

    private static RankingPageRequest request(int page, int size, String sort, String query, RankingZone zone) {
        return RankingPageRequest.of(page, size, sort, query, zone == null ? null : zone.value());
    }

    private static List<Integer> positions(StaffRankingView view) {
        return view.rows().stream().map(RankingRow::position).toList();
    }

    private static StaffRankingView staffView(List<RankingRow> rows) {
        return new StaffRankingView(rows, new StaffCutoffs(RankingRules.p90Cutoff(TOTAL), RankingRules.p10Cutoff(TOTAL)),
                rows.size(), RankingDataStatus.FRESH, Instant.parse("2026-10-15T12:00:00Z"), List.of(),
                RankingOrder.XP, null, null, null, null);
    }

    private static List<RankingRow> cohort(int total) {
        List<RankingRow> rows = new ArrayList<>();
        for (int position = 1; position <= total; position++) {
            rows.add(row(UUID.randomUUID(), position, total, "Nombre" + position, "Apellido" + position,
                    "L" + position, 1000L - position));
        }
        return rows;
    }

    private static RankingRow row(UUID id, int position, int total, String first, String last, String file,
                                  long xp) {
        Standing standing = new Standing(position, RankingRules.percentileOf(position, total),
                RankingRules.zoneOf(position, total));
        return new RankingRow(id, null, xp, standing, stats(0, null), new RowProfile(first, last, file, null));
    }

    private static RankingRow withLostLives(RankingRow row, Integer lost) {
        return new RankingRow(row.studentId(), row.pseudonym(), row.xpTotal(), row.standing(), stats(0, lost),
                row.profile());
    }

    private static RowStats stats(int badges, Integer lost) {
        return new RowStats(1, 20, badges, lost, 0, 0, 0, 0, null, null, null, null);
    }
}
