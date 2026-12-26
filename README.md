# Piloto de edición

App de Android que edita vídeos sola manejando la app CapCut del teléfono. Claude estudia tus vídeos, decide el montaje, toca la pantalla de CapCut y deja el proyecto listo para que lo revises. Solo exporta cuando se lo pides.

**Descarga:** [`apk/piloto-de-edicion-0.6.apk`](apk/piloto-de-edicion-0.6.apk)

> **Estado:** probada en un Android 12 emulado con un CapCut simulado. Falta probarla con el CapCut real.

## Qué necesitas

- Android 11 o posterior y CapCut instalado.
- Una de estas dos cosas:
  - **Tu suscripción de Claude** y un PC encendido con [Claude Code](https://code.claude.com/docs/en/setup), el programa oficial de Anthropic.
  - **Una clave de API** de [platform.claude.com](https://platform.claude.com/settings/keys). No hace falta PC, pero se paga aparte.

La app no pide tu cuenta de Claude porque [Anthropic no permite](https://code.claude.com/docs/en/legal-and-compliance) ese inicio de sesión en apps de terceros.

## Instalar

1. Abre CapCut a mano una vez y acepta sus condiciones.
2. Descarga el APK en el teléfono y ábrelo. Si Android no deja instalarlo, usa un PC: `adb install piloto-de-edicion-0.6.apk`.
   Si tenías una versión anterior, se actualiza encima.
3. En la app, completa los puntos marcados con ○:
   - **Servicio de accesibilidad.** Si aparece «Ajuste restringido», abre la ficha de la app, toca los tres puntos y elige «Permitir ajustes restringidos». Con la Protección avanzada de Android 17 activada no funciona.
   - **Acceso a los vídeos.** Elige «Permitir todo».
   - **Entender lo que se dice.** Descarga una sola vez el modelo de voz (102 MB). Es opcional, pero sin él la app solo distingue voz, música y silencios.

## Actualizar

Desde la 0.4 no hace falta volver a descargar el APK a mano. Al abrirse, la app mira si hay una versión nueva en este repositorio y muestra arriba el botón **Actualizar**. También puedes tocar **Buscar actualizaciones**, al final de la pantalla.

- La primera vez, Android te pide permitir que Piloto de edición instale apps. Actívalo y vuelve a tocar **Actualizar**.
- Android puede pedirte confirmación. La app se cierra al actualizarse; vuelve a abrirla.
- Si el repositorio es privado, la app te pide una llave de GitHub de solo lectura.

## Usar tu suscripción (con PC)

El teléfono y el PC deben estar en la misma Wi-Fi, y que sea de confianza: la conexión entre ambos no va cifrada.

1. Instala Claude Code en el PC con Windows, ábrelo una vez e inicia sesión con tu cuenta.
2. En la app, toca **Enviar al PC la conexión** y mándate el texto. En el PC, abre **PowerShell**, pega el texto y pulsa Intro. Se abre una ventana llamada **Piloto**, minimizada.
3. Ya está. Cada vez que toques **Editar con CapCut**, pidas un cambio o toques **Exportar el vídeo**, el PC empieza solo.

Repite el paso 2 si la app te lo pide después de actualizarse, si cambias de red o cambia la dirección del teléfono. El texto contiene la llave de tu teléfono; no lo compartas. Se cambia en «Más opciones».

Qué deja en el PC:

- La ventana **Piloto**, que pregunta al teléfono cada pocos segundos si hay un encargo. Mientras espera no usa Claude. Si la cierras o el PC se suspende, no empieza nada.
- Un acceso en la carpeta de Inicio, para que se abra sola al encender Windows. Para quitarlo, pulsa Windows + R, escribe `shell:startup`, borra `piloto.cmd` y cierra la ventana.
- La carpeta `%LOCALAPPDATA%\Piloto`, con el [guion](app/src/main/assets/pc/piloto.ps1) y la conexión.

El guion arranca `claude -p`, el modo sin ventana de Claude Code, con tu sesión, y [cuenta en los límites de tu plan](https://support.claude.com/en/articles/15036540-use-the-claude-agent-sdk-with-your-claude-plan). Solo puede usar las herramientas del teléfono, no los archivos ni las órdenes del PC.

En Mac o Linux no hay arranque automático: añade el servidor MCP con los datos de ese texto y, en cada encargo, ejecuta `claude "Haz el encargo que hay en mi teléfono con piloto" --allowedTools mcp__piloto`.

## Modos de consumo

| Modo | Modelo | Para qué |
|---|---|---|
| Bajo | Haiku 5.5 | Montajes sencillos, gasto mínimo |
| Medio | Sonnet 5.6 | Uso normal |
| Alto | Opus 5.6 | Ediciones largas o delicadas |

La ventana **Piloto** del PC muestra al acabar qué modelo se usó de verdad. Si tu plan no incluye el elegido, la app te avisa en vez de cambiarlo por otro.

## Editar, revisar y exportar

1. Toca **Elegir de la galería** y marca los vídeos. Con **Abrir Fotos u otra app** usas Google Fotos, la galería de tu teléfono o el explorador de archivos. Escribe lo que quieras (o nada) y toca **Editar con CapCut**.
2. Cuando acaba, el proyecto queda abierto en CapCut sin exportar. Míralo ahí y toca lo que quieras a mano. El aviso de arriba se cierra con la ✕.
3. Vuelve a Piloto de edición para:
   - **Pedir este cambio:** escribe qué cambiar y lo hace sobre el mismo proyecto, las veces que quieras.
   - **Poner o quitar subtítulos** con un botón.
   - **Exportar el vídeo.** También puedes exportarlo tú desde CapCut.

La app recuerda solo el último proyecto y lo busca como el más reciente de CapCut. Si abres o creas otro entre medias, vuelve antes al que quieras cambiar.

## Qué hace

- **Con instrucciones:** haz tu pedido con tus palabras o pega un enlace a una plantilla de CapCut.
- **Sin instrucciones:** estudia lo que se ve y lo que se oye, deduce qué tipo de vídeo es y decide formato, cortes, textos, música y color.
- **Oye tus vídeos:** transcribe lo que se dice con el segundo de cada palabra, y detecta silencios, sonidos (música, risas, aplausos…), el pulso de la música y los momentos más fuertes. Entiende español, inglés, francés, alemán, italiano, polaco, croata, ruso, ucraniano y bielorruso.
- **Edita según el tipo de vídeo:** persona hablando, comida, viaje, producto, deporte, evento, mascotas, videojuego… Cada uno lleva su ritmo, color, textos y música, y al final repasa el montaje entero.
- **No se repite:** recuerda la música y el estilo de las últimas 15 ediciones para no volver a usar la misma canción. También recuerda cómo es tu CapCut. Se borra en «Más opciones».
- **Subtítulos:** automáticos si alguien habla, siempre o nunca.
- **Tu plan de CapCut:** elige Gratis, Standard o Pro. Con uno de pago, comprueba en CapCut que está activo y usa lo que incluye. Si no puede confirmarlo, sigue con lo gratuito y te lo dice. Nunca compra ni empieza pruebas.
- Puede usar cualquier función que aparezca en la pantalla de CapCut.
- **Detener** lo para en cualquier momento.

## Límites y privacidad

- Solo ve y toca CapCut y los avisos de permisos del sistema.
- Tiene orden de no comprar, no publicar y no tocar otros proyectos.
- Envía a Claude fotogramas de tus vídeos, la transcripción y capturas de CapCut. El sonido se analiza en el teléfono y no sale de él.
- La transcripción se equivoca a veces, sobre todo en nombres y en la primera palabra de una frase.
- No oye la música que añade desde la biblioteca de CapCut hasta que se exporta. Entonces escucha el resultado y te avisa si tapa la voz.
- Las [condiciones de CapCut](https://www.capcut.com/clause/terms-of-service) prohíben manejarlo con programas automáticos. Podrían limitar tu cuenta.

## Si algo falla

Toca **Compartir registro**. Contiene los pasos y los textos que mostraba CapCut, no tu clave ni tu llave.

## Compilar

Con el SDK de Android 36: `./gradlew :app:assembleDebug`. La versión de depuración usa un servidor de API simulado en `10.0.2.2:8099`; para usarla de verdad, compila `:app:assembleRelease` con las variables `PILOTO_KEYSTORE` y `PILOTO_KEYSTORE_PASS`.

Las pruebas de audio se ejecutan con `./gradlew :app:testDebugUnitTest`.

## Componentes de terceros

- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache 2.0) y ONNX Runtime (MIT).
- Modelo de voz [FastConformer multilingüe de NVIDIA NeMo](https://catalog.ngc.nvidia.com/orgs/nvidia/teams/nemo/models/stt_multilingual_fastconformer_hybrid_large_pc), con las condiciones de NVIDIA NGC, en la conversión de sherpa-onnx. Se descarga aparte.
- Detección de voz [Silero VAD](https://github.com/snakers4/silero-vad) (MIT) y de sonidos [CED](https://huggingface.co/mispeech/ced-tiny). La ficha de los modelos CED indica Apache 2.0 y el código de su repositorio es GPL 3.0; revísalo antes de distribuir la app.
- Apache Commons Compress (Apache 2.0).

Para publicar una versión: sube `versionCode`, deja el APK firmado en `apk/` y actualiza `apk/version.json` con su tamaño y su SHA-256 en el mismo commit. Tiene que llevar siempre la misma firma.
