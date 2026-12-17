package ru.portdesk;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.Map;

/** Собирает страницы, принимает формы и публикует справочный REST API. */
@Controller
class PortController {
    /** Сервис прикладных операций для HTML-страниц. */
    private final PortService port;

    /** Имя автора. */
    @Value("${port.author-name}") private String author;

    /** Учебная группа. */
    @Value("${port.author-group}") private String group;

    /** Контакт автора. */
    @Value("${port.author-contact}") private String contact;

    /** Дата начала работы. */
    @Value("${port.start-date}") private String started;

    /** Дата завершения работы. */
    @Value("${port.finish-date}") private String finished;

    /** Признак учебного режима. */
    @Value("${port.demo}") private boolean demo;

    /**
     * Подключает сервис реестра к контроллеру страниц.
     *
     * @param port сервис реестра
     */
    PortController(PortService port) { this.port = port; }

    /**
     * Добавляет в модель признак учебного режима и сведения о вошедшем пользователе.
     *
     * @param principal вошедший пользователь или {@code null} для гостя
     * @param model модель страницы
     * @throws PortProblem если учётная запись из сессии больше не существует
     */
    @ModelAttribute
    void context(Principal principal, Model model) {
        if (principal != null) model.addAttribute("viewer", port.user(principal.getName()));
        model.addAttribute("demo", demo);
    }

    /**
     * Читает данные пользователя из подготовленной модели.
     *
     * @param model модель страницы
     * @return текущий пользователь или {@code null} для гостя
     */
    private Views.User viewer(Model model) { return (Views.User) model.getAttribute("viewer"); }

    /** Заданный при запуске пароль для определения режима подсказки на странице входа. */
    @Value("${port.admin-password}") private String configuredPassword;

    /**
     * Обрабатывает {@code GET /login} и управляет показом подсказки об учебном входе.
     *
     * @param model модель страницы
     * @return имя шаблона входа
     */
    @GetMapping("/login")
    String login(Model model) {
        model.addAttribute("defaultAdmin", demo && configuredPassword.isBlank());
        return "login";
    }

    /**
     * Обрабатывает {@code GET /register}.
     *
     * @param principal вошедший пользователь или {@code null} для гостя
     * @param model модель страницы
     * @return форма регистрации для гостя или перенаправление на главную
     */
    @GetMapping("/register")
    String registration(Principal principal, Model model) {
        if (principal != null) return "redirect:/";
        model.addAttribute("form", Map.of());
        return "register";
    }

    /**
     * Принимает {@code POST /register}. Гостю разрешена только регистрация читателя.
     *
     * @param principal вошедший пользователь или {@code null} для гостя
     * @param form данные регистрации
     * @param model модель страницы
     * @param response ответ для установки статуса ошибки
     * @return перенаправление на вход после регистрации, на главную при наличии сессии или форма с ошибкой
     */
    @PostMapping("/register")
    String register(Principal principal, @RequestParam Map<String, String> form, Model model,
                    HttpServletResponse response) {
        if (principal != null) return "redirect:/";
        try { port.register(form); }
        catch (PortProblem error) {
            return registrationError(form, model, response, error.status, error.getMessage());
        } catch (DataIntegrityViolationException error) {
            return registrationError(form, model, response, 409, "Этот логин уже занят.");
        }
        return "redirect:/login?registered";
    }

    /**
     * Повторно показывает логин и имя, исключая оба поля пароля.
     *
     * @param form введённые данные
     * @param model модель страницы
     * @param response ответ для установки статуса ошибки
     * @param status код HTTP
     * @param message текст ошибки
     * @return имя шаблона регистрации
     */
    private String registrationError(Map<String, String> form, Model model, HttpServletResponse response,
                                     int status, String message) {
        response.setStatus(status);
        model.addAttribute("form", Map.of("login", form.getOrDefault("login", ""),
                "fullName", form.getOrDefault("fullName", "")));
        model.addAttribute("problem", message);
        return "register";
    }

    /**
     * Показывает сводку и до пяти запланированных заходов по возрастанию времени прибытия.
     *
     * @param model модель страницы
     * @return имя шаблона главной страницы
     */
    @GetMapping("/")
    String home(Model model) {
        model.addAttribute("module", "home");
        model.addAttribute("stats", port.stats());
        model.addAttribute("upcoming", port.calls(Map.of("status", "PLANNED")).stream().limit(5).toList());
        return "home";
    }

