# Hotel Booking — Backend API

[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![Java](https://img.shields.io/badge/Java-21-orange.svg?logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.0-6DB33F.svg?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![MySQL](https://img.shields.io/badge/MySQL-8.0%20%2B%20Flyway-4479A1.svg?logo=mysql&logoColor=white)](https://www.mysql.com/)
[![Redis](https://img.shields.io/badge/Redis-7-DC382D.svg?logo=redis&logoColor=white)](https://redis.io/)
[![MinIO](https://img.shields.io/badge/MinIO-S3%20Storage-C72E49.svg?logo=minio&logoColor=white)](https://min.io/)
[![OpenAPI](https://img.shields.io/badge/OpenAPI-Swagger%20UI-85EA2D.svg?logo=swagger&logoColor=black)](http://localhost:8080/api/swagger-ui.html)
[![Docker](https://img.shields.io/badge/Docker-Multi--stage-2496ED.svg?logo=docker&logoColor=white)](https://www.docker.com/)

Máy chủ **Backend REST API** cho hệ thống đặt phòng và vận hành khách sạn **Hotel Booking**. Dịch vụ này xử lý toàn bộ nghiệp vụ cốt lõi: quản lý tài khoản & phân quyền, tìm kiếm và giữ phòng, thanh toán trực tuyến, ví điện tử nội bộ, mã giảm giá, lưu trữ ảnh và thông báo cho cả ứng dụng di động lẫn cổng quản trị web.

> Thuộc dự án [**Hotel Booking (Kho mã nguồn gốc)**](https://github.com/NHTK412/hotel-booking) · [Web Portal](https://github.com/NHTK412/hotel_booking_fe) · [Mobile App](https://github.com/NHTK412/hotel-booking-app)

---

## Mục Lục

- [Chức Năng Chính](#chức-năng-chính)
- [Luồng Đặt Phòng & Thanh Toán](#luồng-đặt-phòng--thanh-toán)
- [Hướng Dẫn Chạy Ứng Dụng](#hướng-dẫn-chạy-ứng-dụng)
- [Tài Khoản Dùng Thử (`MOCK_DATA`)](#tài-khoản-dùng-thử-mock_data)
- [Tài Liệu API & Kiểm Thử](#tài-liệu-api--kiểm-thử)
- [Các Bài Toán Kỹ Thuật Đã Giải Quyết](#các-bài-toán-kỹ-thuật-đã-giải-quyết)
- [Công Nghệ & Cấu Trúc Thư Mục](#công-nghệ--cấu-trúc-thư-mục)
- [Biến Môi Trường](#biến-môi-trường)
- [Giấy Phép](#giấy-phép)

---

## Chức Năng Chính

- **Tài khoản & Phân quyền:** Đăng ký/đăng nhập bằng email, mật khẩu hoặc Google; gửi mã OTP 6 số qua email để xác thực và đặt lại mật khẩu; phân tách quyền rõ ràng cho 4 vai trò (**Quản trị viên**, **Quản lý cơ sở**, **Lễ tân**, **Khách hàng**).
- **Quản lý khách sạn & Đặt phòng:** Tìm kiếm khách sạn theo 34 tỉnh/thành phố, tọa độ bản đồ, giá và phòng trống thực tế (nhận phòng `14:00`, trả phòng `12:00`); tự động giữ phòng 15 phút khi khách đang thanh toán; hỗ trợ lễ tân tạo đơn trực tiếp tại quầy (**Walk-in**) và quét **mã QR Check-in**.
- **Thanh toán, Ví nội bộ & Hoàn tiền:** Tích hợp cổng **VNPay** và **Ví nội bộ** (ví khách hàng dùng thanh toán/nhận tiền hoàn; ví cơ sở lưu trú ghi nhận doanh thu và gửi yêu cầu rút tiền); tự động tính tỷ lệ hoàn tiền theo mốc thời gian hủy phòng.
- **Mã giảm giá & Trợ giá sàn:** Hỗ trợ khách lưu voucher về ví cá nhân, áp mã giảm giá của khách sạn hoặc mã trợ giá từ sàn với giới hạn lượt dùng chính xác.
- **Ảnh, Đánh giá & Thông báo:** Lưu ảnh đại diện và ảnh khách sạn trên **MinIO**; quản lý đánh giá công khai, phản hồi nội bộ qua QR tại phòng; lưu lịch sử thông báo và gửi thông báo đẩy qua **Firebase**.

---

## Luồng Đặt Phòng & Thanh Toán

```mermaid
flowchart LR
    A["Khách chọn phòng\n& mã giảm giá"] --> B["Khóa phòng trống\nGiữ chỗ 15 phút"]
    B --> C{"Chọn thanh toán"}
    C -->|VNPay| D["Thanh toán VNPay\n& xác thực chữ ký"]
    C -->|Ví nội bộ| E["Trừ số dư ví\n& ghi sổ cái"]
    D --> F["Xác nhận đơn\nTạo mã QR Check-in"]
    E --> F
    B -.->|Quá 15 phút chưa trả| G["Tự động hủy đơn\n& nhả phòng trống"]
```

---

## Hướng Dẫn Chạy Ứng Dụng

### Yêu cầu
- **Docker & Docker Compose** *(khuyến nghị)*
- Hoặc **Java, MySQL, Redis, MinIO** nếu muốn chạy trực tiếp trên máy cá nhân.

### Cách 1: Chạy bằng Docker Compose

```bash
# 1. Tải mã nguồn
git clone https://github.com/NHTK412/hotel-booking-be.git
cd hotel-booking-be

# 2. Tạo file cấu hình từ file mẫu và điền các mật khẩu/khóa bí mật
cp .env.example .env

# 3. Khởi động MySQL, Redis, MinIO và Backend
docker compose up -d --build
```

Sau khi chạy xong:
- **API Base URL:** `http://localhost:8080/api`
- **Tài liệu Swagger UI:** `http://localhost:8080/api/swagger-ui.html`
- **Kiểm tra trạng thái máy chủ:** `http://localhost:8080/api/actuator/health`
- **MinIO Console:** `http://localhost:9001`

### Cách 2: Chạy trực tiếp trên máy (Maven Wrapper)

```bash
# 1. Tạo file cấu hình local từ file mẫu
cp src/main/resources/application.properties.example src/main/resources/application.properties

# 2. Chạy ứng dụng (đảm bảo MySQL, Redis, MinIO đang chạy)
# Windows (PowerShell)
.\mvnw.cmd spring-boot:run

# Linux / macOS
./mvnw spring-boot:run
```

---

## Tài Khoản Dùng Thử (`MOCK_DATA`)

Khi đặt `MOCK_DATA=true` trong `.env` (mặc định là `false`) trên cơ sở dữ liệu trống, ứng dụng sẽ tự tạo dữ liệu khách sạn, phòng, mã giảm giá và các tài khoản mẫu bên dưới (tự bỏ qua nếu dữ liệu đã có sẵn):

| Vai trò | Email | Mật khẩu mặc định |
| :--- | :--- | :--- |
| **Quản trị viên** | `admin@hotelbooking.local` | Giá trị `ACCOUNT_ADMIN_PASSWORD` trong `.env` |
| **Quản lý (Đà Nẵng)** | `manager.danang@hotelbooking.local` | `Demo@123456` *(hoặc `MOCK_DATA_PASSWORD`)* |
| **Quản lý (Đà Lạt & TP.HCM)** | `manager.saigon@hotelbooking.local` | `Demo@123456` *(hoặc `MOCK_DATA_PASSWORD`)* |
| **Lễ tân (Đà Nẵng)** | `staff.danang@hotelbooking.local` | `Demo@123456` *(hoặc `MOCK_DATA_PASSWORD`)* |
| **Khách hàng** | `customer.demo@hotelbooking.local` | `Demo@123456` *(hoặc `MOCK_DATA_PASSWORD`)* |

---

## Tài Liệu API & Kiểm Thử

### Tài liệu API (Swagger UI)
Truy cập `http://localhost:8080/api/swagger-ui.html` để xem và gọi thử trực tiếp các nhóm API (có hỗ trợ nút **Authorize** để nhập JWT Token):
- **Xác thực & Tài khoản:** `Auth`, `User`, `Device`
- **Khách sạn & Địa điểm:** `Accommodation`, `RoomType`, `Location`, `FileUpload`
- **Đặt phòng & Check-in:** `Booking`, `CheckInQr`
- **Thanh toán, Ví & Hoàn tiền:** `VnPay`, `PaymentStatus`, `Wallet`, `AdminWallet`, `Refund`
- **Ưu đãi, Đánh giá & Thông báo:** `Voucher`, `Review`, `Feedback`, `Notification`
- **Quản trị & Lịch sử thao tác:** `AdminOperations`, `AdminAuditLog`

### Chạy kiểm thử tự động
Bộ kiểm thử bao gồm Unit Test, kiểm thử phân quyền/API qua `MockMvc` và kiểm thử tích hợp với **Testcontainers** (chạy trên container MySQL, Redis, MinIO thật cho các tình huống đặt phòng đồng thời và webhook thanh toán), đo độ bao phủ bằng **JaCoCo (≥ 75%)**.

```bash
# Windows (PowerShell)
.\mvnw.cmd test

# Linux / macOS
./mvnw test

# Chạy kèm kiểm tra độ bao phủ mã nguồn (JaCoCo)
.\mvnw.cmd verify
```

---

## Các Bài Toán Kỹ Thuật Đã Giải Quyết

| Bài toán | Cách xử lý |
| :--- | :--- |
| **Nhiều người đặt cùng một phòng trống tại một thời điểm** | Dùng khóa dòng CSDL (`SELECT ... FOR UPDATE SKIP LOCKED`) kết hợp giữ chỗ 15 phút và **ShedLock** để tác vụ hủy đơn quá hạn không chạy trùng lặp. |
| **Cổng thanh toán gửi kết quả lặp lại hoặc gửi trễ** | Áp dụng Strategy Pattern cho cổng **VNPay**, kiểm tra chữ ký `HMAC-SHA512`, chặn ghi nhận trùng (**Idempotency**) và xử lý trường hợp webhook đến sau khi hết hạn giữ chỗ. |
| **Kiểm soát luồng trạng thái & độ chính xác tiền tệ** | Dùng `BigDecimal` cho toàn bộ phép tính tiền; áp dụng **State Machine** cho đơn đặt phòng (7 trạng thái) và thanh toán (5 trạng thái); ghi nhận biến động ví theo sổ cái (**Ledger**). |
| **Chặn giả mạo đăng nhập & truy cập trái phép dữ liệu** | Xác thực **Firebase ID Token** ở phía máy chủ; giới hạn số lần gửi OTP bằng **Redis**; xoay vòng Refresh Token theo thiết bị và thu hồi ngay khi đăng xuất; kiểm tra quyền sở hữu tài nguyên (chống **IDOR**). |
| **Quản lý ảnh rác & theo dõi lỗi hệ thống** | Tự động dọn ảnh không còn liên kết trên **MinIO**; gắn `X-Trace-Id` vào log dạng JSON có che dữ liệu nhạy cảm (**PII Masking**) và cung cấp chỉ số sức khỏe qua **Actuator / Prometheus**. |

---

## Công Nghệ & Cấu Trúc Thư Mục

**Công nghệ sử dụng:** Spring Boot, Spring Security (JWT + BCrypt), MySQL + Flyway, Redis, MinIO, ShedLock, VNPay, Firebase Admin SDK, Springdoc OpenAPI, Spring Actuator + Prometheus, JUnit 5, Mockito, Testcontainers, JaCoCo, Docker.

```text
hotel-booking-be/
├── Dockerfile                        # Đóng gói Multi-stage với người dùng non-root
├── docker-compose.yml                # Khởi chạy độc lập MySQL + Redis + MinIO + Backend
├── pom.xml                           # Khai báo thư viện và cấu hình JaCoCo
├── .env.example                      # Mẫu biến môi trường
└── src/
    ├── main/
    │   ├── java/com/example/hotelbooking/
    │   │   ├── config/               # Cấu hình Security, Redis, MinIO, OpenAPI, ShedLock
    │   │   ├── controller/           # Tiếp nhận yêu cầu HTTP REST API
    │   │   ├── dto/                  # Dữ liệu vào/ra kèm kiểm tra hợp lệ (Validation)
    │   │   ├── enums/                # Trạng thái đơn, thanh toán, vai trò, voucher, ví
    │   │   ├── event/                # Sự kiện nội bộ bất đồng bộ (gửi thông báo, email)
    │   │   ├── exception/            # Xử lý lỗi tập trung & định dạng phản hồi lỗi
    │   │   ├── init/                 # Khởi tạo tài khoản Admin & dữ liệu mẫu MOCK_DATA
    │   │   ├── logging/              # Gắn mã truy vết Trace ID & ẩn thông tin nhạy cảm
    │   │   ├── model/                # Ánh xạ bảng dữ liệu JPA
    │   │   ├── payment/              # Xử lý thanh toán (VNPay, Ví nội bộ)
    │   │   ├── policy/               # Quy tắc tính tiền hoàn theo mốc hủy phòng
    │   │   ├── repository/           # Truy vấn CSDL, khóa phòng & thống kê
    │   │   ├── security/             # Xác thực JWT & kiểm tra quyền sở hữu tài nguyên
    │   │   ├── service/              # Xử lý nghiệp vụ chính
    │   │   ├── statemachine/         # Kiểm tra chuyển đổi trạng thái hợp lệ
    │   │   ├── storage/              # Tải lên và dọn rác tệp trên MinIO
    │   │   └── util/                 # Ký/xác thực mã QR Check-in và tiện ích chung
    │   └── resources/
    │       ├── db/migration/         # Các tệp nâng cấp cấu trúc CSDL (Flyway)
    │       ├── logback-spring.xml    # Cấu hình log JSON và che thông tin nhạy cảm
    │       └── application.properties.example
    └── test/                         # Unit test, Security test và Testcontainers
```

---

## Biến Môi Trường

Không đưa file `.env` hoặc khóa bí mật thật vào Git. Tham khảo các biến chính từ `.env.example`:

| Biến môi trường | Ý nghĩa | Ghi chú |
| :--- | :--- | :--- |
| `SPRING_PROFILES_ACTIVE` | Môi trường chạy ứng dụng | `prod` hoặc `dev` |
| `MYSQL_ROOT_PASSWORD` / `MYSQL_PASSWORD` | Mật khẩu kết nối MySQL | Bắt buộc cấu hình trong `.env` |
| `REDIS_HOST` / `REDIS_PORT` | Địa chỉ dịch vụ Redis | `redis` (Docker) hoặc `localhost:6379` |
| `MINIO_ROOT_USER` / `MINIO_ROOT_PASSWORD` | Tài khoản quản trị MinIO | Bắt buộc cấu hình trong `.env` |
| `MINIO_PUBLIC_URL` | Đường dẫn công khai để tải ảnh | Mặc định `http://localhost:9000` |
| `JWT_SECRET_KEY` | Khóa bí mật tạo JWT (Base64 ≥ 256-bit) | Bắt buộc cấu hình trong `.env` |
| `ACCOUNT_ADMIN_USERNAME` / `PASSWORD` | Tài khoản quản trị tạo lần đầu | Mặc định `admin@hotelbooking.local` |
| `VNPAY_TMN_CODE` / `VNPAY_HASH_SECRET` | Khóa kết nối cổng VNPay | Dùng khóa Sandbox khi chạy thử |
| `FIREBASE_ENABLED` | Bật/tắt xác thực Google & thông báo FCM | Mặc định `false` |
| `MAIL_USERNAME` / `MAIL_PASSWORD` | Tài khoản SMTP gửi OTP | Dùng Gmail App Password |
| `MOCK_DATA` / `MOCK_DATA_PASSWORD` | Bật nạp dữ liệu mẫu khi DB trống | Mặc định `false` |

---

## Giấy Phép

Dự án được phát hành theo giấy phép **MIT**. Xem chi tiết tại tệp [LICENSE](LICENSE).
