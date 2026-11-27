# Đặc tả Giao thức Truyền thông Đa tầng (`CollabSystem`)

Tài liệu này mô tả chính xác các giao thức truyền thông đang được cài đặt trong module `collab-common` (`com.collab.common.*`), `collab-server` và `collab-client`. Mọi tên hằng số, độ rộng bit, cổng mặc định và định dạng payload đều đối chiếu trực tiếp từ mã nguồn.

---

## 1. Tổng quan Phân tầng Giao thức

| Chức năng | Giao thức vận chuyển | Giao thức / Định dạng ứng dụng | Thành phần chính |
|---|---|---|---|
| Xác thực, Phòng, Chat, Báo hiệu P2P & Relay | **TCP** (`java.net.Socket` / `ServerSocket`) | Framing nhị phân `0x434C` + JSON UTF-8 (`PacketEnvelope`) | `TcpFrameCodec`, `TcpServer`, `TcpDispatcher`, `TcpClientAdapter` |
| Truyền tệp P2P lai (Direct Pull + Resume) | **TCP** (Peer-to-Peer trực tiếp, Server cấp IP/Port/Token) | Framing nhị phân `P2PFileFrameCodec` + `.part`/`.meta` + SHA-256 | `PeerDirectoryService`, `P2PFileServerAdapter`, `P2PFileClientAdapter`, `ResumableFileStorage` |
| Gọi thoại P2P (Audio 16kHz mono PCM) | **UDP** (`DatagramSocket`) | Gói nhị phân `0x4356` (`CV`), Sequence + Timestamp + `JitterBuffer` | `VoicePacketCodec`, `UdpMediaTransport`, `JitterBuffer`, `JavaxSoundAudioIO` |
| Chia sẻ màn hình P2P (JPEG fragmented) | **UDP** (`DatagramSocket`) | Gói nhị phân `0x4353` (`CS`), Chunk `<=1200B` + `CRC32` | `ScreenChunkCodec`, `UdpMediaTransport`, `ScreenFrameReassembler`, `RobotScreenCaptureSource` |
| Thuyết trình & Thông báo theo phòng | **UDP Multicast** (Lớp D `230.0.x.y`) | Gói nhị phân `0x434D` (`CM`) + `CRC32` + lọc `presenterId` | `MulticastPacketCodec`, `RoomMulticastMapper`, `MulticastRoomSession`, `MulticastNetworkSelector` |
| Xem trước liên kết Web | **HTTP / HTTPS** (`HttpURLConnection` / `HttpsURLConnection`) | `HEAD` kiểm tra `Content-Type` -> `GET` giới hạn dung lượng + chống SSRF | `SafeHttpFetcher`, `SsrfGuard`, `HtmlMetadataParser`, `LinkPreviewService` |
| Thi trắc nghiệm nhanh & Bảng điểm | **Java RMI** (JVM tách riêng `QuizRmiServerMain`) | Interface từ xa `CollabQuizService` + `ObjectInputFilter` + HMAC Token | `QuizRemoteService`, `RmiFilterFactory`, `QuizRemoteServiceImpl`, `QuizRmiClientAdapter` |

---

## 2. Giao thức Điều khiển & Chat TCP (`TcpFrameCodec`)

### 2.1 Cấu trúc Frame Nhị phân (Big-Endian)

Định nghĩa tại `common/.../protocol/tcp/TcpFrameCodec.java`:

```text
+------------------+---------------+--------------+-------------------------+-----------------------------------+
| Magic (2 bytes)  | Version (1B)  | Flags (1B)   | Length (4 bytes, int32) | Payload (Length bytes, UTF-8 JSON)|
| 0x434C ("CL")    | 0x01          | 0x00         | 1 .. 1,048,576 (1 MiB)  | PacketEnvelope JSON               |
+------------------+---------------+--------------+-------------------------+-----------------------------------+
```

