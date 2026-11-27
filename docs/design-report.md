# Báo cáo Phân tích & Thiết kế Hệ thống — CollabSystem

> **Tài liệu quản trị sống (`living-docs-governance`)**: Tài liệu này đóng vai trò điểm điều hướng trung tâm (*Constitution & History/ADR*). Bản đồ mã nguồn chi tiết thuộc về [`docs/architecture-codemap.md`](architecture-codemap.md), đặc tả gói tin tại [`docs/protocol.md`](protocol.md), trạng thái kiểm thử tại [`docs/verification-report.md`](verification-report.md) và hướng dẫn triển khai tại [`README.md`](../README.md).

---

## 1. Giới thiệu & Yêu cầu Hệ thống

**CollabSystem** là hệ thống Cộng tác & Truyền thông Đa phương tiện Phân tán (mô hình lớp học/phòng họp trực tuyến thu gọn) viết bằng Java SE 17+, sử dụng Maven multi-module (`common`, `server`, `client`).

### Mục tiêu chức năng đã thiết kế & hiện thực

1. **Quản lý tài khoản, phòng & chat thời gian thực (TCP đa tuyến)**:
   - Đăng ký/đăng nhập dùng `BCrypt` (cost factor 12 qua `jbcrypt`) + phát hành phiên HMAC-SHA256 (`HmacTokenService`).
   - Giới hạn tốc độ đăng nhập/đăng ký (`LoginRateLimiter`) theo tài khoản và địa chỉ IP.
   - Tạo phòng, vào/rời phòng, quản lý danh sách người dùng trực tuyến (`SessionRegistry`), lưu và phân trang lịch sử tin nhắn MySQL (`messages`).
2. **Truyền tệp P2P lai (TCP Signaling + Direct P2P TCP Pull)**:
   - Server đóng vai trò điều phối (cấp `transferId`, `transferToken`, `senderIp`, `senderP2pTcpPort`); luồng dữ liệu tệp chạy trực tiếp giữa hai peer qua `P2PFileServerAdapter` <-> `P2PFileClientAdapter`.
   - Hỗ trợ tạm dừng, ghi tiếp từ tệp tạm `.part` + `.meta`, kiểm tra kích thước tối đa (`512 MiB`), kiểm tra tính toàn vẹn `SHA-256` trước khi đổi tên tệp hoàn chỉnh, và kênh dự phòng `FILE_RELAY_CHUNK`.
3. **Gọi thoại & chia sẻ màn hình P2P (UDP)**:
   - Gọi thoại PCM 16kHz dùng `javax.sound.sampled`, gắn `seqNum` + `timestampUs`, khôi phục trễ/lệch thứ tự bằng `JitterBuffer`.
   - Chụp màn hình bằng `java.awt.Robot`, nén JPEG, phân mảnh `<= 1200B` + `CRC32`, ghép khung hình bằng `ScreenFrameReassembler` và loại bỏ khung hỏng quá TTL.
4. **Thông báo & thuyết trình nhóm (UDP Multicast Lớp D)**:
   - Mỗi phòng gắn với một nhóm lớp D xác định bởi `RoomMulticastMapper` (`230.0.x.y:55xx`), phát một luồng thông báo text hoặc slide hình ảnh tới tất cả thành viên phòng đang lắng nghe, chống lặp gói và lọc theo `presenterId`.
5. **Xem trước liên kết Web an toàn (HTTP/HTTPS + Chống SSRF)**:
   - Thực thi `HEAD -> GET` thủ công (`instanceFollowRedirects=false`), giới hạn `MAX_REDIRECTS=3`, kiểm tra `Content-Type`, giới hạn byte tải về và chặn địa chỉ nội bộ/metadata cloud qua `SsrfGuard` + ghim địa chỉ socket (`PinnedAddressSslSocketFactory`).
6. **Thi trắc nghiệm nhanh tách biệt (Java RMI)**:
   - Chạy trên JVM tách rời (`QuizRmiServerMain`), chia sẻ cơ sở dữ liệu MySQL và bí mật HMAC-SHA256 với TCP Server; giao diện `QuizRemoteService` lấy đề không lộ đáp án, chấm điểm tự động server-side, chống nộp trùng và xuất bảng điểm (`leaderboard`).

---

## 2. Kiến trúc Tổng thể (3 Lớp Tập trung + P2P Lai)

Hệ thống kết hợp **Client–Server 3 lớp** (Presentation -> Business Logic -> Data Access) cho tác vụ điều khiển/lưu trữ bền vững và **Hybrid Peer-to-Peer** cho tác vụ truyền tải nặng:

