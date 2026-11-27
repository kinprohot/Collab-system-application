# Architecture Codemap — CollabSystem

> **Tài liệu quản trị sống (`living-docs-governance`)**: Bản đồ kiến trúc thực tế đối chiếu trực tiếp từ mã nguồn Java 17 Maven multi-module tại `collab-system`. Cập nhật đồng bộ cùng [`docs/design-report.md`](design-report.md), [`docs/protocol.md`](protocol.md), [`docs/verification-report.md`](verification-report.md) và [`README.md`](../README.md).
>
> **Last Updated:** 2026-11-27  
> **Build Toolchain:** Java 17 (`maven.compiler.release=17`), Maven >= 3.8.6, Parent POM `com.collab:collab-system:1.0.0-SNAPSHOT`

---

## 1. Cấu trúc Thư mục & 3 Module Maven

```text
collab-system/
├── pom.xml                         # Parent POM (dependencyManagement, Surefire/Failsafe, JaCoCo >= 80%)
├── .env.example                    # Mẫu biến môi trường runtime (DB, HMAC secret, host/port, multicast)
├── README.md                       # Hướng dẫn build, nạp DB và chạy đa máy / localhost
├── common/                         # Module 1: com.collab:collab-common (giao thức, DTO, crypto, SSRF, RMI contract)
│   ├── pom.xml
│   └── src/main/java/com/collab/common/
│       ├── config/                 # AppConfig, AppConfigLoader
│       ├── crypto/                 # HmacTokenService, Sha256Util, TransferTokenUtil
│       ├── dto/{auth,chat,p2p,quiz}/ # Immutable records / DTOs dùng chung Client-Server-RMI
│       ├── exception/              # CollabException, ErrorCode, Auth/FileTransfer/Protocol/RoomNotFound/Ssrf/ValidationException
│       ├── http/                   # SafeHttpFetcher, SsrfGuard, DnsResolver, HtmlMetadataParser, LinkPreviewResult
│       ├── protocol/tcp/           # TcpFrameCodec (0x434C), P2PFileFrameCodec, PacketEnvelope, MessageType, JsonCodec
│       ├── protocol/udp/           # VoicePacketCodec (0x4356), ScreenChunkCodec (0x4353), MulticastPacketCodec (0x434D), RoomMulticastMapper
│       ├── rmi/                    # QuizRemoteService, RmiFilterFactory
│       └── validation/             # InputValidator
├── server/                         # Module 2: com.collab:collab-server (TCP Server + Decoupled Quiz RMI Server)
│   ├── pom.xml                     # maven-shade-plugin (mainClass=ServerMain) + exec-maven-plugin
│   └── src/main/
│       ├── java/com/collab/server/
│       │   ├── ServerMain.java     # Entrypoint TCP Chat, Signaling & Link-Preview Server
│       │   ├── QuizRmiServerMain.java # Entrypoint JVM tách biệt cho Java RMI Quiz Service
│       │   ├── config/             # DataSourceFactory (HikariCP), SchemaBootstrapper
│       │   ├── net/                # TcpServer, ClientConnectionHandler, TcpDispatcher, SessionRegistry, ClientSession
│       │   ├── controller/         # AuthController, RoomController, ChatController, PeerSignalingController
│       │   ├── service/            # AuthService, PasswordService, LoginRateLimiter, RoomService, ChatService, LinkPreviewService, PeerDirectoryService, QuizService
│       │   ├── repository/         # Interfaces + TransactionManager, SqlWork
│       │   ├── repository/jdbc/    # JdbcUserRepository, JdbcRoomRepository, JdbcMessageRepository, JdbcLinkPreviewRepository, JdbcFileTransferRepository, JdbcQuizRepository
│       │   ├── model/              # UserEntity, RoomEntity, MessageEntity, LinkPreviewEntity, FileTransferEntity, QuizEntity, QuizQuestionEntity, QuizSubmissionEntity
│       │   └── rmi/                # QuizRemoteServiceImpl
│       └── resources/
│           ├── server.properties   # Giá trị mặc định non-secret phía Server
│           ├── logback.xml
│           └── db/migration/V001__initial_schema.sql
├── client/                         # Module 3: com.collab:collab-client (JavaFX Desktop Client)
│   ├── pom.xml                     # javafx-maven-plugin (mainClass=ClientLauncher)
│   └── src/main/
│       ├── java/com/collab/client/
│       │   ├── ClientLauncher.java # Non-Application launcher cho JavaFX trên classpath
│       │   ├── ClientApp.java      # JavaFX Application quản lý single-Stage (Login <-> Workspace)
│       │   ├── service/            # CollabClientEngine (Facade điều phối đa giao thức ngoài UI thread)
│       │   ├── net/tcp/            # TcpClientAdapter
│       │   ├── net/p2p/            # P2PFileServerAdapter, P2PFileClientAdapter, ResumableFileStorage
│       │   ├── net/udp/            # UdpMediaTransport, JitterBuffer, ScreenFrameReassembler, AudioCaptureSource, AudioPlaybackSink, JavaxSoundAudioIO, ScreenCaptureSource, RobotScreenCaptureSource
│       │   ├── net/multicast/      # MulticastRoomSession, MulticastNetworkSelector
│       │   ├── net/rmi/            # QuizRmiClientAdapter
│       │   └── ui/
│       │       ├── controller/     # LoginController, WorkspaceController
│       │       ├── viewmodel/      # LoginViewModel, WorkspaceViewModel, FileTransferItem
│       │       ├── component/      # MessageCell, LinkPreviewCard, FileTransferCell
│       │       └── util/           # FxThreadUtil, ThemeService
│       └── resources/
│           ├── client.properties   # Giá trị mặc định non-secret phía Client
│           ├── logback.xml
│           ├── css/app.css
│           └── fxml/               # login.fxml, workspace.fxml
├── database/
│   ├── schema.sql                  # DDL MySQL 8.0 đầy đủ (InnoDB, utf8mb4_unicode_ci)
│   └── seed.sql                    # Dữ liệu demo idempotent (teacher1, alice, bob, 3 rooms, 2 quizzes)
├── scripts/
│   ├── run.sh                      # Bash launcher: {chat-server|quiz-rmi|client}
│   ├── start-chat-server.ps1       # PowerShell launcher cho ServerMain
│   ├── start-quiz-rmi.ps1          # PowerShell launcher cho QuizRmiServerMain
│   └── start-client.ps1            # PowerShell launcher cho JavaFX Client
├── design-system/collabsystem/
│   └── MASTER.md                   # Quy chuẩn thiết kế giao diện JavaFX
└── docs/
    ├── architecture-codemap.md     # Tài liệu này
    ├── design-report.md            # Báo cáo thiết kế & ADR
    ├── protocol.md                 # Đặc tả wire format TCP, P2P, UDP, Multicast, HTTP, RMI
    ├── verification-report.md      # Kết quả test & JaCoCo coverage
    ├── quality-report.md           # Báo cáo SpotBugs+FindSecBugs, Checkstyle, PMD, OWASP (-Pquality)
    ├── manual-test-checklist.md    # Danh sách kiểm thử thủ công 2–3 máy LAN
    ├── troubleshooting.md          # Hướng dẫn xử lý lỗi mạng (Firewall, AP isolation, Multicast, RMI, MySQL)
    └── tdd/evidence-report.md      # Bằng chứng TDD & nhật ký khắc phục lỗi
```

