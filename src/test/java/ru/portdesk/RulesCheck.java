package ru.portdesk;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Проверки, для которых достаточно JDK без подключения к БД. */
public final class RulesCheck {
    private static int total;
    private static void expect(boolean condition) {
        if (!condition) throw new AssertionError("case " + (total + 1));
        total++;
    }
    private static void invalid(Runnable check) {
        try {
            check.run();
            throw new AssertionError("case " + (total + 1));
        } catch (PortProblem expected) { total++; }
    }
    public static void main(String[] args) {
        total = 0;
        expect(PortRules.imo("8712348").equals("8712348"));
        invalid(() -> PortRules.imo("8712347"));
        invalid(() -> PortRules.imo("0000000"));
        expect(PortRules.login(" Reader.1 ").equals("reader.1"));
        invalid(() -> PortRules.login("пример"));
        expect(PortRules.integer("188", 1, 500, "Длина") == 188);
        invalid(() -> PortRules.integer("501", 1, 500, "Длина"));
        invalid(() -> PortRules.positiveId("0", "Причал"));
        expect(PortRules.filterDate("2026-12-11").equals(LocalDate.of(2026, 12, 11)));
        invalid(() -> PortRules.filterDate("2026-02-31"));
        LocalDateTime a = PortRules.scheduleTime("2026-12-11T14:00", "Прибытие");
        LocalDateTime d = a.plusHours(2);
        invalid(() -> PortRules.scheduleTime("2026-12-11T14:00:25", "Прибытие"));
        PortRules.validateTimes(a, d, a.plusMinutes(36));
        expect(PortRules.waitMinutes(a, a.plusMinutes(36)) == 36);
        invalid(() -> PortRules.validateTimes(a, a, null));
        invalid(() -> PortRules.validateTimes(a, d, d));
        PortRules.fits(188, 94, 188, 94);
        total++;
        invalid(() -> PortRules.fits(188, 99, 200, 94));
        invalid(() -> PortRules.checkPassword(null));
        invalid(() -> PortRules.checkPassword(" ".repeat(10)));
        invalid(() -> PortRules.checkPassword("a".repeat(9)));
        invalid(() -> PortRules.checkPassword("я".repeat(37)));
        invalid(() -> PortRules.checkPassword("⚓".repeat(9)));
        PortRules.checkPassword("я".repeat(36));
        total++;
        PortRules.checkPassword("a".repeat(10));
        total++;
        invalid(() -> PortRules.validateTimes(a, d, a.minusMinutes(1)));
        invalid(() -> PortRules.fits(189, 90, 188, 94));
        invalid(() -> PortRules.filterDate("2101-01-01"));
        invalid(() -> PortRules.required("а\u0000б", 30, "Имя"));
        invalid(() -> PortRules.positiveId("-1", "Судно"));
        expect(PortRules.filterDate("") == null);
        expect(PortRules.waitMinutes(d, d) == 0);
        System.out.println("Passed cases: " + total);
    }
}
