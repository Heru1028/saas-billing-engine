package com.saasbilling.web;

import com.saasbilling.domain.Plan;
import com.saasbilling.repository.PlanRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.List;

@RestController
@RequestMapping("/api/plans")
public class PlanController {

    private final PlanRepository planRepository;

    public PlanController(PlanRepository planRepository) {
        this.planRepository = planRepository;
    }

    @GetMapping
    public List<Plan> listPlans() {
        return planRepository.findAll().stream()
                .sorted(Comparator.comparingInt(Plan::getMonthlyPriceCents))
                .toList();
    }
}
