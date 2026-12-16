"""Проверка интерфейса на отдельной учебной базе. Выполняется после smoke.sh."""
from pathlib import Path
from playwright.sync_api import sync_playwright, expect

URL = "http://127.0.0.1:8080"
OUT = Path("target/screens")
OUT.mkdir(parents=True, exist_ok=True)


def capture(page, name):
    page.screenshot(path=OUT / f"{name}.png", full_page=True, animations="disabled")


def login(page, name, password):
    page.goto(URL + "/login")
    page.locator('[name="username"]').fill(name)
    page.locator('[name="password"]').fill(password)
    page.locator('form[action="/login"] button').click()
    expect(page).to_have_url(URL + "/")


with sync_playwright() as pw:
    chrome = pw.chromium.launch(channel="chrome", headless=True)
    page = chrome.new_page(viewport={"width": 1500, "height": 820}, locale="ru-RU")
    page.goto(URL + "/login")
    capture(page, "login")
    login(page, "dispatch", "PortDispatch-2026")
    page.goto(URL + "/calls")
    expect(page.locator("tbody tr")).to_have_count(9)
    page.locator('[name="q"]').fill("Маяк")
    page.locator('[name="status"]').select_option("PLANNED")
    page.locator('[name="from"]').fill("2026-12-12")
    page.locator('[name="to"]').fill("2026-12-12")
    page.locator("form.filter button").click()
    expect(page.locator("tbody tr")).to_have_count(1)
    capture(page, "search")
    page.get_by_text("Изменить", exact=True).click()
    expect(page.locator('[name="purpose"]')).to_have_value("Прибытие парома")
    capture(page, "editor")
    page.goto(URL + "/calls/new")
    page.locator('[name="vesselId"]').select_option(label="Маяк")
    page.locator('[name="berthId"]').select_option(label="C-03")
    page.locator('[name="arrival"]').fill("2026-12-12T10:00")
    page.locator('[name="departure"]').fill("2026-12-12T12:00")
    page.locator('[name="status"]').select_option("PLANNED")
    page.locator('[name="purpose"]').fill("Проверка интервала")
    page.locator('form.stack button[type="submit"]').click()
    expect(page.locator('[role="alert"]')).to_contain_text("Интервал пересекается")
    capture(page, "conflict")
    page.goto(URL + "/stats")
    expect(page.locator("body")).to_contain_text("36 мин")
    capture(page, "stats")
    page.goto(URL + "/about")
    capture(page, "about")
    page.context.clear_cookies()
    login(page, "admin", "PortAdmin-2026")
    page.goto(URL + "/admin/users")
    expect(page.locator("tbody tr")).to_have_count(3)
    capture(page, "roles")
    chrome.close()
