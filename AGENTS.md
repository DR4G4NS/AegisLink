# AegisLink · Guía para cambios de control remoto

## Límites y compatibilidad

- Identifica qué equipo inicia la operación y cuál recibe las entradas. El enlace desde Android hacia un ordenador, el uso de ADB y scrcpy en sentido inverso y la sesión SSH/SFTP son recorridos independientes.
- La aprobación visible, la comprobación de identidad, la revocación y el cierre de la sesión son condiciones de aceptación. Ante una identidad distinta o un permiso denegado, detén la operación. Prueba un dispositivo autorizado, otro rechazado y una sesión revocada. No expongas códigos QR, identificadores, claves ni direcciones personales en los registros.
- Si cambias un mensaje de protocolo revisa emisor y receptor, versiones anteriores, mensajes duplicados y reconexión. Una sesión antigua no puede recuperar el control tras desconectar. Comprueba que se liberen teclas, punteros, capturas y portapapeles al terminar.
- Si cambia la interfaz de escritorio, prueba ventanas múltiples en Windows, X11 y consentimiento del portal en Wayland según corresponda. Para SFTP comprueba cancelación, colisiones, rutas fuera del directorio permitido y cambios en la identidad del servidor.
- Mantén separados los paquetes de desarrollo y los firmados. No sustituyas la verificación de dependencias estricta por un modo permisivo. Antes de anunciar compatibilidad consulta la matriz de escritorio y las pruebas en equipo físico.

## Pruebas

En `remote-control-kmp` ejecuta `./gradlew --dependency-verification strict ktlintCheck detekt` y `./gradlew --dependency-verification strict :app-android:testDebugUnitTest :app-desktop:desktop-main:test :app-desktop:desktop-agent:test`. En Windows usa `.\gradlew.bat`. Para cambios de vinculación añade `:shared:core-pairing:jvmTest`. Para el relay añade `:relay-server:relay-main:test` y la integración aislada correspondiente. Consulta `CONTRIBUTING.md` para los requisitos de plataforma.

## Alcance de cada contribución

- Trabaja sobre el estado real del repositorio. Lee las instrucciones del módulo, revisa `git status --short` y conserva cualquier trabajo ajeno. Antes de editar, escribe qué cambia para la persona usuaria, qué debe seguir igual y cómo reproducir el problema.
- Limita cada PR a un comportamiento verificable y reversible. Como guía, si el cambio supera 300 líneas de lógica escritas a mano o cruza más de dos módulos, identifica cortes independientes. Si dividirlo rompe el contrato entre módulos, explica por qué deben viajar juntos. Cuenta pruebas, traducciones y código generado por separado.
- Separa las actualizaciones de dependencias, movimientos de archivos y reformateos generales. Prefiere ampliar un punto de extensión existente. Evita crear una capa de abstracción para un único caso o añadir otra responsabilidad a un archivo grande.
- Sigue la llamada desde la entrada hasta los datos y de vuelta a la interfaz. Anota consumidores, valores por defecto, permisos, persistencia y tareas concurrentes afectados. Revisa al menos un flujo vecino que comparte el mismo estado.
- Para corregir un fallo, reproduce el caso antes y añade una prueba que falle por la causa correcta. Verifica el camino esperado, una interrupción o error y la recuperación. No rebajes aserciones, ignores pruebas ni desactives controles para conseguir una ejecución verde.
- Si cambia un formato persistente, prueba la actualización desde datos de una versión anterior y conserva una salida segura para volver atrás. Distingue un cambio compatible de uno que exige migración.

## Antes de integrar

Revisa el diff completo y ejecuta `git diff --check`, también con `--cached` si hay cambios preparados. Mantén fuera claves de firma, datos de uso, credenciales, logs privados y salidas de compilación. Usa datos de prueba inventados y acotados. No registres tokens ni enlaces firmados.

En el PR deja una lista breve de los archivos o contratos afectados, la regresión que cubre cada prueba, los comandos y resultados reales, las plataformas pendientes de verificar y cómo deshacer el cambio. Si falla una comprobación requerida, documenta la causa y resuélvela antes de integrar. No publiques un binario desde una rama de contribución.
