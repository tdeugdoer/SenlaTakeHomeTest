package com.tereshkevich.senlatakehometest.exception.client;

public class BinanceClientException extends RuntimeException {

    public BinanceClientException(String message) {
        super(message);
    }

    public BinanceClientException(String message, Throwable cause) {
        super(message, cause);
    }

}
