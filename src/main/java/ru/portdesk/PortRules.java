package ru.portdesk;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/** Проверки входных значений и инварианты расписания, независимые от хранилища. */
final class PortRules {
    private PortRules() {}

    static String required(String value, int limit, String field) {
        String clean = value == null ? "" : value.strip();
        if (clean.isBlank() || clean.length() > limit || clean.codePoints().anyMatch(Character::isISOControl)) {
            throw new PortProblem("Поле «" + field + "» должно содержать от 1 до " + limit + " символов.");
        }
        return clean;
    }

    /** Проверяет число символов Unicode и размер пароля в байтах UTF-8 для BCrypt. */
    static void checkPassword(String password) {
        if (password == null || password.isBlank() || password.codePointCount(0, password.length()) < 10
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new PortProblem("Введите не менее 10 символов, включая хотя бы один непробельный. Максимум — 72 байта UTF-8.");
        }
    }

    static String login(String value) {
        String clean = required(value, 32, "Логин").toLowerCase(Locale.ROOT);
        if (!clean.matches("[a-z0-9._-]{3,32}")) {
            throw new PortProblem("Логин: от 3 до 32 строчных латинских букв, цифр или знаков . _ -");
        }
        return clean;
    }

    /** Сверяет контрольную цифру с остатком от деления взвешенной суммы на десять. */
    static String imo(String value) {
        String clean = required(value, 7, "IMO");
        if (!clean.matches("[0-9]{7}")) throw new PortProblem("Номер IMO должен состоять из семи цифр.");
        int sum = 0;
        for (int i = 0; i < 6; i++) sum += (clean.charAt(i) - '0') * (7 - i);
        if (sum % 10 != clean.charAt(6) - '0' || clean.equals("0000000")) {
            throw new PortProblem("Контрольная цифра IMO не совпадает. Проверьте номер судна.");
        }
        return clean;
    }

    static int integer(String value, int min, int max, String field) {
        try {
            int number = Integer.parseInt(value);
            if (number >= min && number <= max) return number;
        } catch (NumberFormatException ignored) {
            // Один ответ для неверного формата и значения вне допустимого диапазона.
        }
        throw new PortProblem("Поле «" + field + "» должно быть целым числом от " + min + " до " + max + ".");
    }

    static long positiveId(String value, String field) {
        try {
            long id = Long.parseLong(value);
            if (id > 0) return id;
        } catch (NumberFormatException ignored) {
            // Идентификатор также проверяется при прямом обращении к API.
        }
        throw new PortProblem("Укажите корректное значение поля «" + field + "».");
    }

    /** Разбирает местное время порта с точностью до минуты в диапазоне 2000–2100 гг. */
    static LocalDateTime scheduleTime(String value, String label) {
        try {
            LocalDateTime parsed = LocalDateTime.parse(value);
            if (parsed.getYear() >= 2000 && parsed.getYear() <= 2100 && parsed.getSecond() == 0
                    && parsed.getNano() == 0) return parsed;
        } catch (java.time.DateTimeException | NullPointerException ignored) {
            // Для любого неверного времени сообщение содержит название поля.
        }
        throw new PortProblem("Укажите дату и время поля «" + label + "» с точностью до минуты.");
    }

    static LocalDate filterDate(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            LocalDate date = LocalDate.parse(value);
            if (date.getYear() >= 2000 && date.getYear() <= 2100) return date;
        } catch (java.time.DateTimeException ignored) {
            // Верхняя дата используется для вычисления исключающей границы.
        }
        throw new PortProblem("Дата фильтра должна быть в диапазоне 2000–2100.");
    }

    /** Время швартовки, если оно указано, должно лежать в полуинтервале от прибытия до отправления. */
    static void validateTimes(LocalDateTime arrival, LocalDateTime departure, LocalDateTime berthedAt) {
        if (!departure.isAfter(arrival)) throw new PortProblem("Отправление должно быть позже прибытия.");
        if (berthedAt != null && (berthedAt.isBefore(arrival) || !berthedAt.isBefore(departure))) {
            throw new PortProblem("Время швартовки должно попадать в интервал судозахода.");
        }
    }

    /** Сопоставляет длины в метрах и вертикальные размеры в дециметрах. */
    static void fits(int shipLength, int shipDraft, int berthLength, int berthDepth) {
        if (shipLength > berthLength || shipDraft > berthDepth) {
            throw new PortProblem("Причал не подходит по длине или глубине. Выберите другой причал.");
        }
    }

    /** Вычисляет полные минуты от прибытия до фактической швартовки. */
    static long waitMinutes(LocalDateTime arrival, LocalDateTime berthedAt) {
        return ChronoUnit.MINUTES.between(arrival, berthedAt);
    }

    static <E extends Enum<E>> E option(Class<E> type, String value, String field) {
        try { return Enum.valueOf(type, value); }
        catch (IllegalArgumentException | NullPointerException error) {
            throw new PortProblem("Укажите корректное значение поля «" + field + "».");
        }
    }
}

/** Ожидаемая ошибка ввода или доступа с кодом ответа HTTP. */
class PortProblem extends RuntimeException {
    final int status;
    PortProblem(String message) { this(400, message); }
    PortProblem(int status, String message) { super(message); this.status = status; }
}
