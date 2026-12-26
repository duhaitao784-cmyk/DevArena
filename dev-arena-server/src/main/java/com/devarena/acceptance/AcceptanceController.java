package com.devarena.acceptance;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("mysql")
@RequestMapping("/api/v1/projects/{projectId}/acceptance")
public class AcceptanceController {

    public record RunRequest(
            @NotNull(message = "请提供当前接入版本") @PositiveOrZero(message = "接入版本不能为负数") Integer version) {
        @JsonAnySetter
        void rejectUnknownField(String name, Object value) {
            throw new IllegalArgumentException("验收只接受接入版本");
        }
    }

    private final AcceptanceService service;

    public AcceptanceController(AcceptanceService service) {
        this.service = service;
    }

    @PostMapping("/run")
    public ResponseEntity<AcceptanceReport> run(@PathVariable @Positive long projectId,
                                                @Valid @RequestBody RunRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.run(projectId, request.version()));
    }
}
