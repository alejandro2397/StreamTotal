# StreamTotal 0.5.2 · Alertas y voz

## Comprobar el audio de Gaming

- Inicia una prueba no listada con un solo destino y audífonos. Usa el mismo juego, red y resolución durante ambas pruebas. Empieza con un minuto de audio del juego sin micrófono y luego repite con el micrófono encendido. Habla mientras hay acción. Comprueba las repeticiones desde otro equipo.
- En **Gaming → Última sesión de Gaming → Ver rendimiento y jugadas**, revisa **Continuidad de audio**. Los retrasos cuentan intervalos entre entregas de audio que exceden en al menos 100 ms la duración de las muestras recibidas. Pueden recuperarse y no demuestran que el público oyera un corte. La medición solo aparece si llegaron muestras del micrófono o del juego.
- Si se repiten retrasos únicamente con ambas fuentes, prueba el juego sin chat de voz y con gráficos más bajos. Si crecen los descartes de audio en el envío, revisa la subida y el estado de la señal en Studio. Si ambas cifras están a cero, aún puede haber fallos en la fuente, el codificador o la reproducción.
- Se mantiene el formato estéreo PCM16 a 44,1 kHz. Los bloques se dividen en fragmentos de hasta 1024 muestras por canal (4096 bytes) antes de entrar en el codificador AAC. Se conserva el último fragmento aunque sea corto. El resumen guarda métricas y tiempos, sin grabar audio.

## Espectadores, likes y saludos de YouTube

1. En **Alertas → YouTube** pega el enlace exacto del video en directo y tu clave de YouTube Data API v3. Toca **Consultar estado del video**. Activa **Verificar video al transmitir** para ver espectadores simultáneos y Me gusta en Gaming, Cámara y el panel de la burbuja. En la prueba de la burbuja las cifras son de ejemplo. Si compartes toda la pantalla, los controles pueden aparecer en el video.
2. Cada consulta de estado incluye las dos cifras del video elegido y la siguiente se realiza unos 20 segundos después. El indicador «—» significa que falta el dato. Solo se muestran cifras de un video activo, público o no listado. El servicio borra las cifras al desconectarse. El contador depende del enlace y no comprueba que sea el video asociado a tu clave de emisión.
3. Activa **Activar alertas** y ve a **Me gusta de YouTube**. Con **Agradecer si suben los likes**, el primer total sirve como referencia. Solo se agradecen aumentos sobre el máximo observado durante la sesión. Los incrementos entre consultas se agrupan. La primera lectura tras un corte vuelve a servir de referencia.
4. Activa **Agradecer por nombre con !like**. Cuando Carlos escribe `!like` en el chat, se oye «Carlos, gracias por tu like». YouTube facilita un total anónimo. El comando solicita el saludo sin verificar quién pulsó Me gusta. Se filtran nombres y repeticiones. La app da prioridad a los aportes y evita repetir un aviso general en los 25 segundos siguientes a una solicitud aceptada. La lectura general del chat puede estar apagada.
5. En **Alertas** toca **Probar agradecimiento por like** para oír la melodía original y la voz de Android en español. Ajusta **Volumen de alertas** y **Melodía para los likes**. El aviso se mezcla en el audio de la transmisión. Para oírlo también en el teléfono al emitir, usa el monitoreo con audífonos.

