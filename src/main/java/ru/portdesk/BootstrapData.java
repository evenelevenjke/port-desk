package ru.portdesk;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/** Создаёт первого администратора и, по флагу, учебные данные. */
@Component
class BootstrapData implements SmartInitializingSingleton {
    /** Хранилище начальных записей. */
    private final PortStore store;

    /** Кодировщик для паролей новых пользователей. */
    private final PasswordEncoder passwords;

    /** Признак учебного запуска. */
    @Value("${port.demo}") private boolean demo;

    /** Пароль для первичного создания администратора. */
    @Value("${port.admin-password}") private String adminPassword;

    /**
     * Получает зависимости для начального заполнения базы.
     *
     * @param store хранилище сущностей
     * @param passwords кодировщик паролей
     */
    BootstrapData(PortStore store, PasswordEncoder passwords) {
        this.store = store;
        this.passwords = passwords;
    }

    /**
     * Подготавливает блокировку и учётные записи перед запуском HTTP-сервера.
     * Учебный журнал создаётся один раз при пустых справочниках. Повторный запуск сохраняет правки.
     *
     * @throws IllegalStateException если для первого запуска вне деморежима не указан пароль администратора
     * @throws PortProblem если пароль нового администратора не прошёл проверку
     * @see ScheduleLock
     */
    @Override
    @Transactional
    public void afterSingletonsInstantiated() {
        store.initializeLock();
        if (store.findUser("admin") == null) {
            String password = demo && adminPassword.isBlank() ? "PortAdmin-2026" : adminPassword;
            if (password.isBlank()) {
                throw new IllegalStateException("Задайте PORT_ADMIN_PASSWORD для первого запуска.");
            }
            PortRules.checkPassword(password);
            store.add(new PortUser("admin", "Администратор порта", passwords.encode(password), Role.ADMIN));
        }
        if (!demo) return;
        demoUser("reader", "Читатель реестра", "PortReader-2026", Role.READER);
        demoUser("dispatch", "Дежурный диспетчер", "PortDispatch-2026", Role.DISPATCHER);
        ScheduleLock state = store.seedState();
        if (!Boolean.TRUE.equals(state.demoInitialized)) {
            if (store.count(Vessel.class) == 0 && store.count(Berth.class) == 0) seedPort();
            state.demoInitialized = true;
        }
    }

    /**
     * Создаёт отсутствующую учебную запись, сохраняя текущие роли ранее созданных пользователей.
     *
     * @param login уникальный логин
     * @param name отображаемое имя
     * @param password исходный пароль для хеширования
     * @param role начальная роль
     */
    private void demoUser(String login, String name, String password, Role role) {
        if (store.findUser(login) == null) store.add(new PortUser(login, name, passwords.encode(password), role));
    }

    /** Добавляет шесть судов, четыре причала и девять заходов за декабрь 2026 года. */
    private void seedPort() {
        List<Vessel> ships = List.of(
                new Vessel("9342815", "Северная звезда", "Контейнеровоз", "Россия", 188, 94),
                new Vessel("9719630", "Балтийский ветер", "Балкер", "Россия", 215, 110),
                new Vessel("9632179", "Маяк", "Паром", "Россия", 142, 65),
                new Vessel("9103142", "Ладога", "Сухогруз", "Казахстан", 136, 71),
                new Vessel("9846122", "Янтарный берег", "Контейнеровоз", "Панама", 210, 108),
                new Vessel("9257345", "Полярный прилив", "Сухогруз", "Россия", 120, 59));
        List<Berth> docks = List.of(
                new Berth("A-01", "Северный терминал", "Контейнеры", 260, 145),
                new Berth("B-02", "Грузовой терминал", "Навалочные грузы", 250, 128),
                new Berth("C-03", "Пассажирский терминал", "Паромы", 160, 82),
                new Berth("D-04", "Западный терминал", "Генеральные грузы", 175, 95));
        ships.forEach(store::add);
        docks.forEach(store::add);
        seed(ships.get(3), docks.get(3), 9, 8, 10, 35, CallStatus.DEPARTED, "Выгрузка лесоматериалов");
        seed(ships.get(0), docks.get(0), 10, 7, 12, 42, CallStatus.DEPARTED, "Выгрузка контейнеров");
        seed(ships.get(2), docks.get(2), 10, 14, 4, 18, CallStatus.DEPARTED, "Высадка пассажиров");
        seed(ships.get(1), docks.get(1), 11, 6, 12, 58, CallStatus.ARRIVED, "Погрузка зерна");
        seed(ships.get(4), docks.get(0), 11, 10, 10, 27, CallStatus.ARRIVED, "Перевалка контейнеров");
        seed(ships.get(5), docks.get(3), 11, 16, 5, null, CallStatus.PLANNED, "Приём сборного груза");
        seed(ships.get(2), docks.get(2), 12, 9, 5, null, CallStatus.PLANNED, "Прибытие парома");
        seed(ships.get(3), docks.get(3), 12, 10, 6, null, CallStatus.CANCELLED, "Отгрузка металлопроката");
        seed(ships.get(0), docks.get(0), 12, 15, 7, null, CallStatus.PLANNED, "Погрузка контейнеров");
    }

    /**
     * Создаёт учебный заход и вычисляет время отправления и швартовки относительно прибытия.
     *
     * @param ship судно
     * @param berth причал
     * @param day день декабря 2026 года
     * @param hour час прибытия
     * @param duration продолжительность захода в часах
     * @param wait минуты до швартовки или {@code null}, если она не отмечена
     * @param status состояние захода
     * @param purpose цель захода
     */
    private void seed(Vessel ship, Berth berth, int day, int hour, int duration,
                      Integer wait, CallStatus status, String purpose) {
        LocalDateTime arrival = LocalDateTime.of(2026, 12, day, hour, 0);
        store.add(new PortCall(ship, berth, arrival, arrival.plusHours(duration),
                wait == null ? null : arrival.plusMinutes(wait), status, purpose));
    }
}
