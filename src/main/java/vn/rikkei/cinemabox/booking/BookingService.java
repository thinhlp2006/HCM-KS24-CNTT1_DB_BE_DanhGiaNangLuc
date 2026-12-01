package vn.rikkei.cinemabox.booking;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;
import java.math.BigInteger;
import vn.rikkei.cinemabox.customer.Customer;
import vn.rikkei.cinemabox.customer.CustomerRepository;
import vn.rikkei.cinemabox.payment.PaymentGateway;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@Service
@Transactional(readOnly = true)
public class BookingService {

    private final BookingRepository bookingRepository;
    private final CustomerRepository customerRepository;
    private final ShowtimeRepository showtimeRepository;
    private final PaymentGateway paymentGateway;

    public BookingService(BookingRepository bookingRepository, CustomerRepository customerRepository,
                          ShowtimeRepository showtimeRepository, PaymentGateway paymentGateway) {
        this.bookingRepository = bookingRepository;
        this.customerRepository = customerRepository;
        this.showtimeRepository = showtimeRepository;
        this.paymentGateway = paymentGateway;
    }

    @Transactional
    public BookingResponse create(BookingRequest request) {
        Customer customer = customerRepository.findById(request.customerId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khách hàng id=" + request.customerId()));
        // ponytail: giữ khóa qua lần charge 80ms; cổng thật chậm cần reservation + idempotency.
        Showtime showtime = showtimeRepository.findByIdForUpdate(request.showtimeId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy suất chiếu id=" + request.showtimeId()));
        if (showtime.getAvailableSeats() < request.quantity()) {
            throw new BookingException("NOT_ENOUGH_SEATS", "Suất chiếu không còn đủ ghế");
        }
        BigInteger amount = BigInteger.valueOf(showtime.getPrice()).multiply(BigInteger.valueOf(request.quantity()));
        if ("GOLD".equals(customer.getMemberLevel())) {
            amount = amount.multiply(BigInteger.valueOf(85)).divide(BigInteger.valueOf(100));
        }
        long totalAmount = amount.longValueExact();
        String paymentRef = paymentGateway.charge(customer.getId(), totalAmount);
        Booking booking = new Booking();
        booking.setCustomer(customer);
        booking.setShowtime(showtime);
        booking.setQuantity(request.quantity());
        booking.setTotalAmount(totalAmount);
        booking.setStatus("CONFIRMED");
        booking.setPaymentRef(paymentRef);
        showtime.setAvailableSeats(showtime.getAvailableSeats() - request.quantity());
        return BookingResponse.from(bookingRepository.save(booking));
    }

    @Transactional
    public BookingResponse cancel(Long id) {
        Booking booking = bookingRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy vé id=" + id));
        if (!"CONFIRMED".equals(booking.getStatus())) {
            throw new BookingException("INVALID_STATE", "Chỉ được huỷ vé CONFIRMED");
        }
        Showtime showtime = showtimeRepository.findByIdForUpdate(booking.getShowtime().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy suất chiếu của vé id=" + id));
        showtime.setAvailableSeats(showtime.getAvailableSeats() + booking.getQuantity());
        booking.setStatus("CANCELLED");
        return BookingResponse.from(booking);
    }

    public BookingDetailResponse getById(Long id) {
        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy vé id=" + id));
        return BookingDetailResponse.from(booking);
    }
}
