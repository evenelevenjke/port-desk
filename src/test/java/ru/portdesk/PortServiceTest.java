package ru.portdesk;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK, properties = {
    "spring.datasource.url=jdbc:h2:mem:portdesk;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.jpa.hibernate.ddl-auto=create-drop", "port.demo=true"
})
@Transactional
class PortServiceTest {
    @Autowired PortService port;

    @Test void statisticsUseOnlyRecordedWaits() {
        Views.Stats stats = port.stats();
        assertEquals(9L, stats.calls());
        assertEquals(6L, stats.vessels());
        assertEquals(4L, stats.berths());
        assertEquals(36L, stats.averageWait());
        assertEquals(58L, stats.maxWait());
    }

    @Test void combinesFiltersAndLoadsCallById() {
        Views.Call call = assertDoesNotThrow(() ->
            port.calls(Map.of("q", "МАЯК", "status", "PLANNED", "from", "2026-12-12", "to", "2026-12-12")).getFirst());
        assertEquals("Маяк", call.vessel());
        assertEquals(call, port.call(call.id()));
    }

    @Test void readerCannotWriteEvenWithDirectServiceCall() {
        Views.User reader = port.user("reader");
        assertEquals(403, assertThrows(PortProblem.class, () -> port.saveCall(reader, 0, Map.of())).status);
    }

    @Test void rejectsConflictForExistingBerth() {
        Views.Call demo = port.calls(Map.of("q", "Северная звезда", "status", "PLANNED")).getFirst();
        assertEquals(409, assertThrows(PortProblem.class, () -> port.saveCall(port.user("dispatch"), 0,
            call(demo, demo.arrival().toString(), demo.departure().toString()))).status);
    }

    @Test void acceptsAdjacentIntervalsAndPersists() {
        Views.Call demo = port.calls(Map.of("q", "Северная звезда", "status", "PLANNED")).getFirst();
        port.saveCall(port.user("dispatch"), 0, call(demo,
                demo.departure().toString(), demo.departure().plusHours(2).toString()));
        assertEquals(1, port.calls(Map.of("q", "Проверка интервала")).size());
    }

    @Test void registrationCannotGrantAdminRights() {
        port.register(Map.of("login", "visitor1", "fullName", "Посетитель",
            "password", "Local-Reader42", "confirmation", "Local-Reader42", "role", "ADMIN"));
        assertEquals(Role.READER, port.user("visitor1").role());
        assertNotEquals("Local-Reader42", port.credentials("visitor1").passwordHash);
    }

    @Test void roleIsRecheckedForAnOpenSession() {
        Views.User operator = port.user("dispatch");
        port.changeRole(port.user("admin"), operator.id(), "READER");
        assertEquals(403, assertThrows(PortProblem.class,
            () -> port.saveShip(operator, 0, Map.of())).status);
    }

    @Test void administratorCannotDemoteSelf() {
        Views.User admin = port.user("admin");
        assertThrows(PortProblem.class, () -> port.changeRole(admin, admin.id(), "READER"));
    }

    @Test void protectsVesselWithHistory() {
        long id = port.calls(Map.of("status", "DEPARTED")).getFirst().vesselId();
        assertEquals(409, assertThrows(PortProblem.class,
            () -> port.delete(port.user("dispatch"), "vessels", id)).status);
    }

    @Test void filteredSearchTreatsWildcardsLiterally() {
        assertTrue(port.calls(Map.of("q", "%")).isEmpty());
        assertTrue(port.calls(Map.of("q", "_")).isEmpty());
    }

    @Test void createEditDeleteVisit() {
        Views.User operator = port.user("dispatch");
        Views.Call first = port.calls(Map.of("status", "PLANNED")).getFirst();
        var form = new java.util.HashMap<>(call(first, "2026-12-13T10:00", "2026-12-13T13:00"));
        port.saveCall(operator, 0, form);
        long id = port.calls(Map.of("q", "Проверка интервала")).getFirst().id();
        form.put("status", "ARRIVED");
        form.put("berthedAt", "2026-12-13T10:12");
        port.saveCall(operator, id, form);
        assertEquals("13.12.2026 10:12", port.call(id).berthedText());
        port.delete(operator, "calls", id);
        assertTrue(port.calls(Map.of("q", "Проверка интервала")).isEmpty());
    }

    @Test void rejectsMissingMooringTime() {
        var first = port.calls(Map.of("status", "PLANNED")).getFirst();
        var form = new java.util.HashMap<>(call(first, "2026-12-13T10:00", "2026-12-13T13:00"));
        form.put("status", "ARRIVED");
        assertEquals(400, assertThrows(PortProblem.class,
            () -> port.saveCall(port.user("dispatch"), 0, form)).status);
    }

    private static Map<String, String> call(Views.Call demo, String start, String end) {
        return Map.of("vesselId", Long.toString(demo.vesselId()), "berthId", Long.toString(demo.berthId()),
                "arrival", start, "departure", end, "status", "PLANNED", "purpose", "Проверка интервала");
    }
}
