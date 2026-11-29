package com.example.football.controller;

import com.example.football.entity.Promotion;
import com.example.football.entity.User;
import com.example.football.service.PromotionService;
import com.example.football.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Controller
@RequiredArgsConstructor
public class CustomerPromotionController {
    private final PromotionService promotionService;
    private final UserService userService;

    @GetMapping("/promotions")
    public String promotions(Authentication authentication, Model model) {
        User customer = userService.getByUsername(authentication.getName());
        List<Promotion> promotions = promotionService.getActivePromotionsForCustomer(customer);
        Map<Long, Integer> remainingUses = new LinkedHashMap<>();
        for (Promotion promotion : promotions) {
            remainingUses.put(promotion.getId(), promotionService.getRemainingUses(promotion, customer));
        }
        model.addAttribute("promotions", promotions);
        model.addAttribute("remainingUses", remainingUses);
        return "customer/promotions";
    }
}
