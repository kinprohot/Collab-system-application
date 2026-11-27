# Troubleshooting Guide — CollabSystem

Common deployment & networking issues when running CollabSystem across 2–3 real machines on a LAN.

---

## 1. Windows Defender Firewall Blocking Connections

**Symptom**: Client connects locally (`127.0.0.1`) but fails from another PC with `Connection timed out` or `Connection refused`, or UDP voice/screen/multicast never arrives.

**Ports used by CollabSystem**:

| Component | Protocol | Ports | Where configured |
|-----------|----------|-------|------------------|
| TCP Chat & Signaling (`ServerMain`) | TCP | `9000` (default) | `SERVER_TCP_PORT` |
| RMI Quiz Registry (`QuizRmiServerMain`) | TCP | `1099` (default) | `RMI_REGISTRY_PORT` |
| RMI Quiz Exported Object (`QuizRmiServerMain`) | TCP | `1100` (default) | `RMI_OBJECT_PORT` |
| Direct P2P File Server (`P2PFileServerAdapter`) | TCP | Ephemeral OS port (`0`) | Registered per peer via `PEER_REGISTER_REQ` |
| UDP Voice & Screen (`UdpMediaTransport`) | UDP | 2 ephemeral OS ports (`0`) | Registered per peer via `PEER_REGISTER_REQ` |
| UDP Multicast Rooms (`RoomMulticastMapper`) | UDP | `5501`–`6499` (`5500 + roomId % 1000`) | Group `230.0.x.y` |
| MySQL 8.0 Server | TCP | `3306` | `DB_URL` |

**Fix (Windows PowerShell as Administrator)**:
```powershell
# On Server Machine
New-NetFirewallRule -DisplayName "CollabSystem Server TCP" -Direction Inbound -Protocol TCP -LocalPort 9000,1099,1100,3306 -Action Allow

# On All Client Machines (Java needs inbound access for P2P TCP + UDP voice/screen + Multicast)
New-NetFirewallRule -DisplayName "CollabSystem Multicast UDP" -Direction Inbound -Protocol UDP -LocalPort 5500-6499 -Action Allow
```
When Windows Defender asks *"Allow OpenJDK Platform binary on Private/Public networks"*, check **Private** (and **Public** only on trusted lab Wi-Fi) so ephemeral P2P TCP/UDP sockets are permitted. Also ensure your Windows Wi-Fi profile is set to **Private**, not **Public**, because Windows blocks peer-to-peer traffic more strictly on Public profiles.

---

## 2. Wi-Fi Router Has AP / Client Isolation Enabled

**Symptom**: Machine B and Machine C can both connect to Server Machine A (`TCP :9000`), see chat messages, and take RMI quizzes, **but direct P2P file downloads and direct UDP Voice/Screen fail between B and C**.

**Cause**: Campus, cafe, or mobile hotspot Wi-Fi often enables **AP Isolation (Client Isolation)**, which drops frames sent directly from one wireless station to another.

**Fix options**:
1. Connect machines to the same **Ethernet switch / home router** with AP Isolation disabled.
2. On a shared router Admin page, disable *AP Isolation / Client Isolation / Wireless Isolation*.
3. Use a local dedicated Wi-Fi router / Windows Mobile Hotspot only if client-to-client forwarding is allowed (note: Windows Mobile Hotspot sometimes isolates or NATs adapters).

---

## 3. Multicast Packets Not Crossing Routers (`MULTICAST_TTL`)

**Symptom**: Multicast works within a single switch/VLAN, or on loopback, but fails across two subnets separated by a router.

**Cause**:
- `MulticastRoomSession` defaults `MULTICAST_TTL=1` (`IP_MULTICAST_TTL`), which deliberately limits multicast datagrams to the **local subnet (1 hop)**.
- Even if `MULTICAST_TTL` is raised (valid range `1`–`255`), enterprise/home routers drop Class D multicast (`230.0.x.y`) unless IGMP/PIM multicast routing is explicitly configured.

**Fix**:
- Keep all demo machines on the same L2 subnet/VLAN when possible (recommended with `MULTICAST_TTL=1`).
- If routers are configured to forward multicast across subnets, set in `.env`:
  ```env
  MULTICAST_TTL=4
  ```
  `MulticastRoomSession` validates `1 <= MULTICAST_TTL <= 255` and throws `IllegalArgumentException` if out of range.

---

## 4. Multi-Homed PC Sends/Receives Multicast on the Wrong Card (`MULTICAST_INTERFACE`)

**Symptom**: Client joins a room and starts presentation without errors, but **receives no announcements or slides**, especially when the laptop has **Wi-Fi + Ethernet + VPN (WireGuard/OpenVPN/ZeroTier) + Docker / Hyper-V / WSL virtual adapters**.

