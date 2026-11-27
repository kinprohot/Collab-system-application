# CollabSystem — Hệ thống Cộng tác & Truyền thông Đa phương tiện Phân tán

Ứng dụng lớp học / phòng họp trực tuyến thu gọn xây dựng trên **Java SE 17+**, kiến trúc **Client–Server 3 lớp** kết hợp **Hybrid P2P** và sử dụng đồng thời **TCP, Direct P2P TCP, UDP, UDP Multicast, HTTP/HTTPS và Java RMI**.

---

## Tài liệu Dự án (`docs/`)

| Tài liệu | Nội dung chính |
|---|---|
| [`docs/design-report.md`](docs/design-report.md) | Báo cáo phân tích thiết kế hệ thống, kiến trúc bảo mật, lịch sử ADR & vai trò quản trị tài liệu |
| [`docs/architecture-codemap.md`](docs/architecture-codemap.md) | Bản đồ mã nguồn theo 3 module `common`, `server`, `client` (`com.collab.*`) |
| [`docs/protocol.md`](docs/protocol.md) | Đặc tả chi tiết từng tầng giao thức (headers, bit/byte layout, opcode, hằng số giới hạn) |
| [`docs/verification-report.md`](docs/verification-report.md) | Kết quả kiểm thử tự động, độ phủ JaCoCo >= 80%, kết quả review & giới hạn kiểm chứng |
| [`docs/quality-report.md`](docs/quality-report.md) | Báo cáo tĩnh SpotBugs + FindSecBugs, Checkstyle, PMD và OWASP Dependency-Check (`-Pquality`) |
| [`docs/manual-test-checklist.md`](docs/manual-test-checklist.md) | Danh sách kiểm thử thủ công từng bước cho 2–3 máy thực tế |
| [`docs/troubleshooting.md`](docs/troubleshooting.md) | Hướng dẫn xử lý lỗi mạng thường gặp (Firewall, AP isolation, Multicast, RMI, MySQL) |
| [`docs/tdd/evidence-report.md`](docs/tdd/evidence-report.md) | Nhật ký quy trình TDD và các lỗi thực tế đã phát hiện, tái lập và khắc phục |
| [`docs/uml/`](docs/uml/) | Bộ 10 sơ đồ PlantUML chuẩn đối chiếu mã nguồn (`use-case`, `activity`, `sequence`, `class`, `erd`, `deployment`) |

---

## 1. Yêu cầu Môi trường (Prerequisites)

- **Java Development Kit**: JDK 17+ (`pom.xml` ép release `17` qua `maven-enforcer-plugin`)
- **Apache Maven**: 3.8.6+ (khuyên dùng 3.9+)
- **MySQL**: MySQL Server 8.0+ (cho máy chạy `ServerMain` và `QuizRmiServerMain`)
- **Mạng**: Cho phép mở cổng TCP (`9000`, `1099`, `1100`, cổng P2P ephemeral) và UDP (Voice/Screen ephemeral + Multicast `230.0.0.x:550x`) trên firewall nội bộ khi demo nhiều máy.

---

## 2. Cấu hình & Khởi tạo Cơ sở dữ liệu

### Bước 2.1: Khởi tạo Schema và Dữ liệu Mẫu MySQL

```bash
mysql -u root -p < database/schema.sql
mysql -u root -p < database/seed.sql
```

Dữ liệu mẫu trong [`database/seed.sql`](database/seed.sql) tạo sẵn:
- **3 tài khoản demo** (mật khẩu chung: `DemoPass123!`, băm bằng BCrypt cost 12):
  - `teacher1` — role `TEACHER` (có quyền tạo đề thi quiz mới)
  - `alice` — role `MEMBER`
  - `bob` — role `MEMBER`
- **3 phòng học mặc định**:
  - `General Lobby` (`230.0.0.1:5501`)
  - `Network Engineering` (`230.0.0.2:5502`)
  - `Project Lab` (`230.0.0.3:5503`)
- **2 bài kiểm tra nhanh** (tổng 10 câu hỏi trắc nghiệm mạng).

### Bước 2.2: Tạo tệp `.env` từ `.env.example`

