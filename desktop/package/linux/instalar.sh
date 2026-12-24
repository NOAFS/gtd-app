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
here=$(cd "$(dirname "$0")" && pwd)
if [ "$here" = "$program" ]; then
    echo "Ya está instalado aquí."
    exit
fi
mkdir -p "$base/applications"
rm -rf "${base:?}/gtd-programa"
cp -R "$here" "$program"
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
