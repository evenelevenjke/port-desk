package ru.portdesk;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** Реализует операции реестров, правила доступа и расчёт статистики. */
@Service
@Transactional(readOnly = true)
class PortService {
    private final PortStore store;
    private final PasswordEncoder passwords;

    PortService(PortStore store, PasswordEncoder passwords) {
        this.store = store;
        this.passwords = passwords;
    }

    PortUser credentials(String username) {
        return store.findUser(username.strip().toLowerCase(Locale.ROOT));
    }

    Views.User user(String login) {
        PortUser account = credentials(login);
        if (account == null) throw new PortProblem(403, "Учётная запись не найдена. Выполните вход заново.");
        return Views.user(account);
    }

    /** Создаёт читателя с уникальным логином. Роль из формы не принимается. */
    @Transactional
    public void register(Map<String, String> form) {
        String login = PortRules.login(form.get("login"));
        String name = PortRules.required(form.get("fullName"), 80, "Имя");
        String password = form.getOrDefault("password", "");
        PortRules.checkPassword(password);
        if (!password.equals(form.get("confirmation"))) throw new PortProblem("Введённые пароли различаются.");
        if (store.findUser(login) != null) throw new PortProblem(409, "Этот логин уже занят.");
        store.add(new PortUser(login, name, passwords.encode(password), Role.READER));
        store.flush();
    }

    List<Views.Call> calls(Map<String, String> form) { return store.calls(form); }
    List<Views.Ship> ships(Map<String, String> form) { return store.ships(form.get("q"), form.get("sort")); }
    List<Views.Dock> docks(Map<String, String> form) { return store.docks(form.get("q"), form.get("sort")); }
    Views.Call call(long id) { return store.call(id); }
    Views.Ship ship(long id) { return Views.ship(store.get(Vessel.class, id)); }
    Views.Dock dock(long id) { return Views.dock(store.get(Berth.class, id)); }

    List<Views.User> users(Views.User employee) { requireAdmin(employee); return store.users(); }

    /** Повторно проверяет права администратора под блокировкой и меняет роль другого участника. */
    @Transactional
    public void changeRole(Views.User actor, long id, String role) {
        store.lock();
        requireAdmin(user(actor.login()));
        if (actor.id() == id) throw new PortProblem("Для изменения вашей роли обратитесь к другому администратору.");
        store.get(PortUser.class, id).role = PortRules.option(Role.class, role, "Роль");
    }

    private static void requireWriter(Views.User employee) {
        if (!employee.canWrite()) throw new PortProblem(403, "Изменять справочники и судозаходы может диспетчер.");
    }

    private static void requireAdmin(Views.User employee) {
        if (!employee.admin()) throw new PortProblem(403, "Управлять ролями может администратор.");
    }

    /** Проверяет время, статус и занятость ресурсов в транзакции. Нулевой id означает создание. */
    @Transactional
    public void saveCall(Views.User actor, long id, Map<String, String> form) {
        store.lock();
        requireWriter(user(actor.login()));
        Vessel vessel = store.get(Vessel.class, PortRules.positiveId(form.get("vesselId"), "Судно"));
        Berth berth = store.get(Berth.class, PortRules.positiveId(form.get("berthId"), "Причал"));
        LocalDateTime arrival = PortRules.scheduleTime(form.get("arrival"), "Прибытие");
        LocalDateTime departure = PortRules.scheduleTime(form.get("departure"), "Отправление");
        String actual = form.getOrDefault("berthedAt", "");
        LocalDateTime berthedAt = actual.isBlank() ? null : PortRules.scheduleTime(actual, "Швартовка");
        CallStatus status = PortRules.option(CallStatus.class, form.get("status"), "Статус");
        String purpose = PortRules.required(form.get("purpose"), 80, "Цель захода");
        PortRules.validateTimes(arrival, departure, berthedAt);
        boolean requiresActual = status == CallStatus.ARRIVED || status == CallStatus.DEPARTED;
        if (requiresActual != (berthedAt != null)) {
            throw new PortProblem(requiresActual ? "Укажите время швартовки для этого статуса."
                    : "Очистите время швартовки для запланированного или отменённого захода.");
        }
        boolean active = status == CallStatus.PLANNED || status == CallStatus.ARRIVED;
        if (active) {
            PortRules.fits(vessel.lengthM, vessel.draftDm, berth.lengthM, berth.depthDm);
            if (store.overlapping(id, vessel.id, berth.id, arrival, departure)) {
                throw new PortProblem(409, "Интервал пересекается с активным заходом этого судна или причала.");
            }
        }
        if (id == 0) {
            store.add(new PortCall(vessel, berth, arrival, departure, berthedAt, status, purpose));
        } else {
            PortCall call = store.get(PortCall.class, id);
            call.vessel = vessel;
            call.berth = berth;
            call.arrival = arrival;
            call.departure = departure;
            call.berthedAt = berthedAt;
            call.status = status;
            call.purpose = purpose;
        }
    }

