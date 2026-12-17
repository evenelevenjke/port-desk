package ru.portdesk;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

/** Настраивает вход по сессии и закрывает рабочие страницы для гостей. */
@Configuration
class SecurityConfig {
    /**
     * Настраивает BCrypt с параметром стоимости 12.
     *
     * @return кодировщик для регистрации и проверки паролей
     */
    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(12); }

    /**
     * Загружает данные для входа. Прикладную роль сервис заново читает из базы при изменении данных.
     *
     * @param port сервис учётных записей
     * @return источник данных Spring Security для проверки логина и пароля
     * @see PortService#user(String)
     */
    @Bean UserDetailsService accountDetails(PortService port) {
        return login -> {
            PortUser account = port.credentials(login);
            if (account == null) throw new UsernameNotFoundException("Пользователь не найден");
            return User.withUsername(account.login).password(account.passwordHash).roles("MEMBER").build();
        };
    }

    /**
     * Разрешает гостям вход, регистрацию и загрузку статики. Для рабочих страниц и API требуется сессия.
     * При выходе удаляется cookie с идентификатором сессии.
     *
     * @param security конфигурация безопасности HTTP
     * @return цепочка фильтров приложения
     * @throws Exception если Spring Security не смог собрать цепочку фильтров
     */
    @Bean SecurityFilterChain access(HttpSecurity security) throws Exception {
        return security
                .authorizeHttpRequests(rules -> rules
                        .dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD).permitAll()
                        .requestMatchers("/login", "/register", "/style.css", "/port.js").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/**").authenticated()
                        .anyRequest().authenticated())
                .formLogin(login -> login.loginPage("/login").defaultSuccessUrl("/", true).permitAll())
                .logout(logout -> logout.logoutSuccessUrl("/login?logout").deleteCookies("JSESSIONID"))
                .headers(headers -> headers.contentSecurityPolicy(csp -> csp.policyDirectives(
                        "default-src 'self'; style-src 'self'; script-src 'self'; img-src 'self'; frame-ancestors 'none'")))
                .exceptionHandling(errors -> errors.accessDeniedPage("/error/forbidden"))
                .build();
    }
}

