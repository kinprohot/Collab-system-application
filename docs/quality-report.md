# Quality & Security Static Analysis Report — CollabSystem

**Run date**: 2026-11-28  
**Command executed**: `mvn -B clean verify -Pquality` (**BUILD SUCCESS**, exit code `0`)  
**Toolchain**: Maven `3.9.16`, JDK `23.0.1` (compiling `--release 17`)

---

> [!IMPORTANT]
> ECC `/security-scan` (AgentShield) and `/quality-gate` commands target JS/TS ecosystems and
> **do not analyze Java bytecode or Maven dependencies**. In this project they are replaced by
> the Maven `quality` profile (`mvn -B verify -Pquality`):
>
> | ECC command (not applicable to Java) | Java replacement (`-Pquality`) |
> |--------------------------------------|--------------------------------|
> | `/security-scan` (AgentShield) | **SpotBugs 4.8.6.6 + FindSecBugs 1.13.0**, **OWASP Dependency-Check 10.0.3** |
> | `/quality-gate` | **JaCoCo 0.8.12** (`LINE >= 0.80`), SpotBugs High/Critical = 0, OWASP CVSS >= 7.0 = 0 |
> | `/code-review` | `java-reviewer` agent + **PMD 7.17.0** + **Checkstyle 10.18.2** |

---

## 1. Automated Test Suite & JaCoCo Line Coverage (`mvn -B clean verify -Pquality`)

> Excluded groups in default / `-Pquality` runs: `mysql-it,ui` (real MySQL integration tests live in `@Tag("mysql-it")` `RealMySqlRepositoriesIT` and run via `-Pmysql-it`).

| Module | Tests Run | Passed / Failed / Skipped | JaCoCo Lines Covered | Coverage | Threshold |
|--------|-----------|---------------------------|----------------------|----------|-----------|
| `collab-common` | 55 unit | **55 / 0 / 0** ✅ | 740 / 917 | **80.70%** ✅ | ≥ 80% |
| `collab-server` | 19 unit + 3 IT | **22 / 0 / 0** ✅ | 1 336 / 1 529 | **87.38%** ✅ | ≥ 80% |
| `collab-client` | 20 unit | **20 / 0 / 0** ✅ | 1 122 / 1 383 | **81.13%** ✅ | ≥ 80% |
| **Total** | **97** | **97 / 0 / 0** ✅ | **3 198 / 3 829** | **83.52%** ✅ | ≥ 80% |

---

## 2. OWASP Dependency-Check (`10.0.3`)

- **NVD feed**: Synchronized `433,229 / 433,229` CVE records into local cache (`nvdValidForHours=24`).
- **Secondary analyzers disabled in `pom.xml`**: `knownExploitedEnabled=false` (CISA KEV CDN returned HTTP `403` to Java User-Agent) and `ossindexAnalyzerEnabled=false` (Sonatype OSS Index requires API credentials, HTTP `401`).

### High/Medium Dependency CVEs Found & Fixed

| Artifact (Initial) | CVEs Found (Severity / CVSS) | Remediation Applied | Result After Rescan |
|--------------------|------------------------------|---------------------|---------------------|
| `jackson-databind:2.17.2` | `CVE-2026-54512` (**HIGH 8.1**), `CVE-2026-54513` (**HIGH 8.1**), `CVE-2026-54514` (MEDIUM 5.3), `CVE-2026-54515` (MEDIUM 5.3) | Upgraded `jackson.version` in `pom.xml` from `2.17.2` → **`2.18.12`** | **0 CVEs** ✅ |
| `protobuf-java:3.25.1` (transitive via `mysql-connector-j:8.4.0`) | `CVE-2024-7254` (**HIGH 7.5** — StackOverflow on untrusted SGROUP tags) | Managed `com.google.protobuf:protobuf-java` → **`3.25.9`** in `<dependencyManagement>` | **Fixed** ✅ |
| `protobuf-java` | `CVE-2026-0994` (HIGH 7.5 — Python `google.protobuf.json_format.ParseDict()` DoS) | Suppressed in `owasp-suppressions.xml` (verified Python-only vulnerability matched via generic CPE `google:protobuf <= 33.4`) | **Suppressed (documented false-positive)** ✅ |

