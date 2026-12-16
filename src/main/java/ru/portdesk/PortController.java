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
    private final PortService port;

    @Value("${port.author-name}") private String author;
    @Value("${port.author-group}") private String group;
    @Value("${port.author-contact}") private String contact;
    @Value("${port.start-date}") private String started;
    @Value("${port.finish-date}") private String finished;
    @Value("${port.demo}") private boolean demo;

    PortController(PortService port) { this.port = port; }

    @ModelAttribute
    void context(Principal principal, Model model) {
        if (principal != null) model.addAttribute("viewer", port.user(principal.getName()));
        model.addAttribute("demo", demo);
    }

    private Views.User viewer(Model model) { return (Views.User) model.getAttribute("viewer"); }

    @Value("${port.admin-password}") private String configuredPassword;

    @GetMapping("/login")
    String login(Model model) {
        model.addAttribute("defaultAdmin", demo && configuredPassword.isBlank());
        return "login";
    }

    @GetMapping("/register")
    String registration(Principal principal, Model model) {
        if (principal != null) return "redirect:/";
        model.addAttribute("form", Map.of());
        return "register";
    }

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

    private String registrationError(Map<String, String> form, Model model, HttpServletResponse response,
                                     int status, String message) {
        response.setStatus(status);
        model.addAttribute("form", Map.of("login", form.getOrDefault("login", ""),
                "fullName", form.getOrDefault("fullName", "")));
        model.addAttribute("problem", message);
        return "register";
    }

    @GetMapping("/")
    String home(Model model) {
        model.addAttribute("module", "home");
        model.addAttribute("stats", port.stats());
        model.addAttribute("upcoming", port.calls(Map.of("status", "PLANNED")).stream().limit(5).toList());
        return "home";
    }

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

    @GetMapping("/{module:calls|vessels|berths}/new")
    String create(@PathVariable String module, Model model) { return editor(module, 0, Map.of(), model); }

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

    private void checkWriter(Model model) {
        if (!viewer(model).canWrite()) throw new PortProblem(403, "Этот раздел доступен диспетчеру или администратору.");
    }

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

    @GetMapping("/stats")
    String stats(Model model) {
        model.addAttribute("module", "stats");
        model.addAttribute("stats", port.stats());
        return "stats";
    }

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

    @GetMapping("/admin/users")
    String users(Model model) {
        model.addAttribute("module", "admin");
        model.addAttribute("users", port.users(viewer(model)));
        model.addAttribute("roles", Role.values());
        return "users";
    }

    @PostMapping("/admin/users/{id}")
    String setRole(@PathVariable long id, @RequestParam String role, Model model, RedirectAttributes redirect) {
        port.changeRole(viewer(model), id, role);
        redirect.addFlashAttribute("notice", "Роль обновлена.");
        return "redirect:/admin/users";
    }

    @RequestMapping("/error/forbidden")
    String forbidden() { throw new PortProblem(403, "Действие недоступно. Обновите страницу и повторите вход."); }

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
    private final PortService port;
    PortApi(PortService port) { this.port = port; }

    @GetMapping("/calls")
    Object calls(@RequestParam Map<String, String> filters) { return port.calls(filters); }
    @GetMapping("/calls/{id}")
    Object call(@PathVariable long id) { return port.call(id); }
    @GetMapping("/vessels")
    Object vessels(@RequestParam Map<String, String> filters) { return port.ships(filters); }
    @GetMapping("/berths")
    Object berths(@RequestParam Map<String, String> filters) { return port.docks(filters); }
    @GetMapping("/stats")
    Object stats() { return port.stats(); }

    @ExceptionHandler(PortProblem.class)
    ResponseEntity<Map<String, String>> problem(PortProblem error) {
        return ResponseEntity.status(error.status).body(Map.of("message", error.getMessage()));
    }
}

