package ru.portdesk;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Запускает веб-приложение и конфигурацию Spring. */
@SpringBootApplication
public class PortDeskApplication {
    /**
     * Создаёт контекст Spring Boot и запускает встроенный веб-сервер.
     *
     * @param args аргументы командной строки, включая параметры Spring Boot
     */
    public static void main(String[] args) {
        SpringApplication.run(PortDeskApplication.class, args);
    }
}