    /** Проверяет новый размер судна для каждого активного назначения до изменения справочника. */
    @Transactional
    public void saveShip(Views.User actor, long id, Map<String, String> form) {
        store.lock();
        requireWriter(user(actor.login()));
        String imo = PortRules.imo(form.get("imo"));
        String name = PortRules.required(form.get("name"), 80, "Судно");
        String kind = PortRules.required(form.get("kind"), 50, "Тип");
        String flag = PortRules.required(form.get("flag"), 50, "Флаг");
        int length = PortRules.integer(form.get("lengthM"), 1, 500, "Длина, м");
        int draft = PortRules.integer(form.get("draftDm"), 1, 350, "Осадка, дм");
        if (id == 0) {
            store.add(new Vessel(imo, name, kind, flag, length, draft));
        } else {
            Vessel ship = store.get(Vessel.class, id);
            for (PortCall call : store.related("vessel", id)) {
                PortRules.fits(length, draft, call.berth.lengthM, call.berth.depthDm);
            }
            ship.imo = imo;
            ship.name = name;
            ship.kind = kind;
            ship.flag = flag;
            ship.lengthM = length;
            ship.draftDm = draft;
        }
        store.flush();
    }

    /** Обновляет причал, сохраняя совместимость со всеми активными заходами. */
    @Transactional
    public void saveDock(Views.User actor, long id, Map<String, String> form) {
        store.lock();
        requireWriter(user(actor.login()));
        String code = PortRules.required(form.get("code"), 16, "Код причала").toUpperCase(Locale.ROOT);
        if (!code.matches("[A-ZА-ЯЁ0-9-]{1,16}")) throw new PortProblem("Код причала: буквы, цифры и дефис.");
        String name = PortRules.required(form.get("name"), 80, "Терминал");
        String kind = PortRules.required(form.get("kind"), 50, "Назначение");
        int length = PortRules.integer(form.get("lengthM"), 1, 1000, "Длина, м");
        int depth = PortRules.integer(form.get("depthDm"), 1, 500, "Глубина, дм");
        if (id == 0) {
            store.add(new Berth(code, name, kind, length, depth));
        } else {
            Berth dock = store.get(Berth.class, id);
            for (PortCall call : store.related("berth", id)) {
                PortRules.fits(call.vessel.lengthM, call.vessel.draftDm, length, depth);
            }
            dock.code = code;
            dock.name = name;
            dock.kind = kind;
            dock.lengthM = length;
            dock.depthDm = depth;
        }
        store.flush();
    }

    /** Удаляет запись. Справочный объект с историей заходов удалить нельзя. */
    @Transactional
    public void delete(Views.User actor, String module, long id) {
        store.lock();
        requireWriter(user(actor.login()));
        switch (module) {
            case "calls" -> store.delete(store.get(PortCall.class, id));
            case "vessels" -> {
                if (store.hasCalls("vessel", id)) throw new PortProblem(409, "Судно используется в журнале судозаходов.");
                store.delete(store.get(Vessel.class, id));
            }
            case "berths" -> {
                if (store.hasCalls("berth", id)) throw new PortProblem(409, "Причал используется в журнале судозаходов.");
                store.delete(store.get(Berth.class, id));
            }
            default -> throw new PortProblem(404, "Раздел не найден.");
        }
    }

    /** Вычисляет ожидание по отметкам швартовки. Отменённые записи не занимают причал. */
    Views.Stats stats() {
        List<Views.Call> calls = store.calls(Map.of());
        long[] waits = calls.stream().filter(call -> call.berthedAt() != null)
                .mapToLong(call -> PortRules.waitMinutes(call.arrival(), call.berthedAt())).toArray();
        Map<CallStatus, Long> totalsByStatus = calls.stream().collect(
                Collectors.groupingBy(Views.Call::status, Collectors.counting()));
        Map<Long, Long> totalsByDock = calls.stream().filter(c -> c.status() != CallStatus.CANCELLED).collect(
                Collectors.groupingBy(Views.Call::berthId, Collectors.counting()));
        List<Views.Group> statuses = Arrays.stream(CallStatus.values())
                .map(status -> new Views.Group(status.label, totalsByStatus.getOrDefault(status, 0L))).toList();
        List<Views.Group> docks = store.docks("", "").stream()
                .map(dock -> new Views.Group(dock.code(), totalsByDock.getOrDefault(dock.id(), 0L)))
                .sorted(Comparator.comparingLong(Views.Group::total).reversed().thenComparing(Views.Group::label)).toList();
        return new Views.Stats(store.count(PortUser.class), store.count(Vessel.class), docks.size(), calls.size(),
                waits.length == 0 ? null : Math.round(Arrays.stream(waits).average().orElseThrow()),
                waits.length == 0 ? null : Arrays.stream(waits).max().orElseThrow(),
                new Views.ListHolder(statuses, docks));
    }
}
