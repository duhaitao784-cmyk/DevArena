package com.devarena.integration.controller;

import com.devarena.integration.dto.BindApplicationRequest;
import com.devarena.integration.dto.CheckApplicationRequest;
import com.devarena.integration.service.IntegrationService;
import com.devarena.integration.vo.IntegrationResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("mysql")
@RequestMapping(value = "/api/v1/projects/{projectId}/integration",
        produces = {"application/json", "application/*+json"})
public class IntegrationController {

    private final IntegrationService integrations;

    public IntegrationController(IntegrationService integrations) {
        this.integrations = integrations;
    }

    @GetMapping
    public IntegrationResponse get(@PathVariable @Positive long projectId) {
        return integrations.get(projectId);
    }

    @PutMapping
    public IntegrationResponse bind(@PathVariable @Positive long projectId,
                                    @RequestBody @Valid BindApplicationRequest request) {
        return integrations.bind(projectId, request);
    }

    @PostMapping("/check")
    public IntegrationResponse check(@PathVariable @Positive long projectId,
                                     @RequestBody @Valid CheckApplicationRequest request) {
        return integrations.check(projectId, request.version());
    }

    @DeleteMapping
    public IntegrationResponse unbind(@PathVariable @Positive long projectId,
                                      @RequestParam @PositiveOrZero int version) {
        return integrations.unbind(projectId, version);
    }
}
