# Política de privacidad de Urdimbre

*[In English](PRIVACY.md). Último cambio: 30 de diciembre de 2026.*

Urdimbre es una app de gestión personal, de software libre, que publica [NOAFS](https://github.com/NOAFS).
**Quien publica la app no recibe ningún dato tuyo.** No hay cuenta, ni servidor propio, ni publicidad, ni
estadísticas de uso, ni rastreo.

## Qué guarda la app, y dónde

Lo que escribes y marcas (tareas, hábitos, áreas, metas, notas y registros, que pueden ser de tu salud si tú los
escribes) se queda en el espacio de la app en tu teléfono u ordenador, con las copias que hace sola. Android no deja que
otras apps lo lean, y la app no deja que Android se lo lleve a una copia en la nube. En el ordenador va cifrado, con una
llave que guarda Windows o el llavero de Linux. En un Linux sin llavero la llave está junto a los datos, y ahí solo los
protege poner una contraseña al abrir.

Si la app se cierra sola, guarda el motivo en el aparato para que puedas leerlo. No se envía a nadie.

## Qué sale de la app, solo si tú lo activas

| Qué | Adónde | Cómo |
| --- | --- | --- |
| Sincronización | El servidor Nextcloud o WebDAV que elijas | Cifrada en el aparato antes de salir. Ni el servidor ni nosotros podemos leerla |
| Copias periódicas | La carpeta del aparato o de tu servidor que elijas | Cifradas en el aparato con una contraseña tuya, que la app no guarda |
| Tareas de Nextcloud | Tu Nextcloud | Sin más cifrado que el de la conexión: quien lleva el servidor puede leer las tareas que compartas, con sus notas si no las apagas. Tú eliges si van también las rutinas y lo que aún no puedes hacer |
| Registro para otros programas | Tu servidor | Cifrado con una contraseña que tú das al otro programa, si no lo apagas. Las notas y los números quedan fuera si no los activas |
| Conexión con un juego | Un juego del mismo teléfono que tú aceptes | Cifrada y sin internet. Solo cuántas cosas tocaban y se hicieron cada día por nivel y por las etiquetas que elijas una a una, el nombre de esos niveles y etiquetas, si descansabas y cuándo cambió |
| Importar de Todoist | Todoist | La app solo lee, con la clave que le das. No la guarda |

El programa de ordenador hace una cosa más, y esta viene encendida hasta que la apagues en Ajustes, Acerca de: una vez
al día pregunta a GitHub cuál es la última versión. No envía nada tuyo, pero GitHub ve la dirección de tu conexión,
como cuando visitas su página. La app de Android no lo hace.

El programa de ordenador también lee las citas de los calendarios de tu Nextcloud, si sincronizas con uno, para enseñarlas en Hoy. Solo las lee, no las
guarda, y se apaga en Ajustes, Funciones.

Todas las conexiones con un servidor son https. Cada servidor tiene su propia política de privacidad, y lo que guarda es cosa suya y
tuya. Lo que compartes o exportas tú va adonde lo envíes.

## Permisos

- **Calendario**: solo si quieres ver las citas del día. Se leen en el aparato, y no se guardan ni se envían. Con tus datos solo se guarda el nombre y la cuenta de los calendarios que ocultas, para que un aparato nuevo empiece igual.
- **Avisos, alarmas exactas y arrancar con el teléfono**: solo para los avisos que pongas.
- **Huella y bloqueo del teléfono**: solo para abrir la app, si lo activas, o para confirmar que eres tú. Lo comprueba
  Android, y la app solo sabe si ha ido bien.
- **Internet**: solo para lo que dice el apartado de arriba.

## Cuánto se guarda y cómo se borra

Tus datos se guardan hasta que los quites. Lo que borras queda 30 días en la papelera, y después se elimina del
aparato, de sus siete copias diarias y, la siguiente vez que se sincroniza, de tu servidor. «Eliminar para siempre»,
en la papelera, lo hace sin esperar. Cada aparato guarda también una copia semanal y otra mensual, por si sus datos se
dañan: lo eliminado sigue en ellas hasta que otra las sustituye. Con un uso normal son dos meses como mucho; si dejas de usar
la app, se quedan como están, sin plazo. Los textos anteriores de lo que editas, y lo que anotaste en una marca que deshaces,
se eliminan entre 30 y 40 días después. Queda que ese día se hizo algo, sin su nombre ni sus notas, para las estadísticas.
«Eliminar para siempre» también permite no dejar nada en las estadísticas, o conservar solo su nombre.

Un aparato que no abre la app, o que no se sincroniza, conserva lo que tenía hasta que lo haga. Los archivos que exportas
los borras tú. De las copias periódicas la app quita las más antiguas y deja tantas como digas; lo eliminado sigue en ellas
mientras existan, y si apagas las copias o desinstalas la app se quedan donde están hasta que las borres. Para quitarlo todo, desinstala la app y borra la carpeta cifrada. En tu servidor, desactivar «Tareas de Nextcloud» o el «Registro para otros programas» borra sus archivos.
Tu servidor puede guardar copias propias.

## Preguntas

Abre una incidencia en <https://github.com/NOAFS/urdimbre/issues>. Es pública, así que no escribas ahí datos privados.
Si esta política cambia, su historial se puede leer en el mismo sitio.
