package banking_transaction_management_system.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController 
public class SystemController {
    
    @GetMapping("/api/v1/system/status")
    public String getSystemStatus() {
        return "Banking Transaction Management System is Running :) Hello world anish";
    }
    
}
