package ru.portdesk;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

enum Role {
    READER("Читатель"), DISPATCHER("Диспетчер"), ADMIN("Администратор");
    public final String label;
    Role(String label) { this.label = label; }
}

enum CallStatus {
    PLANNED("Запланирован"), ARRIVED("У причала"), DEPARTED("Завершён"), CANCELLED("Отменён");
    public final String label;
    CallStatus(String label) { this.label = label; }
}

@Entity
@Table(name = "port_users")
class PortUser {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Column(nullable = false, unique = true, length = 32) String login;
    @Column(nullable = false, length = 80) String fullName;
    @Column(nullable = false, length = 100) String passwordHash;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16) Role role;

    protected PortUser() {}
    PortUser(String login, String fullName, String passwordHash, Role role) {
        this.login = login;
        this.fullName = fullName;
        this.passwordHash = passwordHash;
        this.role = role;
    }
}

@Entity
@Table(name = "vessels")
class Vessel {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Column(nullable = false, unique = true, length = 7) String imo;
    @Column(nullable = false, length = 80) String name;
    @Column(nullable = false, length = 50) String kind;
    @Column(nullable = false, length = 50) String flag;
    @Column(nullable = false) int lengthM;
    @Column(nullable = false) int draftDm;

    protected Vessel() {}
    Vessel(String imo, String name, String kind, String flag, int lengthM, int draftDm) {
        this.imo = imo;
        this.name = name;
        this.kind = kind;
        this.flag = flag;
        this.lengthM = lengthM;
        this.draftDm = draftDm;
    }
}

@Entity
@Table(name = "berths")
class Berth {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Column(nullable = false, unique = true, length = 16) String code;
    @Column(nullable = false, length = 80) String name;
    @Column(nullable = false, length = 50) String kind;
    @Column(nullable = false) int lengthM;
    @Column(nullable = false) int depthDm;

    protected Berth() {}
    Berth(String code, String name, String kind, int lengthM, int depthDm) {
        this.code = code;
        this.name = name;
        this.kind = kind;
        this.lengthM = lengthM;
        this.depthDm = depthDm;
    }
}

@Entity
@Table(name = "port_calls", indexes = {
    @Index(name = "idx_call_arrival", columnList = "arrival"),
    @Index(name = "idx_call_berth", columnList = "berth_id,arrival"),
    @Index(name = "idx_call_vessel", columnList = "vessel_id,arrival")
})
class PortCall {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "vessel_id", nullable = false) Vessel vessel;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "berth_id", nullable = false) Berth berth;
    @Column(nullable = false) LocalDateTime arrival;
    @Column(nullable = false) LocalDateTime departure;
    LocalDateTime berthedAt;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16) CallStatus status;
    @Column(nullable = false, length = 80) String purpose;

    protected PortCall() {}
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
    @Id Integer id;
    Boolean demoInitialized;
    protected ScheduleLock() {}
    ScheduleLock(int id) { this.id = id; }
}

/** Представления для шаблонов и JSON. Хеш пароля не покидает серверный слой. */
final class Views {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private Views() {}
    record User(long id, String login, String fullName, Role role) {
        public boolean canWrite() { return role != Role.READER; }
        public boolean admin() { return role == Role.ADMIN; }
    }
    record Ship(long id, String imo, String name, String kind, String flag, int lengthM, int draftDm) {}
    record Dock(long id, String code, String name, String kind, int lengthM, int depthDm) {}
    record Call(long id, long vesselId, String vessel, String imo, long berthId, String berth,
                LocalDateTime arrival, LocalDateTime departure, LocalDateTime berthedAt,
                CallStatus status, String purpose) {
        public String arrivalText() { return DATE.format(arrival); }
        public String berthedText() { return berthedAt == null ? "—" : DATE.format(berthedAt); }
        public String departureText() { return DATE.format(departure); }
    }
    record Group(String label, long total) {}
    record Stats(long users, long vessels, long berths, long calls,
                 Long averageWait, Long maxWait, ListHolder groups) {}
    record ListHolder(java.util.List<Group> statuses, java.util.List<Group> docks) {}

    static User user(PortUser item) { return new User(item.id, item.login, item.fullName, item.role); }
    static Ship ship(Vessel item) {
        return new Ship(item.id, item.imo, item.name, item.kind, item.flag, item.lengthM, item.draftDm);
    }
    static Dock dock(Berth item) {
        return new Dock(item.id, item.code, item.name, item.kind, item.lengthM, item.depthDm);
    }
    static Call call(PortCall item) {
        return new Call(item.id, item.vessel.id, item.vessel.name, item.vessel.imo, item.berth.id, item.berth.code,
                item.arrival, item.departure, item.berthedAt, item.status, item.purpose);
    }
}