### Phụ thuộc chính giữa các module (`pom.xml`)

- `collab-common`: `jackson-databind` + `jackson-datatype-jsr310` (`2.18.12`), `jsoup` (`1.18.3`), `slf4j-api` (`2.0.16`).
- `collab-server` -> `collab-common`: `mysql-connector-j` (`8.4.0`), `protobuf-java` (`3.25.9` managed), `HikariCP` (`5.1.0`), `jbcrypt` (`0.4`), `logback-classic` (`1.5.12`).
- `collab-client` -> `collab-common`: `javafx-controls` + `javafx-fxml` (`21.0.5`), `atlantafx-base` (`2.0.1`), `ikonli-javafx` + `ikonli-materialdesign2-pack` (`12.3.1`), `logback-classic` (`1.5.12`).
- Kiểm thử (Parent POM): `junit-jupiter` (`5.11.3`), `mockito-core` / `mockito-junit-jupiter` (`5.14.2`), `assertj-core` (`3.26.3`), `jacoco-maven-plugin` (`0.8.12`, ngưỡng `LINE >= 0.80`).

---

## 2. Kiến trúc 3 Lớp của Server & RMI Service Tách Biệt

Phía Server tách thành **hai tiến trình JVM độc lập** dùng chung tầng `service`/`repository` và cơ sở dữ liệu MySQL `collab_db`, xác thực liên tiến trình qua `TOKEN_HMAC_SECRET` (`HmacTokenService`).

