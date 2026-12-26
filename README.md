# Piloto de edición

App de Android que edita vídeos sola manejando la app CapCut del teléfono. Claude estudia tus vídeos, decide el montaje, toca la pantalla de CapCut y deja el resultado en la galería.

**Descarga:** [`apk/piloto-de-edicion-0.2.apk`](apk/piloto-de-edicion-0.2.apk)

> **Estado:** probada en un Android 12 emulado con un CapCut simulado. Falta probarla con el CapCut real.

## Qué necesitas

- Android 11 o posterior y CapCut instalado.
- Una de estas dos cosas:
  - **Tu suscripción de Claude** y un PC encendido con [Claude Code](https://code.claude.com/docs/en/setup), el programa oficial de Anthropic.
  - **Una clave de API** de [platform.claude.com](https://platform.claude.com/settings/keys). No hace falta PC, pero se paga aparte.

La app no pide tu cuenta de Claude porque [Anthropic no permite](https://code.claude.com/docs/en/legal-and-compliance) ese inicio de sesión en apps de terceros.

## Instalar

1. Abre CapCut a mano una vez y acepta sus condiciones.
2. Descarga el APK en el teléfono y ábrelo. Si Android no deja instalarlo, usa un PC: `adb install piloto-de-edicion-0.2.apk`.
   Si tenías la versión 0.1, se actualiza encima.
3. En la app, completa los puntos marcados con ○:
   - **Servicio de accesibilidad.** Si aparece «Ajuste restringido», abre la ficha de la app, toca los tres puntos y elige «Permitir ajustes restringidos». Con la Protección avanzada de Android 17 activada no funciona.
   - **Acceso a los vídeos.** Elige «Permitir todo».

## Usar tu suscripción (con PC)

El teléfono y el PC deben estar en la misma Wi-Fi, y que sea de confianza: la conexión entre ambos no va cifrada.

1. Instala Claude Code en el PC, ábrelo una vez e inicia sesión con tu cuenta.
2. En la app, toca **Enviar al PC la conexión**, mándate el texto y pégalo en la terminal del PC. Solo se hace una vez, o si cambia la dirección del teléfono. La primera línea puede avisar de que no había nada que borrar.
3. En cada edición: elige los vídeos, toca **Editar con CapCut**, espera a «Esperando a Claude en tu PC» y pega en la terminal la orden de **Enviar al PC la orden de editar**.

La orden de conexión contiene la llave de tu teléfono; no la compartas. Se cambia en «Más opciones».

## Modos de consumo

| Modo | Modelo | Para qué |
|---|---|---|
| Bajo | Haiku 5.5 | Montajes sencillos, gasto mínimo |
| Medio | Sonnet 5.6 | Uso normal |
| Alto | Opus 5.6 | Ediciones largas o delicadas |

## Qué hace

- **Con instrucciones:** haz tu pedido con tus palabras o pega un enlace a una plantilla de CapCut.
- **Sin instrucciones:** mira fotogramas, detecta silencios, deduce qué tipo de vídeo es y decide formato, cortes, textos, música y color.
- Puede usar cualquier función que aparezca en la pantalla de CapCut, salvo las de pago.
- Antes de empezar fija un plan, y al final revisa el vídeo exportado y lo corrige si hace falta.
- **Detener** lo para en cualquier momento.

## Límites y privacidad

- Solo ve y toca CapCut y los avisos de permisos del sistema.
- Tiene orden de no comprar, no publicar y no tocar otros proyectos.
- Envía a Claude fotogramas de tus vídeos y capturas de CapCut. El sonido no sale del teléfono: Claude no oye la música ni las voces.
- Las [condiciones de CapCut](https://www.capcut.com/clause/terms-of-service) prohíben manejarlo con programas automáticos. Podrían limitar tu cuenta.

## Si algo falla

Toca **Compartir registro**. Contiene los pasos y los textos que mostraba CapCut, no tu clave ni tu llave.

## Compilar

Con el SDK de Android 36: `./gradlew :app:assembleDebug`. La versión de depuración usa un servidor de API simulado en `10.0.2.2:8099`; para usarla de verdad, compila `:app:assembleRelease` con las variables `PILOTO_KEYSTORE` y `PILOTO_KEYSTORE_PASS`.