- `TcpFrameCodec.MAGIC = 0x434C`
- `TcpFrameCodec.VERSION = 1`
- `TcpFrameCodec.MAX_FRAME_BYTES = 1_048_576` (1 MiB nghiêm ngặt ở cả đọc và ghi; vượt ngưỡng ném `ProtocolException`).
- Timeout & giới hạn kết nối tại `ClientConnectionHandler` / `TcpServer`:
  - `PRE_AUTH_TIMEOUT_MS = 15_000 ms` (chưa xác thực bị ngắt sớm).
  - `POST_AUTH_TIMEOUT_MS = 90_000 ms` (client duy trì bằng `HEARTBEAT_PING` / `HEARTBEAT_PONG`).
  - `MAX_CONNECTIONS = 256`, `MAX_CONNECTIONS_PER_IP = 32`.
  - Client `TcpClientAdapter` bật `CONNECT_TIMEOUT_MS = 5_000 ms`, `SO_TIMEOUT_MS = 95_000 ms`, heartbeat chu kỳ `25s`, `REQUEST_TIMEOUT_MS = 10_000 ms`.

### 2.2 `PacketEnvelope`

Định nghĩa tại `common/.../protocol/tcp/PacketEnvelope.java`:

| Trường | Kiểu | Mô tả |
|---|---|---|
| `version` | `int` | Phiên bản frame (`1`) |
| `type` | `MessageType` | Loại thông điệp trong enum `MessageType` |
| `requestId` | `String` | UUID chuỗi tương quan request–response; sự kiện push dùng chuỗi trống hoặc UUID mới |
| `timestampEpochMs` | `long` | Thời điểm tạo gói tin (epoch ms) |
| `sessionToken` | `String` | HMAC-SHA256 token (`base64url(payload).base64url(hmac)`) |
| `payloadJson` | `String` | Chuỗi JSON đã serialize của DTO tương ứng (mặc định `"{}"`) |

### 2.3 Danh mục đầy đủ `MessageType`

Định nghĩa tại `common/.../protocol/tcp/MessageType.java`:

- **Auth & Session**: `REGISTER_REQ`, `REGISTER_RES`, `LOGIN_REQ`, `LOGIN_RES`, `LOGOUT_REQ`, `LOGOUT_RES` (chú ý `LOGOUT_REQ` xóa trạng thái xác thực phiên và gỡ peer ngay).
- **Room Management**: `ROOM_CREATE_REQ`, `ROOM_CREATE_RES`, `ROOM_LIST_REQ`, `ROOM_LIST_RES`, `ROOM_JOIN_REQ`, `ROOM_JOIN_RES`, `ROOM_LEAVE_REQ`, `ROOM_LEAVE_RES`.
- **Chat & Presence**: `CHAT_SEND_REQ`, `CHAT_MESSAGE_EVENT`, `CHAT_HISTORY_REQ`, `CHAT_HISTORY_RES`, `PRESENCE_EVENT`.
- **Link Preview**: `LINK_PREVIEW_REQ`, `LINK_PREVIEW_EVENT`.
- **P2P Directory & File Transfer Signaling**: `PEER_REGISTER_REQ`, `PEER_REGISTER_RES`, `FILE_OFFER_REQ`, `FILE_OFFER_EVENT`, `FILE_CANCEL_REQ`, `FILE_CANCEL_EVENT`, `FILE_RELAY_CHUNK`.
- **P2P Media Call Signaling**: `MEDIA_INVITE_REQ`, `MEDIA_INVITE_EVENT`, `MEDIA_RESPONSE_REQ`, `MEDIA_RESPONSE_EVENT`, `MEDIA_END_REQ`, `MEDIA_END_EVENT`, `MEDIA_RELAY_PACKET`.
- **Multicast Presentation Signaling**: `MULTICAST_START_REQ`, `MULTICAST_START_EVENT`, `MULTICAST_STOP_REQ`, `MULTICAST_STOP_EVENT`.
- **Control & Errors**: `HEARTBEAT_PING`, `HEARTBEAT_PONG`, `ERROR`.

---

## 3. Truyền tệp P2P Lai (`P2PFileFrameCodec` & `.part` Resume)

### 3.1 Điều phối qua Server

