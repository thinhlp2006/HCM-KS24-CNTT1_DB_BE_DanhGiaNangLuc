package vn.rikkei.cinemabox.booking;

public class BookingException extends RuntimeException {
    private final String error;

    public BookingException(String error, String message) {
        super(message);
        this.error = error;
    }

    public String getError() {
        return error;
    }
}
