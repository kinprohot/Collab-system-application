# Báo cáo Quy trình TDD & Bằng chứng Khắc phục Lỗi (`CollabSystem`)

Tài liệu này ghi nhận cách triển khai theo TDD (`Red -> Green -> Refactor`) và các lỗi thực tế đã phát hiện, tái lập bằng bài test và khắc phục xuyên suốt quá trình xây dựng hệ thống.

---

## 1. Quy trình TDD Áp dụng cho Từng Phân hệ

Mỗi service và adapter mạng đều được phát triển kèm bộ kiểm thử đơn vị/vòng lặp (`JUnit 5` + `Mockito` + `AssertJ`) chạy tự động qua `mvn -B clean verify` và đo ngưỡng bao phủ dòng `>= 80%` bằng `JaCoCo`:

| Phân hệ | Bài test cốt lõi (Unit & Loopback Integration) | Hành vi được khóa chặt bằng assertion |
|---|---|---|
| Mật mã & Cấu hình (`common`) | `AppConfigLoaderTest`, `HmacTokenServiceTest`, `Sha256UtilTest`, `InputValidatorTest` | Tải `.env`/properties không ghi cứng bí mật; ký/xác minh/hết hạn HMAC-SHA256; chặn path traversal |
| Giao thức nhị phân (`common`) | `TcpFrameCodecTest`, `P2PFileFrameCodecTest`, `UdpPacketCodecsTest` | Magic bytes, giới hạn frame/fragment, CRC32 mismatch, offset âm |
| HTTP Link Preview & SSRF (`common`, `server`) | `SsrfGuardTest`, `HtmlMetadataParserTest`, `SafeHttpFetcherTest`, `LinkPreviewAndConfigTest` | Chặn `127.0.0.1`, `169.254.169.254`, private CIDR, redirect nội bộ, `Content-Type` không phải HTML, quá giới hạn byte, timeout, TLS peer IP deviation |
| Bộ lọc RMI (`common`, `server`) | `RmiFilterFactoryTest`, `QuizRmiLoopbackIT` | Allowlist DTO quiz, JDK `CollSer`/`List12`/`ListN`, dynamic `Proxy` giới hạn interface `QuizRemoteService`/`Remote`, chặn gadget `HashMap`/`PriorityQueue` |
| Nghiệp vụ Server & JDBC (`server`) | `PasswordServiceTest`, `LoginRateLimiterTest`, `AuthRoomChatServicesTest`, `PeerDirectoryServiceTest`, `QuizServiceTest`, `JdbcRepositoriesUnitTest` | BCrypt hash, brute-force limiter, CRUD phòng + phân trang cursor, ghép cặp P2P, phân quyền `TEACHER`/`MEMBER` trên Quiz, truy vấn JDBC `PreparedStatement` qua Mockito |
| Mạng Server & Soak IT (`server`) | `TcpDispatchAndSignalingTest`, `TcpChatAndSignalingLoopbackIT`, `QuizRmiLoopbackIT`, `MultiClientSoakIT` | Dispatcher auth/logout/heartbeat, signaling P2P & multicast, đa client tải cao đồng thời qua loopback |
| Adapter Client (`client`) | `P2PFileTransferLoopbackTest`, `JitterBufferAndScreenReassemblerTest`, `UdpMediaTransportLoopbackTest`, `MulticastRoomSessionLoopbackTest`, `CollabClientEngineLoopbackTest`, `LoginAndWorkspaceViewModelTest`, `MulticastAndUiUtilsTest` | Hủy/tải tiếp `.part` + verify SHA-256, `JitterBuffer` reordering + silence PLC, `ScreenFrameReassembler` ghép JPEG + lọc frame lỗi, lọc `expectedPresenterId`, vòng đời `CollabClientEngine` |

---

## 2. Nhật ký Lỗi Thực tế Đã Phát hiện & Khắc phục (Red -> Green)