```text
+---------------------------------------------------------------------------------------------------+
| JVM 1: ServerMain (TCP Chat, Signaling & Link-Preview Server — mặc định 0.0.0.0:9000)             |
|                                                                                                   |
|  [Transport]  TcpServer (max 256 conn, 32/IP, readerPool/writerPool, purge expired 60s)           |
|                   └── ClientConnectionHandler ──> TcpDispatcher (requireAuth, ErrorCode mapping)  |
|                                                       ▲                                           |
|                                                       ├── SessionRegistry / ClientSession         |
|  [Controller] AuthController | RoomController | ChatController (+ linkPreviewPool 2..8) | PeerSignalingController
|                   │                │                │                        │                    |
|  [Service]    AuthService     RoomService      ChatService +            PeerDirectoryService      |
|               (+ PasswordService,              LinkPreviewService       (peer endpoints,          |
|                  LoginRateLimiter,             (+ SafeHttpFetcher/       transfer tokens TTL 5m,  |
|                  HmacTokenService)                SsrfGuard [common])    multicast presenter)     |
|                   │                │                │                        │                    |
|  [Repository] JdbcUserRepository | JdbcRoomRepository | JdbcMessageRepository | JdbcLinkPreviewRepository | JdbcFileTransferRepository
|                   └─────────────────────────────────┴────────────────────────┴────────────────────|
|                                                     ▼                                             |
|                              DataSourceFactory (HikariCP "CollabMySqlPool")                       |
|                              + TransactionManager + SchemaBootstrapper (V001)                     |
+---------------------------------------------------------------------------------------------------+
                                                      │
                                                      ▼  (Shared MySQL 8.0 + Shared TOKEN_HMAC_SECRET)
+---------------------------------------------------------------------------------------------------+
| JVM 2: QuizRmiServerMain (Decoupled Java RMI Quiz Server — Registry 1099 / Object 1100)           |
|                                                                                                   |
|  [Security]   RmiFilterFactory.installJvmGlobalQuizFilters() + createStrictQuizFilter()           |
|  [RMI Layer]  QuizRemoteServiceImpl (binding "CollabQuizService", sanitized RemoteException)      |
|                   │                                                                               |
|  [Service]    QuizService (HmacTokenService verify, RBAC TEACHER/ADMIN, server-side grading)      |
|                   │                                                                               |
|  [Repository] JdbcQuizRepository + JdbcRoomRepository (via TransactionManager)                    |
+---------------------------------------------------------------------------------------------------+
```

### Chi tiết các lớp & trách nhiệm phía Server

