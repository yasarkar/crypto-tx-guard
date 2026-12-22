package com.esof401.txguard.controller;

import com.esof401.txguard.model.EvaluationRequest;
import com.esof401.txguard.model.EvaluationResponse;
import com.esof401.txguard.service.TxEvaluationService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/tx")
public class TxEvaluationController {

    private final TxEvaluationService txEvaluationService;

    public TxEvaluationController(TxEvaluationService txEvaluationService) {
        this.txEvaluationService = txEvaluationService;
    }

    @PostMapping("/evaluate")
    public EvaluationResponse evaluate(@Valid @RequestBody EvaluationRequest request) {
        return txEvaluationService.evaluate(request);
    }
}
