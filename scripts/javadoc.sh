#!/usr/bin/env bash
# Запуск из любой папки. Нужны JDK 21+ и Maven.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p target
mvn -q dependency:build-classpath -DincludeScope=compile -Dmdep.outputFile=target/javadoc-classpath.txt
extra=(--no-platform-links)
if [[ "$(javadoc --help)" == *--no-fonts* ]]; then
    extra+=(--no-fonts)
fi
javadoc -quiet -private -notimestamp "${extra[@]}" \
    --release 21 -Xdoclint:all,-missing -Werror \
    -encoding UTF-8 -docencoding UTF-8 -charset UTF-8 \
    -windowtitle "Port Desk · JavaDoc" \
    -doctitle "Port Desk — информационно-справочная система морского порта" \
    -classpath "$(cat target/javadoc-classpath.txt)" \
    -d docs src/main/java/ru/portdesk/*.java
# В JDK 25 даже с --no-fonts стандартная таблица стилей импортирует dejavu.css.
if [[ ! -f docs/resource-files/fonts/dejavu.css && -f docs/resource-files/stylesheet.css ]]; then
    mkdir -p docs/resource-files/fonts
    printf '%s\n' '/* Use the system fonts selected by the browser. */' > docs/resource-files/fonts/dejavu.css
fi