| Lớp | Thành phần thực tế | Trách nhiệm chính |
|---|---|---|
| **Network / Dispatch** | `TcpServer`, `ClientConnectionHandler`, `TcpDispatcher`, `SessionRegistry`, `ClientSession` | Lắng nghe TCP, giới hạn kết nối (256 tổng / 32 mỗi IP), tách frame `0x434C`, kiểm tra session token trước khi vào controller, quản lý phiên theo `userId` và `roomId`, phát `PRESENCE_EVENT`. |
| **Controller** | `AuthController`, `RoomController`, `ChatController`, `PeerSignalingController` | Giải tuần tự `PacketEnvelope` sang DTO, gọi tầng Service, gửi response hoặc broadcast sự kiện qua `SessionRegistry`. `ChatController` trích URL đầu tiên để fetch link preview bất đồng bộ trên `linkPreviewPool`. |
| **Service** | `AuthService`, `PasswordService`, `LoginRateLimiter`, `RoomService`, `ChatService`, `LinkPreviewService`, `PeerDirectoryService`, `QuizService` | Xử lý nghiệp vụ thuần túy: BCrypt cost 12, rate limit 5 lần/phút, gán địa chỉ multicast qua `RoomMulticastMapper`, fetch HTML chống SSRF, điều phối P2P endpoint/token & multicast presenter duy nhất mỗi phòng, chấm điểm Quiz. |
| **Repository & JDBC** | `UserRepository`, `RoomRepository`, `MessageRepository`, `LinkPreviewRepository`, `FileTransferRepository`, `QuizRepository` + triển khai trong `repository.jdbc.*`, `TransactionManager`, `SqlWork` | Truy vấn JDBC `PreparedStatement` thuần với HikariCP (`CollabMySqlPool`, `maxLifetime=240s`, UTC `+00:00`), giao dịch tường minh qua `TransactionManager.inTransaction(...)`. |
| **Model (Entities)** | `UserEntity`, `RoomEntity`, `MessageEntity`, `LinkPreviewEntity`, `FileTransferEntity`, `QuizEntity`, `QuizQuestionEntity`, `QuizSubmissionEntity` | Biểu diễn bản ghi các bảng `users`, `rooms`, `messages`, `link_previews`, `file_transfers`, `quizzes`, `quiz_questions`, `quiz_submissions`. |
| **RMI Endpoint** | `QuizRmiServerMain`, `QuizRemoteServiceImpl` | Khởi tạo `LocateRegistry` độc lập, export `QuizRemoteService` với `ObjectInputFilter` allowlist (`RmiFilterFactory`), chặn rò rỉ stack trace nội bộ khi ném `RemoteException`. |

---

## 3. Kiến trúc Hybrid P2P & Đa Giao Thức phía Client

Phía Client tổ chức theo mô hình **MVVM + Service Facade** kết hợp **5 adapter mạng đa giao thức** bên dưới `CollabClientEngine`:

```text
ClientLauncher.main()
    └── ClientApp (JavaFX Application, single Stage, /css/app.css)
            ├── LoginView (/fxml/login.fxml)     ──> LoginController     <──> LoginViewModel
            └── WorkspaceView (/fxml/workspace.fxml) ──> WorkspaceController <──> WorkspaceViewModel
                                                          │  (components: MessageCell, LinkPreviewCard, FileTransferCell)
                                                          │  (utils: FxThreadUtil, ThemeService)
                                                          ▼
                                             CollabClientEngine (Facade + asyncExecutor 4..24 threads)
             ┌──────────────────┬─────────────────────────┼─────────────────────────┬──────────────────┐
             ▼                  ▼                         ▼                         ▼                  ▼
     TcpClientAdapter   P2PFileServerAdapter /    UdpMediaTransport        MulticastRoomSession  QuizRmiClientAdapter
     (TCP 9000)         P2PFileClientAdapter +    (2x ephemeral UDP)       (IPv4 Class D         (Java RMI 1099)
     - Auth, Rooms      ResumableFileStorage      - Voice (0x4356) +       230.0.x.y:55xx)       - CollabQuizService
     - Chat, Preview    (ephemeral TCP P2P        JitterBuffer             - Announce & Slide    - ObjectInputFilter
     - P2P Signaling     + .part/.meta + SHA256   - Screen (0x4353) +      (0x434D + CRC32)      - Auto stub reset
     - File Relay        + FILE_RELAY_CHUNK)      ScreenFrameReassembler
```

### Luồng điều phối Hybrid P2P & đa giao thức

1. **Khởi tạo phiên (`CollabClientEngine.connectAndAuthenticate`)**:
   - Kết nối `TcpClientAdapter` tới `SERVER_HOST:SERVER_TCP_PORT` (bắt đầu heartbeat ping mỗi 25s, timeout đọc `95_000 ms`, timeout request `10_000 ms`).
   - Mở `P2PFileServerAdapter` trên cổng TCP ephemeral (`0`) và `UdpMediaTransport` trên 2 cổng UDP ephemeral (`voiceSocket`, `screenSocket`).
   - Khởi tạo `QuizRmiClientAdapter(RMI_HOST, RMI_REGISTRY_PORT)` (bật `RmiFilterFactory.installJvmGlobalQuizFilters()` và `sun.rmi.transport.tcp.responseTimeout=8000`).
   - Gửi `REGISTER_REQ`/`LOGIN_REQ`, lưu `sessionToken`, rồi gửi `PEER_REGISTER_REQ` để Server ghi nhận `(p2pTcpPort, udpVoicePort, udpScreenPort)` kèm IP client.
