# Manual Test Checklist — CollabSystem

> **How to use**: Run each scenario on 2–3 machines (or multiple JVM instances on the same machine via
> `scripts\start-chat-server.ps1`, `scripts\start-quiz-rmi.ps1`, and 2× `scripts\start-client.ps1`).  
> Tick **P** (Pass) or **F** (Fail) in the last column. Record observations in the Notes column.

---

## Preconditions (complete ONCE before starting)

| # | Action | Expected | P/F | Notes |
|---|--------|----------|-----|-------|
| P-1 | Copy `.env.example` → `.env`, configure secrets/DB values | `.env` exists with ≥32-char `TOKEN_HMAC_SECRET` and real `DB_*` values | ☐ | |
| P-2 | Initialize MySQL 8.0 (`docker compose up -d` or `mysql < database/schema.sql` + `seed.sql`) | `collab_db` tables and seed accounts (`teacher1`, `alice`, `bob`) exist | ☐ | |
| P-3 | Start Chat server: `.\scripts\start-chat-server.ps1` | Console logs `TCP server listening on 0.0.0.0:9000` | ☐ | |
| P-4 | Start RMI Quiz server: `.\scripts\start-quiz-rmi.ps1` | Separate JVM binds `CollabQuizService` on `:1099` / `:1100` | ☐ | |
| P-5 | Launch Client A: `.\scripts\start-client.ps1` | Login screen opens cleanly without MissingRuntime/CSS errors | ☐ | |
| P-6 | Launch Client B (2nd machine or 2nd terminal) | Login screen opens cleanly | ☐ | |

---

## 1. Register & Login

| # | Steps | Expected | P/F | Notes |
|---|-------|----------|-----|-------|
| 1-1 | Click **Register**, enter username (`[a-zA-Z0-9._-]{3,32}`), display name, password (≥ 8 chars) | Account registered; session enters main Workspace | ☐ | |
| 1-2 | Register with an already-existing username (`alice`) | Server rejects with `CONFLICT` ("Username already exists") | ☐ | |
| 1-3 | Attempt login or register with password < 8 chars / blank username | Validation error message displayed | ☐ | |
| 1-4 | Login with seeded account (`teacher1` / `DemoPass123!`) | Login succeeds; workspace shows seeded rooms (`General Lobby`, etc.) | ☐ | |
| 1-5 | Login with wrong password 6+ times | Initially `INVALID_CREDENTIALS`, then `LoginRateLimiter` rejects rapid retries | ☐ | |
| 1-6 | Logout → re-login | Returns to Login screen; re-login enters Workspace cleanly | ☐ | |

---

## 2. Room Management

| # | Steps | Expected | P/F | Notes |
|---|-------|----------|-----|-------|
| 2-1 | Client A clicks **Create Room** and enters a unique room name | Room appears in room list with assigned `230.0.x.y:550x` multicast info | ☐ | |
| 2-2 | Client B refreshes room list and joins the room | Both clients appear in the Online Members list | ☐ | |
| 2-3 | Client A creates a room with a duplicate name | Server returns `CONFLICT` ("Room name already exists") | ☐ | |
| 2-4 | Client A leaves room | A disappears from B's Online Members list | ☐ | |
| 2-5 | Kill Client A window abruptly (Task Manager / terminal Ctrl+C) | TCP EOF closes session immediately, or `READ_TIMEOUT_MS` (`90 s`) cleans up stalled socket | ☐ | |

---

## 3. Chat & Link Preview

| # | Steps | Expected | P/F | Notes |
|---|-------|----------|-----|-------|
| 3-1 | A sends plain text message | B receives message in real time with sender display name & timestamp | ☐ | |
| 3-2 | B sends reply | A receives reply in real time | ☐ | |
| 3-3 | A logs out, logs back in, joins room, clicks **Load Older History** | Persisted MySQL messages loaded chronologically via cursor pagination | ☐ | |
| 3-4 | A sends message containing a public URL (`https://example.com`) | Async `HEAD -> GET` preview card renders title, description, optional thumbnail | ☐ | |
| 3-5 | A sends URL pointing to oversized HTML (> 512 KiB) or non-HTML binary (`image/png` as page URL) | Server logs/skips preview safely; no client crash | ☐ | |
| 3-6 | A sends internal/SSRF URL (`http://127.0.0.1:9000` or `http://169.254.169.254/latest`) | Blocked by `SsrfGuard` (`SsrfBlockedException`); no preview generated | ☐ | |
| 3-7 | A sends message exceeding `MAX_CHAT_LENGTH` (4 000 chars) | Rejected cleanly with `VALIDATION_ERROR` | ☐ | |

---

## 4. P2P File Transfer

