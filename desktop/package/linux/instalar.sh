#!/bin/sh
# Copia el programa en la carpeta personal y lo añade al menú. No necesita ser administrador.
# Para quitarlo: ./instalar.sh --quitar (los datos se quedan).
set -eu
base=${XDG_DATA_HOME:-${HOME:?}/.local/share}
program=$base/gtd-programa
menu=$base/applications/gtd-app.desktop
if [ "${1:-}" = --quitar ]; then
    rm -rf "${base:?}/gtd-programa"
    rm -f "$menu"
    echo "Quitado. Tus datos siguen en $base/gtd-app"
    exit
fi
here=$(cd "$(dirname "$0")" && pwd -P)
if [ "$here" = "$(cd "$program" 2>/dev/null && pwd -P)" ]; then
    echo "Ya está instalado aquí."
    exit
fi
mkdir -p "$base/applications"
# La versión anterior solo se quita cuando la nueva ya está copiada entera.
new=$base/gtd-programa.nuevo
trap 'rm -rf "${base:?}/gtd-programa.nuevo"' EXIT
rm -rf "${base:?}/gtd-programa.nuevo"
cp -R "$here" "$new"
rm -rf "${base:?}/gtd-programa"
mv "$new" "$program"
cat > "$menu" <<FIN
[Desktop Entry]
Type=Application
Name=GTD
Comment=Tareas, hábitos y objetivos
Exec="$program/bin/GTD"
Icon=$program/lib/GTD.png
Categories=Office;ProjectManagement;
StartupWMClass=gtd-desktop-MainKt
Actions=capture;

[Desktop Action capture]
Name=Capturar
Exec="$program/bin/GTD" --capture
FIN
echo "Listo: busca GTD en el menú de aplicaciones."