Referencias de YouTube Data API sobre [estadísticas de video](https://developers.google.com/youtube/data/reference/rest/v3/videos), [valoración del usuario autorizado](https://developers.google.com/youtube/data/reference/rest/v3/videos/getRating) y [autor del chat](https://developers.google.com/youtube/data/reference/rest/v3/liveChatMessages).

En **Alertas**, toca **Super Chat**, **Chat** o **Probar regalo de YouTube**. Los ejemplos se reproducen en el teléfono y no abren ninguna transmisión. Si falta la voz, instala los datos de una voz en español sin conexión desde los ajustes de texto a voz de Android.

## Prueba de fluidez en Gaming

1. Elige **Un destino → YouTube** y **360p ligero** (640 × 360, 24 fps, objetivo de video de 1,05 Mbps y audio de 96 kbps). Mantén activada la reconexión. La imagen tiene menos detalle. El perfil de 480p conserva 30 fps y ahora apunta a 1,5 Mbps de video.
2. Juega dos minutos y observa desde otro teléfono con el sonido del espectador bajo. En Gaming compara los fps del codificador con el objetivo durante el movimiento. Se muestran los del video codificado, no los del juego. Deja el micrófono apagado en la primera prueba si solo necesitas el sonido del juego. Para la segunda cambia un ajuste a la vez.
3. Revisa el resumen al terminar. Si crecen los descartes de audio o video y el contador de congestión, revisa la subida. Si bajan los fps con pocas pérdidas durante una partida, reduce los gráficos del juego. En una imagen quieta los fps menores pueden ser normales. Los contadores son locales y no miden los errores del reproductor de un espectador.
4. La app examina la cola cada segundo. Baja el bitrate ante descartes de audio o video, atasco importante o acumulación moderada sostenida. Espera 20 muestras tranquilas antes de aumentarlo. El reloj del audio de Gaming usa las muestras capturadas para reducir variaciones de tiempo al mezclar audio. Los resultados dependen del teléfono y la conexión.

## Comprobar la publicación de YouTube

1. Abre la sala de control del canal correcto. Si programaste una emisión, selecciona ese evento en Administrar. Copia su enlace para espectadores desde Compartir. En **Gaming** o **Redes** van el servidor y la clave de transmisión de esa sala. Nunca publiques esa clave.
2. En **Alertas → YouTube** pega el enlace del video y una clave de YouTube Data API v3. El campo de video se comparte con el chat. Si usas un @canal, la búsqueda de chat sigue disponible pero la comprobación de publicación requiere el video exacto.
3. Toca **Consultar estado del video** para probarlo antes de emitir. Activa **Verificar video al transmitir** para consultas automáticas durante Gaming o Cámara. Esta opción está inicialmente apagada y funciona incluso con las alertas desactivadas. Usa [videos.list](https://developers.google.com/youtube/v3/docs/videos/list) con una pausa de 20 segundos entre consultas. Si no hay clave API se puede transmitir y verificar manualmente en Studio.
4. **Enviando** indica que el teléfono registró tráfico de subida. **YT público** requiere además que YouTube indique que el video seleccionado está en vivo, público, con hora de inicio y sin hora final. La consulta se refiere al video elegido, incluso si es de otro canal. No asocia una clave RTMPS con ese video ni garantiza reproducción continua. Comprueba imagen y sonido en un segundo dispositivo.
5. Si figura **Programado**, revisa la vista previa de Studio y pulsa Transmitir en vivo cuando estés listo. Si ves **No hay datos**, verifica canal, evento y clave de esa sala sin exhibir la clave mientras grabas. Si figura **Finalizado**, usa un enlace nuevo para el próximo directo. 
6. En Gaming se muestran los intentos de reconexión y los cuadros de video descartados por los clientes de envío, sumados entre destinos. No son cifras de YouTube. Si no llegan muestras de tráfico por ocho segundos se retira el indicador de envío en la siguiente revisión. El resumen permanece en Gaming al detener manualmente hasta la siguiente sesión o el cierre de la aplicación.

## Botón flotante y comentarios en Gaming

1. En Gaming, toca **Probar botón flotante** para conocer el panel sin salir en vivo. Concede el permiso **Mostrar sobre otras apps** para usarlo sobre el juego.
2. En directo, arrastra el logo. Se acopla al borde más cercano y recuerda la altura para cada orientación. Morado indica envío, ámbar falta de datos, rosa salida silenciada y verde que se envían datos y además el video consultado figura en vivo y público. Toca el logo para abrir. La flecha, tocar fuera o esperar 12 segundos lo minimizan.
3. **Silenciar** corta el audio de salida completo (juego, micrófono y avisos), sin apagar el micrófono del sistema ni el sonido local. **Activar audio** lo recupera. **Pausar avisos** y **Saltar** aparecen si activaste las alertas. **Finalizar directo** pide confirmar.
4. En Alertas, activa las alertas y configura YouTube. En **Chat y moderación** elige **Ver comentarios al jugar** para la burbuja o **Incluir comentarios en el video** para imprimirlos en la señal. Android puede capturar los controles y comentarios superpuestos si compartes toda la pantalla. Usa una vista para evitar duplicados. La lectura en voz alta es independiente.
5. Elige una esquina y 3, 5 u 8 segundos. Comprueba el resultado con **Probar comentario en la esquina**. Para ver mensajes normales sin que se lean, activa **Filtrar por !voz** y **Mostrar también el resto sin voz**. Si desactivas el filtro y activas la lectura, se oirán también los mensajes normales. Usa los filtros antes de emitir. Con el chat muy activo se limita la cola y se priorizan los apoyos.

## YouTube desde Android

1. Entra en **Alertas → YouTube → Cómo conseguir mi clave**. Abre Google Cloud y habilita [YouTube Data API v3](https://console.cloud.google.com/apis/library/youtube.googleapis.com) en tu proyecto. En [Credenciales](https://console.cloud.google.com/apis/credentials) crea una clave y restríngela a esa API. Si la limitas a Android usa el paquete y la huella SHA-1 que muestra la app. No compartas la clave.
2. En **Alertas**, escribe tu @usuario o pega el enlace del directo. La búsqueda por canal solo detecta directos públicos ya visibles y hace hasta seis búsquedas por sesión. Si hay demora, varios directos o un evento programado, usa el enlace exacto del video. Las búsquedas consumen cuota. La clave RTMPS de emisión se queda en Gaming o Cámara.
3. Para comprobar un chat público ya activo sin emitir video desde la app, toca **Probar chat real · 90 s**. Espera **Chat conectado** y envía `!voz Hola Ale` desde YouTube. La prueba se escucha solo en el teléfono y muestra el aviso en la vista previa. Descarta el historial, conserva tus bloqueos y fuerza la lectura con comando por seguridad. Editar los ajustes o cambiar de pestaña la detiene. Si todavía no tienes un chat activo, usa los ejemplos locales.
4. Para salir en vivo activa **Activar alertas** y **Leer el chat en voz alta**. Para escucharlo tú también activa **Escuchar también en el teléfono** con audífonos. En **Gaming** empieza con un solo destino YouTube a 480p. Al volver a la app revisa el estado de **Comunidad**. Si falla el chat, revisa los permisos o la cuota antes de cambiar los ajustes de video.
5. Los Super Chats, Super Stickers, membresías y regalos virtuales dependen de los [eventos que entregue YouTube](https://developers.google.com/youtube/data/reference/rest/v3/liveChatMessages) para ese directo. Un combo con el mismo identificador genera una sola alerta. Las joyas se muestran sin convertirlas a dinero. No se necesita una cuenta de StreamElements para los eventos de YouTube. Las aportaciones externas son opcionales.

## Puesta en marcha

1. En **Alertas**, activa las alertas y configura al menos una fuente de eventos. Usa solamente canales que administras. No publiques credenciales en capturas, repositorios ni mensajes.
2. Comprueba la fuente con **Probar conexiones sin transmitir**. La prueba dura hasta 14 segundos y no lee mensajes en voz alta.
3. Vuelve a **Gaming** para compartir la pantalla o a **Cámara** para emitir video. Cada sesión carga los ajustes al inicio. En Gaming el control flotante puede saltar un mensaje o pausar los avisos si autorizas la superposición.
4. Al empezar a enviar datos, revisa **Comunidad**. Un destino RTMP conectado no garantiza que el chat esté conectado. Los avisos se integran en la misma señal de todos los destinos, incluidos los mensajes recibidos de otras plataformas.
5. Prueba con otro teléfono como espectador. Envía un mensaje que empiece con `!voz ` después de que aparezca **Chat conectado**. Empieza con un solo destino a 480p. Cambia a dos destinos cuando la primera prueba funcione.

## Qué necesita cada fuente

- **YouTube.** Crea o selecciona tu proyecto en [Google Cloud](https://console.cloud.google.com/), habilita [YouTube Data API v3](https://console.cloud.google.com/apis/library/youtube.googleapis.com) y crea una [clave API](https://console.cloud.google.com/apis/credentials) restringida al servicio. Utiliza el @canal para buscar el directo o el enlace específico de cada emisión. Los chats privados o exclusivos requieren autorización adicional y no están incluidos. La consulta periódica consume cuota. Si ves el error 403, revisa permisos, cuota y disponibilidad del chat.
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

## Gaming 0.5.0 · Preparar, jugar y revisar

1. En **Gaming**, comprueba la red antes de empezar. La app consulta a Android si hay acceso a Internet, ahorro de batería o limitación térmica moderada o superior (Android 10 o más reciente). Es una comprobación local, sin prueba de velocidad. En un equipo con tirones, selecciona **Un destino** y **Usar modo ligero**. Deja la reconexión activa.
2. En Android 10 o superior activa **Micrófono** y **Audio del juego**. Prueba **Destacar voz** (juego 35 %, voz 100 %) o ajusta ambas barras. **Original** restaura ambos al 100 %. Estos controles se aplican a la mezcla conjunta al iniciar la captura. Si apagas una fuente se usa el nivel normal de la fuente restante. Algunos juegos no permiten capturar su audio.
3. Transmite una prueba no listada con movimiento y conversación. El medidor muestra picos aproximados de la mezcla local después de silenciar y antes de codificar. Escucha desde otro teléfono con audífonos y consulta el estado de la emisión en Studio. La comprobación de video público no marcará una emisión no listada como pública.
4. Con el chat conectado, prueba un mensaje normal y otro con `!voz`. Los comentarios que esperan 15 segundos en la cola se descartan para mantener el chat reciente. Los aportes conservan prioridad y no caducan en esa cola.
5. En la burbuja toca **Marcar** tras una buena jugada. Al terminar, abre **Última sesión de Gaming → Ver rendimiento y jugadas → Copiar tiempos**. Son hasta 30 marcas locales desde el primer envío, incluidas las reconexiones. Deja tres segundos entre marcas. Comprueba los tiempos en YouTube antes de recortar. No se crean clips ni se publica nada automáticamente.
6. Compara reintentos, descartes de audio y video, congestión y muestras de fps entre pruebas. Se destaca una frecuencia baja cuando al menos cinco mediciones y un cuarto de las muestras quedan por debajo del 75 % del objetivo. Las pantallas estáticas también reducen los fps. Al terminar normalmente se reemplaza el resumen anterior en preferencias cifradas. Si Android mata el proceso antes del cierre puede perderse el resumen.

### Referencias de diseño

- [Novedades de interacción de YouTube Live](https://blog.youtube/news-and-events/live-streaming-updates-monetization-tools/) y [controles móviles de Streamlabs](https://streamlabs.com/mobile-app/) para la participación y el control durante la partida.
- [Momentos destacados de YouTube](https://support.google.com/youtube/answer/4522163?hl=es) y [marcadores de Twitch](https://help.twitch.tv/s/article/creating-highlights-and-stream-markers?language=es_MX) para los tiempos de jugadas.
- [Diagnóstico de YouTube](https://support.google.com/youtube/answer/2853835?hl=es) y [conexión de OBS](https://obsproject.com/kb/stream-connection-troubleshooting) para distinguir lo que el emisor puede observar de lo que recibe el público.

## Espectadores y chat en Gaming desde 0.5.5

1. En **Alertas**, guarda tu @canal y la clave de YouTube Data API v3. Para los directos no listados o si emites varios al mismo tiempo, usa el enlace del video de hoy.
2. En **Gaming** deja apagado **Inicio seguro**. Toca **Activar contador y avisos** y concede el permiso de mostrar sobre otras aplicaciones si quieres verlos encima del juego. El botón conserva los ajustes de voz y activa la presentación de los comentarios normales. Si compartes toda la pantalla, pueden aparecer en el video.
3. El chat y los contadores comparten la búsqueda de un único directo público. Se realizan hasta seis búsquedas y la aplicación conserva el video seleccionado durante esa sesión. La transmisión puede seguir aunque falle la consulta.
4. Debajo de la burbuja aparece la cifra de espectadores. Los puntos indican espera, una raya indica que YouTube omitió la cifra y **YT !** pide revisar el estado en Gaming. Abre el panel para ver los Me gusta. Las cifras se actualizan aproximadamente cada 20 segundos.
5. Después de que indique **Chat conectado**, pide un mensaje nuevo desde otro teléfono. Si la lectura está activada y el filtro de voz sigue activo, prueba con `!voz Hola Ale`.
