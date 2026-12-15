<p align="center"><img src="docs/logo.svg" width="128" height="128" alt="AndroidCraft logo"></p>

<h1 align="center">AndroidCraft</h1>

<p align="center"><a href="https://www.buymeacoffee.com/Un1que0ff"><img src="https://cdn.buymeacoffee.com/buttons/v2/default-violet.png" alt="Buy me a coffee" height="50"></a></p>

<p align="center"><a href="README.md">English</a> · <a href="README.ru.md">Русский</a> · <a href="README.de.md">Deutsch</a> · <b>Español</b> · <a href="README.zh.md">中文</a></p>

**Un navegador web pequeño, rápido y privado para teléfonos Android**: la versión móvil de [BrowserCraft](https://github.com/Un1que0ff/BrowserCraft), con un potente bloqueador de anuncios integrado, grupos de pestañas, marcadores, modo lectura, visor de PDF y una interfaz totalmente personalizable en cinco idiomas.

Escrito en Kotlin sobre **Android System WebView**, el motor Chromium que usa Chrome, así que las páginas se ven exactamente como en Chrome. La interfaz es el mismo HTML/CSS/JS que BrowserCraft para Windows y Linux, hecha para los dedos.

*Antes se llamaba **Suppa for Android**: pasó a llamarse AndroidCraft en la versión 0.2. Al actualizar se conserva todo: ajustes, pestañas, marcadores y contraseñas (el nombre del paquete, `com.suppa.browser`, no cambió).*

---

## Capturas de pantalla

| | | |
|---|---|---|
| ![](docs/screenshots/page.png) | ![](docs/screenshots/tabs.png) | ![](docs/screenshots/menu.png) |
| **Una página: ocupa toda la pantalla; la barra de direcciones se oculta al desplazarse** | **La pantalla de pestañas: cada pestaña como un mosaico con una imagen de su página** | **El menú ≡: con el tema del navegador** |
| ![](docs/screenshots/reader.png) | ![](docs/screenshots/pdf.png) | ![](docs/screenshots/settings-privacy.png) |
| **Modo lectura: solo el artículo, con tu tema** | **Los PDF se abren en la pestaña (PDF.js)** | **Ajustes → Privacidad: listas de filtros, YouTube y Spotify** |

---

## Lo más destacado

### Bloqueador de anuncios (sintaxis de filtros de uBlock Origin)
- **Bloqueo de solicitudes** y **ocultación de elementos** con EasyList, EasyPrivacy, uBlock filters y Quick fixes, y la lista de avisos de cookies; activado por defecto.
- **Scriptlets contra anuncios**: las reglas `##+js(...)` de las listas se ejecutan en la página antes que sus propios scripts y desactivan los scripts de anuncios y los muros de «desactiva tu bloqueador» (`set-constant`, `abort-on-property-read`, `abort-current-script`, `json-prune`, `no-setTimeout-if`, `no-fetch-if`, `window.open-defuser` y más).
- **Ocultación procedimental**: `:has-text()`, `:upward()`, `:remove()`, `:style()`, `:matches-css()`... para los sitios que esconden sus anuncios con astucia.
- **Más listas de filtros** (Ajustes → Privacidad → Listas de filtros): uBlock Privacy y Unbreak, AdGuard Base, **AdGuard Mobile Ads**, AdGuard Tracking Protection, la lista de Peter Lowe; molestias (Fanboy's Annoyance y Social, AdGuard Annoyances); seguridad (uBlock Badware y Resource abuse, Malicious URL Blocklist); listas regionales (alemán, ruso, español, chino).
- **YouTube**: los anuncios de vídeo que se cuelan se silencian, se saltan al final y se toca **Omitir** como con el dedo; **ocultar YouTube Shorts** (opcional).
- **Reproductor web de Spotify**: solicitudes de anuncios bloqueadas, un anuncio que aún suene se silencia y se salta, recuadros «Upgrade» ocultos.
- **≡ → Bloqueador de anuncios**: cuántas solicitudes se bloquearon en esta página, permitir anuncios en un sitio, actualizar las listas. Tus propias reglas: archivos `.txt` en `scripts/filters`.
- **Enlaces limpios** con las reglas de [ClearURLs](https://github.com/ClearURLs/Rules): las partes de rastreo de las direcciones se quitan antes de abrir una página, y las redirecciones de rastreo (`google.com/url?q=...`, `l.facebook.com/l.php?u=...`) van directamente a su destino.
- **Los avisos de cookies se responden por ti**: por defecto **solo cookies necesarias** («Rechazar todo») o «Aceptar todo».
- **Google: solo web**: un interruptor en las páginas de resultados de Google: resultados web sin AI Overview ni anuncios en cada búsqueda, hasta que lo desactives.

### El teléfono
- **La página ocupa toda la pantalla**: llega al borde inferior, y la **barra de direcciones se desliza fuera al desplazarte hacia abajo** y vuelve al desplazarte hacia arriba.
- **Tirar hacia abajo para recargar**: en la parte superior de una página, tira hasta que el círculo se llene y suelta. No estorba a listas, mapas ni juegos que usan el deslizamiento.
- **Deslizar en la barra de direcciones**: de lado para la pestaña anterior / siguiente, hacia abajo para la pantalla de pestañas.
- **Pestañas en su propia pantalla**: cada pestaña como un **mosaico con una imagen de su página**. Tocar = cambiar, × o deslizar = cerrar, mantener pulsado = menú, arrastrar sobre otro mosaico y mantener = **grupo de pestañas**.
- **Los enlaces de otras apps se abren de forma fiable**, también desde apps con «custom tabs» (correo, chat y redes sociales). Atrás vuelve a la app de la que vino el enlace.
- **Sugerencias mientras escribes**: pestañas abiertas, marcadores, historial y el **enlace que copiaste**; todo se busca en el teléfono.
- **Imagen en imagen** para vídeos a pantalla completa, **buscar el texto seleccionado** desde cualquier app, **añadir a la pantalla de inicio**, **guardar página sin conexión**, **abrir en la app**.

### Lectura y archivos
- **Modo lectura**: el artículo como texto limpio con tu tema, con o sin serifa, más grande o más pequeño ([Readability](https://github.com/mozilla/readability) de Mozilla).
- **Visor de PDF**: los PDF se abren en la pestaña con número de página, zoom, ajustar al ancho y Guardar ([PDF.js](https://mozilla.github.io/pdf.js/) de Mozilla, Apache-2.0; incluido, no se descarga nada).
- **Contenido Flash**: los juegos y animaciones `.swf` antiguos funcionan con [Ruffle](https://ruffle.rs/), que solo se carga en páginas con Flash.

### Privacidad y seguridad
- **Primero conexiones seguras**: los enlaces http:// prueban primero https://; un sitio sin versión segura pregunta antes de abrirse.
- **Permisos de los sitios recordados**: cámara, micrófono y ubicación se preguntan una vez por sitio; las ventanas emergentes que un sitio abre por sí mismo se bloquean.
- **Contraseñas guardadas**: cifradas con una clave que nunca sale del teléfono; mostrarlas, copiarlas y exportarlas pide tu huella, cara o bloqueo de pantalla. **Contraseñas seguras** en los formularios de registro. **Sincronización con BrowserCraft** en tu PC mediante Dropbox o Google Drive: contraseñas, direcciones, tarjetas y marcadores en un archivo cifrado con tu frase de contraseña.
- **Direcciones y pagos** — guarda direcciones, tarjetas y cuentas de PayPal (Ajustes -> Direcciones y pagos, o se ofrece tras enviar un formulario). Un botón **Rellenar** bajo el campo las rellena; el sitio nunca ve la lista, una tarjeta pide tu huella, cara o bloqueo de pantalla y el código de seguridad (CVV) nunca se guarda.
- **Pestañas de incógnito** con su propio almacén de cookies, sin capturas de pantalla. Sin cuenta, sin telemetría, sin analíticas.

### Tu aspecto
- **Idiomas**: English, Русский, Deutsch, Español, 中文 (Ajustes → Apariencia; *Automático* sigue al teléfono).
- Tema OLED (negro puro) / más oscuro / oscuro / claro / más claro, un tinte sobre toda la interfaz, cualquier color de acento, cualquier color de la interfaz, esquinas redondas o squircle, cinco estilos de iconos, escala de la interfaz. **El icono de la app toma tu color de acento.**
- Barra de direcciones arriba o abajo.

Además: historial, descargas, marcadores con carpetas, buscar en la página, sitio de escritorio, tamaño del texto, sitios web oscuros, zoom en cualquier sitio, copia de seguridad y restauración, importación y exportación de contraseñas, navegador predeterminado, actualizaciones desde GitHub con **Novedades**, tus propios scripts de usuario y archivos de interfaz (`Android/data/com.suppa.browser/files/scripts`).

No disponible: extensiones de Chrome (el WebView de Android no las admite).

## Instalación

**Requisitos:** Android 10 o posterior con Android System WebView actualizado.

Descarga `AndroidCraft-<versión>-android.apk` de la página [Releases](../../releases) y ábrelo en el teléfono (Android pide una vez permiso para instalar apps desde tu navegador o gestor de archivos). Después, AndroidCraft se actualiza solo desde GitHub.

## Compilarlo tú mismo

- **En Windows:** haz doble clic en **`build.bat`**. Instala lo que falte en `%LOCALAPPDATA%\SuppaAndroidTools` (Java 17, Android SDK, Gradle; sin permisos de administrador), crea una vez tu clave de firma en `%LOCALAPPDATA%\SuppaBrowser-android` (guárdala: Android solo instala una actualización sobre AndroidCraft si está firmada con la misma clave) y compila `dist\AndroidCraft-<versión>-android.apk`.
- **En GitHub:** cada push compila el APK (Actions → *Release* → la ejecución → Artifacts). *Release* → **Run workflow** (o una etiqueta `v<versión>`) lo publica como release. Antes, pon tu clave de firma en los secretos del repositorio (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEY_PASSWORD`; ver el inicio de `.github/workflows/release.yml`). *Screenshots* toma las capturas de arriba en un emulador de Android.

Estructura del código y créditos: en el [README en inglés](README.md).

## Licencia

[MIT](LICENSE)