**Cause**: If the OS routing table or auto-detection picks the wrong NIC (e.g., VPN or Hyper-V bridge), IGMP join and multicast UDP traffic go to that virtual interface instead of the LAN adapter.

**Diagnosis**:
```powershell
Get-NetIPAddress -AddressFamily IPv4 | Sort-Object InterfaceAlias | Format-Table InterfaceAlias, IPAddress, AddressState
```

**Fix**: Set `MULTICAST_INTERFACE` explicitly in `.env` on **each client** to its active LAN IPv4 address (or NIC name such as `wlan0` / `eth0`):
```env
# Multi-machine LAN demo: pin to the PC's real LAN IPv4 address
MULTICAST_INTERFACE=192.168.1.25

# Single-PC loopback demo (2 clients on the same laptop):
MULTICAST_INTERFACE=loopback
```

---

## 5. Java RMI Stub Returns `127.0.0.1` or Unreachable Hostname (`java.rmi.server.hostname`)

**Symptom**: Chat TCP works from Client B to Server A, **but clicking Refresh Quizzes throws `java.rmi.ConnectException: Connection refused to host: 127.0.0.1`** (or connects to a hostname Client B cannot resolve).

**Cause**: In Java RMI, the registry returns a serialized remote stub containing whatever host string `QuizRmiServerMain` exported it with. Look at `QuizRmiServerMain`: it reads `RMI_HOST` and sets `System.setProperty("java.rmi.server.hostname", rmiHost)`. If `.env` still has `RMI_HOST=127.0.0.1`, remote machines try to connect back to their own `127.0.0.1`!

**Fix**:
1. On **Server A**, set `RMI_HOST` in `.env` to Server A's reachable LAN IP (NOT `127.0.0.1` and NOT `0.0.0.0`):
   ```env
   SERVER_BIND_HOST=0.0.0.0
   RMI_HOST=192.168.1.10
   RMI_REGISTRY_PORT=1099
   RMI_OBJECT_PORT=1100
   ```
2. On **Clients B & C**, set both server addresses in `.env`:
   ```env
   SERVER_HOST=192.168.1.10
   RMI_HOST=192.168.1.10
   RMI_REGISTRY_PORT=1099
   ```
3. Restart `start-quiz-rmi.ps1` and verify Client A/B use identical `TOKEN_HMAC_SECRET`.

---

## 6. MySQL Refuses Remote Connections or Authentication Fails

**Symptom**: Starting `ServerMain` or `QuizRmiServerMain` throws:
- `Communications link failure`
- `Public Key Retrieval is not allowed`
- `Host '...' is not allowed to connect to this MySQL server`

**Fix**:
1. If MySQL runs on the same machine as `ServerMain` and `QuizRmiServerMain` (recommended 3-tier deployment — **clients never connect to MySQL**), keep `DB_URL` pointing to `127.0.0.1:3306`.
2. If MySQL runs on another host `<DB_IP>`, allow remote connections in MySQL config (`bind-address = 0.0.0.0`) and create/grant the user:
   ```sql
   CREATE USER IF NOT EXISTS 'collab_user'@'%' IDENTIFIED BY 'StrongPassword!';
   GRANT ALL PRIVILEGES ON collab_db.* TO 'collab_user'@'%';
   FLUSH PRIVILEGES;
   ```
3. Update `.env` on the server hosts:
   ```env
   DB_URL=jdbc:mysql://<DB_IP>:3306/collab_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC
   DB_USER=collab_user
   DB_PASSWORD=StrongPassword!
   ```
   (`allowPublicKeyRetrieval=true` avoids MySQL 8 `caching_sha2_password` handshake failures when TLS is disabled on LAN).

---

## 7. JavaFX Runtime Components Missing / Client Launch Errors

**Symptom**: Running `java -jar client/target/...jar` prints `Error: JavaFX runtime components are missing`.

**Fix**: Always launch via Maven JavaFX plugin (`scripts\start-client.ps1` or `./scripts/run.sh client`), which sets `--module-path` automatically:
```powershell
mvn -B -pl common install -DskipTests
mvn -B -pl client javafx:run
```

---

## 8. TCP P2P Ephemeral IP Reported as `127.0.0.1` When Running on Same Host

**Symptom**: One machine mixes `localhost` (`127.0.0.1`) for Server Client A and LAN IP (`192.168.1.10`) for Remote Client B.

**Cause**: `ServerMain` records each peer's IP from `socket.getInetAddress().getHostAddress()`. A local client connecting to `127.0.0.1:9000` is recorded as `127.0.0.1`, which Remote Client B cannot reach over P2P!

**Fix**: When demoing Server+Client on Machine A together with Remote Client B, configure **Machine A's client `.env`** to also connect using **Machine A's LAN IP** (`SERVER_HOST=192.168.1.10`, `RMI_HOST=192.168.1.10`), so `socket.getInetAddress()` equals `192.168.1.10` for both clients.
