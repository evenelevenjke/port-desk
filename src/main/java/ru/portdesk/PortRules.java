package ru.portdesk;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/** Проверки входных значений и инварианты расписания, независимые от хранилища. */
final class PortRules {
    /** Запрещает создание экземпляров класса статических проверок. */
    private PortRules() {}

    /**
     * Удаляет пробелы по краям и проверяет обязательное текстовое поле.
     *
     * @param value значение из формы
     * @param limit максимальная длина в единицах UTF-16
     * @param field название поля для сообщения об ошибке
     * @return очищенная строка
     * @throws PortProblem если строка пуста, превышает лимит или содержит управляющие символы
     */
    static String required(String value, int limit, String field) {
        String clean = value == null ? "" : value.strip();
        if (clean.isBlank() || clean.length() > limit || clean.codePoints().anyMatch(Character::isISOControl)) {
            throw new PortProblem("Поле «" + field + "» должно содержать от 1 до " + limit + " символов.");
        }
        return clean;
    }

    /**
     * Проверяет длину пароля до передачи в BCrypt.
     *
     * @param password пароль без обрезки пробелов
     * @throws PortProblem если пароль пуст, состоит из пробелов, короче 10 кодовых точек или длиннее 72 байт UTF-8
     */
    static void checkPassword(String password) {
        if (password == null || password.isBlank() || password.codePointCount(0, password.length()) < 10
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new PortProblem("Введите не менее 10 символов, включая хотя бы один непробельный. Максимум — 72 байта UTF-8.");
        }
    }

    /**
     * Приводит логин к нижнему регистру и проверяет алфавит.
     *
     * @param value логин из формы регистрации
     * @return нормализованный логин длиной от 3 до 32 символов
     * @throws PortProblem если логин содержит недопустимые символы или нарушает ограничение длины
     */
    static String login(String value) {
        String clean = required(value, 32, "Логин").toLowerCase(Locale.ROOT);
        if (!clean.matches("[a-z0-9._-]{3,32}")) {
            throw new PortProblem("Логин: от 3 до 32 строчных латинских букв, цифр или знаков . _ -");
        }
        return clean;
    }

    /**
     * Умножает первые шесть цифр на веса от 7 до 2 и сверяет остаток от деления суммы на 10 с седьмой цифрой.
     *
     * @param value номер судна без префикса IMO
     * @return семизначный номер с сохранением ведущих нулей
     * @throws PortProblem если нарушен формат, не совпала контрольная цифра или все цифры нулевые
     */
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

    /**
     * Разбирает целое число в заданном диапазоне.
     *
     * @param value исходная строка
     * @param min нижняя граница включительно
     * @param max верхняя граница включительно
     * @param field название поля
     * @return проверенное число
     * @throws PortProblem если строка не задаёт целое число в допустимых пределах
     */
    static int integer(String value, int min, int max, String field) {
        try {
            int number = Integer.parseInt(value);
            if (number >= min && number <= max) return number;
        } catch (NumberFormatException ignored) {
            // Один ответ для неверного формата и значения вне допустимого диапазона.
        }
        throw new PortProblem("Поле «" + field + "» должно быть целым числом от " + min + " до " + max + ".");
    }

    /**
     * Проверяет идентификатор связанной записи.
     *
     * @param value строка с ключом записи
     * @param field подпись поля
     * @return положительный идентификатор
     * @throws PortProblem если ключ отсутствует, не является числом типа long или меньше единицы
     */
    static long positiveId(String value, String field) {
        try {
            long id = Long.parseLong(value);
            if (id > 0) return id;
        } catch (NumberFormatException ignored) {
            // Идентификатор также проверяется при прямом обращении к API.
        }
        throw new PortProblem("Укажите корректное значение поля «" + field + "».");
    }

    /**
     * Разбирает местное время порта с точностью до минуты.
     *
     * @param value локальная дата и время ISO 8601
     * @param label название поля
     * @return момент без часового пояса
     * @throws PortProblem если год вне диапазона 2000–2100, формат неверен или указаны ненулевые секунды либо доли секунды
     */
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

    /**
     * Разбирает необязательную границу поиска по дате прибытия.
     *
     * @param value дата в формате {@code yyyy-MM-dd}
     * @return дата или {@code null} для пустой границы
     * @throws PortProblem если непустая дата некорректна или год вне диапазона 2000–2100
     */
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

    /**
     * Проверяет порядок событий. Швартовка допустима в момент прибытия и до отправления.
     *
     * @param arrival прибытие
     * @param departure отправление
     * @param berthedAt фактическая швартовка или {@code null}
     * @throws PortProblem если продолжительность неположительна или швартовка вне интервала
     */
    static void validateTimes(LocalDateTime arrival, LocalDateTime departure, LocalDateTime berthedAt) {
        if (!departure.isAfter(arrival)) throw new PortProblem("Отправление должно быть позже прибытия.");
        if (berthedAt != null && (berthedAt.isBefore(arrival) || !berthedAt.isBefore(departure))) {
            throw new PortProblem("Время швартовки должно попадать в интервал судозахода.");
        }
    }

    /**
     * Сравнивает длину судна и его осадку с ограничениями причала. Равенство допустимо.
     *
     * @param shipLength длина судна в метрах
     * @param shipDraft осадка в дециметрах
     * @param berthLength длина причала в метрах
     * @param berthDepth глубина у причала в дециметрах
     * @throws PortProblem если судно длиннее причала или осадка превышает глубину
     */
    static void fits(int shipLength, int shipDraft, int berthLength, int berthDepth) {
        if (shipLength > berthLength || shipDraft > berthDepth) {
            throw new PortProblem("Причал не подходит по длине или глубине. Выберите другой причал.");
        }
    }

    /**
     * Вычисляет время ожидания по двум зарегистрированным отметкам.
     *
     * @param arrival прибытие
     * @param berthedAt фактическая швартовка
     * @return число полных минут от прибытия до швартовки
     */
    static long waitMinutes(LocalDateTime arrival, LocalDateTime berthedAt) {
        return ChronoUnit.MINUTES.between(arrival, berthedAt);
    }

    /**
     * Ищет константу перечисления по точному имени с учётом регистра.
     *
     * @param <E> тип допустимых значений
     * @param type класс перечисления
     * @param value имя константы из формы
     * @param field название поля
     * @return найденная константа
     * @throws PortProblem если значение отсутствует или неизвестно
     */
    static <E extends Enum<E>> E option(Class<E> type, String value, String field) {
        try { return Enum.valueOf(type, value); }
        catch (IllegalArgumentException | NullPointerException error) {
            throw new PortProblem("Укажите корректное значение поля «" + field + "».");
        }
    }
}

/** Ожидаемая ошибка ввода или доступа с кодом ответа HTTP. */
class PortProblem extends RuntimeException {
    /** Код HTTP, который контроллер передаёт клиенту. */
    final int status;

    /**
     * Создаёт ошибку ввода с кодом HTTP 400.
     *
     * @param message сообщение для пользователя
     */
    PortProblem(String message) { this(400, message); }

    /**
     * Создаёт ошибку приложения с указанным статусом.
     *
     * @param status код HTTP
     * @param message сообщение для пользователя
     */
    PortProblem(int status, String message) { super(message); this.status = status; }
}
