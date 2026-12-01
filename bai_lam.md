# Bài làm CinemaBox – Database + Backend

Họ tên: Lê Phú Thịnh
Mã sinh viên: N24DTCN082
Lớp: HCM-KS24-CNTT1

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1  - [x] I2  - [x] I3  - [x] Endpoint GET /api/bookings/{id}
- [x] F1  - [x] F2  - [x] F3  - [x] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Dùng PESSIMISTIC_WRITE khoá dòng suất chiếu trong transaction trước khi kiểm tra và trừ ghế. Các request cùng suất phải chờ nhau nên không cùng bán một số ghế. AI đã chạy test 10 request tranh 3 ghế: đúng 3 request thành công, các request còn lại trả 409, ghế còn 0.

### Cách bạn hoàn tác khi thanh toán lỗi

Gọi thanh toán trước khi lưu vé và trừ ghế, trong cùng transaction. `PaymentFailedException` làm transaction rollback, trả 402 `PAYMENT_FAILED`; không tạo vé và số ghế giữ nguyên.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

Lớp `BookingSafetyTest`:
- `paymentFailureRollsBackAndDoesNotBlockLaterBooking`: thanh toán lỗi không mất ghế, không lưu vé; lần đặt sau vẫn thành công.
- `goldDiscountRoundsDownAndCancellationReturnsSeatsOnlyOnce`: giảm GOLD làm tròn xuống; huỷ chỉ hoàn ghế một lần.
- `validatesInputAndMissingResources`: dữ liệu sai trả 400, ID không tồn tại trả 404.
- `concurrentPaymentsPreserveSeatsIncludingDeclinedRequests`: đặt đồng thời lẫn thanh toán lỗi vẫn đúng mã trả về và số ghế.
- `concurrentBookingCannotOversellAndDatabaseRejectsNegativeSeats`: không bán vượt ghế, DB chặn ghế âm.
- `simultaneousCancellationsReturnSeatsOnce`: hai request huỷ cùng vé chỉ một request thành công.

AI đã chạy ./gradlew clean test bootJar và chạy lại bộ test khó: đều BUILD SUCCESSFUL.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao                                                                                     |
|---|---|---|----------------------------------------------------------------------------------------------------------------|
| 4.3.1 | Trong dự án Spring Boot CinemaBox, hãy làm POST /api/bookings theo API mẫu: validate 3 trường, quantity 1–8, giảm GOLD 15% làm tròn xuống, gọi PaymentGateway có sẵn và trả đúng DTO, mã lỗi theo đề. Không sửa FakePaymentGateway; thanh toán lỗi không được lưu vé hoặc mất ghế. | Dùng transaction, tính tiền bằng số nguyên, gọi charge trước khi lưu vé và trừ ghế. | Giữ vì tránh sai số tiền và không thay đổi dữ liệu khi charge thất bại.                                        |
| 4.3.2 | Hãy bảo đảm nhiều request đặt cùng suất không bán vượt ghế, kể cả khi có thanh toán bị từ chối. Chọn cách đồng bộ phù hợp JPA/H2; chỉ trả NOT_ENOUGH_SEATS khi thực sự thiếu ghế và giữ đúng tổng ghế. | Khoá dòng suất chiếu bằng PESSIMISTIC_WRITE trong transaction. | Giữ. AI đã chạy test 10 request tranh 3 ghế: đúng 3 thành công, ghế còn 0.                                     |
| 4.3.3 | Viết JUnit 5 trong tệp riêng, không sửa TuKiemTraTest. Kiểm tra thanh toán lỗi không tạo vé, không trừ ghế và lần đặt sau vẫn thành công; bổ sung validation, GOLD làm tròn xuống. Chạy ./gradlew test và báo kết quả. | Thêm BookingSafetyTest, kiểm tra phản hồi API và dữ liệu H2 trước/sau. | Giữ các kiểm tra dữ liệu, không chỉ kiểm tra HTTP; bộ test đã chạy xanh.                                       |
| 4.3.4 | Làm phần nâng cao: POST /api/bookings/{id}/cancel hoàn ghế đúng một lần, lỗi đúng đề; thêm CHECK ghế không âm. Viết test đặt đồng thời, huỷ đồng thời và trộn request thanh toán lỗi; chạy kiểm chứng. | Khoá vé khi huỷ, khoá suất khi hoàn ghế; thêm CHECK và test nhiều luồng. | Giữ. test huỷ đồng thời cho một 200, một 409. Không thêm reservation/idempotency vì vượt phạm vi cổng giả lập. |
