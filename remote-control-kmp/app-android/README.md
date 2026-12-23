# Android client

The Compose Android application discovers and controls an approved Aegis
Windows host.

## Link a computer

1. Connect the phone and PC to the same local network. On the PC, open
   **Home** in Aegis or choose **Show QR code** from the system tray.
2. In Aegis on Android, tap **Scan QR code**. If you already have saved
   computers, tap **Link a computer** below the list. Allow camera access
   and fit the entire QR code in the viewfinder.
3. Keep the phone screen open. Check the phone's identity on the PC and
   select **Approve**. Android opens the saved computer when pairing succeeds.

Each new computer requires a scan. If the QR expires before scanning, select
**Refresh QR code** on the PC. If a request is already pending, review it
before scanning again.

Previously saved computers remain editable. To change the Tailscale address
for a linked PC, open **Remote access** on that computer's profile.

If the network drops after you submit a request, use **Retry connection**
to check that request again. After approval the PC is saved immediately.
You can retry **Terminal and files** from its profile without pairing again.

Use **Settings** on the computer list to hide addresses, sort by recent
connections or change the app language. Search appears with four or more PCs.

## Implemented

- P-256 Android identity in Android Keystore after a real provider capability
  probe; the reported security level reflects the actual device.
- SQLDelight PC profiles containing pinned Windows identity, local endpoints,
  SSH host-key fingerprint, credential references, permissions, and route data.
- Native WebRTC viewer, ICE/candidate-pair telemetry, adaptive quality, and
  reconnection policy.
- Dedicated control, pointer, keyboard, and bounded clipboard DataChannels.
- Touch/pointer, wheel, keyboard, text, and shortcut protocol bridges.
- Manual and opt-in automatic text clipboard synchronization with policy,
  timeout, deduplication, and loop suppression.
- SSHJ terminal with pinned host key, public-key authentication, streaming,
  PTY sizing, and bounded reconnect.
- SSHJ SFTP browser and transfers with path validation, progress, cancellation,
  upload/download, rename, create, and delete operations.
- LAN/VPN route selection, relay approval, STUN probing, temporary TURN
  credentials, and Wake-on-LAN packet sending.

## Remote screen

Swipe to move the pointer and tap to click. Hold or tap with two fingers
to right-click. Slide two fingers to scroll. Tap **Drag**, move the pointer,
then tap **Release**. Leaving the trackpad or pausing the app releases the drag.

Tap **Precision** for finer pointer movement. It stays active when entering
and leaving full screen and leaves two-finger scrolling unchanged. On wide
screens, the preview and controls appear side by side.

**Keyboard** sends text and includes Tab, Enter, Escape, Backspace and arrow
keys. **Status** shows live diagnostics and lets you switch between displays
when the PC reports more than one. Aegis remembers the selected display.

## Terminal, files and power

Scroll back through the terminal while output continues. Use **Jump to
latest output** to resume following it. The shortcuts above the input area
send keys to the active session.

Search and sort the current folder in **Files**. Select multiple files to
download and choose each destination in the Android file picker. Cancelling
stops the pending transfer queue.

Wake-on-LAN requires permission and a compatible adapter reported by the
PC. Select an adapter connected to your local network. Sending a wake packet
and confirming that Aegis has come online are separate steps.

## Security boundaries

The signed, single-use QR contains no passwords, private keys, permanent tokens
or recovery secrets. Android generates the SSH keypair locally and includes
only the public key in the request. The PC enrolls it after approval.

SSH/SFTP uses an explicitly reachable pinned SSH route. It is not transported
through TURN or the signaling relay. Remote input and clipboard must remain
disabled until the application E2EE session has completed; TLS/DTLS is not a
substitute.

## Open validation

- Repeat the LAN pairing and control checks with signed release builds.
- Monitor selection, input semantics, clipboard bounds, terminal,
  SFTP large-file/cancel/path cases, reconnect, and revoke.
- Remote E2EE automatic rekey, relay opacity, direct/TURN candidate changes,
  app background/foreground, suspend/resume, and 60-minute sessions.
- Signed release APK generation and signature verification.
