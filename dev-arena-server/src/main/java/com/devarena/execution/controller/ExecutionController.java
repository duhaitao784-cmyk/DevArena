package com.devarena.execution.controller;

import java.util.List;
import java.util.UUID;

import com.devarena.execution.model.ExecutionDetail;
import com.devarena.execution.model.ExecutionDetail.Info;
import com.devarena.execution.model.ExecutionFilter;
import com.devarena.execution.model.ExecutionSummary;
import com.devarena.execution.store.ExecutionStore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping({"/api/v1/projects/{projectId}/executions", "/api/v1/executions"})
public class ExecutionController {

    private final ExecutionStore records;

    public ExecutionController(ExecutionStore records) {
        this.records = records;
    }

    @GetMapping
    public List<Info> list(@PathVariable(required = false) @Positive Long projectId,
                          @Valid @ModelAttribute ExecutionFilter filter,
                          @RequestParam(defaultValue = "0") @Min(0) int offset,
                          @RequestParam(defaultValue = "50") @Min(1) @Max(100) int limit) {
        return records.list(projectId, filter, offset, limit);
    }

    @GetMapping("/{executionId}")
    public ExecutionDetail detail(@PathVariable(required = false) @Positive Long projectId,
                                  @PathVariable UUID executionId) {
        return records.detail(projectId, executionId.toString());
    }

    @GetMapping("/summary")
    public ExecutionSummary summary(@PathVariable(required = false) @Positive Long projectId,
                                    @Valid @ModelAttribute ExecutionFilter filter) {
        return records.summary(projectId, filter);
    }
}