```powershell
Copy-Item .env.example .env
```

Chỉnh các giá trị bắt buộc trong `.env` (không commit `.env` lên Git):
- `TOKEN_HMAC_SECRET`: chuỗi bí mật ngẫu nhiên tối thiểu **32 ký tự** (phải giống nhau giữa `ServerMain` và `QuizRmiServerMain`).
- `DB_URL`, `DB_USER`, `DB_PASSWORD`: thông tin kết nối tới `collab_db`.
- `SERVER_HOST` / `RMI_HOST`: trên `localhost` giữ `127.0.0.1`; khi demo nhiều máy LAN hãy điền địa chỉ IP LAN của máy chạy server (ví dụ `192.168.1.10`).
- `MULTICAST_INTERFACE`: dùng `loopback` khi test 1 máy, `auto` hoặc IP/tên card mạng cụ thể (ví dụ `192.168.1.20`) khi demo đa máy có nhiều card mạng (Wi-Fi, VPN, Docker).
- `MULTICAST_TTL`: bước nhảy TTL (`1..255`, mặc định `1` = chỉ trong mạng LAN nội bộ).

### Bước 2.3: Kiểm thử tích hợp với MySQL 8.0 thật (`@Tag("mysql-it")`)

Nhóm test `@Tag("mysql-it")` trong `RealMySqlRepositoriesIT` bị loại trừ khỏi `mvn verify` mặc định để có thể build offline không cần DB sống. Để chạy trên Docker MySQL 8.0 (nạp sẵn `database/schema.sql` và `database/seed.sql`):

```powershell
# Windows PowerShell (tự bật Docker container, chờ healthy, chạy -Pmysql-it, tắt container)
.\scripts\run-mysql-it.ps1
```

```bash
# Linux / macOS
bash scripts/run-mysql-it.sh

# Hoặc chạy trực tiếp vào một MySQL 8.0 đã có sẵn
mvn -B verify -Pmysql-it -DDB_URL="jdbc:mysql://127.0.0.1:3306/collab_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC" -DDB_USER="collab_user" -DDB_PASSWORD="<password>"
```

---

## 3. Biên dịch & Chạy Kiểm thử Tự động

```bash
mvn -B clean verify
```

Lệnh trên biên dịch cả 3 module (`common`, `server`, `client`), chạy toàn bộ unit test (Surefire) + integration loopback test (Failsafe) và kiểm tra ngưỡng JaCoCo `>= 80%` dòng mã nguồn (nhóm `mysql-it` và `ui` được loại trừ mặc định trong `pom.xml`).

### Kiểm tra chất lượng & bảo mật Java (`-Pquality`)

> **Lưu ý về ECC v2.2.3**: Các lệnh `/security-scan` (AgentShield) và `/quality-gate` của ECC mặc định hướng vào hệ sinh thái JS/TS và **không quét được bytecode Java hay dependency Maven**. Để thay thế tương đương cho dự án Java này, hãy dùng Maven profile `quality` cùng bộ công cụ chuẩn Java:

```bash
mvn -B verify -Pquality
```

Profile `quality` kích hoạt:
- **JaCoCo (`0.8.12`)**: đo độ phủ và ép ngưỡng tối thiểu `80%` line coverage.
- **SpotBugs (`4.8.3.1`) + FindSecBugs (`1.13.0`)**: phát hiện lỗi concurrency/resource leak và lỗ hổng bảo mật Java (SQLi, Path Traversal, Weak Crypto, SSRF, Deserialization).
- **Checkstyle (`10.18.2`) & PMD (`3.23.0`)**: kiểm tra chuẩn code Java và phát hiện code smell.
- **OWASP Dependency-Check (`10.0.3`)**: quét CVE của toàn bộ thư viện Maven/JAR (ngưỡng fail CVSS >= 7.0; có thể truyền `-DnvdApiKey=<key>` để cập nhật NVD nhanh hơn).

Xem chi tiết kết quả và hướng dẫn xử lý trong [`docs/quality-report.md`](docs/quality-report.md), [`docs/manual-test-checklist.md`](docs/manual-test-checklist.md), và [`docs/troubleshooting.md`](docs/troubleshooting.md).