### Final Module Scan Summary (`-Pquality`)

| Module | Dependencies Scanned | Active Vulnerabilities | Suppressed False-Positives |
|--------|----------------------|------------------------|----------------------------|
| `collab-common` | 5 | **0** | 0 |
| `collab-server` | 11 | **0** | 1 (`protobuf-java:3.25.9` → `CVE-2026-0994`) |
| `collab-client` | 74 | **0** | 0 |

---

## 3. SpotBugs (`4.8.6.6`) + FindSecBugs (`1.13.0`)

Upgraded `spotbugs-maven-plugin` from `4.8.3.1` → `4.8.6.6` so ASM `9.7.1` supports analyzing JDK 23 classfile `major version 67`.

### Baseline Low-Threshold Scan Breakdown

Initial full scan (`<threshold>Low</threshold>`, prior to fixes) flagged **194 total findings** (`common`: 29, `server`: 30, `client`: 135):
- **Priority 1 (High)**: **1** (`RV_ABSOLUTE_VALUE_OF_HASHCODE` in `JdbcRoomRepository`)
- **Priority 2 (Medium)**: **80** (`common`: 20, `server`: 5, `client`: 55)
- **Priority 3 (Low)**: **113** (`common`: 9, `server`: 24, `client`: 80)

### High & Code-Correctness Fixes Applied

| Severity | Bug Pattern | Location | Fix Applied |
|----------|-------------|----------|-------------|
| **Priority 1 (High)** | `RV_ABSOLUTE_VALUE_OF_HASHCODE` | `JdbcRoomRepository.java` | Replaced `Math.abs(uuid.hashCode()) % 250 + 1` (can return negative on `Integer.MIN_VALUE`) with `ThreadLocalRandom.current().nextInt(...)` |
| Priority 2 (Medium) | `RCN_REDUNDANT_NULLCHECK_OF_NULL_VALUE` (+ P3 `NP_LOAD_OF_KNOWN_NULL_VALUE`) | `MulticastRoomSession.java` | Removed dead `if (key != null) key.drop()` in constructor `catch` block (`join` is last line in `try`) |
| Priority 2 (Medium) | `DCN_NULLPOINTER_EXCEPTION` | `SafeHttpFetcher.java` | Added explicit `if (rawUrl == null \|\| rawUrl.isBlank())` check instead of catching `NullPointerException` |
| Priority 2 (Medium) | `SQL_INJECTION_JDBC` (+ P3 `SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE`) | `spotbugs-exclude.xml` / `SchemaBootstrapper.java` | Corrected exclusion class name from `com.collab.server.db.SchemaBootstrapper` → `com.collab.server.config.SchemaBootstrapper` (DDL-only migration file) |
| Priority 3 (Low) | `IS2_INCONSISTENT_SYNC` | `ScreenFrameReassembler.java` | Captured `long completedCutoff = latestCompletedFrameId;` before `removeIf` lambda |
| Priority 3 (Low) | `NP_NULL_ON_SOME_PATH_FROM_RETURN_VALUE` | `CollabClientEngine.java`, `WorkspaceController.java` | Guarded nullable `Path.getFileName()` before calling `.toString()` |
| Priority 3 (Low) | `SQL_PREPARED_STATEMENT_GENERATED_FROM_NONCONSTANT_STRING` | `JdbcMessageRepository.java`, `JdbcQuizRepository.java` | Extracted `static final` SQL constants and dedicated `prepare*` helpers per query branch |

### Enforced `-Pquality` Gate Result (`<threshold>High</threshold>`, `<failOnError>true</failOnError>`)

- `collab-common`: **0 High findings** (`No errors/warnings found`) ✅
- `collab-server`: **0 High findings** ✅
- `collab-client`: **0 High findings** ✅

### Remaining Medium/Low Findings Accepted

