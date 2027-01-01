package com.transactionplatform.banking.controller;

import com.transactionplatform.banking.dto.TransferRequest;
import com.transactionplatform.banking.dto.TransferResponse;
import com.transactionplatform.banking.service.TransferService;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.security.Principal;
import java.util.UUID;

@RestController
@RequestMapping("/transfers")
@SecurityRequirement(name = "basicAuth")
public class TransferController {

    private final TransferService transferService;

    public TransferController(TransferService transferService) {
        this.transferService = transferService;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TransferResponse> executeTransfer(

            @Valid @RequestBody TransferRequest request,

            @RequestHeader("Idempotency-Key")
            @NotBlank
            @Size(max = 128)
            String idempotencyKey,

            Principal principal) {

        TransferResponse response = transferService.executeTransfer(
                request,
                idempotencyKey,
                principal.getName()
        );

        return ResponseEntity
                .created(URI.create("/transfers/" + response.id()))
                .body(response);
    }

    @GetMapping("/{id}")
    public TransferResponse getTransfer(
            @PathVariable("id") UUID id,
            Principal principal) {

        return transferService.getTransfer(
                id,
                principal.getName()
        );
    }
}