1. Client đăng ký endpoint P2P qua `PEER_REGISTER_REQ` (`PeerRegisterRequest`: `p2pTcpPort`, `udpVoicePort`, `udpScreenPort`); Server kết hợp `socket.getInetAddress().getHostAddress()` của client.
2. Người gửi gửi `FILE_OFFER_REQ` kèm `roomId`, `targetUserId` (nullable), `fileName`, `fileSize` (`> 0` và `<= 512 MiB`), `sha256` (64 hex).
3. `PeerDirectoryService` sinh `transferId` (UUID), `transferToken` ngẫu nhiên bí mật, lưu DB (`file_transfers` trạng thái `PENDING`, `TOKEN_TTL = 5 phút` phía Server; phía Peer `P2PFileServerAdapter` giữ `HOST_TTL_SECONDS = 1800s`) và đẩy `FILE_OFFER_EVENT` chứa `senderIp`, `senderP2pTcpPort`, `transferToken`.

### 3.2 Kết nối trực tiếp P2P TCP (`P2PFileFrameCodec`)

Định nghĩa tại `common/.../protocol/tcp/P2PFileFrameCodec.java`:

```text
+---------------+--------------------+--------------------+--------------------------+
| OpCode (1B)   | Length (4B, int32) | Offset (8B, int64) | Payload (0..65,536 B)    |
+---------------+--------------------+--------------------+--------------------------+
```

| `P2PFileOp` | Mã (`byte`) | Hướng & Ý nghĩa |
|---|---|---|
| `PULL_REQ` | `1` | Receiver -> Sender: `offset` = vị trí tiếp tục tải (`.part` size); `payload` UTF-8 = `transferId + "\|" + transferToken` |
| `DATA` | `2` | Sender -> Receiver: `offset` = byte bắt đầu chunk; `payload` tối đa `32 KiB` khi gửi (`MAX_CHUNK_BYTES = 65_536`) |
| `EOF` | `3` | Sender -> Receiver: kết thúc luồng, `offset` = tổng bytes đã gửi |
| `CANCEL` | `4` | Receiver -> Sender: báo hủy/tạm dừng giữa chừng (Server kiểm tra `in.available() > 0`) |
| `ERROR` | `5` | Sender -> Receiver: thông báo lỗi (token sai / hết hạn / offset ngoài `[0, fileSize]`) |

### 3.3 Bảo đảm Toàn vẹn & Tiếp tục khi lỗi (`ResumableFileStorage`)

- Kiểm tra tên tệp qua `InputValidator.resolveSafeChildPath(downloadDir, fileName)` để chặn path traversal.
- Tệp tạm `<fileName>.part` đi kèm siêu dữ liệu `<fileName>.meta` (`transferId`, `sha256`, `fileSize`). Nếu khớp cả 3 trường khi tải lại, client gửi `PULL_REQ` với `offset = Files.size(partPath)`.
- Ràng buộc cứng: `ResumableFileStorage.MAX_FILE_SIZE_BYTES = 512 MiB`, `validateChunkBounds(fileSize, offset, len)` kiểm tra `offset + len <= fileSize`.
- Khi `EOF`: đóng `FileChannel` trước khi xác minh `Files.size == expectedSize` và `SHA-256`; chỉ khi khớp mới `Files.move(..., ATOMIC_MOVE / REPLACE_EXISTING)`. Nếu sai, xóa `.part`/`.meta` và báo `FileTransferException`.
- Khi NAT/Firewall chặn kết nối P2P trực tiếp, hệ thống hỗ trợ relay kiểm soát qua `FILE_RELAY_CHUNK` trên TCP Server (kiểm tra quyền sở hữu phòng & kích thước).

---

## 4. Gọi thoại & Chia sẻ màn hình P2P (UDP)

### 4.1 Gói thoại UDP (`VoicePacketCodec`)

Định nghĩa tại `common/.../protocol/udp/VoicePacketCodec.java` (`HEADER_BYTES = 20`, `MAX_PCM_BYTES = 1280`):

```text
 0                   1                   2                   3
 0 1 2 3 4 5 6 7 8 9 0 1 2 3 4 5 6 7 8 9 0 1 2 3 4 5 6 7 8 9 0 1
+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+
|         Magic = 0x4356 ("CV") |Ver(4b)|Flg(4b)|    Codec (8b) |
+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+
|                          Stream ID (32b)                      |
+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+
|                      Sequence Number (32b unsigned)           |
+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+
|                                                               |
+                        Timestamp (64b, microsec)              +
|                                                               |
+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+
|                  PCM Payload (0 .. 1280 bytes)                |
+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+-+
```