- **Module `common` (`com.collab.common`)**: Định nghĩa hợp đồng dùng chung — DTO (`auth`, `chat`, `p2p`, `quiz`), codec giao thức (`tcp`, `udp`), kiểm chứng HTTP/SSRF (`http`), giao diện & bộ lọc RMI (`rmi`), mật mã (`crypto`), ngoại lệ chuẩn (`exception`), cấu hình (`config`) và validator (`validation`).
- **Module `server` (`com.collab.server`)**:
  - *Transport & Controller layer*: `TcpServer`, `ClientConnectionHandler`, `TcpDispatcher`, `SessionRegistry`, `AuthController`, `RoomController`, `ChatController`, `PeerSignalingController`; riêng RMI dùng `QuizRemoteServiceImpl`.
  - *Service layer*: `AuthService`, `LoginRateLimiter`, `PasswordService`, `RoomService`, `ChatService`, `LinkPreviewService`, `PeerDirectoryService`, `QuizService`.
  - *Repository / Data Access layer*: Các interface Repository cùng cài đặt JDBC thuần dùng `PreparedStatement` và `HikariDataSource` (`Jdbc*Repository`), `TransactionManager` và `SchemaBootstrapper`.
- **Module `client` (`com.collab.client`)**:
  - *Presentation layer (JavaFX MVVM nhẹ)*: `ClientLauncher`, `ClientApp`, `LoginController`, `WorkspaceController`, `LoginViewModel`, `WorkspaceViewModel`, custom cells (`MessageCell`, `FileTransferCell`, `LinkPreviewCard`), `ThemeService` (light/dark, WCAG AA), `FxThreadUtil`.
  - *Client Facade*: `CollabClientEngine` điều phối đa luồng giữa UI và các transport adapter.
  - *Network Adapters*: `TcpClientAdapter`, `P2PFileServerAdapter`, `P2PFileClientAdapter`, `ResumableFileStorage`, `UdpMediaTransport`, `MulticastRoomSession`, `MulticastNetworkSelector`, `QuizRmiClientAdapter`.

---

## 3. Ánh xạ Cơ sở dữ liệu & Thiết kế Bảo mật

### 3.1 Lược đồ MySQL 8.0 (`database/schema.sql`)

11 bảng InnoDB `utf8mb4_unicode_ci`: `schema_migrations`, `users`, `rooms`, `room_members`, `messages`, `link_previews`, `file_transfers`, `quizzes`, `quiz_questions`, `quiz_submissions`, `quiz_answers`. Chi tiết cột, khóa ngoại và ràng buộc duy nhất nằm tại [`docs/uml/erd.puml`](uml/erd.puml).

### 3.2 Các lớp phòng vệ an toàn đã áp dụng

1. **Mật khẩu & Phiên làm việc**: BCrypt cost 12; HMAC-SHA256 token có `expiresAt`; `LOGOUT_REQ` thu hồi xác thực phiên; timeout kết nối chưa đăng nhập (`15s`) ngắn hơn phiên đã đăng nhập (`90s`); giới hạn kết nối TCP toàn cục (`256`) và theo IP (`32`).
2. **Truy vấn CSDL**: `PreparedStatement` cho mọi thao tác CRUD và giao dịch; chỉ `SchemaBootstrapper` thực thi script DDL khởi tạo schema; mật khẩu/secret đọc qua `.env` / biến môi trường.
3. **SSRF & Giới hạn HTTP**: Phân giải DNS trước, chặn toàn bộ không gian IP không công khai (IPv4/IPv6/mapped), ghim địa chỉ thực kết nối qua `Proxy.NO_PROXY` và `PinnedAddressSslSocketFactory`, tắt auto-redirect của JDK, giới hạn dung lượng đọc và `deadlineNanos` tổng.
4. **Truyền tệp & Media**: Chặn path traversal (`resolveSafeChildPath`), giới hạn tệp `512 MiB`, kiểm tra `offset + len <= fileSize`, xác minh `SHA-256`, TTL hosted file `1800s`, ràng buộc thành viên phòng trên file relay / cancel / media end; lọc IP nguồn trên UDP Media và lọc `expectedPresenterId` trên UDP Multicast.
5. **Java RMI**: `RmiFilterFactory` allowlist nghiêm ngặt cả mức `registryFilter`, `dgcFilter` lẫn `serialFilter`; chỉ cho phép `Proxy` thực thi `QuizRemoteService`/`Remote`; ép role `TEACHER`/`ADMIN` khi tạo đề và kiểm soát thời gian nộp bài phía server; xóa stack trace server khỏi `RemoteException`.

