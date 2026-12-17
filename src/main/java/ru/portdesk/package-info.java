/**
 * <strong>Port Desk</strong> — информационно-справочная система морского порта.
 * Система хранит расписание судозаходов, характеристики судов и причалов, роли сотрудников и время ожидания.
 *
 * <h2>Как диспетчер назначает причал</h2>
 * <ol>
 *   <li>{@link ru.portdesk.PortController#save PortController.save} принимает форму и передаёт поля в
 *       {@link ru.portdesk.PortService#saveCall PortService.saveCall}.</li>
 *   <li>Сервис блокирует расписание на время транзакции, проверяет актуальную роль пользователя,
 *       загружает судно и причал. {@link ru.portdesk.PortRules#validateTimes PortRules.validateTimes} проверяет порядок событий.</li>
 *   <li>Для активного захода {@link ru.portdesk.PortRules#fits PortRules.fits} сопоставляет длину судна с длиной причала,
 *       осадку с глубиной. {@link ru.portdesk.PortStore#overlapping PortStore.overlapping} ищет занятое судно или причал.</li>
 *   <li>При конфликте форма показывает причину отказа с кодом HTTP 409. После успешного сохранения
 *       диспетчер видит обновлённый журнал.</li>
 * </ol>
 *
 * <h2>Пример из учебного расписания</h2>
 * <p>12 декабря 2026 года «Северная звезда» занимает A-01 с 15:00 до 22:00.
 * Для «Янтарного берега» заявка на тот же причал с 13:00 до 17:00 пересекается
 * с этим интервалом. Если перенести отправление на 15:00, оба захода допустимы.
 * Все часы указаны по московскому времени.</p>
 *
 * <h2>Данные и доступ</h2>
 * <ul>
 *   <li>{@link ru.portdesk.PortCall} связывает {@link ru.portdesk.Vessel} и {@link ru.portdesk.Berth}.
 *       Длина хранится в метрах, глубина и осадка в дециметрах.</li>
 *   <li>{@link ru.portdesk.SecurityConfig} настраивает вход. {@link ru.portdesk.Role} задаёт права
 *       читателя, диспетчера и администратора.</li>
 *   <li>{@link ru.portdesk.PortApi} отдаёт данные для чтения в формате JSON.
 *       {@link ru.portdesk.PortService#stats PortService.stats} вычисляет среднее и максимальное ожидание швартовки.</li>
 *   <li>{@link ru.portdesk.PortDeskApplication} запускает приложение.
 *       {@link ru.portdesk.BootstrapData} готовит начальные записи.</li>
 * </ul>
 */
package ru.portdesk;
