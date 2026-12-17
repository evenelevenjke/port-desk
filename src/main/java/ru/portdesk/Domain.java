package ru.portdesk;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Права сотрудника в реестре. Уровень доступа проверяется в {@link PortService}. */
enum Role {
    /** Просмотр реестров, статистики и API. */
    READER("Читатель"),

    /** Просмотр и изменение журналов и справочников. */
    DISPATCHER("Диспетчер"),

    /** Все операции диспетчера и управление ролями других пользователей. */
    ADMIN("Администратор");

    /** Подпись для интерфейса. */
    public final String label;

    /**
     * Задаёт русскую подпись значения.
     *
     * @param label текст для таблиц и форм
     */
    Role(String label) { this.label = label; }
}

/** Этап судозахода. Расписание резервируют только {@link #PLANNED} и {@link #ARRIVED}. */
enum CallStatus {
    /** Время зарезервировано, отметка швартовки отсутствует. */
    PLANNED("Запланирован"),

    /** Судно у причала, время швартовки указано. */
    ARRIVED("У причала"),

    /** Завершённый заход с известным временем швартовки. */
    DEPARTED("Завершён"),

    /** Отменённый заход освобождает интервал и остаётся в журнале. */
    CANCELLED("Отменён");

    /** Подпись для интерфейса. */
    public final String label;

    /**
     * Задаёт русскую подпись значения.
     *
     * @param label текст для таблиц и форм
     */
    CallStatus(String label) { this.label = label; }
}

/** Учётная запись сотрудника в таблице {@code port_users}. Шаблоны получают только {@link Views.User}. */
@Entity
@Table(name = "port_users")
class PortUser {
    /** Первичный ключ записи. */
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    /** Уникальный логин. */
    @Column(nullable = false, unique = true, length = 32) String login;
    /** Отображаемое имя. */
    @Column(nullable = false, length = 80) String fullName;
    /** Хеш пароля BCrypt. */
    @Column(nullable = false, length = 100) String passwordHash;
    /** Роль пользователя. */
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16) Role role;

    /** Конструктор для загрузки сущности через JPA. */
    protected PortUser() {}

    /**
     * Создаёт учётную запись без присвоенного ключа.
     *
     * @param login уникальный логин
     * @param fullName отображаемое имя
     * @param passwordHash хеш пароля BCrypt
     * @param role роль пользователя
     */
    PortUser(String login, String fullName, String passwordHash, Role role) {
        this.login = login;
        this.fullName = fullName;
        this.passwordHash = passwordHash;
        this.role = role;
    }
}

/** Судно из справочника {@code vessels}. Номер IMO уникален для всего справочника. */
@Entity
@Table(name = "vessels")
class Vessel {
    /** Первичный ключ записи. */
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    /** Семизначный номер IMO. */
    @Column(nullable = false, unique = true, length = 7) String imo;
    /** Название судна. */
    @Column(nullable = false, length = 80) String name;
    /** Тип судна. */
    @Column(nullable = false, length = 50) String kind;
    /** Государство флага. */
    @Column(nullable = false, length = 50) String flag;
    /** Длина в метрах. */
    @Column(nullable = false) int lengthM;
    /** Осадка в дециметрах. */
    @Column(nullable = false) int draftDm;

    /** Конструктор для загрузки сущности через JPA. */
    protected Vessel() {}

    /**
     * Создаёт судно без присвоенного ключа.
     *
     * @param imo семизначный номер IMO
     * @param name название судна
     * @param kind тип судна
     * @param flag государство флага
     * @param lengthM длина в метрах
     * @param draftDm осадка в дециметрах
     */
    Vessel(String imo, String name, String kind, String flag, int lengthM, int draftDm) {
        this.imo = imo;
        this.name = name;
        this.kind = kind;
        this.flag = flag;
        this.lengthM = lengthM;
        this.draftDm = draftDm;
    }
}

/** Причал из справочника {@code berths}. Его размеры проверяет {@link PortRules#fits}. */
@Entity
@Table(name = "berths")
class Berth {
    /** Первичный ключ записи. */
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    /** Уникальный код причала. */
    @Column(nullable = false, unique = true, length = 16) String code;
    /** Название терминала. */
    @Column(nullable = false, length = 80) String name;
    /** Назначение причала. */
    @Column(nullable = false, length = 50) String kind;
    /** Длина в метрах. */
    @Column(nullable = false) int lengthM;
    /** Глубина у причала в дециметрах. */
    @Column(nullable = false) int depthDm;