    /**
     * Отображает журнал или справочник. При ошибке фильтра возвращает пустую таблицу и пояснение.
     *
     * @param module раздел {@code calls}, {@code vessels} или {@code berths}
     * @param filter параметры поиска и сортировки
     * @param model модель страницы
     * @param response ответ для установки статуса ошибки
     * @return имя шаблона списка
     */
    @GetMapping("/{module:calls|vessels|berths}")
    String lists(@PathVariable String module, @RequestParam Map<String, String> filter,
                 Model model, HttpServletResponse response) {
        model.addAttribute("module", module);
        model.addAttribute("filter", filter);
        model.addAttribute("statuses", CallStatus.values());
        if (module.equals("calls")) model.addAttribute("docks", port.docks(Map.of()));
        try {
            model.addAttribute("rows", switch (module) {
                case "calls" -> port.calls(filter);
                case "vessels" -> port.ships(filter);
                default -> port.docks(filter);
            });
        } catch (PortProblem error) {
            response.setStatus(error.status);
            model.addAttribute("rows", java.util.List.of());
            model.addAttribute("problem", error.getMessage());
        }
        return "list";
    }

    /**
     * Открывает пустую форму для новой записи.
     *
     * @param module раздел {@code calls}, {@code vessels} или {@code berths}
     * @param model модель страницы
     * @return имя шаблона редактора
     * @throws PortProblem если пользователю запрещена запись (403)
     */
    @GetMapping("/{module:calls|vessels|berths}/new")
    String create(@PathVariable String module, Model model) { return editor(module, 0, Map.of(), model); }

    /**
     * Загружает текущие значения записи и заполняет форму редактора.
     *
     * @param module раздел {@code calls}, {@code vessels} или {@code berths}
     * @param id ключ записи
     * @param model модель страницы
     * @return имя шаблона редактора
     * @throws PortProblem если запись отсутствует или редактирование запрещено
     */
    @GetMapping("/{module:calls|vessels|berths}/{id}/edit")
    String edit(@PathVariable String module, @PathVariable long id, Model model) {
        checkWriter(model);
        Map<String, String> form = new LinkedHashMap<>();
        switch (module) {
            case "calls" -> {
                Views.Call call = port.call(id);
                form.put("vesselId", Long.toString(call.vesselId()));
                form.put("berthId", Long.toString(call.berthId()));
                form.put("arrival", call.arrival().toString());
                form.put("departure", call.departure().toString());
                form.put("berthedAt", call.berthedAt() == null ? "" : call.berthedAt().toString());
                form.put("status", call.status().name());
                form.put("purpose", call.purpose());
            }
            case "vessels" -> {
                Views.Ship ship = port.ship(id);
                form.put("imo", ship.imo());
                form.put("name", ship.name());
                form.put("kind", ship.kind());
                form.put("flag", ship.flag());
                form.put("lengthM", Integer.toString(ship.lengthM()));
                form.put("draftDm", Integer.toString(ship.draftDm()));
            }
            case "berths" -> {
                Views.Dock dock = port.dock(id);
                form.put("code", dock.code());
                form.put("name", dock.name());
                form.put("kind", dock.kind());
                form.put("lengthM", Integer.toString(dock.lengthM()));
                form.put("depthDm", Integer.toString(dock.depthDm()));
            }
        }
        return editor(module, id, form, model);
    }