2. **Truyền tệp Hybrid P2P (`net/p2p` + signaling TCP)**:
   - Người gửi tính SHA-256 -> gửi `FILE_OFFER_REQ` qua TCP Server -> Server lưu `file_transfers`, sinh `transferId` + `transferToken` (TTL 5 phút) và phát `FILE_OFFER_EVENT`.
   - Người nhận kéo trực tiếp từ peer qua `P2PFileClientAdapter` bằng `P2PFileFrameCodec` (`PULL_REQ` chứa `transferId|transferToken` + offset resume `.part`/`.meta`, chunk 32 KiB từ `P2PFileServerAdapter`, xác minh SHA-256 qua `ResumableFileStorage`).
   - Hỗ trợ hủy qua `FILE_CANCEL_REQ` và nhận chunk dự phòng qua `FILE_RELAY_CHUNK` (`handleRelayedFileChunk`).
3. **Thoại & Chia sẻ màn hình P2P (`net/udp`)**:
   - Báo hiệu `MEDIA_INVITE_REQ` / `MEDIA_RESPONSE_REQ` / `MEDIA_END_REQ` đi qua TCP Server để trao đổi IP & cặp cổng UDP.
   - Dữ liệu media chạy trực tiếp peer-to-peer qua `UdpMediaTransport`: thoại PCM 16 kHz (`JavaxSoundAudioIO` -> `VoicePacketCodec` -> `JitterBuffer`) và chia sẻ màn hình JPEG (`RobotScreenCaptureSource` -> `ScreenChunkCodec` `<= 1200B` + `CRC32` -> `ScreenFrameReassembler`).
4. **Thuyết trình & Thông báo phòng (`net/multicast`)**:
   - Quyền presenter được điều phối độc quyền theo phòng qua `MULTICAST_START_REQ` / `MULTICAST_STOP_REQ`.
   - `MulticastNetworkSelector` chọn card mạng IPv4 hỗ trợ multicast (hỗ trợ `auto`, `loopback`/`127.0.0.1`, hoặc tên/IP interface); `MulticastRoomSession` tham gia nhóm `230.0.x.y:55xx` từ `RoomMulticastMapper`, phát/nhận thông báo & slide phân mảnh (`<= 1150B`, `CRC32`, lọc theo `presenterId`, chống trùng).
5. **Thi trắc nghiệm tách biệt (`net/rmi`)**:
   - `QuizRmiClientAdapter` gọi trực tiếp `QuizRmiServerMain` qua JRMP (`CollabQuizService`), truyền `sessionToken` nhận được từ TCP login để kiểm tra chữ ký HMAC-SHA256 và phân quyền `TEACHER`/`MEMBER`.

---

## 4. Bảng Tham chiếu Nhanh (`Find X -> Go to Y`)

Phục vụ tra cứu nhanh theo quy trình `living-docs-governance`:

