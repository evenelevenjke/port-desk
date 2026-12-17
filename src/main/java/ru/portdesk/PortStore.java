package ru.portdesk;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Выполняет параметризованные JPQL-запросы и преобразует сущности в экранные модели. */
@Repository
class PortStore {
    /** Основа запроса журнала с одновременной загрузкой судна и причала. */
    private static final String CALL = "select c from PortCall c join fetch c.vessel join fetch c.berth";

    /** Контекст JPA текущей транзакции. */
    @PersistenceContext private EntityManager db;

    /**
     * Блокирует общую строку расписания до завершения транзакции.
     * Последующий запрос проверяет занятость после завершения предыдущей записи.
     *
     * @throws PortProblem если служебная строка отсутствует (503)
     * @see ScheduleLock
     */
    void lock() {
        if (db.find(ScheduleLock.class, 1, LockModeType.PESSIMISTIC_WRITE) == null) {
            throw new PortProblem(503, "Расписание временно недоступно. Обратитесь к администратору.");
        }
    }

    /** Создаёт строку с ключом 1 при первом запуске. */
    void initializeLock() {
        if (db.find(ScheduleLock.class, 1) == null) db.persist(new ScheduleLock(1));
    }

    /**
     * Читает признак первичного заполнения справочников.
     *
     * @return служебная запись или {@code null} до инициализации
     */
    ScheduleLock seedState() { return db.find(ScheduleLock.class, 1); }

    /**
     * Регистрирует новую сущность в контексте JPA.
     *
     * @param entity объект для сохранения
     */
    void add(Object entity) { db.persist(entity); }

    /**
     * Помечает управляемую сущность для удаления.
     *
     * @param entity объект из текущего контекста JPA
     */
    void delete(Object entity) { db.remove(entity); }

    /** Отправляет накопленные изменения в БД для проверки ограничений до завершения транзакции. */
    void flush() { db.flush(); }

    /**
     * Ищет сущность по первичному ключу.
     *
     * @param <T> тип сущности
     * @param type класс сущности JPA
     * @param id ключ записи
     * @return сущность в текущем контексте JPA
     * @throws PortProblem если запись отсутствует (404)
     */
    <T> T get(Class<T> type, long id) {
        T result = db.find(type, id);
        if (result == null) throw new PortProblem(404, "Запись не найдена. Вернитесь к списку и обновите его.");
        return result;
    }

    /**
     * Загружает судозаход, судно и причал одним запросом.
     *
     * @param id ключ судозахода
     * @return карточка судозахода
     * @throws PortProblem если запись отсутствует (404)
     */
    Views.Call call(long id) {
        return db.createQuery(CALL + " where c.id = :id", PortCall.class).setParameter("id", id)
                .getResultList().stream().findFirst().map(Views::call)
                .orElseThrow(() -> new PortProblem(404, "Судозаход не найден."));
    }

    /**
     * Ищет пользователя по точному совпадению логина.
     *
     * @param login нормализованный логин
     * @return учётная запись или {@code null}
     */
    PortUser findUser(String login) {
        return db.createQuery("select u from PortUser u where u.login = :login", PortUser.class)
                .setParameter("login", login).getResultList().stream().findFirst().orElse(null);
    }

    /**
     * Читает учётные записи в порядке логинов.
     *
     * @return список пользователей без хешей паролей
     */
    List<Views.User> users() {
        return db.createQuery("select u from PortUser u order by u.login", PortUser.class)
                .getResultList().stream().map(Views::user).toList();
    }

    /**
     * Подсчитывает записи справочника.
     *
     * @param type класс сущности JPA
     * @return число записей указанного типа
     */
    long count(Class<?> type) {
        return db.createQuery("select count(e) from " + type.getSimpleName() + " e", Long.class).getSingleResult();
    }

    /**
     * Проверяет наличие записей журнала с любым статусом.
     *
     * @param relation имя связи, заданное сервисом, {@code vessel} или {@code berth}
     * @param id ключ судна или причала
     * @return {@code true}, если объект хотя бы раз упомянут в журнале
     */
    boolean hasCalls(String relation, long id) {
        return db.createQuery("select c.id from PortCall c where c." + relation + ".id = :id", Long.class)
                .setParameter("id", id).setMaxResults(1).getResultList().size() == 1;
    }

    /**
     * Выбирает активные заходы для повторной проверки размеров.
     *
     * @param relation имя связи, заданное сервисом, {@code vessel} или {@code berth}
     * @param id ключ судна или причала
     * @return связанные заходы с загруженными судном и причалом
     */
    List<PortCall> related(String relation, long id) {
        return db.createQuery(CALL + " where c." + relation + ".id = :id and c.status in :active", PortCall.class)
                .setParameter("id", id).setParameter("active", activeStatuses()).getResultList();
    }

    /**
     * Определяет состояния, при которых причал и судно считаются занятыми.
     *
     * @return статусы «Запланирован» и «У причала»
     */
    private static List<CallStatus> activeStatuses() { return List.of(CallStatus.PLANNED, CallStatus.ARRIVED); }

    /**
     * Ищет другой активный заход того же судна или на том же причале.
     * Пересечение существует, когда {@code arrival < end && departure > start}.
     * При совпадении отправления и следующего прибытия конфликта нет.
     *
     * @param id исключаемая запись или ноль для новой
     * @param vessel ключ судна
     * @param berth ключ причала
     * @param start начало проверяемого интервала включительно
     * @param end конец интервала исключительно
     * @return {@code true}, если найден конфликт
     * @see PortService#saveCall
     */
    boolean overlapping(long id, long vessel, long berth, LocalDateTime start, LocalDateTime end) {
        return !db.createQuery("""
                select c.id from PortCall c where c.id <> :id and c.status in :active
                and (c.berth.id = :berth or c.vessel.id = :vessel)
                and c.arrival < :end and c.departure > :start
                """, Long.class)
                .setParameter("id", id).setParameter("active", activeStatuses())
                .setParameter("berth", berth).setParameter("vessel", vessel)
                .setParameter("start", start).setParameter("end", end)
                .setMaxResults(1).getResultList().isEmpty();
    }

