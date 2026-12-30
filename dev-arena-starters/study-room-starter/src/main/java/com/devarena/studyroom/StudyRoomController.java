package com.devarena.studyroom;

import java.time.DateTimeException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.devarena.studyroom.ReservationService.Booking;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/dev-arena/v1")
class StudyRoomController {

    record Manifest(int protocolVersion, String scenarioId, int scenarioRevision, String applicationVersion,
                    String status, List<String> capabilities, BookingWindowSelfTest bookingWindow) {
    }

    record Availability(long projectId, String date, String startTime, String endTime, List<String> availableSeatIds) {
    }

    private final ReservationService reservations;
    private final NotificationSender notifications;
    private final BookingWindowSelfTest bookingWindow = BookingWindowSelfTest.run();

    StudyRoomController(ReservationService reservations, NotificationSender notifications) {
        this.reservations = reservations;
        this.notifications = notifications;
    }

    @GetMapping("/manifest")
    ResponseEntity<Manifest> manifest() {
        var actions = new ArrayList<>(List.of("QUERY_AVAILABLE_SEATS", "CREATE_RESERVATION",
                "QUERY_RESERVATION", "CANCEL_RESERVATION"));
        if (notifications.enabled()) {
            actions.add("RESERVATION_NOTIFICATION");
        }
        return ok(new Manifest(1, "study-room", 2, "1.3.0", "UP", actions, bookingWindow));
    }

    @GetMapping("/study-room/seats/available")
    ResponseEntity<Availability> available(HttpServletRequest request) {
        var fields = new RequestFields(request, "date", "startTime", "endTime");
        var slot = fields.slot();
        var seats = reservations.schedule(fields.projectId).available(slot);
        return ok(new Availability(fields.projectId, slot.date().toString(),
                slot.start().toString(), slot.end().toString(), seats));
    }

    @PostMapping("/study-room/reservations")
    ResponseEntity<ReservationReceipt> create(HttpServletRequest request,
            @RequestHeader(name = NotificationSender.HEADER, required = false) String token) {
        var fields = new RequestFields(request, "requestId", "customerId", "seatId", "date", "startTime", "endTime");
        notifications.validate(token);
        var booking = new Booking(fields.id("requestId"), fields.id("customerId"), fields.id("seatId"), fields.slot());
        var result = reservations.schedule(fields.projectId).create(booking);
        var receipt = ReservationReceipt.from(fields.projectId, result.reservation());
        if (result.created() && token != null) {
            notifications.send(token, receipt);
        }
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .cacheControl(CacheControl.noStore()).body(receipt);
    }

    @GetMapping("/study-room/reservations/{id}")
    ResponseEntity<ReservationReceipt> find(HttpServletRequest request, @PathVariable String id) {
        var fields = new RequestFields(request, "customerId");
        var row = reservations.schedule(fields.projectId).find(RequestFields.checkedId(id), fields.id("customerId"));
        return ok(ReservationReceipt.from(fields.projectId, row));
    }

    @PostMapping("/study-room/reservations/{id}/cancel")
    ResponseEntity<ReservationReceipt> cancel(HttpServletRequest request, @PathVariable String id) {
        var fields = new RequestFields(request, "customerId");
        var row = reservations.schedule(fields.projectId).cancel(RequestFields.checkedId(id), fields.id("customerId"));
        return ok(ReservationReceipt.from(fields.projectId, row));
    }

    @ExceptionHandler({DateTimeException.class, NumberFormatException.class})
    ResponseEntity<Map<String, String>> invalid() {
        return failure(BookingException.invalidRequest());
    }

    @ExceptionHandler(BookingException.class)
    ResponseEntity<Map<String, String>> failure(BookingException ex) {
        return ResponseEntity.status(ex.status).cacheControl(CacheControl.noStore()).body(Map.of("code", ex.getMessage()));
    }

    private <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
