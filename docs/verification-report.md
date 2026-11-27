# Báo cáo Kiểm chứng Chất lượng, Bảo mật & UI/UX — Pha 5 (`CollabSystem`)

Tài liệu này báo cáo **chính xác** kết quả đo đạc sau lần chỉnh sửa mã nguồn và test cuối cùng, kèm phạm vi giới hạn của từng công cụ kiểm tra.

---

## 1. Kết quả Kiểm thử Tự động (`mvn -B clean verify`)

Lệnh thực thi trên Windows (JDK 17+ / Maven): `mvn -B clean verify` (cấu hình Surefire/Failsafe trong `pom.xml` loại trừ nhóm `<excludedGroups>mysql-it,ui</excludedGroups>`).

| Module | Bộ kiểm thử | Số bài test | Kết quả | Ghi chú |
|---|---|---:|---|---|
| `collab-common` | Surefire (`*Test`) | **55** | 55 Pass, 0 Fail, 0 Error | Bao gồm `SsrfGuardTest` (15), `SafeHttpFetcherTest` (4), `InputValidatorTest` (18), codecs, crypto, RMI filter |
| `collab-server` | Surefire (`*Test`) | **19** | 19 Pass, 0 Fail, 0 Error | Unit & mock repos/JDBC `PreparedStatement`, `TcpDispatchAndSignalingTest`, `QuizServiceTest`, rate limiter |
| `collab-server` | Failsafe (`*IT`) | **3** | 3 Pass, 0 Fail, 0 Error | `MultiClientSoakIT`, `QuizRmiLoopbackIT`, `TcpChatAndSignalingLoopbackIT` |
| `collab-client` | Surefire (`*Test`) | **20** | 20 Pass, 0 Fail, 0 Error | `MulticastConfigValidationTest` (6), `P2PFileTransferLoopbackTest`, `UdpMediaTransportLoopbackTest`, `MulticastRoomSessionLoopbackTest`, `CollabClientEngineLoopbackTest`, v.v. |
| **Tổng cộng đã chạy** | **Reactor đầy đủ** | **97** | **97 Pass, 0 Fail** | Chưa bao gồm `@Tag("mysql-it")` (`RealMySqlRepositoriesIT`) và `@Tag("ui")` |

---

## 2. Báo cáo Độ phủ Mã nguồn (`JaCoCo 0.8.12`)

Ngưỡng bắt buộc trong `pom.xml`: tối thiểu `0.80` (`80%`) cho bộ đếm `LINE` ở mỗi module. Số liệu trích từ `mvn -B clean verify -Pquality`:

| Module | Line Covered / Total (`%`) | Lớp ngoại lệ cấu hình trong `pom.xml` |
|---|---|---|
| `common` | `740 / 917` (**80.70%**) | Không |
| `server` | `1 336 / 1 529` (**87.38%**) | `ServerMain.class`, `QuizRmiServerMain.class` |
| `client` | `1 122 / 1 383` (**81.13%**) | `ClientLauncher.class`, `ClientApp.class`, `ui/controller/*`, `ui/component/*` |

---

## 3. Rà soát Code, Bảo mật & Truy cập UI (ECC Agents + Quét tĩnh)

### 3.1 Kết quả Quét Tĩnh trên Mã Nguồn Java
Quét đệ quy toàn bộ `common/src/main/java`, `server/src/main/java`, `client/src/main/java` bằng `Select-String`:
- **0 kết quả** cho: `Runtime.getRuntime().exec`, `ProcessBuilder`, `ScriptEngine`, `printStackTrace`, `System.out.print`, `setInstanceFollowRedirects(true)`, `DriverManager`, `jdbc:mysql://`, `ObjectInputStream`.
- **2 kết quả** cho `createStatement(`: chỉ nằm tại `SchemaBootstrapper.java:53` và `SchemaBootstrapper.java:85` để chạy script DDL migration tĩnh lúc khởi động.

