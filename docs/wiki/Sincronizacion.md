> [English](Synchronisation) · **Español**

Tus aparatos se ponen de acuerdo a través de una carpeta de **tu Nextcloud o de cualquier servidor WebDAV**. Todo sale cifrado del teléfono:
el servidor guarda archivos que no puede leer. Sin ella, la app funciona igual.

## El primer aparato

1. En Ajustes, **Datos y copias**, **Sincronización y copias**, escribe la dirección de tu Nextcloud y toca **Conectar**.
2. Se abre el navegador. Entra, acepta y vuelve a la app.
3. Elige la carpeta, si no te gusta la que propone.
4. Apunta en papel la **contraseña de cifrado**. La app propone seis palabras al azar.

> [!WARNING]
> Nadie puede recuperar la contraseña de cifrado, tampoco la app. Hará falta para añadir otro aparato o para recuperar tus datos si pierdes el
> teléfono.

Para otro servidor WebDAV, toca **Usar otro servidor WebDAV** y da su dirección, usuario y contraseña. Tiene que ser `https`.

## Los demás

Haz lo mismo con **la misma carpeta** y la misma contraseña. Lo que hubiera en ese aparato se suma al resto. La primera vez
copia el aspecto de los demás y ofrece sus calendarios; después, cada uno tiene lo suyo.

## Cuándo sincroniza

Después de cada cambio, al abrir la app y cada hora en segundo plano si Android lo permite. Si algo va mal, Hoy lo dice. Dos aparatos se pueden
usar a la vez sin conexión: sus cambios se juntan después, sin preguntar.

## Cambiar cosas

- **La carpeta** se puede mover desde la app, con los datos dentro. Los demás aparatos la siguen solos, y uno nuevo la busca al conectarlo. No la muevas a mano en Nextcloud.
- **La contraseña de cifrado** se puede cambiar, escribiendo la de ahora o confirmando que eres tú. Los demás aparatos pedirán la nueva.
- **Si pierdes un aparato**, cambia la contraseña de cifrado desde otro y retira el perdido en Nextcloud, en Seguridad.

## Cifrado poscuántico

La clave de tus datos está protegida frente a los ordenadores cuánticos que pueda haber algún día. Si tu servidor puede, la conexión también, y
puedes exigirlo. Si tu carpeta es anterior a la versión 0.3.15, cambia la contraseña de cifrado para tenerla. De qué protege y de qué no lo explica, en inglés, [el documento técnico](https://github.com/NOAFS/gtd-app/blob/main/docs/sync.md).
