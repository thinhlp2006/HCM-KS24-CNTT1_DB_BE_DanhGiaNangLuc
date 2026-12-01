package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class BookingSafetyTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    private long showtime(int seats, long price) {
        jdbc.update("INSERT INTO showtimes(movie_id,room_id,start_time,price,available_seats) VALUES(1,1,'2026-12-04 19:00:00',?,?)", price, seats);
        return jdbc.queryForObject("SELECT MAX(id) FROM showtimes", Long.class);
    }

    private MvcResult book(long customer, long showtime, int quantity) throws Exception {
        return mvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"customerId\":" + customer + ",\"showtimeId\":" + showtime + ",\"quantity\":" + quantity + "}"))
                .andReturn();
    }

    private void clean(long id) {
        jdbc.update("DELETE FROM bookings WHERE showtime_id=?", id);
        jdbc.update("DELETE FROM showtimes WHERE id=?", id);
    }

    @Test
    void paymentFailureRollsBackAndDoesNotBlockLaterBooking() throws Exception {
        long id = showtime(8, 250000);
        try {
            var result = book(2, id, 5);
            assertEquals(402, result.getResponse().getStatus());
            assertEquals("PAYMENT_FAILED", mapper.readTree(result.getResponse().getContentAsByteArray()).get("error").asText());
            assertEquals(8, jdbc.queryForObject("SELECT available_seats FROM showtimes WHERE id=?", Integer.class, id));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bookings WHERE showtime_id=?", Integer.class, id));
            assertEquals(201, book(2, id, 4).getResponse().getStatus());
        } finally { clean(id); }
    }

    @Test
    void goldDiscountRoundsDownAndCancellationReturnsSeatsOnlyOnce() throws Exception {
        long id = showtime(8, 101);
        try {
            var result = book(1, id, 3);
            assertEquals(201, result.getResponse().getStatus());
            var body = mapper.readTree(result.getResponse().getContentAsByteArray());
            assertEquals(8, body.size());
            assertEquals(257, body.get("totalAmount").asLong());
            assertEquals("CONFIRMED", body.get("status").asText());
            assertTrue(body.get("paymentRef").asText().startsWith("PAY-"));
            assertTrue(body.get("createdAt").asText().matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}"));
            long booking = body.get("id").asLong();
            mvc.perform(post("/api/bookings/" + booking + "/cancel"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
            mvc.perform(post("/api/bookings/" + booking + "/cancel"))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("INVALID_STATE"));
            assertEquals(8, jdbc.queryForObject("SELECT available_seats FROM showtimes WHERE id=?", Integer.class, id));
        } finally { clean(id); }
    }

    @Test
    void validatesInputAndMissingResources() throws Exception {
        for (String body : List.of("{}", "{\"customerId\":1,\"showtimeId\":1,\"quantity\":0}", "{\"customerId\":1,\"showtimeId\":1,\"quantity\":9}")) {
            mvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
        }
        assertEquals(404, book(99999, 1, 1).getResponse().getStatus());
        assertEquals(404, book(1, 99999, 1).getResponse().getStatus());
        mvc.perform(post("/api/bookings/99999/cancel")).andExpect(status().isNotFound());
    }

    @Test
    void concurrentPaymentsPreserveSeatsIncludingDeclinedRequests() throws Exception {
        long id = showtime(20, 250000);
        ExecutorService pool = Executors.newFixedThreadPool(12);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<MvcResult>> pending = new ArrayList<>();
            // Failed requests need 5 seats; successful ones need 1. At least 12 remain throughout.
            for (int i = 0; i < 12; i++) {
                int quantity = i % 3 == 0 ? 5 : 1;
                pending.add(pool.submit(() -> { start.await(); return book(2, id, quantity); }));
            }
            start.countDown();
            int success = 0;
            for (int i = 0; i < pending.size(); i++) {
                var response = pending.get(i).get(20, TimeUnit.SECONDS).getResponse();
                assertEquals(i % 3 == 0 ? 402 : 201, response.getStatus());
                if (response.getStatus() == 201) success++;
            }
            assertEquals(20 - success, jdbc.queryForObject("SELECT available_seats FROM showtimes WHERE id=?", Integer.class, id));
            assertEquals(success, jdbc.queryForObject("SELECT SUM(quantity) FROM bookings WHERE showtime_id=? AND status='CONFIRMED' AND payment_ref IS NOT NULL", Integer.class, id));
        } finally { pool.shutdownNow(); pool.awaitTermination(20, TimeUnit.SECONDS); clean(id); }
    }

    @Test
    void concurrentBookingCannotOversellAndDatabaseRejectsNegativeSeats() throws Exception {
        long id = showtime(3, 100000);
        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<MvcResult>> pending = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                pending.add(pool.submit(() -> { start.await(); return book(2, id, 1); }));
            }
            start.countDown();
            int success = 0;
            for (var future : pending) {
                var response = future.get(20, TimeUnit.SECONDS).getResponse();
                if (response.getStatus() == 201) success++;
                else {
                    assertEquals(409, response.getStatus());
                    assertEquals("NOT_ENOUGH_SEATS", mapper.readTree(response.getContentAsByteArray()).get("error").asText());
                }
            }
            assertEquals(3, success);
            assertEquals(0, jdbc.queryForObject("SELECT available_seats FROM showtimes WHERE id=?", Integer.class, id));
            assertEquals(3, jdbc.queryForObject("SELECT SUM(quantity) FROM bookings WHERE showtime_id=? AND status='CONFIRMED' AND payment_ref IS NOT NULL", Integer.class, id));
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> jdbc.update("UPDATE showtimes SET available_seats=-1 WHERE id=?", id));
        } finally { pool.shutdownNow(); pool.awaitTermination(20, TimeUnit.SECONDS); clean(id); }
    }

    @Test
    void simultaneousCancellationsReturnSeatsOnce() throws Exception {
        long id = showtime(4, 100000);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            long booking = mapper.readTree(book(2, id, 2).getResponse().getContentAsByteArray()).get("id").asLong();
            List<Future<Integer>> pending = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                pending.add(pool.submit(() -> {
                    start.await();
                    return mvc.perform(post("/api/bookings/" + booking + "/cancel")).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (var future : pending) statuses.add(future.get(20, TimeUnit.SECONDS));
            statuses.sort(Integer::compareTo);
            assertEquals(List.of(200, 409), statuses);
            assertEquals(4, jdbc.queryForObject("SELECT available_seats FROM showtimes WHERE id=?", Integer.class, id));
        } finally { pool.shutdownNow(); pool.awaitTermination(20, TimeUnit.SECONDS); clean(id); }
    }
}
