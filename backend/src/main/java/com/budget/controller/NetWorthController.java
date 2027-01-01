package com.budget.controller;

import com.budget.dto.NetWorthDTO;
import com.budget.dto.NetWorthItemRequest;
import com.budget.dto.SaveNetWorthValuesRequest;
import com.budget.service.NetWorthService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/net-worth")
@RequiredArgsConstructor
public class NetWorthController {

    private final NetWorthService netWorthService;

    @GetMapping
    public ResponseEntity<NetWorthDTO> getNetWorth() {
        return ResponseEntity.ok(netWorthService.getNetWorth());
    }

    @PostMapping("/items")
    public ResponseEntity<NetWorthDTO.ItemDTO> addItem(@RequestBody NetWorthItemRequest request) {
        return ResponseEntity.ok(netWorthService.addItem(request));
    }

    @PutMapping("/items/{id}")
    public ResponseEntity<NetWorthDTO.ItemDTO> updateItem(
            @PathVariable Long id,
            @RequestBody NetWorthItemRequest request) {
        return ResponseEntity.ok(netWorthService.updateItem(id, request));
    }

    @DeleteMapping("/items/{id}")
    public ResponseEntity<Void> deleteItem(@PathVariable Long id) {
        netWorthService.deleteItem(id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/values")
    public ResponseEntity<NetWorthDTO> saveValues(@RequestBody SaveNetWorthValuesRequest request) {
        return ResponseEntity.ok(netWorthService.saveValues(request));
    }
}