| # | Steps | Expected | P/F | Notes |
|---|-------|----------|-----|-------|
| 4-1 | A selects a file (≤ 512 MiB) and offers it to B | B receives `FILE_OFFER_EVENT` showing filename, size, and SHA-256 | ☐ | |
| 4-2 | B clicks **Accept / Download** | Direct P2P TCP transfer connects to A's `p2pTcpPort`; `.part` file grows under `DOWNLOAD_DIR` | ☐ | |
| 4-3 | Transfer finishes | `.part` renamed atomically to final file; SHA-256 verified (`VERIFIED` status) and matches `Get-FileHash <file> -Algorithm SHA256` | ☐ | |
| 4-4 | B pauses/cancels transfer mid-way, then resumes from `.part` / `.meta` | Resume continues from persisted chunk offset rather than byte 0 | ☐ | |
| 4-5 | A clicks **Cancel** while transfer is active | `FILE_CANCEL_EVENT` notifies B and aborts transfer cleanly | ☐ | |
| 4-6 | A offers a file > 512 MiB | Rejected by `PeerDirectoryService` with `ValidationException` | ☐ | |
| 4-7 | A attempts filename with path traversal (`../../evil.txt`) | Sanitized by `InputValidator.sanitizeFileName` & confined inside `DOWNLOAD_DIR` | ☐ | |

---

## 5. Voice Call (P2P UDP)

| # | Steps | Expected | P/F | Notes |
|---|-------|----------|-----|-------|
| 5-1 | A invites B to Voice Call | B receives incoming call alert (`MEDIA_INVITE_EVENT`) | ☐ | |
| 5-2 | B clicks **Accept** | Both peers exchange UDP PCM frames directly (`16 kHz / 16-bit / mono`, 640-byte frames) | ☐ | |
| 5-3 | A toggles **Mute** | Outgoing voice transmission pauses while remote audio playback continues | ☐ | |
| 5-4 | A or B clicks **End Call** | `MEDIA_END_EVENT` broadcast; mic/speaker lines and UDP capture loops stop cleanly | ☐ | |
| 5-5 | B clicks **Decline** | `MEDIA_RESPONSE_EVENT` (`accepted=false`) notifies A; no audio threads left running | ☐ | |

---

## 6. Screen Share (P2P UDP)

| # | Steps | Expected | P/F | Notes |
|---|-------|----------|-----|-------|
| 6-1 | A initiates call / session with Screen Share enabled and B accepts | A captures screen via `java.awt.Robot` (JPEG quality `0.55f`, ≤ `200 × 1150` B ≈ 225 KiB) | ☐ | |
| 6-2 | Move windows / scroll text on A's desktop | B's screen panel refreshes continuously (~150 ms capture interval) | ☐ | |
| 6-3 | Simulate brief packet loss | Corrupted/incomplete fragmented frames are skipped by `ScreenFrameReassembler`; next clean frame renders | ☐ | |
| 6-4 | A stops screen share / ends call | Panel stops updating and call state returns to idle | ☐ | |

---

## 7. UDP Multicast Presentation

| # | Steps | Expected | P/F | Notes |
|---|-------|----------|-----|-------|
| 7-1 | `teacher1` clicks **Start Presentation** in Room 2 | Server broadcasts `MULTICAST_START_EVENT` with `230.0.0.2:5502`; A, B, C join multicast group | ☐ | |
| 7-2 | Second user in same room clicks **Start Presentation** while `teacher1` is presenting | Server rejects with `CONFLICT` ("Another presenter ... is already broadcasting") | ☐ | |
| 7-3 | Presenter sends text announcement | All room members receive announcement once (retransmitted packet deduplicated) | ☐ | |
| 7-4 | Presenter sends PNG/JPG slide (≤ `200 × 1150` B ≈ 225 KiB) | Slide is fragmented into 1150 B chunks and reassembled identically on all listeners | ☐ | |
| 7-5 | Presenter clicks **Stop Presentation** | `MULTICAST_STOP_EVENT` ends broadcast cleanly; listeners stop session cleanly on room leave | ☐ | |

---

## 8. Java RMI Quick Quiz (Separate JVM)

| # | Steps | Expected | P/F | Notes |
|---|-------|----------|-----|-------|
| 8-1 | Login as `teacher1` (`TEACHER`), open **Quick Quiz**, click **Create Quiz** | Quiz + questions saved to MySQL via `QuizRmiServerMain` (`:1099`) | ☐ | |
| 8-2 | Login as `alice` (`MEMBER`) and attempt to create quiz | Blocked by server RBAC (`AuthException` / `FORBIDDEN`: "Only teachers can create quizzes") | ☐ | |
| 8-3 | `alice` and `bob` open quiz and start attempt | `QuestionDto` strips `correctIndex` before leaving RMI server | ☐ | |
| 8-4 | Both submit answers | Server grades answers atomically; scores persisted in MySQL `quiz_submissions` | ☐ | |
| 8-5 | View **Leaderboard** | Ranked by `score DESC, duration_ms ASC` | ☐ | |
| 8-6 | `alice` attempts to submit the same quiz a second time | Rejected with `CONFLICT` ("You have already submitted this quiz") | ☐ | |
| 8-7 | Stop `QuizRmiServerMain` JVM while Chat Server stays up | Quiz tab reports RMI error cleanly while TCP chat & P2P transfers remain operational | ☐ | |

---

## 9. Stability & Recovery

| # | Steps | Expected | P/F | Notes |
|---|-------|----------|-----|-------|
| 9-1 | Connect ≥ 5 concurrent clients for 10 minutes sending chat/multicast | Server handles connections within `MAX_CONNECTIONS=256` without deadlocks | ☐ | |
| 9-2 | Stop TCP `ServerMain` while clients are open | `TcpClientAdapter` invokes disconnect listener and closes sockets cleanly | ☐ | |
| 9-3 | Restart `ServerMain` and re-login | Rooms, users, and chat history reload cleanly from MySQL | ☐ | |