| Cần tìm (`Find X`) | Đi tới (`Go to Y`) |
|---|---|
| Entrypoint TCP Chat & Signaling Server | `server/src/main/java/com/collab/server/ServerMain.java` |
| Entrypoint Java RMI Quiz Server (JVM riêng) | `server/src/main/java/com/collab/server/QuizRmiServerMain.java` |
| Entrypoint Desktop JavaFX Client | `client/src/main/java/com/collab/client/ClientLauncher.java` và `ClientApp.java` |
| Định tuyến gói tin TCP & kiểm tra Auth trên Server | `server/src/main/java/com/collab/server/net/TcpDispatcher.java` |
| Quản lý kết nối socket, giới hạn IP & thread pool Server | `server/src/main/java/com/collab/server/net/TcpServer.java` và `ClientConnectionHandler.java` |
| Trạng thái online user & room broadcast | `server/src/main/java/com/collab/server/net/SessionRegistry.java` |
| Đăng ký/đăng nhập, BCrypt, rate limit & HMAC token | `server/src/main/java/com/collab/server/service/AuthService.java`, `PasswordService.java`, `LoginRateLimiter.java`, `common/.../crypto/HmacTokenService.java` |
| Điều phối P2P endpoint, transfer token & presenter | `server/src/main/java/com/collab/server/service/PeerDirectoryService.java` và `controller/PeerSignalingController.java` |
| Link preview an toàn & chặn SSRF | `common/src/main/java/com/collab/common/http/SsrfGuard.java`, `SafeHttpFetcher.java`, `server/.../service/LinkPreviewService.java` |
| Nghiệp vụ Quiz, chấm điểm & bảo mật RMI filter | `server/src/main/java/com/collab/server/service/QuizService.java`, `rmi/QuizRemoteServiceImpl.java`, `common/.../rmi/RmiFilterFactory.java` |
| Kết nối HikariCP, Transaction & Schema Migration | `server/src/main/java/com/collab/server/config/DataSourceFactory.java`, `SchemaBootstrapper.java`, `repository/TransactionManager.java` |
| Schema & dữ liệu mẫu MySQL 8.0 | `database/schema.sql`, `database/seed.sql`, `server/src/main/resources/db/migration/V001__initial_schema.sql` |
| Facade điều phối toàn bộ mạng phía Client | `client/src/main/java/com/collab/client/service/CollabClientEngine.java` |
| Truyền/nhận & resume tệp P2P (`.part`/`.meta`) | `client/src/main/java/com/collab/client/net/p2p/P2PFileServerAdapter.java`, `P2PFileClientAdapter.java`, `ResumableFileStorage.java` |
| Voice PCM & Screen Share UDP (`JitterBuffer`, JPEG) | `client/src/main/java/com/collab/client/net/udp/UdpMediaTransport.java`, `JitterBuffer.java`, `ScreenFrameReassembler.java` |
| UDP Multicast theo phòng & chọn card mạng | `client/src/main/java/com/collab/client/net/multicast/MulticastRoomSession.java`, `MulticastNetworkSelector.java`, `common/.../protocol/udp/RoomMulticastMapper.java` |
| Giao diện FXML, ViewModel & Theme JavaFX | `client/src/main/resources/fxml/{login,workspace}.fxml`, `client/src/main/resources/css/app.css`, `client/.../ui/{controller,viewmodel,component,util}/` |
| Wire protocol nhị phân & danh sách `MessageType` | `common/src/main/java/com/collab/common/protocol/{tcp,udp}/` và `docs/protocol.md` |
| Bộ tải cấu hình `.env` / properties | `common/src/main/java/com/collab/common/config/AppConfigLoader.java` và `AppConfig.java` |
| Script chạy nhanh Linux/macOS & Windows | `scripts/run.sh`, `scripts/start-chat-server.ps1`, `scripts/start-quiz-rmi.ps1`, `scripts/start-client.ps1` |
| Báo cáo kiểm thử, độ phủ JaCoCo & TDD | `docs/verification-report.md` và `docs/tdd/evidence-report.md` |

---

## 5. Entrypoints & Biến Cấu hình

### 5.1 Entrypoints thực thi

| Thành phần | Main Class | Cổng mặc định | Cách khởi chạy (từ thư mục gốc) |
|---|---|---|---|
| **TCP Chat & Signaling Server** | `com.collab.server.ServerMain` | `9000` (TCP, bind `0.0.0.0`) | `scripts\start-chat-server.ps1` hoặc `./scripts/run.sh chat-server` hoặc `java -cp server/target/collab-server-1.0.0-SNAPSHOT.jar com.collab.server.ServerMain` |
| **Java RMI Quiz Server** | `com.collab.server.QuizRmiServerMain` | `1099` (Registry), `1100` (Object) | `scripts\start-quiz-rmi.ps1` hoặc `./scripts/run.sh quiz-rmi` hoặc `java -cp server/target/collab-server-1.0.0-SNAPSHOT.jar com.collab.server.QuizRmiServerMain` |
| **JavaFX Desktop Client** | `com.collab.client.ClientLauncher` (-> `ClientApp`) | Ephemeral TCP P2P + 2x ephemeral UDP | `scripts\start-client.ps1` hoặc `./scripts/run.sh client` hoặc `mvn -B -pl client javafx:run` |

