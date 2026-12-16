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
    private static final String CALL = "select c from PortCall c join fetch c.vessel join fetch c.berth";
    @PersistenceContext private EntityManager db;

    /** Последовательно допускает изменения расписания до завершения текущей транзакции. */
    void lock() {
        if (db.find(ScheduleLock.class, 1, LockModeType.PESSIMISTIC_WRITE) == null) {
            throw new PortProblem(503, "Расписание временно недоступно. Обратитесь к администратору.");
        }
    }
    void initializeLock() {
        if (db.find(ScheduleLock.class, 1) == null) db.persist(new ScheduleLock(1));
    }
    ScheduleLock seedState() { return db.find(ScheduleLock.class, 1); }
    void add(Object entity) { db.persist(entity); }
    void delete(Object entity) { db.remove(entity); }
    void flush() { db.flush(); }

    <T> T get(Class<T> type, long id) {
        T result = db.find(type, id);
        if (result == null) throw new PortProblem(404, "Запись не найдена. Вернитесь к списку и обновите его.");
        return result;
    }

    Views.Call call(long id) {
        return db.createQuery(CALL + " where c.id = :id", PortCall.class).setParameter("id", id)
                .getResultList().stream().findFirst().map(Views::call)
                .orElseThrow(() -> new PortProblem(404, "Судозаход не найден."));
    }

    PortUser findUser(String login) {
        return db.createQuery("select u from PortUser u where u.login = :login", PortUser.class)
                .setParameter("login", login).getResultList().stream().findFirst().orElse(null);
    }

    List<Views.User> users() {
        return db.createQuery("select u from PortUser u order by u.login", PortUser.class)
                .getResultList().stream().map(Views::user).toList();
    }

    long count(Class<?> type) {
        return db.createQuery("select count(e) from " + type.getSimpleName() + " e", Long.class).getSingleResult();
    }

    boolean hasCalls(String relation, long id) {
        return db.createQuery("select c.id from PortCall c where c." + relation + ".id = :id", Long.class)
                .setParameter("id", id).setMaxResults(1).getResultList().size() == 1;
    }

    List<PortCall> related(String relation, long id) {
        return db.createQuery(CALL + " where c." + relation + ".id = :id and c.status in :active", PortCall.class)
                .setParameter("id", id).setParameter("active", activeStatuses()).getResultList();
    }

    private static List<CallStatus> activeStatuses() { return List.of(CallStatus.PLANNED, CallStatus.ARRIVED); }

    /** Ищет общий ресурс со строгим пересечением интервалов, исключая редактируемую запись. */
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

    /** Сочетает фильтры по правилу И. Верхняя граница дат включается целиком. */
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

    List<Views.Ship> ships(String keyword, String sort) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> parameters = new LinkedHashMap<>();
        search(keyword, List.of("v.name", "v.imo", "v.kind", "v.flag"), conditions, parameters);
        String order = "length".equals(sort) ? "v.lengthM desc" : "lower(v.name)";
        return run("select v from Vessel v", Vessel.class, conditions, parameters, order + ", v.id")
                .stream().map(Views::ship).toList();
    }

    List<Views.Dock> docks(String keyword, String sort) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> parameters = new LinkedHashMap<>();
        search(keyword, List.of("b.code", "b.name", "b.kind"), conditions, parameters);
        String order = "depth".equals(sort) ? "b.depthDm desc" : "b.code";
        return run("select b from Berth b", Berth.class, conditions, parameters, order + ", b.id")
                .stream().map(Views::dock).toList();
    }

    /** Экранирует служебные символы LIKE и связывает поисковую строку с параметром запроса. */
    private static void search(String keyword, List<String> fields, List<String> conditions,
                               Map<String, Object> parameters) {
        if (keyword == null || keyword.isBlank()) return;
        String escaped = PortRules.required(keyword, 80, "Поиск").toLowerCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_");
        conditions.add("(" + String.join(" or ", fields.stream()
                .map(field -> "lower(" + field + ") like :keyword escape '!'").toList()) + ")");
        parameters.put("keyword", "%" + escaped + "%");
    }

    private <T> List<T> run(String jpql, Class<T> type, List<String> conditions,
                            Map<String, Object> parameters, String sort) {
        String where = conditions.isEmpty() ? "" : " where " + String.join(" and ", conditions);
        TypedQuery<T> query = db.createQuery(jpql + where + " order by " + sort, type);
        parameters.forEach(query::setParameter);
        return query.getResultList();
    }
}
