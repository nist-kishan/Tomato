package com.tomato.order;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/restaurants")
public class RestaurantController {

    private final OrderQueryRepository queryRepository;

    public RestaurantController(OrderQueryRepository queryRepository) {
        this.queryRepository = queryRepository;
    }

    @GetMapping
    public List<OrderQueryRepository.RestaurantSummary> listRestaurants() {
        return queryRepository.findAllRestaurants();
    }
}
