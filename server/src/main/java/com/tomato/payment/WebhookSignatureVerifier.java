package com.tomato.payment;

public interface WebhookSignatureVerifier {
    void verify(String timestampHeader, String signatureHeader, byte[] rawBody);
}
