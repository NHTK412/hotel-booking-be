package com.example.hotelbooking.util;

import java.util.UUID;

import org.slf4j.MDC;

public final class TraceIdHolder {

    public static final String TRACE_ID_KEY = "traceId";
    public static final String TRACE_ID_HEADER = "X-Trace-Id";

    private TraceIdHolder() {
    }

    public static String currentOrGenerate() {
        String existing = MDC.get(TRACE_ID_KEY);
        if (existing != null && !existing.isBlank()) {
            return existing;
        }
        return generate();
    }

    public static String generate() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }
}
