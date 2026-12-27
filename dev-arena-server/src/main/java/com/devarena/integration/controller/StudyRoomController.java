package com.devarena.integration.controller;

import com.devarena.integration.model.StudyRoom.Availability;
import com.devarena.integration.model.StudyRoom.Cancel;
import com.devarena.integration.model.StudyRoom.Create;
import com.devarena.integration.model.StudyRoom.Reservation;
import com.devarena.integration.service.StudyRoomService;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("mysql")
@RequestMapping(value = "/api/v1/projects/{projectId}/integration/study-room",
        produces = {"application/json", "application/*+json"})
public class StudyRoomController {

    private final StudyRoomService rooms;

    public StudyRoomController(StudyRoomService rooms) {
        this.rooms = rooms;
    }

    @GetMapping("/seats/available")
    public ResponseEntity<Availability> available(@PathVariable @Positive long projectId,
                                                   @RequestParam @PositiveOrZero int version, @RequestParam String date,
                                                   @RequestParam String startTime, @RequestParam String endTime) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(rooms.available(projectId, version, date, startTime, endTime));
    }

    @PostMapping("/reservations")
    public ResponseEntity<Reservation> create(@PathVariable @Positive long projectId,
                                              @RequestParam @PositiveOrZero int version, @RequestBody Create request) {
        var result = rooms.create(projectId, version, request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.reservation());
    }

    @GetMapping("/reservations/{reservationId}")
    public ResponseEntity<Reservation> get(@PathVariable @Positive long projectId, @RequestParam @PositiveOrZero int version,
                                           @PathVariable String reservationId, @RequestParam String customerId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(rooms.get(projectId, version, reservationId, customerId));
    }

    @PostMapping("/reservations/{reservationId}/cancel")
    public Reservation cancel(@PathVariable @Positive long projectId, @RequestParam @PositiveOrZero int version,
                              @PathVariable String reservationId, @RequestBody Cancel request) {
        return rooms.cancel(projectId, version, reservationId, request.customerId());
    }
}
