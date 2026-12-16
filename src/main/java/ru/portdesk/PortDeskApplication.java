package ru.portdesk;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Запускает веб-приложение и конфигурацию Spring. */
@SpringBootApplication
public class PortDeskApplication {
    public static void main(String[] args) {
        SpringApplication.run(PortDeskApplication.class, args);
    }
}
