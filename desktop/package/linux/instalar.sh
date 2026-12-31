#!/bin/sh
# Copia el programa en la carpeta personal y lo añade al menú. No necesita ser administrador.
# Para quitarlo: ./instalar.sh --quitar (los datos se quedan).
set -eu
base=${XDG_DATA_HOME:-${HOME:?}/.local/share}
program=$base/urdimbre-programa
menu=$base/applications/urdimbre.desktop
if [ "${1:-}" = --quitar ]; then
    rm -rf "${base:?}/urdimbre-programa"
    rm -f "$menu"
    echo "Quitado. Tus datos siguen en $base/urdimbre"
    exit
fi
here=$(cd "$(dirname "$0")" && pwd -P)
if [ "$here" = "$(cd "$program" 2>/dev/null && pwd -P)" ]; then
    echo "Ya está instalado aquí."
    exit
fi
mkdir -p "$base/applications"
# La versión anterior solo se quita cuando la nueva ya está copiada entera.
new=$base/urdimbre-programa.nuevo
trap 'rm -rf "${base:?}/urdimbre-programa.nuevo"' EXIT
rm -rf "${base:?}/urdimbre-programa.nuevo"
cp -R "$here" "$new"
rm -rf "${base:?}/urdimbre-programa"
mv "$new" "$program"
# Las primeras versiones de prueba se llamaban GTD. Se quita el programa, no sus datos.
rm -rf "${base:?}/gtd-programa"
rm -f "$base/applications/gtd-app.desktop"
cat > "$menu" <<FIN
[Desktop Entry]
Type=Application
Name=Urdimbre
Comment=Tareas, hábitos y objetivos
Exec="$program/bin/Urdimbre"
Icon=$program/lib/Urdimbre.png
Categories=Office;ProjectManagement;
StartupWMClass=gtd-desktop-MainKt
Actions=capture;

[Desktop Action capture]
Name=Capturar
Exec="$program/bin/Urdimbre" --capture
FIN
# Prepara las clases de Java para que se abra antes. Tiene que hacerse donde se va a quedar, porque Java
# comprueba la ruta y la fecha de cada archivo. Si algo falla, el programa funciona igual, solo que más despacio.
prepare() {
    server=$program/lib/runtime/lib/server
    jars=$(sed -n 's/^app\.classpath=\$APPDIR\///p' "$program/lib/app/Urdimbre.cfg" | while read -r jar; do printf ':%s' "$program/lib/app/$jar"; done)
    env -u JAVA_TOOL_OPTIONS -u _JAVA_OPTIONS -u JDK_JAVA_OPTIONS "$program/lib/runtime/bin/java" -Xshare:dump -Xmx768m -XX:+UseG1GC \
        -XX:SharedClassListFile="$program/lib/app/classes.txt" -XX:SharedArchiveFile="$server/new.jsa" -cp "${jars#:}" > /dev/null 2>&1 &&
        mv "$server/new.jsa" "$server/classes.jsa"
}
echo "Preparando el programa para que se abra antes. Tarda unos segundos…"
prepare || { rm -f "$program/lib/runtime/lib/server/new.jsa"; echo "No se ha podido. Funciona igual, pero tarda algo más en abrirse."; }
echo "Listo: busca Urdimbre en el menú de aplicaciones."