---

## 4. Khởi động Hệ thống (`scripts/`)

### Trên Windows (PowerShell — khuyến nghị mở 3 cửa sổ riêng biệt)

1. **Khởi động TCP Chat & Signaling Server**:
   ```powershell
   .\scripts\start-chat-server.ps1
   ```
2. **Khởi động Java RMI Quiz Server (tiến trình JVM độc lập)**:
   ```powershell
   .\scripts\start-quiz-rmi.ps1
   ```
3. **Khởi động Client JavaFX** (có thể mở nhiều cửa sổ/nhiều máy):
   ```powershell
   .\scripts\start-client.ps1
   ```

### Trên Linux / macOS (`bash`)

```bash
./scripts/run.sh chat-server
./scripts/run.sh quiz-rmi
./scripts/run.sh client
```

---

## 5. Kịch bản Demo 2–3 Máy (Hoặc Đa cửa sổ Localhost)

1. **Chuẩn bị Máy A (Server + Client 1 - Giáo viên)**:
   - Chạy MySQL, nạp `schema.sql` + `seed.sql`, cấu hình `.env` với `SERVER_BIND_HOST=0.0.0.0`, `SERVER_HOST=<IP_May_A>`, `RMI_HOST=<IP_May_A>`.
   - Mở `start-chat-server.ps1` (TCP `:9000`) và `start-quiz-rmi.ps1` (RMI Registry `:1099`, Object `:1100`).
   - Chạy `start-client.ps1`, đăng nhập `teacher1` / `DemoPass123!`, vào phòng **Network Engineering** (`230.0.0.2:5502`).
2. **Chuẩn bị Máy B (`alice`) & Máy C (`bob`)**:
   - Cấu hình `.env` trỏ `SERVER_HOST=<IP_May_A>`, `RMI_HOST=<IP_May_A>`, `MULTICAST_INTERFACE=<IP_LAN_hoac_auto>`.
   - Mở client, đăng nhập `alice` và `bob` (mật khẩu `DemoPass123!`), nhấn Enter hoặc nhấp đúp để vào phòng **Network Engineering**.
3. **Thử nghiệm 6 nhóm chức năng đa giao thức**:
   - **Chat TCP & Presence**: Nhắn tin giữa `teacher1`, `alice`, `bob`; kiểm tra danh sách Online cập nhật và nút **Load Older History** sau khi đăng nhập lại.
   - **Link Preview HTTP (Chống SSRF)**: Gửi một URL hợp lệ dạng `https://example.com` -> hiển thị preview card; thử `http://127.0.0.1` hoặc `http://169.254.169.254` -> hệ thống chặn an toàn ở tầng `SsrfGuard`.
   - **Truyền tệp P2P Hybrid (TCP + `.part` + SHA-256)**: `alice` chọn tệp gửi cho `bob` -> `bob` nhấn tải (tệp chạy P2P trực tiếp không qua server), bấm Pause giữa chừng để kiểm tra tệp `.part` trên đĩa, sau đó Resume để hoàn tất và kiểm tra trạng thái `VERIFIED`.
   - **Thuyết trình UDP Multicast**: `teacher1` bấm **Start Presentation**, gửi Announcement & chọn ảnh slide PNG/JPG `<= 200 KB` -> cả `alice` và `bob` nhận đồng thời qua nhóm lớp D `230.0.0.2:5502`.
   - **Gọi thoại & Chia sẻ màn hình P2P UDP**: `alice` chọn `bob` (hoặc gọi trong phòng), bấm **Voice Call** / **Screen Share** -> `bob` nhận banner cuộc gọi đến và nhấn **Accept** để kiểm tra luồng audio PCM + màn hình JPEG qua UDP.
   - **Thi trắc nghiệm Java RMI**: Mở tab **Quick Quiz**: `teacher1` tạo thêm quiz mới (nếu thử bằng tài khoản `alice`/`bob` role `MEMBER` sẽ bị chặn `FORBIDDEN`), sau đó `alice` và `bob` làm bài, nộp bài để hệ thống chấm tự động và cập nhật bảng điểm (`Leaderboard`).