    /**
     * Обрабатывает отправку формы создания или изменения. При ошибке ввода сохраняет поля для исправления.
     *
     * @param module раздел {@code calls}, {@code vessels} или {@code berths}
     * @param id ключ или {@code null} при создании
     * @param form значения полей
     * @param model модель страницы
     * @param redirect атрибуты для однократного сообщения после перенаправления
     * @param response ответ для установки статуса ошибки
     * @return перенаправление к списку или редактор с пояснением ошибки
     * @throws PortProblem если доступ запрещён или запись не найдена
     * @see PortService#saveCall
     */
    @PostMapping({"/{module:calls|vessels|berths}/new", "/{module:calls|vessels|berths}/{id}/edit"})
    String save(@PathVariable String module, @PathVariable(required = false) Long id,
                @RequestParam Map<String, String> form, Model model, RedirectAttributes redirect,
                HttpServletResponse response) {
        checkWriter(model);
        long key = id == null ? 0 : id;
        if (id != null && id < 1) throw new PortProblem(404, "Запись не найдена.");
        try {
            switch (module) {
                case "calls" -> port.saveCall(viewer(model), key, form);
                case "vessels" -> port.saveShip(viewer(model), key, form);
                case "berths" -> port.saveDock(viewer(model), key, form);
            }
        } catch (PortProblem error) {
            if (error.status == 403 || error.status == 404) throw error;
            model.addAttribute("problem", error.getMessage());
            response.setStatus(error.status);
            return editor(module, key, form, model);
        } catch (DataIntegrityViolationException error) {
            model.addAttribute("problem", "Значение IMO или кода причала уже существует.");
            response.setStatus(409);
            return editor(module, key, form, model);
        }
        redirect.addFlashAttribute("notice", key == 0 ? "Запись добавлена." : "Изменения сохранены.");
        return "redirect:/" + module;
    }

    /**
     * Проверяет доступ к формам изменения данных.
     *
     * @param model модель страницы
     * @throws PortProblem если пользователю запрещена запись (403)
     */
    private void checkWriter(Model model) {
        if (!viewer(model).canWrite()) throw new PortProblem(403, "Этот раздел доступен диспетчеру или администратору.");
    }

    /**
     * Готовит форму. Для судозахода дополнительно загружает суда, причалы и доступные статусы.
     *
     * @param module раздел {@code calls}, {@code vessels} или {@code berths}
     * @param id ключ записи или ноль для новой
     * @param form текущие значения
     * @param model модель страницы
     * @return имя шаблона редактора
     * @throws PortProblem если пользователю запрещена запись (403)
     */
    private String editor(String module, long id, Map<String, String> form, Model model) {
        checkWriter(model);
        model.addAttribute("module", module);
        model.addAttribute("recordId", id);
        model.addAttribute("form", form);
        if (module.equals("calls")) {
            model.addAttribute("ships", port.ships(Map.of()));
            model.addAttribute("docks", port.docks(Map.of()));
            model.addAttribute("statuses", CallStatus.values());
        }
        return "editor";
    }

    /**
     * Удаляет запись по запросу POST. Конфликт со связанными записями показывает в самом списке.
     *
     * @param module раздел {@code calls}, {@code vessels} или {@code berths}
     * @param id ключ записи
     * @param model модель страницы
     * @param redirect атрибуты для однократного сообщения после перенаправления
     * @return перенаправление в исходный раздел
     * @throws PortProblem при отказе в доступе, отсутствии записи или недоступности расписания
     */
    @PostMapping("/{module:calls|vessels|berths}/{id}/delete")
    String delete(@PathVariable String module, @PathVariable long id, Model model, RedirectAttributes redirect) {
        try {
            port.delete(viewer(model), module, id);
            redirect.addFlashAttribute("notice", "Запись удалена.");
        } catch (PortProblem error) {
            if (error.status != 409) throw error;
            redirect.addFlashAttribute("problem", error.getMessage());
        }
        return "redirect:/" + module;
    }

    /**
     * Показывает сводные показатели и распределения на странице {@code /stats}.
     *
     * @param model модель страницы
     * @return имя шаблона статистики
     * @see PortService#stats
     */
    @GetMapping("/stats")
    String stats(Model model) {
        model.addAttribute("module", "stats");
        model.addAttribute("stats", port.stats());
        return "stats";
    }

    /**
     * Передаёт сведения об авторе и сроках разработки на страницу {@code /about}.
     *
     * @param model модель страницы
     * @return имя шаблона об авторе
     */
    @GetMapping("/about")
    String about(Model model) {
        model.addAttribute("module", "about");
        model.addAttribute("author", author);
        model.addAttribute("group", group);
        model.addAttribute("contact", contact);
        model.addAttribute("started", started);
        model.addAttribute("finished", finished);
        return "about";
    }

    /**
     * Показывает администратору список пользователей и варианты ролей.
     *
     * @param model модель страницы
     * @return имя шаблона управления доступом
     * @throws PortProblem при отсутствии прав администратора
     */
    @GetMapping("/admin/users")
    String users(Model model) {
        model.addAttribute("module", "admin");
        model.addAttribute("users", port.users(viewer(model)));
        model.addAttribute("roles", Role.values());
        return "users";
    }

