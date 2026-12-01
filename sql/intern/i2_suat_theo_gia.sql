-- I2. Suất chiếu giá từ 90.000 đến 110.000 còn ghế (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
SELECT title, room_name, start_time, price
FROM showtimes
WHERE (price >= 90000 AND price <= 110000)
AND available_seats >= 1
ORDER price DESC, start_time ASC
