# Política de privacidad de Urdimbre

*[In English](PRIVACY.md). Último cambio: 26 de diciembre de 2026.*

Urdimbre es una app de gestión personal, de software libre, que publica [NOAFS](https://github.com/NOAFS).
**Quien publica la app no recibe ningún dato tuyo.** No hay cuenta, ni servidor propio, ni publicidad, ni
estadísticas de uso, ni rastreo.

## Qué guarda la app, y dónde

Lo que escribes y marcas (tareas, hábitos, áreas, metas, notas y registros, que pueden ser de tu salud si tú los
escribes) se queda en el espacio de la app en tu teléfono u ordenador, con sus copias diarias. Android no deja que
otras apps lo lean, y la app no deja que Android se lo lleve a una copia en la nube.

Si la app se cierra sola, guarda el motivo en el aparato para que puedas leerlo. No se envía a nadie.

## Qué sale del aparato, solo si tú lo activas

| Qué | Adónde | Cómo |
| --- | --- | --- |
| Sincronización | El servidor Nextcloud o WebDAV que elijas | Cifrada en el aparato antes de salir. Ni el servidor ni nosotros podemos leerla |
| Tareas de Nextcloud | Tu Nextcloud | Sin más cifrado que el de la conexión: quien lleva el servidor puede leer las tareas que compartas |
| Registro para otros programas | Tu servidor | Igual. Las notas y los números quedan fuera si no los activas |
| Importar de Todoist | Todoist | La app solo lee, con la clave que le das. No la guarda |

Todas las conexiones son https. Cada servidor tiene su propia política de privacidad, y lo que guarda es cosa suya y
tuya. Lo que compartes o exportas tú va adonde lo envíes.

## Permisos

- **Calendario**: solo si quieres ver las citas del día. Se leen en el aparato, y no se guardan ni se envían.
- **Avisos, alarmas exactas y arrancar con el teléfono**: solo para los avisos que pongas.
- **Internet**: solo para lo que dice la tabla de arriba.

## Cuánto se guarda y cómo se borra

Tus datos se guardan hasta que los quites. Lo que borras deja de verse, y la papelera lo enseña durante 30 días. Después
sigue en el historial de cambios que la app necesita para que tus aparatos se pongan de acuerdo, en el aparato y
cifrado en tu servidor. Para eliminarlo del todo, desinstala la app, que borra todo lo que guarda en el aparato, y
borra la carpeta cifrada. En tu servidor,
desactivar «Tareas de Nextcloud» o el «Registro para otros programas» borra sus archivos.
Tu servidor puede guardar copias propias.

## Preguntas

Abre una incidencia en <https://github.com/NOAFS/gtd-app/issues>. Es pública, así que no escribas ahí datos privados.
Si esta política cambia, su historial se puede leer en el mismo sitio.