    /** Конструктор для загрузки сущности через JPA. */
    protected Berth() {}

    /**
     * Создаёт причал без присвоенного ключа.
     *
     * @param code уникальный код причала
     * @param name название терминала
     * @param kind назначение причала
     * @param lengthM длина в метрах
     * @param depthDm глубина у причала в дециметрах
     */
    Berth(String code, String name, String kind, int lengthM, int depthDm) {
        this.code = code;
        this.name = name;
        this.kind = kind;
        this.lengthM = lengthM;
        this.depthDm = depthDm;
    }
}

/** Запись журнала {@code port_calls}. Связывает одно судно и один причал на интервал от прибытия до отправления. */
@Entity
@Table(name = "port_calls", indexes = {
    @Index(name = "idx_call_arrival", columnList = "arrival"),
    @Index(name = "idx_call_berth", columnList = "berth_id,arrival"),
    @Index(name = "idx_call_vessel", columnList = "vessel_id,arrival")
})
class PortCall {
    /** Первичный ключ записи. */
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    /** Судно. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "vessel_id", nullable = false) Vessel vessel;
    /** Причал. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "berth_id", nullable = false) Berth berth;
    /** Местное время прибытия. */
    @Column(nullable = false) LocalDateTime arrival;
    /** Местное время отправления. */
    @Column(nullable = false) LocalDateTime departure;
    /** Фактическая швартовка или {@code null}, если она не отмечена. */
    LocalDateTime berthedAt;
    /** Статус судозахода. */
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16) CallStatus status;
    /** Цель захода. */
    @Column(nullable = false, length = 80) String purpose;

    /** Конструктор для загрузки сущности через JPA. */
    protected PortCall() {}

    /**
     * Создаёт запись журнала без присвоенного ключа.
     *
     * @param vessel судно
     * @param berth причал
     * @param arrival местное время прибытия
     * @param departure местное время отправления
     * @param berthedAt фактическая швартовка или {@code null}, если она не отмечена
     * @param status статус судозахода
     * @param purpose цель захода
     */
    PortCall(Vessel vessel, Berth berth, LocalDateTime arrival, LocalDateTime departure,
             LocalDateTime berthedAt, CallStatus status, String purpose) {
        this.vessel = vessel;
        this.berth = berth;
        this.arrival = arrival;
        this.departure = departure;
        this.berthedAt = berthedAt;
        this.status = status;
        this.purpose = purpose;
    }
}

/** Строка блокировки для согласованного изменения портового расписания. */
@Entity
@Table(name = "schedule_lock")
class ScheduleLock {
    /** Ключ общей строки блокировки. */
    @Id Integer id;
    /** Признак завершения первоначального заполнения демоданными. */
    Boolean demoInitialized;

    /** Конструктор для загрузки состояния через JPA. */
    protected ScheduleLock() {}

    /**
     * Создаёт строку для синхронизации изменений.
     *
     * @param id общий ключ блокировки
     */
    ScheduleLock(int id) { this.id = id; }
}

/** Представления для шаблонов и JSON. Хеш пароля не покидает серверный слой. */
final class Views {
    /** Единый формат даты и времени для таблиц. */
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    /** Запрещает создание экземпляров контейнера представлений. */
    private Views() {}

    /**
     * Профиль пользователя для интерфейса.
     *
     * @param id первичный ключ записи
     * @param login уникальный логин
     * @param fullName отображаемое имя
     * @param role роль пользователя
     */
    record User(long id, String login, String fullName, Role role) {
        /**
         * Проверяет право изменять записи реестра.
         *
         * @return {@code true} для диспетчера и администратора
         */
        public boolean canWrite() { return role != Role.READER; }

        /**
         * Проверяет право управлять ролями.
         *
         * @return {@code true} для администратора
         */
        public boolean admin() { return role == Role.ADMIN; }
    }

