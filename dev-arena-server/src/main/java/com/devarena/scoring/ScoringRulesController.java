package com.devarena.scoring;

import com.devarena.common.exception.ApiException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ScoringRulesController {

    private final ProjectScoreEngine engine;

    public ScoringRulesController(ProjectScoreEngine engine) {
        this.engine = engine;
    }

    @GetMapping("/api/v1/scoring/rules")
    public ResponseEntity<ScoringRules> rules(@RequestParam MultiValueMap<String, String> params) {
        if (!params.isEmpty()) {
            throw ApiException.invalid("仅提供当前生效的评分规则，不接受查询参数");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(engine.rules());
    }
}