### 2.1 Lỗi Giải tuần tự Java RMI trên JDK 17+ (`RmiFilterFactory`)
- **Hiện tượng**: Lời gọi RMI qua `LocateRegistry` / `UnicastRemoteObject` bị reject khi truyền `List` bất biến của JDK (`ImmutableCollections`) và dynamic proxy stub, đồng thời chuỗi mẫu cũ có ký tự dư `;` trong phần mảng.
- **Khắc phục**: Sửa pattern trong `RmiFilterFactory.java` (loại `;` thừa, bổ sung `java.lang.StackTraceElement`, `java.util.CollSer;java.util.ImmutableCollections$List12;java.util.ImmutableCollections$ListN`, nâng giới hạn `maxrefs=2000;maxbytes=262144`) và lọc nghiêm `Proxy.isProxyClass` chỉ cho phép nếu mọi interface là `QuizRemoteService` hoặc `java.rmi.Remote`.
- **Kiểm chứng**: `RmiFilterFactoryTest` + `QuizRmiLoopbackIT` đạt xanh 100%.

### 2.2 Khắc phục Lỗ hổng & Concurrency từ Pha 5 Review (`security-reviewer`, `java-reviewer`)
1. **TLS DNS Pinning Fallback (`SafeHttpFetcher.PinnedAddressSslSocketFactory`)**: Bổ sung override `createSocket()` 0 tham số trả về socket kết nối qua `Proxy.NO_PROXY` trực tiếp tới `pinnedAddress` và kiểm tra peer IP trong `createSocket(Socket, ...)`; thêm test `fetch_enforcesTimeoutAndTlsSocketPinning` xác minh.
2. **Phân quyền & Thời gian Quiz (`QuizService`, `QuizRmiServerMain`)**: Chặn tài khoản role `MEMBER` gọi `createQuiz` (`FORBIDDEN`), kiểm tra thành viên phòng qua `RoomRepository`, lưu mốc bắt đầu `activeAttemptStarts` phía server và cưỡng chế `durationSec + 30s`; xác minh qua `QuizServiceTest` & `TcpDispatchAndSignalingTest`.
3. **Thu hồi phiên sau `LOGOUT_REQ` & Quyền Signaling (`TcpDispatcher`, `PeerSignalingController`, `PeerDirectoryService`)**: `handleSessionLogout` xóa auth phiên + gỡ peer; kiểm tra quyền phòng/chủ sở hữu trên `FILE_CANCEL_REQ`, `FILE_RELAY_CHUNK`, `MEDIA_END_REQ`; xác minh qua `TcpDispatchAndSignalingTest`.
4. **An toàn P2P & Multicast Client (`ResumableFileStorage`, `UdpMediaTransport`, `MulticastRoomSession`, `WorkspaceController`)**: Thêm `MAX_FILE_SIZE_BYTES = 512 MiB` và `validateChunkBounds`; kiểm tra IP nguồn UDP Media; lọc `expectedPresenterId` và gộp khóa `presenterId:msgOrSlideId` trên Multicast; sửa race condition `pendingHostedPaths` (`ConcurrentHashMap` + tính SHA-256 trước `engine.offerFile`), rời phòng cũ và xóa thông báo phòng trước khi chuyển phòng trong `WorkspaceController`.
5. **Khắc phục script khởi động (`scripts/start-client.ps1`, `scripts/run.sh`)**: Chạy `mvn -B -pl common install -DskipTests` trước `javafx:run` để client luôn phân giải được `collab-common` trong môi trường mới.

---

## 3. Kết quả Tổng hợp Sau Lần Chỉnh sửa Cuối

Toàn bộ kết quả kiểm thử sau lần chỉnh sửa cuối cùng (`mvn -B clean verify`):
- **Tổng bài test tự động đã chạy**: **91** bài test (55 `common` + 19 `server` unit + 3 `server` Failsafe IT + 14 `client` unit/loopback) — **91/91 PASS** (0 fail, 0 error, 0 skipped trong nhóm chạy; lưu ý nhóm `@Tag("mysql-it")` và `@Tag("ui")` được loại trừ qua `<excludedGroups>mysql-it,ui</excludedGroups>`).
- **JaCoCo Line Coverage (sau bộ lọc POM)** vượt ngưỡng tối thiểu 80% trên cả 3 module: `common` **80.79%**, `server` **86.89%**, `client` **80.72%**.