    /**
     * Сочетает условия поиска по правилу И. Обе календарные границы даты прибытия включаются.
     * Параметр q сопоставляется с названием судна, IMO, кодом причала и целью захода.
     *
     * @param filter параметры q, status, berth (ключ), from, to и sort (latest, vessel, berth)
     * @return журнал в выбранном порядке, по умолчанию от ранних прибытий к поздним
     * @throws PortProblem при неверных границах, статусе, ключе причала или строке поиска
     */
    List<Views.Call> calls(Map<String, String> filter) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> parameters = new LinkedHashMap<>();
        search(filter.get("q"), List.of("c.vessel.name", "c.vessel.imo", "c.berth.code", "c.purpose"),
                conditions, parameters);
        String status = filter.getOrDefault("status", "");
        if (!status.isBlank()) {
            conditions.add("c.status = :status");
            parameters.put("status", PortRules.option(CallStatus.class, status, "Статус"));
        }
        String berth = filter.getOrDefault("berth", "");
        if (!berth.isBlank()) {
            conditions.add("c.berth.id = :berth");
            parameters.put("berth", PortRules.positiveId(berth, "Причал"));
        }
        LocalDate from = PortRules.filterDate(filter.get("from"));
        LocalDate to = PortRules.filterDate(filter.get("to"));
        if (from != null && to != null && from.isAfter(to)) throw new PortProblem("Начальная дата позже конечной.");
        if (from != null) {
            conditions.add("c.arrival >= :fromDate");
            parameters.put("fromDate", from.atStartOfDay());
        }
        if (to != null) {
            conditions.add("c.arrival < :endDate");
            parameters.put("endDate", to.plusDays(1).atStartOfDay());
        }
        String sort = switch (filter.getOrDefault("sort", "")) {
            case "latest" -> "c.arrival desc";
            case "vessel" -> "lower(c.vessel.name), c.arrival";
            case "berth" -> "c.berth.code, c.arrival";
            default -> "c.arrival";
        };
        return run(CALL, PortCall.class, conditions, parameters, sort + ", c.id")
                .stream().map(Views::call).toList();
    }

    /**
     * Выполняет поиск по названию, IMO, типу или флагу судна.
     *
     * @param keyword подстрока или пустое значение для всех записей
     * @param sort {@code length} для убывания длины, иначе по названию
     * @return упорядоченные карточки справочника
     * @throws PortProblem если строка поиска недопустима
     */
    List<Views.Ship> ships(String keyword, String sort) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> parameters = new LinkedHashMap<>();
        search(keyword, List.of("v.name", "v.imo", "v.kind", "v.flag"), conditions, parameters);
        String order = "length".equals(sort) ? "v.lengthM desc" : "lower(v.name)";
        return run("select v from Vessel v", Vessel.class, conditions, parameters, order + ", v.id")
                .stream().map(Views::ship).toList();
    }

    /**
     * Выполняет поиск по коду, терминалу или назначению причала.
     *
     * @param keyword подстрока или пустое значение для всех записей
     * @param sort {@code depth} для убывания глубины, иначе по коду
     * @return упорядоченные карточки справочника
     * @throws PortProblem если строка поиска недопустима
     */
    List<Views.Dock> docks(String keyword, String sort) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> parameters = new LinkedHashMap<>();
        search(keyword, List.of("b.code", "b.name", "b.kind"), conditions, parameters);
        String order = "depth".equals(sort) ? "b.depthDm desc" : "b.code";
        return run("select b from Berth b", Berth.class, conditions, parameters, order + ", b.id")
                .stream().map(Views::dock).toList();
    }

    /**
     * Экранирует символы LIKE и связывает поисковую строку с параметром запроса.
     * Знаки процента и подчёркивания в строке поиска трактуются буквально.
     *
     * @param keyword строка поиска
     * @param fields перечень полей из кода хранилища
     * @param conditions список для добавления условия поиска
     * @param parameters карта для добавления параметра keyword
     * @throws PortProblem если строка длиннее 80 символов или содержит управляющие символы
     */
    private static void search(String keyword, List<String> fields, List<String> conditions,
                               Map<String, Object> parameters) {
        if (keyword == null || keyword.isBlank()) return;
        String escaped = PortRules.required(keyword, 80, "Поиск").toLowerCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_");
        conditions.add("(" + String.join(" or ", fields.stream()
                .map(field -> "lower(" + field + ") like :keyword escape '!'").toList()) + ")");
        parameters.put("keyword", "%" + escaped + "%");
    }

    /**
     * Собирает запрос из внутренних фрагментов JPQL и передаёт значения через именованные параметры.
     *
     * @param <T> тип строки результата
     * @param jpql основной запрос
     * @param type класс результата
     * @param conditions условия отбора
     * @param parameters значения параметров
     * @param sort порядок строк
     * @return результат запроса с применёнными фильтрами
     */
    private <T> List<T> run(String jpql, Class<T> type, List<String> conditions,
                            Map<String, Object> parameters, String sort) {
        String where = conditions.isEmpty() ? "" : " where " + String.join(" and ", conditions);
        TypedQuery<T> query = db.createQuery(jpql + where + " order by " + sort, type);
        parameters.forEach(query::setParameter);
        return query.getResultList();
    }
}
