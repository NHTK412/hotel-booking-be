package com.example.hotelbooking.util;

/**
 * Bộ dựng mẫu Email HTML chuẩn thương hiệu VnTravel (Trust Blue #1E40AF + Slate #F8FAFC).
 * Đảm bảo mọi email gửi ra đều dùng HTML tương thích Gmail/Mobile và tự escape ký tự đặc biệt.
 */
public final class EmailTemplateBuilder {

    private EmailTemplateBuilder() {
    }

    public static String buildRegisterOtpHtml(String otpCode, int ttlMinutes) {
        String safeOtp = escapeHtml(otpCode);
        String content = """
                <p style="margin:0 0 12px;font-size:15px;color:#334155;line-height:1.6;">
                  Chào mừng bạn đến với <strong>VnTravel</strong>!
                </p>
                <p style="margin:0 0 20px;font-size:15px;color:#334155;line-height:1.6;">
                  Vui lòng nhập mã xác thực 6 chữ số bên dưới trên ứng dụng để hoàn tất đăng ký tài khoản của bạn:
                </p>
                """ + buildOtpBox(safeOtp, ttlMinutes) + """
                <p style="margin:20px 0 0;font-size:13px;color:#64748B;line-height:1.6;">
                  Nếu bạn không thực hiện yêu cầu tạo tài khoản này, vui lòng bỏ qua email này. Tài khoản sẽ không được tạo nếu chưa nhập mã xác thực.
                </p>
                """;
        return wrapLayout("Xác thực đăng ký tài khoản", "Hoàn tất tạo tài khoản VnTravel", content);
    }

    public static String buildResetPasswordOtpHtml(String otpCode, int ttlMinutes) {
        String safeOtp = escapeHtml(otpCode);
        String content = """
                <p style="margin:0 0 12px;font-size:15px;color:#334155;line-height:1.6;">
                  Xin chào,
                </p>
                <p style="margin:0 0 20px;font-size:15px;color:#334155;line-height:1.6;">
                  Chúng tôi nhận được yêu cầu đặt lại mật khẩu cho tài khoản <strong>VnTravel</strong> của bạn. Vui lòng sử dụng mã xác thực dưới đây:
                </p>
                """ + buildOtpBox(safeOtp, ttlMinutes) + """
                <p style="margin:20px 0 0;font-size:13px;color:#64748B;line-height:1.6;">
                  Tuyệt đối không chia sẻ mã này với bất kỳ ai. Nếu bạn không yêu cầu đặt lại mật khẩu, hãy bỏ qua email này.
                </p>
                """;
        return wrapLayout("Khôi phục mật khẩu", "Mã xác thực đặt lại mật khẩu VnTravel", content);
    }

    public static String buildPasswordResetSuccessHtml() {
        String content = """
                <div style="background-color:#ECFDF5;border:1px solid #A7F3D0;border-radius:12px;padding:16px;margin:0 0 20px;">
                  <p style="margin:0;font-size:15px;font-weight:700;color:#059669;">
                    Mật khẩu của bạn đã được cập nhật thành công
                  </p>
                </div>
                <p style="margin:0 0 12px;font-size:15px;color:#334155;line-height:1.6;">
                  Tài khoản <strong>VnTravel</strong> của bạn vừa được đặt lại mật khẩu mới. Toàn bộ phiên đăng nhập trước đó trên các thiết bị khác đã được tự động đăng xuất để đảm bảo an toàn.
                </p>
                <p style="margin:16px 0 0;font-size:13px;color:#64748B;line-height:1.6;">
                  Nếu bạn không thực hiện thay đổi này, vui lòng liên hệ đội ngũ hỗ trợ VnTravel ngay lập tức.
                </p>
                """;
        return wrapLayout("Đổi mật khẩu thành công", "Thông báo bảo mật tài khoản", content);
    }