- `VERSION = 1`, flags: `FLAG_SILENCE = 0x01`, `FLAG_KEEPALIVE = 0x02`.
- Định dạng âm thanh `JavaxSoundAudioIO`: PCM 16 kHz, 16-bit, mono, 20 ms/frame (`FRAME_BYTES = 640`).
- `JitterBuffer`: sắp xếp lại gói đến lệch thứ tự theo `seqNum`, chèn frame 0 (PLC silence) khi mất gói và giới hạn hàng đợi.

### 4.2 Chia sẻ màn hình UDP (`ScreenChunkCodec`)

Định nghĩa tại `common/.../protocol/udp/ScreenChunkCodec.java` (`HEADER_BYTES = 24`, `MAX_FRAG_BYTES = 1200`, `TRAILER_BYTES = 4`, `MAX_TOTAL_FRAGS = 200`, tổng datagram `<= 1228 B < MTU`):

```text
+----------+-------+-------+----------+---------+---------+------------+-------------+-----------+----------+
| Magic 2B | Ver1B | Flg1B | Stream4B | Frame4B | FragIdx | TotalFrags | CaptureTs8B | Payload   | CRC32 4B |
| 0x4353   | 0x01  | 0/0x01| int32    | uint32  | 2B u16  | 2B u16     | int64 ms    | <= 1200 B | uint32   |
+----------+-------+-------+----------+---------+---------+------------+-------------+-----------+----------+
```

- `FLAG_END_OF_FRAME = 0x01`. `CRC32` tính trên toàn bộ `HEADER_BYTES + fragment`.
- `ScreenFrameReassembler`:
  - Khôi phục khung hình khi fragment đến không theo thứ tự.
  - Tự loại bỏ khung dở dang quá TTL (`250 ms` mặc định) hoặc tràn số slot chờ (`maxPendingFrames`) hoặc nhảy `frameId` bất thường (`+10_000` trong `<5s`).
  - Xác nhận JPEG header `0xFFD8` và trailer `0xFFD9` trước khi đẩy lên JavaFX `LatestFrameDispatcher`.
- `UdpMediaTransport`: lọc IP nguồn theo `expectedPeerAddress` đã thương lượng qua `MEDIA_INVITE_EVENT` / `MEDIA_RESPONSE_EVENT`, sử dụng pool 2 luồng cố định và reset sạch `JitterBuffer` + `ScreenFrameReassembler` khi `endMediaCall()`.

---

## 5. Thông báo & Thuyết trình theo Nhóm (UDP Multicast)

### 5.1 Ánh xạ Lớp D (`RoomMulticastMapper`)

Định nghĩa tại `common/.../protocol/udp/RoomMulticastMapper.java`:

- `multicastIpForRoom(roomId)`: `index = roomId - 1`, `host = (index % 254) + 1`, `block = (index / 254) % 250` -> `230.0.<block>.<host>` (tránh `.0` và `.255`, ví dụ Room 1 -> `230.0.0.1`, Room 2 -> `230.0.0.2`).
- `multicastPortForRoom(roomId)`: `5500 + (roomId % 1000)` (ví dụ Room 1 -> `5501`).

### 5.2 Gói Multicast (`MulticastPacketCodec`)

Định nghĩa tại `common/.../protocol/udp/MulticastPacketCodec.java` (`MAGIC = 0x434D "CM"`, `HEADER_BYTES = 24`, `TRAILER_BYTES = 4`, `MAX_PAYLOAD_BYTES = 1200`, `MAX_TOTAL_FRAGS = 200`):

```text
+----------+-------+--------+--------+------------+--------------+---------+------------+-----------+-----------+----------+
| Magic 2B | Ver1B | Type1B | Room4B | Presenter4B| MsgOrSlide4B | FragIdx | TotalFrags | DeclLen4B | Payload   | CRC32 4B |
| 0x434D   | 0x01  | 1 .. 5 | int32  | int32      | int32        | 2B u16  | 2B u16     | int32     | <= 1200 B | uint32   |
+----------+-------+--------+--------+------------+--------------+---------+------------+-----------+-----------+----------+
```