- **`EI_EXPOSE_REP` / `EI_EXPOSE_REP2` (Medium)**: JavaFX ViewModel observable properties (`LoginViewModel`, `WorkspaceViewModel`) and injected UI controllers (`WorkspaceController`, `LoginController`) intentionally expose `Property` / `ObservableList` bindings per MVVM architecture.
- **`UNENCRYPTED_SOCKET` / `UNENCRYPTED_SERVER_SOCKET` (Medium)**: Plain TCP / P2P LAN sockets (`TcpServer`, `TcpClientAdapter`, `P2PFileClientAdapter`, `P2PFileServerAdapter`) per project transport specification (`java.net.Socket` / `ServerSocket`). `SafeHttpFetcher$PinnedAddressSslSocketFactory` wraps plain `Socket` with `SSLSocketFactory.createSocket(...)` for TLS pinning.
- **`URLCONNECTION_SSRF_FD` (Medium)**: Flagged on `SafeHttpFetcher.openPinnedConnection` because FindSecBugs does not model `SsrfGuard.validateAndResolve(URI)` + DNS-pinned `PinnedAddressSslSocketFactory` executed immediately prior.
- **`CRLF_INJECTION_LOGS` (Low)**, **`DM_CONVERT_CASE` / `IMPROPER_UNICODE` (Low)**, **`UPM_UNCALLED_PRIVATE_METHOD` / `UWF_FIELD_NOT_INITIALIZED_IN_CONSTRUCTOR` (Low)**: `@FXML`-bound handlers and fields in JavaFX controllers plus standard SLF4J diagnostics.

---

## 4. Checkstyle (`maven-checkstyle-plugin 3.3.1` / `Checkstyle 10.18.2`)

Configured with `google_checks.xml`, `violationSeverity=warning`, `failOnViolation=false`:

| Module | Warnings (`google_checks.xml`) | Errors | Primary Causes |
|--------|--------------------------------|--------|----------------|
| `collab-common` | 1 513 | 0 | 4-space indentation (project convention) vs Google 2-space rule, missing class Javadoc on small DTO records |
| `collab-server` | 2 489 | 0 | Same |
| `collab-client` | 3 851 | 0 | Same |

---

## 5. PMD (`maven-pmd-plugin 3.28.0` / `PMD 7.17.0`)

Upgraded `maven-pmd-plugin` from `3.23.0` → `3.28.0` to resolve a `StackOverflowError` in PMD 7.0.0 under JDK 23. Configured with `/rulesets/java/quickstart.xml`, `failOnViolation=false`:

| Module | Total | P1 | P2 | P3 | P4 | Top Rules |
|--------|-------|----|----|----|----|-----------|
| `collab-common` | **8** | 0 | 1 | 6 | 1 | `UseLocaleWithCaseConversions` (3), `PreserveStackTrace` (2), `GuardLogStatement` (1), `SimplifyBooleanReturns` (1), `UselessParentheses` (1) |
| `collab-server` | **44** | 0 | 14 | 30 | 0 | `GuardLogStatement` (9), `LooseCoupling` (8), `CloseResource` (7), `PreserveStackTrace` (6), `AvoidUsingVolatile` (5), `AvoidUsingHardCodedIP` (4 — fallback/loopback defaults) |
| `collab-client` | **109** | 1 | 41 | 63 | 4 | `AvoidUsingVolatile` (22), `CloseResource` (21 — socket/line close helpers), `UnusedPrivateMethod` (21 — `@FXML` handlers), `GuardLogStatement` (19), `AvoidUsingHardCodedIP` (6), `CompareObjectsWithEquals` (4) |

> **Note on the single PMD P1 (`ReturnEmptyCollectionRatherThanNull` in `JitterBuffer.java:54`)**: `JitterBuffer.poll()` deliberately returns `null` when the buffer is still priming up to `playoutDelayFrames`, distinguishing "not yet ready" from a real 640-byte silence PLC frame (`new byte[frameBytes]`). Verified by `JitterBufferAndScreenReassemblerTest` and `UdpMediaTransport`.
