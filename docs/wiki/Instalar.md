> [English](Installing) · **Español**

Necesitas un teléfono con **Android 10 o posterior**. No hacen falta los servicios de Google.

1. Abre en el teléfono las [versiones publicadas](https://github.com/NOAFS/urdimbre/releases) y descarga el archivo `.apk` de la última.
2. Abre el archivo. Android pide permiso para instalar apps desde el navegador, solo la primera vez.
3. Abre Urdimbre y sigue en [Primeros pasos](Primeros-pasos).

Todavía no está en F-Droid ni en Google Play.

## Versiones nuevas

La app no busca actualizaciones por su cuenta. Hay dos formas de enterarte:

- Con [Obtainium](https://github.com/ImranR98/Obtainium), añade `https://github.com/NOAFS/urdimbre` y permite las
  versiones preliminares, porque de momento están marcadas así.
- En GitHub, con **Watch**, **Custom**, **Releases**.

Instala la versión nueva encima de la que tienes: tus datos se quedan. **Si usas varios aparatos, actualízalos todos.** El que se
queda atrás deja de sincronizar cuando encuentra algo que no conoce, y sigue después de actualizarlo.

## Si vienes de la 0.3.16 o anterior

La 0.3.17 está firmada con una clave nueva, así que Android no la instala encima de una anterior. Solo esta vez:

1. En Ajustes, **Datos y copias**, **Sincronización y copias**, elige **Guardar una copia cifrada**, con una contraseña que no olvides. Guarda
   el archivo fuera de la app, por ejemplo en Descargas.
2. Si sincronizas, espera a que diga **Al día** y ten a mano la contraseña de cifrado.
3. Desinstala la app e instala la nueva.
4. Conecta la misma carpeta, o elige **Recuperar una copia** en Ajustes, **Datos y copias**, **Copias de seguridad**.

## Comprobar el archivo

Cada versión publicada dice el SHA-256 de su archivo. En un ordenador, `sha256sum urdimbre-….apk` tiene que dar lo mismo.