### 3.2 Tổng hợp Lỗi Đã Sửa Theo Phản biện Agent ECC
| Nguồn rà soát | Các vấn đề chính đã phát hiện | Biện pháp khắc phục đã thực thi & kiểm chứng |
|---|---|---|
| `a11y-architect` | Độ tương phản token sáng/tối, focus ring gây nhảy bố cục, nút dưới 44px, join phòng khi bấm phím mũi tên, bảng xếp hạng thiếu co giãn, thiếu icon severity trên toast | Chuẩn hóa `app.css` (WCAG AA + outer ring), nâng kích thước chạm >=44px, đổi join phòng sang Enter/double-click, dùng `FlowPane` & `CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN`, gán `setLabelFor` + icon toast, mở lại nút `submitQuizBtn` khi lỗi async. Đã biên dịch xanh sau sửa; chưa kiểm thử runtime bằng mắt trên cửa sổ JavaFX. |
| `security-reviewer` | `PinnedAddressSslSocketFactory.createSocket()` rỗng; `QuizService` thiếu RBAC & room access & thời gian server; `LOGOUT_REQ` chưa thu hồi auth session; signaling `FILE_CANCEL`/`FILE_RELAY`/`MEDIA_END` thiếu ràng buộc sở hữu/phòng; `LoginRateLimiter` chưa cap map/IP; `ResumableFileStorage` & `UdpMediaTransport` thiếu kiểm tra biên chunk/IP nguồn; RMI lộ stack trace | Đã vá toàn bộ trong `SafeHttpFetcher`, `QuizService`, `QuizRmiServerMain`, `QuizRemoteServiceImpl`, `ClientSession`, `AuthController`, `SessionRegistry`, `TcpDispatcher`, `PeerDirectoryService`, `PeerSignalingController`, `LoginRateLimiter`, `ResumableFileStorage`, `UdpMediaTransport`. Toàn bộ test hồi quy bổ sung đều Pass. |
| `java-reviewer` | Khả năng escape `this` trong constructor `ClientConnectionHandler`; pool không giới hạn `newCachedThreadPool` ở `TcpServer`/`P2PFileServerAdapter`/`CollabClientEngine`; timeout pre-auth; `JdbcRoomRepository` trùng tên so với trùng multicast; race condition `pendingHostedPaths` ở `WorkspaceController`; đóng `FileChannel` trước `Files.move` | Bổ sung `startWriter()`, thay toàn bộ bằng `ThreadPoolExecutor` có chặn kích thước & queue, tách timeout `15_000 ms` pre-auth vs `90_000 ms` post-auth, chỉnh `JdbcRoomRepository`, sửa `PendingHostedPaths` dùng `ConcurrentHashMap` + tính SHA-256 trước `offerFile`, đóng `FileChannel` trước `Files.move`, rời phòng cũ và lọc event theo phòng ở `WorkspaceController`. Đã xác minh biên dịch và bộ test Pass. |

### 3.3 Minh bạch Giới hạn Công cụ ECC & Mục Chưa Kiểm chứng
- **`/security-scan` (`npx ecc-agentshield scan`)** & **`/quality-gate`**: Không quét bytecode Java; đã thay thế bằng Maven profile **`quality`** (`mvn -B verify -Pquality`) gồm **JaCoCo + SpotBugs 4.8.6.6 + FindSecBugs 1.13.0 + Checkstyle 10.18.2 + PMD 7.17.0 + OWASP Dependency-Check 10.0.3** — xem chi tiết tại [`docs/quality-report.md`](quality-report.md).
- **Context7 MCP (`documentation-lookup` / `docs-lookup`)**: Phiên làm việc hiện tại không cấu hình Context7 MCP server trong danh sách tool khả dụng; tài liệu API được kiểm chứng trực tiếp trên JDK/JavaFX Javadoc chính thức, thư viện Maven (`pom.xml`) và mã nguồn thực thi.
- **Chưa chạy thực tế ngoài môi trường build**:
  1. Kiểm thử tích hợp với **MySQL Server 8.0 thật** (`@Tag("mysql-it")` trong `RealMySqlRepositoriesIT`): đã chuẩn bị sẵn `docker-compose.yml`, `scripts/run-mysql-it.ps1`, `scripts/run-mysql-it.sh` và profile `mysql-it`, nhưng **chưa chạy thật trên máy này** (máy chưa cài `docker` và dịch vụ `MySQL80` cục bộ chưa có thông tin `.env`/credential `collab_db`).
  2. Khởi chạy **cửa sổ JavaFX thực tế** (`@Tag("ui")` / `start-client.ps1`), thử nghiệm **micro (`javax.sound.sampled`)**, **chụp màn hình (`java.awt.Robot`)** và **chạy chéo 2–3 máy trên mạng LAN vật lý** chưa được test thủ công trực tiếp; xem [`docs/manual-test-checklist.md`](manual-test-checklist.md) và [`docs/troubleshooting.md`](troubleshooting.md).
