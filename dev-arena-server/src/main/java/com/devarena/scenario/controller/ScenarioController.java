package com.devarena.scenario.controller;

import java.util.List;

import com.devarena.common.response.ApiError;
import com.devarena.scenario.service.ScenarioService;
import com.devarena.scenario.vo.ScenarioResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/scenarios")
public class ScenarioController {

    private final ScenarioService scenarios;

    public ScenarioController(ScenarioService scenarios) {
        this.scenarios = scenarios;
    }

    @GetMapping
    public List<ScenarioResponse> list() {
        return scenarios.list().stream().map(ScenarioResponse::from).toList();
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> detail(@PathVariable String id) {
        var definition = scenarios.findById(id);
        if (definition.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(new ApiError("SCENARIO_NOT_FOUND", "场景不存在"));
        }
        return ResponseEntity.ok(ScenarioResponse.from(definition.get()));
    }
}
