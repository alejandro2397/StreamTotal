# StreamTotal 0.4.0 · Alertas y voz

En **Alertas**, toca **Probar aporte** o **Probar chat**. Los ejemplos se reproducen en el teléfono y no abren ninguna transmisión. Si falta la voz, instala los datos de una voz en español sin conexión desde los ajustes de texto a voz de Android.

## Puesta en marcha

1. En **Alertas**, activa las alertas y configura al menos una fuente de eventos. Usa solamente canales que administras. No publiques credenciales en capturas, repositorios ni mensajes.
2. Comprueba la fuente con **Probar conexiones sin transmitir**. La prueba dura hasta 14 segundos y no lee mensajes en voz alta.
3. Vuelve a **Gaming** para compartir la pantalla o a **Cámara** para emitir video. Cada sesión carga los ajustes al inicio. En Gaming el control flotante puede saltar un mensaje o pausar los avisos si autorizas la superposición.
4. Al empezar a enviar datos, revisa **Comunidad**. Un destino RTMP conectado no garantiza que el chat esté conectado. Los avisos se integran en la misma señal de todos los destinos, incluidos los mensajes recibidos de otras plataformas.
5. Prueba con otro teléfono como espectador. Envía un mensaje que empiece con `!voz ` después de que aparezca **Chat conectado**. Empieza con un solo destino a 480p. Cambia a dos destinos cuando la primera prueba funcione.

## Qué necesita cada fuente

- **YouTube.** Crea o selecciona tu proyecto en [Google Cloud](https://console.cloud.google.com/), habilita [YouTube Data API v3](https://console.cloud.google.com/apis/library/youtube.googleapis.com) y crea una [clave API](https://console.cloud.google.com/apis/credentials) restringida al servicio. En StreamTotal, pega esa clave y el enlace público del video en vivo programado, no el enlace del canal. Actualiza el enlace en cada emisión. Los chats privados o exclusivos requieren autorización adicional y no están incluidos. La consulta periódica consume cuota. Si ves el error 403, revisa permisos, cuota y disponibilidad del chat.
- **Facebook Live.** Usa el identificador numérico del video y un token de página autorizado para consultar [comentarios del directo](https://developers.facebook.com/docs/graph-api/reference/live-video/comments/). Esta fuente solo incorpora comentarios. No verifica Estrellas.
- **StreamElements.** Configura tu página de aportes en [StreamElements](https://streamelements.com/dashboard), comparte ese enlace con tus espectadores y conecta el JWT del canal adecuado. El JWT es una credencial privada. StreamTotal se suscribe a [channel.tips](https://docs.streamelements.com/websockets/topics/channel-tips) y solo presenta aportes con estado exitoso y moderación permitida. No administra cobros ni saldos. La aplicación tampoco habilita la monetización de YouTube.
- **TikTok.** Se mantiene el envío de video con servidor y clave externos. No se conecta al chat ni a los regalos nativos de TikTok.

## Control del directo

La voz del chat normal y los comentarios visibles empiezan desactivados. Puedes exigir el prefijo `!voz`, bloquear palabras separadas por comas y pausar los avisos. Los filtros son parciales. Un mensaje marcado como aporte solo puede proceder de una fuente de eventos compatible. Los comentarios normales no pueden generar una alerta de pago al escribir un importe.

La melodía de 2,4 segundos fue generada para esta aplicación con Sound como pieza instrumental original. Puedes desactivar la música sin quitar la voz. Para escuchar también los avisos mientras juegas activa el monitoreo y usa audífonos para evitar eco. Los mensajes largos se acortan. El chat antiguo se omite al conectar y la cola tiene límites para evitar retrasos.

## Referencias de diseño y protocolos

| Herramienta | Función estudiada | Aplicación en StreamTotal |
| --- | --- | --- |
| [OBS Studio](https://obsproject.com/kb/browser-source) | Capas dentro de la señal | Dibujo en el video codificado |
| [PRISM Live Studio](https://guide.prismlive.com/mobile/guides/widgets-and-effects/chat-widget/displaying-superchat-widget) | Super Chat en móvil | Avisos temporales con importe |
| [Streamlabs](https://support.streamlabs.com/hc/en-us/articles/4413183793563-How-to-Add-Text-to-Speech-for-Tips-and-Bits-to-Your-Stream) | Voz de aportes | Lectura en español con volumen y filtros |
| [StreamElements](https://docs.streamelements.com/websockets) | Aportes en tiempo real | Suscripción al canal sin servidor propio |
| [Restream](https://support.restream.io/es/articles/2379624-que-es-restream-chat) | Chat de distintas plataformas | Estado y actividad por fuente |
| [StreamYard](https://support.streamyard.com/hc/en-us/articles/37760002843924-Display-Viewer-Comments-On-Screen-with-StreamYard-s-Chat-Overlay) | Comentarios en pantalla | Mensajes opcionales y controles para omitirlos |

Se usan las API de [chat de YouTube](https://developers.google.com/youtube/data/reference/rest/v3/liveChatMessages/list), [comentarios de Meta](https://developers.facebook.com/docs/graph-api/reference/live-video/comments/) y [StreamElements](https://docs.streamelements.com/websockets/topics/channel-tips). No necesitas instalar las demás aplicaciones de la tabla.
