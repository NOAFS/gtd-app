> [English](Computer-and-other-programs) · **Español**

## El programa para Windows y Linux

La misma app en una ventana. Se une a tu carpeta cifrada como un aparato más, así que necesita la [sincronización](Sincronizacion). De momento no está entre las versiones publicadas: se [construye desde el código](https://github.com/NOAFS/urdimbre/blob/main/docs/desktop.md) (en inglés).

Si la ventana es ancha, el menú está siempre a la izquierda y al tocar una tarea se abre al lado de la lista, sin salir de ella. Para marcarla como hecha, toca su círculo. En una tableta pasa lo mismo.
Con el botón derecho del ratón salen las opciones de una tarea.

Tus datos se guardan cifrados en el ordenador, y puedes pedir además una [contraseña al abrir](Datos-y-copias#contraseña-o-pin-al-abrir).

Se pone al día cinco segundos después de cada cambio. Esto viene encendido, y se apaga en Ajustes, **Funciones**:

- **Avisos**, mientras el programa está abierto, aunque esté minimizado. Si también avisa tu teléfono, llegarán los dos, salvo que ya lo hayas hecho.
- **Citas del día**, leídas de los calendarios de tu Nextcloud. No cambia nada en ellos ni las guarda.

| Teclas | Qué hacen |
| --- | --- |
| Ctrl+N | Apuntar algo |
| Ctrl+Intro | Guardar lo apuntado |
| Ctrl+F | Buscar |
| Ctrl+1 a Ctrl+4 | Cambiar de pestaña |
| Ctrl+más, Ctrl+menos, Ctrl+0 | Más grande, más pequeño, tamaño normal |
| Esc | Volver atrás |

## Tareas en Nextcloud

Enseña tus acciones en la app Tareas de Nextcloud, y en cualquier otra que use CalDAV. Si marcas una allí, queda marcada en la app, y
lo que añadas va a la bandeja. De cada rutina sale la próxima vez. Sale todo, también las notas, salvo lo que apagues: las rutinas, lo que aún no
puedes hacer, las notas o las áreas que elijas. [Cómo funciona](https://github.com/NOAFS/urdimbre/blob/main/docs/nextcloud-tasks.md) (en inglés).

## Registro para otros programas

Deja un archivo por día en tu servidor, para que lo lea un resumen o un panel tuyo.
[Qué hay en los archivos](https://github.com/NOAFS/urdimbre/blob/main/docs/days.md) (en inglés).

> [!IMPORTANT]
> Las tareas en Nextcloud van **sin cifrar**, porque si no los otros programas no podrían leerlas. El registro va cifrado con una contraseña que
> es solo para sus archivos y que pones en el otro programa; puedes apagarlo. Las dos opciones están apagadas, eliges qué áreas se quedan
> fuera, y cada una se enciende en un solo aparato. El registro solo está en el teléfono.

## Conexión con un juego

Un juego del mismo teléfono puede leer cuántas cosas hiciste cada día, sin internet y sin ver cuáles eran. También puedes elegir etiquetas para que lea cuántas hiciste de cada una. Está apagada, y se conecta comparando un
código. Está en **Ajustes**, **Funciones**. [Cómo se conecta un juego](https://github.com/NOAFS/urdimbre/blob/main/docs/game.md) (en inglés).

## Un asistente que propone

La app no lleva inteligencia artificial. Si quieres una, `urdimbre-assistant` es un programa aparte para el ordenador: la IA que elijas puede leer lo
que le permitas y **proponer** cambios. Cada propuesta espera en la bandeja hasta que la aceptas o la descartas. Si propone borrar algo o llevarlo a un sitio cerrado, la app avisa y espera cinco segundos. Lo que lee sale del cifrado, así que lee
antes [lo que hay que saber](https://github.com/NOAFS/urdimbre/blob/main/docs/assistant.md) (en inglés).

## Enlaces

Desde una nota u otra app, estas direcciones abren Urdimbre:

```
urdimbre://today    urdimbre://next    urdimbre://areas    urdimbre://review
urdimbre://capture?text=Comprar%20leche
```

**Copiar enlace**, en el menú de una acción, un proyecto o un objetivo, da el suyo.

Otras dos añaden algo o lo marcan como hecho. Siempre preguntan antes, porque un enlace lo puede escribir cualquiera:

```
urdimbre://new?text=Comprar%20leche&due=2027-01-31&time=18:00
urdimbre://done/…
```

La fecha y la hora son opcionales. En la segunda va lo que hay detrás de `action/` en el enlace copiado de la acción.
