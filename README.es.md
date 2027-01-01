[English](README.md) · **Español**

<p align="center"><img src="docs/images/es/header.png" alt="Urdimbre: tareas, hábitos, proyectos y objetivos en un solo sitio, sin prisas ni culpas. Tres pantallas de la app: Áreas, Hoy y Estadísticas" width="100%"></p>

<p align="center">
  <a href="https://github.com/NOAFS/urdimbre/releases"><img src="https://img.shields.io/github/v/release/NOAFS/urdimbre?include_prereleases&label=versi%C3%B3n&color=B4533A" alt="Última versión"></a>
  <img src="https://img.shields.io/badge/Android-10%20o%20posterior-B4533A" alt="Android 10 o posterior">
  <a href="LICENSE"><img src="https://img.shields.io/badge/licencia-GPL--3.0--or--later-B4533A" alt="Licencia: GPL-3.0-or-later"></a>
  <img src="https://img.shields.io/badge/servicios%20de%20Google-no%20hacen%20falta-B4533A" alt="Servicios de Google: no hacen falta">
</p>

<p align="center"><b><a href="https://github.com/NOAFS/urdimbre/releases">Descargar</a> · <a href="https://github.com/NOAFS/urdimbre/wiki/Inicio">Guía</a> · <a href="PRIVACIDAD.md">Privacidad</a> · <a href="https://github.com/NOAFS/urdimbre/issues">Contar un problema</a></b></p>

Urdimbre es una app de gestión personal para Android, libre y privada, pensada para acompañarte durante años. Es
**profunda al configurar y trivial al usar**: abrir, tocar, hecho.

La *urdimbre* son los hilos fijos de un telar, sobre los que cada persona teje su propia tela.

> [!NOTE]
> Todavía está en pruebas. Se usa a diario, pero hasta la primera versión estable conviene guardar
> [una copia de tus datos](https://github.com/NOAFS/urdimbre/wiki/Datos-y-copias).

## Cómo es

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/images/es/today.png" alt="Hoy, con lo esencial primero" width="240"><br><b>Hoy</b><br>Solo lo que toca. Un toque completa y otro lo deshace.</td>
    <td align="center" width="33%"><img src="docs/images/es/capture.png" alt="Apuntar algo, con algo parecido que ya existe" width="240"><br><b>Capturar</b><br>Apúntalo sin preguntas. Ya lo aclararás.</td>
    <td align="center" width="33%"><img src="docs/images/es/areas.png" alt="Áreas, con sus proyectos y objetivos" width="240"><br><b>Áreas</b><br>Las partes de tu vida, con sus proyectos y objetivos.</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/es/goal.png" alt="Un objetivo, con su meta y lo que ayuda" width="240"><br><b>Objetivos</b><br>Seis preguntas convierten un objetivo vago en un primer paso.</td>
    <td align="center"><img src="docs/images/es/stats.png" alt="Estadísticas de una semana" width="240"><br><b>Estadísticas</b><br>Cómo ha ido la semana, el mes o el año.</td>
    <td align="center"><img src="docs/images/es/today-dark.png" alt="Hoy con el aspecto oscuro" width="240"><br><b>A tu gusto</b><br>Claro, oscuro, negro puro o tinta electrónica, del color que quieras.</td>
  </tr>
</table>

## Qué hace

- **Tareas y hábitos, con la misma pieza.** Un hábito caduca y una tarea espera. También hay cosas que evitar:
  si no tocas nada, el día cuenta como superado.
- **Repeticiones para la vida real.** Días fijos, unos días después de la última vez, tres veces por semana,
  entrenamientos que se turnan o repasos cada vez más separados para recordar lo que aprendes.
- **Descansos sin culpa.** Unas vacaciones, una enfermedad o un mal día pausan lo que elijas, y no cuenta como fallo.
- **Revisión** semanal, mensual y anual, con una pregunta cada vez, para aprender a planear mejor.
- **Un widget** para completar cosas sin abrir la app.
- **Atributos y monedas**, si te gustan. Vienen apagados y la app funciona igual sin ellos.
- **Importar de Todoist**, viendo qué se va a crear antes de guardar nada.

<p align="center"><img src="docs/images/es/widget.png" alt="El widget en la pantalla de inicio, con una tarea hecha y tachada" width="420"></p>

## Tus datos son tuyos

- Viven en tu teléfono. **No hay cuenta, ni publicidad, ni rastreo, ni servidor nuestro.**
- Si quieres, tus aparatos se sincronizan a través de una carpeta de **tu Nextcloud o de cualquier servidor WebDAV**,
  siempre cifrada antes de salir, con [cifrado poscuántico](https://github.com/NOAFS/urdimbre/wiki/Sincronizacion). El servidor no puede leerla.
- Dos opciones dejan algo en tu servidor para [otros programas](https://github.com/NOAFS/urdimbre/wiki/Ordenador-y-otros-programas):
  las tareas en Nextcloud, sin cifrar, y un registro de cada día, cifrado con una contraseña propia si no dices otra cosa.
  Están apagadas hasta que las enciendas.
- Todo se puede exportar en un archivo legible.

Más en la [política de privacidad](PRIVACIDAD.md).

## Instalarla

1. En un teléfono con Android 10 o posterior, abre las [versiones publicadas](https://github.com/NOAFS/urdimbre/releases)
   y descarga el archivo `.apk` de la última.
2. Ábrelo. Android te pedirá permiso para instalar apps desde el navegador.
3. Elige las partes de tu vida que quieres cuidar, toca **+** y escribe lo primero que tengas en la cabeza.

Todavía no está en F-Droid ni en Google Play. La [guía](https://github.com/NOAFS/urdimbre/wiki/Inicio) explica lo demás, y
[cómo enterarte de las versiones nuevas](https://github.com/NOAFS/urdimbre/wiki/Instalar).

También hay [un programa para Windows y Linux](docs/desktop.md) y [un asistente opcional](docs/assistant.md) con el que
una IA de tu elección puede proponer mientras tú decides. De momento, los dos se construyen desde el código.

## Para quien quiera mirar por dentro

Está hecha en Kotlin multiplataforma, con Compose. La documentación técnica está en inglés: empieza por el
[README](README.md#for-whoever-wants-to-look-inside) y la carpeta [docs](docs).

## Hecha con una IA

Urdimbre la diseña y la prueba una persona, y el código lo escribe casi todo una IA (Claude) siguiendo sus decisiones.
Cada versión pasa pruebas automáticas y se usa a diario antes de publicarse. La app no lleva IA dentro ni envía tus
datos a ninguna. El programa `assistant` es otra cosa, opcional y aparte: es para quien quiera que una IA de su elección
lea lo que le permita.

## Licencia

[GPL-3.0 o posterior](LICENSE).
