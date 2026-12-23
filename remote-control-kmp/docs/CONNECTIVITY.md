# Connectivity

## Conectar el teléfono al PC

1. Abre Aegis en el PC. Si quieres acceder desde fuera de casa, activa
   Tailscale en ambos equipos dentro de la misma red privada.
2. En Android, escanea el QR de **Inicio** y aprueba la solicitud en el PC.
   Cuando el PC detecta las dos direcciones, el QR incluye la de la LAN y la
   de Tailscale. Android comprueba ambas rutas y da prioridad a la LAN.
3. Si el equipo ya está vinculado, abre **Acceso remoto** en Android. Si falta
   la dirección de Tailscale, escribe la IPv4 del PC o su nombre de MagicDNS
   sin `https://`. Pulsa **Guardar y comprobar**. Si la dirección ya está
   guardada, pulsa **Probar Tailscale** para comprobar solo ese destino.
4. Activa **Preferir Tailscale** en el perfil para dar prioridad a la VPN en
   nuevas sesiones de pantalla, terminal y archivos. Si la dirección no
   responde, Aegis puede usar la LAN. La prueba de la dirección verifica el
   PC vinculado. Comprueba cada servicio por separado.

Mantén Aegis abierto en el PC. Puedes ocultarlo en la bandeja. El relay es
opcional para estas rutas. **Pausar** conserva su configuración y detiene los
reintentos. **Recibir solicitudes por relay** controla si el PC acepta
solicitudes mientras está registrado. Consulta cómo
[probar el relay en el propio PC](../relay-server/README.md#relay-temporal-en-windows).

Si el servidor deja de responder por un corte de red, el PC reintenta con
esperas crecientes. Si continúa sin poder establecer la conexión tras ocho
intentos, comprueba la red una vez por minuto. **Reintentar** inicia un nuevo
intento al instante. Los errores de certificado o identidad requieren revisión.

El cifrado es obligatorio. Aegis comprueba la identidad del equipo vinculado.
El control y el portapapeles por relay requieren cifrado de extremo a extremo.
La terminal y los archivos usan SSH con la clave del servidor verificada.

### Encender el PC con Wake-on-LAN

1. Conecta el PC por Ethernet y activa **Wake-on-LAN** en el firmware si el
   equipo lo requiere. En Windows, verifica que el adaptador permita la
   activación mediante **Magic Packet**.
2. En **Dispositivos**, concede al teléfono el permiso **Encender el PC**.
   En Android, elige el adaptador conectado al router. Si falta en el perfil,
   vuelve a vincular el equipo por QR con el adaptador conectado.
3. Conecta el teléfono al wifi de la misma LAN y envía la orden. Aegis usa
   difusión UDP local. Tailscale y el relay de Aegis no transportan esta
   difusión. Espera la respuesta del PC para confirmar que está en línea.

## Route priority

WebRTC uses these defaults. **Prefer Tailscale** swaps the first two routes
when the saved Tailscale endpoint is available.

1. direct LAN;
2. VPN or remote address saved on the paired profile;
3. direct Internet ICE/STUN;
4. TURN when direct ICE fails.

The relay provides registration, rendezvous, approval, events, and signaling.
It is not the media server: WebRTC media uses a direct candidate pair or TURN.

SSH terminal and SFTP use only LAN, VPN, or another explicitly authorized TCP
route to the pinned AegisOpenSSH endpoint on port 48222. They never use STUN,
TURN, or the signaling relay.

## Feature matrix

| Feature | LAN/VPN | Direct Internet | TURN | Relay |
| --- | --- | --- | --- | --- |
| QR pairing | HTTPS :48291 | No | No | Separate remote approval path |
| WebRTC video | Direct candidate | Direct candidate | Relayed candidate | Rendezvous/signaling only |
| Input | Dedicated DataChannels | Dedicated DataChannels after E2EE gate | Dedicated DataChannels after E2EE gate | No plaintext fallback |
| Clipboard | Bounded dedicated DataChannel | Dedicated channel after E2EE gate | Dedicated channel after E2EE gate | No plaintext fallback |
| Terminal/SFTP | Pinned SSH :48222 | Only if an explicit safe TCP route exists | No | No |
| Wake-on-LAN | LAN broadcast only | No | No | No |

## Local visual flow

1. [Scan the signed QR](../app-android/README.md#link-a-computer) and approve
   the phone on the PC. Android saves the pinned profile and permissions.
2. Android opens the authenticated local protocol endpoint on TCP 48291.
3. Peers exchange WebRTC offer/answer/ICE.
4. Windows attaches its native Desktop Duplication source.
5. Android renders the video track.
6. Peers open control, pointer, keyboard, and clipboard DataChannels.
7. Real candidate-pair stats feed route diagnostics and adaptive quality.
8. Reconnect policy uses bounded retry/ICE restart/route re-evaluation.

Multi-monitor uses native WebRTC source IDs end-to-end. Enumeration mismatches,
duplicates, and unknown selections fail closed; Android persists and sends the
selected monitor through the live session. Real display switching remains a
physical RC evidence row.

## Remote flow

1. Both devices register by challenge/proof; the target advertises whether
   remote access is enabled.
2. Android creates a session for the exact Windows relay locator/identity.
3. Windows shows and accepts/rejects the request unless exact trust permits the
   existing autoapproval policy.
4. Approval opens rendezvous only.
5. The peers complete application E2EE before remote-sensitive protocol
   traffic is allowed.
6. Encrypted signaling drives WebRTC; ICE chooses direct or TURN.
7. Relay-visible frames must remain opaque.

Remote input/clipboard has no plaintext relay fallback. If E2EE is absent or
fails, those features fail closed. The crypto/adapter exists, but this
integrated physical path and automatic-rekey matrix remain an RC gate.

## Relay deployment modes

Durable deployment requires PostgreSQL and Redis together, a token-HMAC secret,
a canonical relay origin, HTTPS/WSS termination, and correctly scoped forwarded
headers. Development in-memory/JSON mode must be explicitly enabled.

Temporary TURN REST credentials are issued only when TURN URLs and shared
secret are configured together. TURN increases latency/cost and can observe
traffic metadata, not application plaintext.

## Open network evidence

- Physical LAN/VPN/direct/TURN-only candidate selection.
- Mobile-network and captive/public-network behavior.
- ICE restart, network change, suspend/resume, app lifecycle, and cleanup.
- Real stats accuracy; unknown values must remain unknown.
- 60-minute session and relay/coturn resource limits.