    /**
     * Обрабатывает изменение роли другого пользователя.
     *
     * @param id ключ пользователя
     * @param role имя выбранной роли
     * @param model модель страницы
     * @param redirect атрибуты для однократного сообщения после перенаправления
     * @return перенаправление к списку пользователей
     * @throws PortProblem если изменение запрещено, запись отсутствует, роль неизвестна или блокировка недоступна
     */
    @PostMapping("/admin/users/{id}")
    String setRole(@PathVariable long id, @RequestParam String role, Model model, RedirectAttributes redirect) {
        port.changeRole(viewer(model), id, role);
        redirect.addFlashAttribute("notice", "Роль обновлена.");
        return "redirect:/admin/users";
    }

    /**
     * Передаёт отказ Spring Security обработчику ошибок.
     *
     * @return метод всегда завершает обработку исключением
     * @throws PortProblem с кодом 403
     */
    @RequestMapping("/error/forbidden")
    String forbidden() { throw new PortProblem(403, "Действие недоступно. Обновите страницу и повторите вход."); }

    /**
     * Готовит HTML-ответ об ошибке с исходным кодом HTTP.
     *
     * @param error ошибка прикладного уровня
     * @return модель и шаблон сообщения об ошибке
     */
    @ExceptionHandler(PortProblem.class)
    ModelAndView error(PortProblem error) {
        ModelAndView page = new ModelAndView("failure");
        page.setStatus(HttpStatusCode.valueOf(error.status));
        page.addObject("code", error.status);
        page.addObject("message", error.getMessage());
        return page;
    }
}

/** Предоставляет авторизованным пользователям доступ к данным в формате JSON. */
@RestController
@RequestMapping("/api")
class PortApi {
    /** Сервис чтения данных для API. */
    private final PortService port;

    /**
     * Подключает сервис реестра к маршрутам чтения JSON.
     *
     * @param port сервис реестра
     */
    PortApi(PortService port) { this.port = port; }

    /**
     * Возвращает журнал по {@code GET /api/calls}. Например, {@code /api/calls?status=PLANNED&from=2026-12-12&to=2026-12-12}.
     *
     * @param filters параметры q, status, berth (ключ), from, to и sort
     * @return список объектов {@link Views.Call}
     * @throws PortProblem если фильтры некорректны
     * @see PortStore#calls
     */
    @GetMapping("/calls")
    Object calls(@RequestParam Map<String, String> filters) { return port.calls(filters); }

    /**
     * Обрабатывает {@code GET /api/calls/{id}}.
     *
     * @param id ключ записи
     * @return карточка {@link Views.Call}
     * @throws PortProblem если судозаход отсутствует (404)
     */
    @GetMapping("/calls/{id}")
    Object call(@PathVariable long id) { return port.call(id); }

    /**
     * Обрабатывает {@code GET /api/vessels}.
     *
     * @param filters подстрока q и необязательная сортировка sort=length
     * @return список объектов {@link Views.Ship}
     * @throws PortProblem если строка поиска недопустима
     */
    @GetMapping("/vessels")
    Object vessels(@RequestParam Map<String, String> filters) { return port.ships(filters); }

    /**
     * Обрабатывает {@code GET /api/berths}.
     *
     * @param filters подстрока q и необязательная сортировка sort=depth
     * @return список объектов {@link Views.Dock}
     * @throws PortProblem если строка поиска недопустима
     */
    @GetMapping("/berths")
    Object berths(@RequestParam Map<String, String> filters) { return port.docks(filters); }

    /**
     * Обрабатывает {@code GET /api/stats}.
     *
     * @return сводные показатели {@link Views.Stats}
     * @see PortService#stats
     */
    @GetMapping("/stats")
    Object stats() { return port.stats(); }

    /**
     * Преобразует прикладную ошибку в JSON с полем {@code message}.
     *
     * @param error исключение из обработчика запроса
     * @return ответ с исходным статусом HTTP и текстом ошибки
     */
    @ExceptionHandler(PortProblem.class)
    ResponseEntity<Map<String, String>> problem(PortProblem error) {
        return ResponseEntity.status(error.status).body(Map.of("message", error.getMessage()));
    }
}