- `MulticastType`: `ANNOUNCE (1)`, `SLIDE_META (2)`, `SLIDE_FRAG (3)`, `HEARTBEAT (4)`, `END (5)`.
- `MulticastRoomSession`: ghép nối thông điệp theo khóa kết hợp `presenterId:msgOrSlideId` để tránh va chạm giữa các presenter, chống lặp thông báo (`dedup`), chặn spoofing bằng `expectedPresenterId`, giới hạn slot ảnh slide chờ (`MAX_PENDING_SLIDES = 4`, `SLIDE_TTL_MS = 2500 ms`), và cắt chuỗi UTF-8 an toàn theo ranh giới ký tự trước khi đóng gói `ANNOUNCE`.

---

## 6. Xem trước Liên kết An toàn (HTTP/HTTPS)

Định nghĩa tại `common/.../http/SafeHttpFetcher.java` và `SsrfGuard.java`:

1. Chỉ chấp nhận `http` / `https` trên cổng `80` / `443`, cấm `userinfo` (`user:pass@host`).
2. `SsrfGuard.validateAndResolve(uri)` phân giải toàn bộ bản ghi DNS và chặn dứt khoát loopback (`127.0.0.0/8`, `::1`), private RFC1918, CGNAT (`100.64.0.0/10`), link-local (`169.254.0.0/16` metadata cloud, `fe80::/10`), ULA (`fc00::/7`), multicast, unspecified (`0.0.0.0`, `::`), và IPv4-mapped IPv6.
3. Gắn kết nối trực tiếp tới IP đã ghim qua `Proxy.NO_PROXY`, gán `Host` header gốc trên HTTP (bọc `[...]` cho IPv6) và `PinnedAddressSslSocketFactory` (cả 0-arg `createSocket()` và kiểm tra peer IP sau kết nối) trên HTTPS để chặn DNS Rebinding.
4. Thực hiện `HEAD` trước (`instanceFollowRedirects = false`) để kiểm tra redirect tối đa `MAX_REDIRECTS = 3` (re-validate từng hop) và lọc `Content-Type` (`text/html`, `application/xhtml+xml`, hoặc `image/*` cho `og:image`).
5. Thực hiện `GET` giới hạn luồng đọc (`DEFAULT_MAX_HTML_BYTES = 524_288`, `DEFAULT_MAX_IMAGE_BYTES = 131_072`), timeout kết nối/đọc (`3000 ms` / `5000 ms`) và hạn chót tổng (`deadlineNanos`). Cache kết quả vào MySQL `link_previews`.

---

## 7. Thi trắc nghiệm Phân tán (Java RMI)

- **Endpoint tách biệt**: `QuizRmiServerMain` khởi tạo JVM và `Registry` riêng biệt, bind tên `QuizRemoteService.BINDING_NAME = "CollabQuizService"` trên `RMI_REGISTRY_PORT = 1099`, xuất object trên `RMI_OBJECT_PORT = 1100`.
- **Xác thực & Phân quyền không trạng thái**: Mỗi lời gọi `QuizRemoteService` truyền `sessionToken` HMAC-SHA256. `QuizService` xác minh chữ ký/TTL:
  - `createQuiz`: bắt buộc role `TEACHER` hoặc `ADMIN`, kiểm tra độ dài tiêu đề/câu hỏi/phương án và thành viên phòng nếu có `roomId`.
  - `startQuizAttempt`: trả về `QuizDetailDto` đã loại bỏ `correctIndex`, ghi thời điểm bắt đầu phía server (`activeAttemptStarts`).
  - `submitAnswers`: kiểm tra tính hợp lệ thời gian làm bài (`Math.max(serverElapsedMs, clientDurationMs) <= durationSec * 1000 + 30_000`), chống nộp trùng (`hasUserSubmitted` + `UNIQUE(quiz_id, user_id)`), chấm điểm server-side và lưu nguyên tử vào `quiz_submissions` + `quiz_answers`.
- **Bảo mật giải tuần tự (`RmiFilterFactory`)**: Cài đặt `ObjectInputFilter` allowlist (`maxdepth=10;maxrefs=2000;maxbytes=262144;maxarray=500;...;!*`), cho phép `Proxy` động chỉ khi interface là `QuizRemoteService` hoặc `java.rmi.Remote`, chặn toàn bộ lớp gadget ngoài danh sách và xóa stack trace server trên `RemoteException`.