    /**
     * Карточка судна для справочника.
     *
     * @param id первичный ключ записи
     * @param imo семизначный номер IMO
     * @param name название судна
     * @param kind тип судна
     * @param flag государство флага
     * @param lengthM длина в метрах
     * @param draftDm осадка в дециметрах
     */
    record Ship(long id, String imo, String name, String kind, String flag, int lengthM, int draftDm) {}

    /**
     * Карточка причала для справочника.
     *
     * @param id первичный ключ записи
     * @param code уникальный код причала
     * @param name название терминала
     * @param kind назначение причала
     * @param lengthM длина в метрах
     * @param depthDm глубина у причала в дециметрах
     */
    record Dock(long id, String code, String name, String kind, int lengthM, int depthDm) {}

    /**
     * Строка журнала с идентификаторами для редактирования и подписями для отображения.
     *
     * @param id первичный ключ записи
     * @param vesselId ключ судна
     * @param vessel название судна
     * @param imo семизначный номер IMO
     * @param berthId ключ причала
     * @param berth код причала
     * @param arrival местное время прибытия
     * @param departure местное время отправления
     * @param berthedAt фактическая швартовка или {@code null}, если она не отмечена
     * @param status статус судозахода
     * @param purpose цель захода
     */
    record Call(long id, long vesselId, String vessel, String imo, long berthId, String berth,
                LocalDateTime arrival, LocalDateTime departure, LocalDateTime berthedAt,
                CallStatus status, String purpose) {
        /**
         * Подготавливает время прибытия для таблицы.
         *
         * @return дата и время в формате {@code dd.MM.yyyy HH:mm}
         */
        public String arrivalText() { return DATE.format(arrival); }

        /**
         * Подготавливает время швартовки для таблицы.
         *
         * @return дата и время в формате {@code dd.MM.yyyy HH:mm} или тире при отсутствии отметки
         */
        public String berthedText() { return berthedAt == null ? "—" : DATE.format(berthedAt); }

        /**
         * Подготавливает время отправления для таблицы.
         *
         * @return дата и время в формате {@code dd.MM.yyyy HH:mm}
         */
        public String departureText() { return DATE.format(departure); }
    }

    /**
     * Одна строка диаграммы.
     *
     * @param label название статуса или код причала
     * @param total число судозаходов в группе
     */
    record Group(String label, long total) {}

    /**
     * Общие показатели реестра. Длительности выражены в минутах.
     *
     * @param users число пользователей
     * @param vessels число судов
     * @param berths число причалов
     * @param calls размер журнала с учётом отмен
     * @param averageWait округлённое среднее ожидание или {@code null} без швартовок
     * @param maxWait наибольшее ожидание или {@code null} без швартовок
     * @param groups распределения для диаграмм
     */
    record Stats(long users, long vessels, long berths, long calls,
                 Long averageWait, Long maxWait, ListHolder groups) {}

    /**
     * Распределение записей журнала по двум признакам.
     *
     * @param statuses все статусы в порядке объявления
     * @param docks причалы по убыванию числа заходов без отменённых записей
     */
    record ListHolder(java.util.List<Group> statuses, java.util.List<Group> docks) {}

    /**
     * Создаёт представление пользователя без хеша пароля.
     *
     * @param item загруженная сущность JPA
     * @return карточка для передачи в интерфейс
     */
    static User user(PortUser item) { return new User(item.id, item.login, item.fullName, item.role); }

    /**
     * Создаёт представление судна.
     *
     * @param item загруженная сущность JPA
     * @return карточка для передачи в интерфейс
     */
    static Ship ship(Vessel item) {
        return new Ship(item.id, item.imo, item.name, item.kind, item.flag, item.lengthM, item.draftDm);
    }

    /**
     * Создаёт представление причала.
     *
     * @param item загруженная сущность JPA
     * @return карточка для передачи в интерфейс
     */
    static Dock dock(Berth item) {
        return new Dock(item.id, item.code, item.name, item.kind, item.lengthM, item.depthDm);
    }

    /**
     * Создаёт представление судозахода с данными судна и причала.
     *
     * @param item загруженная сущность JPA
     * @return карточка для передачи в интерфейс
     */
    static Call call(PortCall item) {
        return new Call(item.id, item.vessel.id, item.vessel.name, item.vessel.imo, item.berth.id, item.berth.code,
                item.arrival, item.departure, item.berthedAt, item.status, item.purpose);
    }
}
