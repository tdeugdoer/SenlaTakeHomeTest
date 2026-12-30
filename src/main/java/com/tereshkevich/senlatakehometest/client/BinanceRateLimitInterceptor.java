package com.tereshkevich.senlatakehometest.client;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
@RequiredArgsConstructor
public class BinanceRateLimitInterceptor implements ClientHttpRequestInterceptor {

    private final BinanceRateLimiter rateLimiter;

    /**
     * Acquires rate-limit permission before the request and records the response in the limiter.
     */
    @Override
    public @NonNull ClientHttpResponse intercept(@NonNull HttpRequest request,
                                                 @NonNull byte[] body,
                                                 ClientHttpRequestExecution execution) throws IOException {
        rateLimiter.acquire();
        ClientHttpResponse response = execution.execute(request, body);
        rateLimiter.onResponse(response.getHeaders(), response.getStatusCode().value());
        return response;
    }

}