    public static String buildBookingPaymentSuccessHtml(
            String appTransId,
            String amountFormatted,
            String hotelName,
            String hotelAddress,
            String roomTypeName,
            String roomNumber) {
        String content = """
                <div style="background-color:#ECFDF5;border:1px solid #A7F3D0;border-radius:12px;padding:16px;margin:0 0 20px;">
                  <p style="margin:0;font-size:15px;font-weight:700;color:#059669;">
                    Đặt phòng &amp; thanh toán thành công
                  </p>
                </div>
                <p style="margin:0 0 16px;font-size:15px;color:#334155;line-height:1.6;">
                  Cảm ơn bạn đã tin tưởng đặt phòng qua <strong>VnTravel</strong>. Dưới đây là thông tin chi tiết đơn đặt phòng của bạn:
                </p>
                <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="border-collapse:collapse;background-color:#F8FAFC;border:1px solid #E2E8F0;border-radius:12px;">
                  <tr>
                    <td style="padding:12px 16px;font-size:13px;color:#64748B;border-bottom:1px solid #E2E8F0;">Mã giao dịch</td>
                    <td style="padding:12px 16px;font-size:14px;font-weight:700;color:#0F172A;text-align:right;border-bottom:1px solid #E2E8F0;">%s</td>
                  </tr>
                  <tr>
                    <td style="padding:12px 16px;font-size:13px;color:#64748B;border-bottom:1px solid #E2E8F0;">Tổng thanh toán</td>
                    <td style="padding:12px 16px;font-size:15px;font-weight:800;color:#1E40AF;text-align:right;border-bottom:1px solid #E2E8F0;">%s VNĐ</td>
                  </tr>
                  <tr>
                    <td style="padding:12px 16px;font-size:13px;color:#64748B;border-bottom:1px solid #E2E8F0;">Cơ sở lưu trú</td>
                    <td style="padding:12px 16px;font-size:14px;font-weight:600;color:#0F172A;text-align:right;border-bottom:1px solid #E2E8F0;">%s</td>
                  </tr>
                  <tr>
                    <td style="padding:12px 16px;font-size:13px;color:#64748B;border-bottom:1px solid #E2E8F0;">Địa chỉ</td>
                    <td style="padding:12px 16px;font-size:14px;color:#334155;text-align:right;border-bottom:1px solid #E2E8F0;">%s</td>
                  </tr>
                  <tr>
                    <td style="padding:12px 16px;font-size:13px;color:#64748B;border-bottom:1px solid #E2E8F0;">Loại phòng</td>
                    <td style="padding:12px 16px;font-size:14px;color:#334155;text-align:right;border-bottom:1px solid #E2E8F0;">%s</td>
                  </tr>
                  <tr>
                    <td style="padding:12px 16px;font-size:13px;color:#64748B;">Số phòng</td>
                    <td style="padding:12px 16px;font-size:14px;font-weight:600;color:#0F172A;text-align:right;">%s</td>
                  </tr>
                </table>
                <p style="margin:20px 0 0;font-size:13px;color:#64748B;line-height:1.6;">
                  Bạn có thể mở ứng dụng <strong>VnTravel</strong> để xem mã QR nhận phòng ngoại tuyến và quản lý lịch đặt bất cứ lúc nào.
                </p>
                """.formatted(
                escapeHtml(appTransId),
                escapeHtml(amountFormatted),
                escapeHtml(hotelName),
                escapeHtml(hotelAddress),
                escapeHtml(roomTypeName),
                escapeHtml(roomNumber));
        return wrapLayout("Xác nhận đặt phòng thành công", "Hóa đơn đặt phòng VnTravel", content);
    }

    public static String buildWithdrawalOtpHtml(
            String otpCode,
            int ttlMinutes,
            String amountFormatted,
            String bankName,
            String maskedAccountNumber,
            String accountHolderName) {
        String safeOtp = escapeHtml(otpCode);
        String summaryBlock = "";
        if ((amountFormatted != null && !amountFormatted.isBlank())
                || (bankName != null && !bankName.isBlank())
                || (maskedAccountNumber != null && !maskedAccountNumber.isBlank())) {
            summaryBlock = """
                    <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="border-collapse:collapse;background-color:#F8FAFC;border:1px solid #E2E8F0;border-radius:12px;margin:0 0 20px;">
                      <tr>
                        <td style="padding:10px 16px;font-size:13px;color:#64748B;border-bottom:1px solid #E2E8F0;">Số tiền rút</td>
                        <td style="padding:10px 16px;font-size:15px;font-weight:800;color:#1E40AF;text-align:right;border-bottom:1px solid #E2E8F0;">%s</td>
                      </tr>
                      <tr>
                        <td style="padding:10px 16px;font-size:13px;color:#64748B;border-bottom:1px solid #E2E8F0;">Ngân hàng thụ hưởng</td>
                        <td style="padding:10px 16px;font-size:14px;font-weight:600;color:#0F172A;text-align:right;border-bottom:1px solid #E2E8F0;">%s</td>
                      </tr>
                      <tr>
                        <td style="padding:10px 16px;font-size:13px;color:#64748B;border-bottom:1px solid #E2E8F0;">Số tài khoản</td>
                        <td style="padding:10px 16px;font-size:14px;font-weight:600;color:#0F172A;text-align:right;border-bottom:1px solid #E2E8F0;">%s</td>
                      </tr>
                      <tr>
                        <td style="padding:10px 16px;font-size:13px;color:#64748B;">Chủ tài khoản</td>
                        <td style="padding:10px 16px;font-size:14px;font-weight:600;color:#0F172A;text-align:right;">%s</td>
                      </tr>
                    </table>
                    """.formatted(
                    escapeHtml(amountFormatted != null && !amountFormatted.isBlank() ? amountFormatted : "—"),
                    escapeHtml(bankName != null && !bankName.isBlank() ? bankName : "—"),
                    escapeHtml(maskedAccountNumber != null && !maskedAccountNumber.isBlank() ? maskedAccountNumber : "—"),
                    escapeHtml(accountHolderName != null && !accountHolderName.isBlank() ? accountHolderName : "—"));
        }

        String content = """
                <p style="margin:0 0 12px;font-size:15px;color:#334155;line-height:1.6;">
                  Xin chào,
                </p>
                <p style="margin:0 0 18px;font-size:15px;color:#334155;line-height:1.6;">
                  Bạn vừa yêu cầu <strong>rút tiền về tài khoản ngân hàng</strong> trên hệ thống <strong>VnTravel</strong>. Vui lòng kiểm tra thông tin giao dịch và nhập mã xác thực 6 chữ số bên dưới để xác nhận:
                </p>
                """ + summaryBlock + buildOtpBox(safeOtp, ttlMinutes) + """
                <p style="margin:20px 0 0;font-size:13px;color:#DC2626;line-height:1.6;font-weight:600;">
                  Cảnh báo bảo mật: Tuyệt đối không cung cấp mã OTP này cho bất kỳ ai. Nếu bạn không thực hiện yêu cầu rút tiền này, hãy đổi mật khẩu ngay lập tức.
                </p>
                """;
        return wrapLayout("Xác nhận yêu cầu rút tiền", "Mã OTP bảo mật rút tiền VnTravel", content);
    }