---

## 4. Danh mục Sơ đồ UML (Đối chiếu Mã nguồn)

Toàn bộ sơ đồ PlantUML đặt trong `docs/uml/`:

| Tệp sơ đồ | Loại UML | Đối tượng đối chiếu |
|---|---|---|
| [`use-case.puml`](uml/use-case.puml) | Use Case | Tác nhân Guest, Member, Teacher/Admin, Presenter, Peer & các nhóm ca sử dụng |
| [`activity-flows.puml`](uml/activity-flows.puml) | Activity | Luồng Link Preview chống SSRF & luồng P2P truyền tệp nối `.part` + SHA-256 |
| [`sequence-chat-preview.puml`](uml/sequence-chat-preview.puml) | Sequence | Chat TCP thời gian thực, lưu MySQL và xử lý bất đồng bộ Link Preview |
| [`sequence-p2p-file.puml`](uml/sequence-p2p-file.puml) | Sequence | Signaling qua TCP Server & tải trực tiếp P2P TCP (`PULL_REQ`/`DATA`/`EOF`/`CANCEL`) |
| [`sequence-udp-media.puml`](uml/sequence-udp-media.puml) | Sequence | Mời gọi TCP & luồng UDP Voice (`JitterBuffer`) + Screen (`ScreenFrameReassembler`) |
| [`sequence-multicast.puml`](uml/sequence-multicast.puml) | Sequence | Bắt đầu/dừng thuyết trình & phát gói UDP Multicast `230.0.x.y` |
| [`sequence-rmi-quiz.puml`](uml/sequence-rmi-quiz.puml) | Sequence | Tách JVM RMI Quiz, kiểm tra HMAC + `ObjectInputFilter` + RBAC + chấm điểm |
| [`class-diagram.puml`](uml/class-diagram.puml) | Class | Các lớp chính thuộc `common`, `server` (Controller/Service/Repository), `client` |
| [`erd.puml`](uml/erd.puml) | ERD | Toàn bộ 11 bảng trong `database/schema.sql` cùng khóa chính/khóa ngoại/chỉ mục |
| [`deployment.puml`](uml/deployment.puml) | Deployment | Mô hình triển khai TCP Server, JVM Quiz RMI tách biệt, MySQL 8.0 và các Client LAN |

---

## 5. Nhật ký Quyết định Kiến trúc & Lịch sử Sửa đổi (`History & Governance`)

| Thời điểm | Hạng mục | Quyết định & Lý do | Bằng chứng đối chiếu |
|---|---|---|---|
| Pha 1 | Tách `QuizRmiServerMain` khỏi `ServerMain` | Đáp ứng yêu cầu tách biệt tiến trình RMI quiz khỏi server chat; dùng chung HMAC-SHA256 & MySQL nhưng cô lập vòng đời và cổng (`9000` vs `1099/1100`). | [`ServerMain.java`](../server/src/main/java/com/collab/server/ServerMain.java), [`QuizRmiServerMain.java`](../server/src/main/java/com/collab/server/QuizRmiServerMain.java) |
| Pha 1 | Tự thiết kế framing nhị phân + JSON thay vì Object Serialization trên socket thường | Tránh rủi ro deserialization trên kênh chat/file; giới hạn kích thước khung nghiêm ngặt và dễ kiểm chứng. | [`TcpFrameCodec.java`](../common/src/main/java/com/collab/common/protocol/tcp/TcpFrameCodec.java) |
| Pha 4 | Chuẩn hóa WCAG AA & tách theme CSS sang `app.css` + `ThemeService` | Tách biệt styling khỏi controller, đảm bảo tương phản sáng/tối, hit target >=44px và focus ring không giật layout. | [`app.css`](../client/src/main/resources/css/app.css), [`ThemeService.java`](../client/src/main/java/com/collab/client/ui/util/ThemeService.java) |
| Pha 5 | Vá bộ lọc `RmiFilterFactory` & cứng hóa `SafeHttpFetcher`, RBAC Quiz, Session, Race File | Loại bỏ lỗi `CollSer`/DynamicProxy trên Java 17 RMI, chặn bypass `createSocket()` TLS không ghim IP, siết quyền tạo quiz (`TEACHER`/`ADMIN`), khóa race condition `pendingHostedPaths`. | [`docs/verification-report.md`](verification-report.md), [`docs/tdd/evidence-report.md`](tdd/evidence-report.md) |
