package com.devarena.evaluation;

import java.util.List;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(value = "/api/v1/evaluations",
        produces = {"application/json", "application/*+json"})
public class EvaluationController {

    private final EvaluationService evaluations;

    public EvaluationController(EvaluationService evaluations) {
        this.evaluations = evaluations;
    }

    @GetMapping("/cases")
    public List<EvaluationService.CaseInfo> cases() {
        return evaluations.cases();
    }

    @PostMapping("/run")
    public EvaluationReport run(@Valid @RequestBody EvaluationRequest request) {
        return evaluations.run(request);
    }
}
