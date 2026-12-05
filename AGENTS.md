# AGENTS.md — Quy chuẩn Kỹ thuật AI Agents (`hotel-booking-be`)

> Tài liệu này là **quy chuẩn phát triển bắt buộc** cho mọi AI Agent khi sửa lỗi, tái cấu trúc hoặc xây dựng tính năng mới trên **VnTravel Hotel Booking — Backend API (`hotel-booking-be`)**.

---

## 1. Bối cảnh Kiến trúc & Ngăn xếp Mục tiêu (v2.0)

- **Kiến trúc:** **Modular Monolith** (tách ranh giới module rõ ràng theo Bounded Context) + **Spring Internal Domain Events** (`ApplicationEventPublisher` + `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` + `@Async`).
- **Ngăn xếp Công nghệ:** Java 21, Spring Boot `4.0.0`, Spring Security + JWT (`HS256`), Spring Data JPA / Hibernate, **MySQL 8.0 + Flyway (`V1`–`V5`, `ddl-auto=validate` ở staging/prod)**, **Redis 7** (Cache, Multi-device Refresh Token, Blacklist, Rate Limiting, ShedLock), **MinIO (S3-compatible Object Storage)** thay thế hoàn toàn Cloudinary, Spring `RestClient` (ZaloPay Adapter), Firebase Admin SDK (OAuth & FCM), Spring Boot Actuator + Logback JSON Structured Logging, **Testcontainers + JaCoCo (>= 75%)**.
- **Skills nội bộ tại `.agent/`:**
  - `.agent/git-conventions/SKILL.md` — Quy ước nhánh, Conventional Commits (`<type>(<scope>): <subject>`) và PR gate.
  - `.agent/javadoc-vi/SKILL.md` — Quy chuẩn viết Javadoc tiếng Việt cho Service/Controller/Domain.

---

## 2. Ràng buộc Kỹ thuật Bắt buộc (Hard Engineering Rules)

### 2.1 Bảo mật & Phân quyền (Zero-Secret & RBAC)
1. **Zero-Secret Policy:** Tuyệt đối **không** commit mật khẩu, API key, JWT secret fallback, URL ngrok hay tệp `firebase-adminsdk-*.json` vào Git. Mọi secret đi qua biến môi trường / `.env` cục bộ.
2. **OAuth & OTP:**
   - Bắt buộc gọi `FirebaseAuth.getInstance().verifyIdToken(idToken, true)` — **cấm** mọi nhánh fallback decode Base64 không verify chữ ký.
   - OTP 6 chữ số (`OTP_TTL_MINUTES = 5`, tối đa 5 lần sai), Redis Rate Limiting (`429` + `Retry-After`), `/reset-password` chỉ nhận **JSON Body**.
3. **Session & RBAC 4 vai trò:**
   - `JwtAuthFilter` bắt buộc kiểm tra Redis Blacklist (`bl:{jti}`) và trạng thái user (`ACTIVE`, chưa xóa).
   - Mọi thao tác của `ROLE_MANAGER` / `ROLE_RECEPTIONIST` phải qua helper Resource-Scoped xác minh `AccommodationStaff.status == ACTIVE && deletedAt == null`.
   - Không trả `ex.getMessage()` hay stack trace ở lỗi `500`; `AccessDeniedException` / `AuthorizationDeniedException` trả `403` JSON `ErrorResponse`.

### 2.2 Giao dịch Lõi, Tiền tệ & Lưu trữ
1. **Anti-Overbooking:** Dùng Pessimistic Lock (`SELECT ... FOR UPDATE SKIP LOCKED`) trên bảng `rooms` + re-verify không trùng lịch `[14:00, 12:00]` (`Asia/Ho_Chi_Minh`) trong cùng `@Transactional`; giữ phòng `15 phút`; mọi `@Scheduled` phải bọc **ShedLock**.
2. **State Machine & Refund:** Khóa chặt `BookingStateMachine` (7 trạng thái) và `PaymentStateMachine` (5 trạng thái); chuyển đổi sai ném `409 INVALID_STATE_TRANSITION`. Áp dụng `TieredRefundPolicy` (`>= 48h`: 100%, `24–48h`: 50%, `< 24h`: 0%).
3. **ZaloPay Idempotency & Late Webhook:** Giao tiếp qua `PaymentGatewayAdapter` (`RestClient` có timeout/retry). Webhook bắt buộc verify MAC + đối chiếu `BigDecimal amount == booking.finalPrice`; nếu Booking đã `EXPIRED`/`CANCELED`, **tuyệt đối không mở lại phòng** mà chuyển Payment -> `REFUND_PENDING` + tạo `Refund` 100%.
4. **Tiền tệ & API Contract:**
   - 100% tiền tệ dùng **`BigDecimal` (`DECIMAL(19, 2)`, `RoundingMode.HALF_UP`)**, giảm giá phòng là `discountPercent` (`0–100%`), sao đánh giá `DECIMAL(3, 2)`.
   - Mọi endpoint v2.0 dùng prefix `/api/v1/...`, bao thư `ApiResponse<T>` / `ErrorResponse` có `traceId`, danh sách trả `PagedResponse<T>` (0-based, `maxSize = 50`).
   - Media lưu `objectKey` trên **MinIO** qua `StorageService` (check MIME + magic bytes, max 5MB, dọn orphan sau 24h).

### 2.3 Hiệu năng, Logging & Kiểm thử
- Dùng `FetchType.LAZY` + `@EntityGraph` / DTO Projection (diệt N+1).
- **Cấm** `System.out.println`, `e.printStackTrace()`, hoặc log plaintext PII/JWT/OTP.
- Mọi thay đổi schema CSDL viết qua **Flyway migration** (`V*__*.sql`), không sửa migration đã áp dụng.
- Kiểm thử tích hợp dùng **`@SpringBootTest` + Testcontainers (MySQL + Redis + MinIO)** + full `MockMvc` (có `SecurityFilterChain`); đảm bảo **JaCoCo >= 75%** trước khi hoàn thành task.

---

## 3. Lệnh Kiểm tra Bắt buộc trước khi Commit

```powershell
.\mvnw.cmd test
.\mvnw.cmd verify
```
*(Đảm bảo pass 100% test, đạt ngưỡng JaCoCo và chạy `gitleaks` 0 findings).*