    public static String buildGenericNotificationHtml(String title, String plainMessage) {
        String safeBody = escapeHtml(plainMessage).replace("\n", "<br/>");
        String content = "<p style=\"margin:0;font-size:15px;color:#334155;line-height:1.6;\">" + safeBody + "</p>";
        return wrapLayout(escapeHtml(title), "Thông báo từ hệ thống VnTravel", content);
    }

    private static String buildOtpBox(String safeOtp, int ttlMinutes) {
        return """
                <div style="background-color:#EFF6FF;border:1.5px dashed #1E40AF;border-radius:14px;padding:22px 16px;text-align:center;">
                  <div style="font-size:12px;font-weight:700;letter-spacing:1px;text-transform:uppercase;color:#1E40AF;margin-bottom:8px;">
                    Mã xác thực OTP
                  </div>
                  <div style="font-size:34px;font-weight:800;letter-spacing:10px;color:#0F172A;font-family:'Courier New',Courier,monospace;padding-left:10px;">
                    %s
                  </div>
                  <div style="margin-top:10px;font-size:13px;color:#475569;">
                    Mã có hiệu lực trong <strong>%d phút</strong>
                  </div>
                </div>
                """.formatted(safeOtp, ttlMinutes);
    }

    private static String wrapLayout(String heading, String subtitle, String innerHtml) {
        return """
                <!DOCTYPE html>
                <html lang="vi">
                <head>
                  <meta charset="UTF-8" />
                  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                </head>
                <body style="margin:0;padding:0;background-color:#F8FAFC;font-family:'Segoe UI',Roboto,Helvetica,Arial,sans-serif;">
                  <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="background-color:#F8FAFC;padding:32px 16px;">
                    <tr>
                      <td align="center">
                        <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="max-width:560px;background-color:#FFFFFF;border-radius:16px;overflow:hidden;border:1px solid #E2E8F0;">
                          <tr>
                            <td style="background-color:#1E40AF;padding:24px 28px;text-align:left;">
                              <div style="font-size:20px;font-weight:800;color:#FFFFFF;letter-spacing:0.3px;">VnTravel</div>
                              <div style="font-size:13px;color:#DBEAFE;margin-top:4px;">%s</div>
                            </td>
                          </tr>
                          <tr>
                            <td style="padding:28px;">
                              <h1 style="margin:0 0 16px;font-size:20px;font-weight:800;color:#0F172A;">%s</h1>
                              %s
                            </td>
                          </tr>
                          <tr>
                            <td style="background-color:#F8FAFC;padding:16px 28px;border-top:1px solid #E2E8F0;text-align:center;">
                              <p style="margin:0;font-size:12px;color:#94A3B8;">
                                Email này được gửi tự động từ hệ thống đặt phòng VnTravel. Vui lòng không trả lời email này.
                              </p>
                            </td>
                          </tr>
                        </table>
                      </td>
                    </tr>
                  </table>
                </body>
                </html>
                """.formatted(subtitle, heading, innerHtml);
    }

    public static String escapeHtml(String input) {
        if (input == null) {
            return "";
        }
        return input
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
