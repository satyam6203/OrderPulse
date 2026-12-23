package com.OrderPulse.Auth.Controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HomeController {

    @GetMapping("/satyam")
    public String getHome() {
        return "this is the  home page";
    }

    @GetMapping("/health")
    public String health() {
        return "our system is up hello satyam singh";
    }
}
