package com.tomato.order;

public interface RequestHasher {
    String sha256Hex(String canonicalPayload);
}