### 5.2 Cơ chế nạp cấu hình (`AppConfigLoader`)

Thứ tự ưu tiên ghi đè trong `AppConfigLoader.loadDefault(...)`:
1. **Biến môi trường hệ điều hành** (`System.getenv()` — ưu tiên cao nhất)
2. **Tệp `.env`** (tìm theo `COLLAB_ENV_FILE`, sau đó `.env`, rồi `../.env`)
3. **Classpath properties mặc định**: `server.properties` (cho `ServerMain`, `QuizRmiServerMain`) hoặc `client.properties` (cho `ClientApp`)

### 5.3 Bảng biến cấu hình (`.env.example`, `server.properties`, `client.properties`)

| Biến | `.env.example` | `server.properties` | `client.properties` | Thành phần đọc & ghi chú thực tế |
|---|---|---|---|---|
| `COLLAB_ENV_FILE` | *(tùy chọn env)* | — | — | `AppConfigLoader`, `scripts/*`: trỏ đường dẫn tường minh tới tệp `.env`. |
| `SERVER_HOST` | `127.0.0.1` | — | `127.0.0.1` | `ClientApp`: điền sẵn IP/host máy chạy `ServerMain` trên màn hình Login. |
| `SERVER_BIND_HOST` | `0.0.0.0` | `0.0.0.0` | — | `ServerMain`: địa chỉ bind `ServerSocket`. |
| `SERVER_TCP_PORT` | `9000` | `9000` | `9000` | `ServerMain` (cổng listen), `ClientApp` (cổng kết nối mặc định). |
| `RMI_HOST` | `127.0.0.1` | `127.0.0.1` | `127.0.0.1` | `QuizRmiServerMain` (gán `java.rmi.server.hostname`), `ClientApp` (host lookup RMI). |
| `RMI_REGISTRY_PORT` | `1099` | `1099` | `1099` | `QuizRmiServerMain` (`LocateRegistry.createRegistry`), `ClientApp` (cổng registry RMI). |
| `RMI_OBJECT_PORT` | `1100` | `1100` | — | `QuizRmiServerMain`: cổng export `UnicastRemoteObject` cho `QuizRemoteServiceImpl`. |
| `TOKEN_HMAC_SECRET` | `replace-with-...` (>= 32 ký tự) | *(bắt buộc từ env/`.env`)* | — | `ServerMain` & `QuizRmiServerMain` (`config.getRequired`): bí mật ký/xác minh HMAC-SHA256 dùng chung giữa 2 server. |
| `DB_URL` | `jdbc:mysql://127.0.0.1:3306/collab_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC` | *(bắt buộc từ env/`.env`)* | — | `DataSourceFactory`: JDBC URL MySQL 8.0 cho `ServerMain` và `QuizRmiServerMain`. |
| `DB_USER` | `collab_user` | *(bắt buộc từ env/`.env`)* | — | `DataSourceFactory`: tài khoản MySQL. |
| `DB_PASSWORD` | `replace-with-strong-password` | *(bắt buộc từ env/`.env`)* | — | `DataSourceFactory`: mật khẩu MySQL. |
| `DB_POOL_MAX` | `10` | `10` | — | `DataSourceFactory`: `maximumPoolSize` cho HikariCP (`CollabMySqlPool`). |
| `MULTICAST_INTERFACE` | `auto` | — | `auto` | `MulticastRoomSession.fromConfig` -> `MulticastNetworkSelector.select(...)` (`auto`, `loopback`/`127.0.0.1`, hoặc tên/IP interface). |
| `MULTICAST_TTL` | `1` | — | `1` | `MulticastRoomSession.fromConfig` / `resolveTtl` đọc từ cấu hình (mặc định `1`, kiểm tra khoảng hợp lệ `1..255`). |
| `DOWNLOAD_DIR` | `downloads` | — | `downloads` | `CollabClientEngine`: thư mục lưu tệp tải về và file tạm `.part`/`.meta` của `P2PFileClientAdapter` / `ResumableFileStorage`. |
