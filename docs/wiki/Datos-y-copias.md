> [English](Data-and-copies) · **Español**

Todo lo de aquí está en Ajustes, **Datos y copias**.

## Venir de Todoist

1. Toca **Importar de Todoist** y pega tu **token de la API**, que está en los ajustes de Todoist, Integraciones, Desarrollador.
2. Di en qué se convierte cada proyecto: un área, un proyecto o solo sus tareas. Y qué significan tus etiquetas.
3. Di cómo se porta lo que se repite: un hábito caduca, y una tarea que vuelve espera.
4. Mira qué se va a crear y toca **Importar**.

En Todoist no cambia nada, y el token no se guarda. No se traen las secciones, los recordatorios, los comentarios ni lo ya completado. Si no
te gusta el resultado, **Quitar lo que importé** lo lleva a la papelera.

## Copias

| Copia | Cómo |
| --- | --- |
| **Diaria, semanal y mensual, en el aparato** | Sola, por si los datos se dañan: la app abre la más nueva que esté bien. Se va si desinstalas la app |
| **Periódica, fuera de la app** | **Copias de seguridad**, **Periódicas**. Cada día, semana o mes, en una carpeta del aparato o en tu servidor. Sigue ahí si desinstalas la app |
| **En un archivo, a mano** | **Copias de seguridad**, **Guardar una copia cifrada** |
| **En tu servidor** | La [sincronización](Sincronizacion) |

Las dos que salen de la app van cifradas con una contraseña que eliges: sin ella no se pueden abrir, y nadie puede recuperarla.

Para las periódicas:

1. En **Dónde**, elige una carpeta del teléfono, de una tarjeta o de un disco. No hace falta Nextcloud. Si sincronizas, también puede ser
   una carpeta de tu servidor.
2. Di cada cuánto y cuántas se guardan. Al hacer una nueva se borra la más antigua de las que hizo ese aparato, y nada más.
3. Apunta la contraseña y toca **Empezar a hacer copias**.

Cada aparato tiene las suyas. Si dejan de poder hacerse durante varios días, lo dice en Hoy.

Para traer una de vuelta, **Recuperar una copia**. Se suma a lo que hay: no se borra nada.

## Llevarte tus datos

**Exportar sin cifrar** deja un archivo legible con todo, para otros programas. Cualquiera que lo abra podrá leerlo.

## Contraseña o PIN al abrir

Está apagado. Se pone en **Contraseña o PIN al abrir**, con al menos 4 letras o números.

| | Qué hace | Si la olvidas |
| --- | --- | --- |
| **Teléfono** | Es una puerta: evita que quien coja tu teléfono abierto entre en la app. El widget y los avisos siguen enseñando tareas | Entras con la huella o el bloqueo del teléfono, si lo dejaste activado. Si no, hay que reinstalar y volver a conectar |
| **Ordenador** | Tus datos ya van siempre cifrados. Con la contraseña, además, no se abren sin ella | Entras con la **clave de recuperación**, si la guardaste. Si no, empiezas de nuevo y vuelves a conectar |

Si no sincronizas, guarda antes una copia cifrada: es lo único que te quedaría. En el ordenador, apunta la clave de recuperación en papel.

En el ordenador puedes cambiar dos cosas en esa misma pantalla. Antes de cada cambio te dice qué pierdes:

- **Pedir también la llave del sistema.** Encendido, hacen falta la contraseña y la llave que guarda Windows o el llavero de Linux. Apagado, basta con la contraseña, y tiene que ser larga: 12 letras variadas o más. En un Linux sin llavero no aparece, porque no cambiaría nada.
- **Tener una clave de recuperación.** Si lo apagas, tus datos se vuelven a cifrar y la clave que apuntaras deja de servir. Si olvidas la contraseña, solo podrás empezar de nuevo.

## Borrar

Lo que borras se queda 30 días en la **Papelera**. Después se elimina de verdad, también de las copias diarias y de tu servidor.
**Eliminar para siempre** lo hace sin esperar, y pregunta qué dejar en las estadísticas: nada, que algo se hizo sin decir qué, o solo el nombre. En la copia semanal y en la mensual del aparato sigue hasta que otras las sustituyen, y eso solo pasa si sigues usando la app. Lo que sale de la app, periódico o a mano, no se cambia: lo borrado sigue en esas copias mientras existan. Más en la [política de privacidad](https://github.com/NOAFS/urdimbre/blob/main/PRIVACIDAD.md).
